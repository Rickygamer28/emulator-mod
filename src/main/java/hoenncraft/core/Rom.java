package hoenncraft.core;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

/** Reads the raw map data out of a Pokemon Emerald game file. Nothing here depends on Minecraft. */
public final class Rom {
    private static final int BASE = 0x08000000;
    /** Where the US version keeps its table of map groups. Other versions are found by scanning. */
    private static final int US_MAP_GROUPS = 0x486578;

    private final byte[] d;

    public Rom(byte[] data) { this.d = data; }

    public static Rom open(Path file) throws IOException {
        long size = Files.size(file);
        if (size < 0x100 || size > 64L * 1024 * 1024) throw new IOException("not a GBA game file");
        Rom rom = new Rom(Files.readAllBytes(file));
        String code = rom.gameCode();
        if (!code.startsWith("BPE")) throw new IOException("this is not Pokemon Emerald (game code " + code + ")");
        return rom;
    }

    public String gameCode() { return new String(d, 0xAC, 4, StandardCharsets.ISO_8859_1); }

    boolean inside(int o) { return o > 0 && o < d.length; }
    public int u8(int o) { return o >= 0 && o < d.length ? d[o] & 0xFF : 0; }
    public int u16(int o) { return u8(o) | u8(o + 1) << 8; }
    public int s16(int o) { return (short) u16(o); }
    public int s32(int o) { return u16(o) | u16(o + 2) << 16; }
    /** Follows a pointer; returns the file offset, or -1 when it does not point into the game file. */
    public int ptr(int o) {
        int off = s32(o) - BASE;
        return off > 0 && off < d.length ? off : -1;
    }

    /** Offsets of every map header, as [group][map]. */
    public int[][] findMaps() throws IOException {
        int table = looksLikeGroups(US_MAP_GROUPS) ? US_MAP_GROUPS : -1;
        for (int o = 0x200; table < 0 && o + 80 < d.length; o += 4) {
            if (looksLikeGroups(o)) table = o;
        }
        if (table < 0) throw new IOException("could not find the map list in this file");

        List<Integer> starts = new ArrayList<>();
        for (int o = table, last = 0; ; o += 4) {
            int p = ptr(o);
            if (p <= last || p >= table) break;
            starts.add(p);
            last = p;
        }
        int[][] out = new int[starts.size()][];
        for (int g = 0; g < out.length; g++) {
            // The groups sit one after another, and the table itself follows the last one.
            int end = g + 1 < out.length ? starts.get(g + 1) : table;
            out[g] = new int[Math.min(256, (end - starts.get(g)) / 4)];
            for (int m = 0; m < out[g].length; m++) {
                int h = ptr(starts.get(g) + m * 4);
                out[g][m] = validHeader(h) ? h : -1;
            }
        }
        return out;
    }

    private boolean looksLikeGroups(int table) {
        int last = 0, n = 0;
        for (; n < 64; n++) {
            int p = ptr(table + n * 4);
            if (p <= last || p >= table) break;
            last = p;
        }
        if (n < 20 || table - last > 0x400) return false;
        for (int g = 0; g < 20; g++) if (!validHeader(ptr(ptr(table + g * 4)))) return false;
        return true;
    }

    private boolean validHeader(int h) {
        if (h < 0) return false;
        int l = ptr(h);
        if (l < 0) return false;
        int w = s32(l), z = s32(l + 4);
        return w > 0 && z > 0 && w <= 512 && z <= 512 && w * z <= 20000
            && ptr(l + 8) > 0 && ptr(l + 12) > 0 && ptr(l + 16) > 0;
    }

    /** Unpacks the GBA's built-in LZ77 compression. */
    public byte[] lz77(int o) {
        if (u8(o) != 0x10) return new byte[0];
        int size = s32(o) >>> 8;
        if (size > 0x20000) return new byte[0];
        byte[] out = new byte[size];
        int in = o + 4, n = 0;
        while (n < size && in < d.length) {
            int flags = u8(in++);
            for (int bit = 7; bit >= 0 && n < size; bit--) {
                if ((flags >> bit & 1) == 0) {
                    out[n++] = (byte) u8(in++);
                } else {
                    int a = u8(in++), b = u8(in++);
                    int len = (a >> 4) + 3, back = ((a & 15) << 8 | b) + 1;
                    if (back > n) return out;
                    while (len-- > 0 && n < size) { out[n] = out[n - back]; n++; }
                }
            }
        }
        return out;
    }

    public byte[] bytes(int o, int len) {
        byte[] r = new byte[len];
        for (int i = 0; i < len; i++) r[i] = (byte) u8(o + i);
        return r;
    }
}

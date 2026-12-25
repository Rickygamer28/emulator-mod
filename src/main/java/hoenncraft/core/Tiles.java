package hoenncraft.core;

import java.util.HashMap;
import java.util.Map;

/** Works out the behaviour and average colour of each 16x16 map tile ("metatile"). */
final class Tiles {
    private static final int SPLIT = 512, PRIMARY_PALETTES = 6;

    private final Rom rom;
    private final Map<Integer, byte[]> graphics = new HashMap<>();
    private final Map<Long, Integer> colours = new HashMap<>();

    Tiles(Rom rom) { this.rom = rom; }

    int behaviour(int primary, int secondary, int id) {
        int set = id < SPLIT ? primary : secondary;
        if (set < 0) return 0;
        int attrs = rom.ptr(set + 0x10);
        return attrs < 0 ? 0 : rom.u16(attrs + (id % SPLIT) * 2) & 0xFF;
    }

    int colour(int primary, int secondary, int id) {
        // Even a primary metatile is allowed to use secondary graphics, so both sets are in the key.
        long key = ((long) primary << 36) ^ ((long) (secondary & 0x3FFFFFF) << 10) ^ id;
        return colours.computeIfAbsent(key, k -> average(primary, secondary, id));
    }

    private int average(int primary, int secondary, int id) {
        long[] sum = new long[3];
        for (int c : pixels(primary, secondary, id)) for (int i = 0; i < 3; i++) sum[i] += c >> 16 - i * 8 & 255;
        return (int) (sum[0] / 256) << 16 | (int) (sum[1] / 256) << 8 | (int) (sum[2] / 256);
    }

    /** All 256 pixels of a metatile as RGB. */
    int[] pixels(int primary, int secondary, int id) {
        int[] out = new int[256];
        int set = id < SPLIT ? primary : secondary;
        int metatiles = set < 0 ? -1 : rom.ptr(set + 0x0C);
        if (metatiles < 0) return out;
        metatiles += (id % SPLIT) * 16;
        for (int quarter = 0; quarter < 4; quarter++) {
            for (int px = 0; px < 64; px++) {
                int c = pixel(primary, secondary, rom.u16(metatiles + (quarter + 4) * 2), px);
                if (c < 0) c = pixel(primary, secondary, rom.u16(metatiles + quarter * 2), px);
                if (c < 0) c = 0;
                out[quarter * 64 + px] = (c & 31) * 255 / 31 << 16 | (c >> 5 & 31) * 255 / 31 << 8 | (c >> 10 & 31) * 255 / 31;
            }
        }
        return out;
    }

    /** The 15-bit colour of one pixel, or -1 if it is transparent. */
    private int pixel(int primary, int secondary, int entry, int px) {
        int tile = entry & 0x3FF, pal = entry >> 12;
        int x = px & 7, y = px >> 3;
        if ((entry & 0x400) != 0) x = 7 - x;
        if ((entry & 0x800) != 0) y = 7 - y;
        byte[] gfx = graphics(tile < SPLIT ? primary : secondary);
        int at = (tile % SPLIT) * 32 + y * 4 + (x >> 1);
        if (at >= gfx.length) return -1;
        int index = (x & 1) == 0 ? gfx[at] & 15 : gfx[at] >> 4 & 15;
        if (index == 0) return -1;
        int set = pal < PRIMARY_PALETTES || secondary < 0 ? primary : secondary;
        int palettes = rom.ptr(set + 0x08);
        return palettes < 0 ? 0 : rom.u16(palettes + pal * 32 + index * 2) & 0x7FFF;
    }

    private byte[] graphics(int set) {
        if (set < 0) return new byte[0];
        return graphics.computeIfAbsent(set, s -> {
            int p = rom.ptr(s + 4);
            if (p < 0) return new byte[0];
            return rom.u8(s) != 0 ? rom.lz77(p) : rom.bytes(p, SPLIT * 32);
        });
    }
}

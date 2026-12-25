package hoenncraft.core;

import java.util.HashMap;
import java.util.Map;
import java.util.Set;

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

    /** All 256 pixels of a metatile, in reading order, as RGB. */
    int[] pixels(int primary, int secondary, int id) { return pixels(primary, secondary, id, Set.of(), Set.of()); }

    /** The same as ARGB, leaving out whatever shows plain ground behind the object. */
    int[] pixels(int primary, int secondary, int id, Set<Integer> ground, Set<Integer> groundColours) {
        int[] out = new int[256];
        int at = metatile(primary, secondary, id);
        for (int quarter = 0; quarter < 4; quarter++) {
            int bottom = at < 0 ? 0 : rom.u16(at + quarter * 2), top = at < 0 ? 0 : rom.u16(at + (quarter + 4) * 2);
            boolean plain = ground.contains(bottom & 0xF3FF);
            for (int px = 0; px < 64; px++) {
                int c = pixel(primary, secondary, top, px);
                int alpha = 0xFF000000;
                boolean drawn = c >= 0;
                if (c < 0) {
                    c = pixel(primary, secondary, bottom, px);
                    if (plain) alpha = 0;
                }
                if (c < 0) c = 0;
                int rgb = rgb(c);
                if (alpha != 0 && !drawn && groundColours.contains(0xFF000000 | rgb)) alpha = 0;
                out[((quarter >> 1) * 8 + (px >> 3)) * 16 + (quarter & 1) * 8 + (px & 7)] = alpha == 0 ? 0 : alpha | rgb;
            }
        }
        return out;
    }

    private static int rgb(int c) { return (c & 31) * 255 / 31 << 16 | (c >> 5 & 31) * 255 / 31 << 8 | (c >> 10 & 31) * 255 / 31; }

    /** True when the upper layer of this tile is drawn over the player: roofs and treetops you can walk behind. */
    private boolean overhead(int primary, int secondary, int id) {
        int set = id < SPLIT ? primary : secondary, attrs = set < 0 ? -1 : rom.ptr(set + 0x10);
        return attrs >= 0 && rom.u16(attrs + (id % SPLIT) * 2) >> 12 == 0;
    }

    /** Only the part above the player's head, or only the part below it. */
    int[] layer(int primary, int secondary, int id, boolean above) {
        int[] out = new int[256];
        int at = metatile(primary, secondary, id);
        if (at < 0 || above && !overhead(primary, secondary, id)) return out;
        for (int quarter = 0; quarter < 4; quarter++) for (int px = 0; px < 64; px++) {
            int c = pixel(primary, secondary, rom.u16(at + (quarter + (above ? 4 : 0)) * 2), px);
            if (c >= 0) out[((quarter >> 1) * 8 + (px >> 3)) * 16 + (quarter & 1) * 8 + (px & 7)] = 0xFF000000 | rgb(c);
        }
        return out;
    }

    /** Notes which graphics a piece of open ground is made of. */
    void collectGround(int primary, int secondary, int id, Set<Integer> into) {
        int at = metatile(primary, secondary, id);
        for (int quarter = 0; at >= 0 && quarter < 4; quarter++) into.add(rom.u16(at + quarter * 2) & 0xF3FF);
    }

    private int metatile(int primary, int secondary, int id) {
        int set = id < SPLIT ? primary : secondary;
        int metatiles = set < 0 ? -1 : rom.ptr(set + 0x0C);
        return metatiles < 0 ? -1 : metatiles + (id % SPLIT) * 16;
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

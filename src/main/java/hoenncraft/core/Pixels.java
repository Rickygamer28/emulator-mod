package hoenncraft.core;

import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** Small edits on 16x16 ARGB pictures. */
final class Pixels {
    static boolean seeThrough(int[] px) { return solid(px) < 256; }
    static int solid(int[] px) {
        int n = 0;
        for (int c : px) if (c >>> 24 != 0) n++;
        return n;
    }

    static int[] mirror(int[] px) {
        int[] out = new int[256];
        for (int i = 0; i < 256; i++) out[i] = px[i & ~15 | 15 - (i & 15)];
        return out;
    }
    static int[] upsideDown(int[] px) {
        int[] out = new int[256];
        for (int i = 0; i < 256; i++) out[i] = px[(15 - (i >> 4)) * 16 + (i & 15)];
        return out;
    }

    /** A plain stretch of the same wall: every line keeps its most common colour, so windows and doors disappear. */
    static int[] plain(List<int[]> row) {
        int[] out = new int[256];
        int last = 0;
        for (int y = 0; y < 16; y++) {
            Map<Integer, Integer> count = new HashMap<>();
            for (int[] px : row) for (int x = 0; x < 16; x++) if (px[y * 16 + x] != 0) count.merge(px[y * 16 + x], 1, Integer::sum);
            int best = count.entrySet().stream().max(Map.Entry.<Integer, Integer>comparingByValue()
                .thenComparing(Map.Entry.comparingByKey())).map(Map.Entry::getKey).orElse(last);
            Arrays.fill(out, y * 16, y * 16 + 16, best);
            last = best;
        }
        for (int y = 15, next = 0; y >= 0; y--) { // lines above the first drawn one
            if (out[y * 16] == 0) Arrays.fill(out, y * 16, y * 16 + 16, next);
            next = out[y * 16];
        }
        return out;
    }

    /** Puts something solid behind the see-through parts. */
    static int[] over(int[] px, int[] behind) {
        int[] out = px.clone();
        for (int i = 0; i < 256; i++) if (out[i] == 0) out[i] = behind[i];
        return out;
    }
    static int[] flat(int colour) {
        int[] out = new int[256];
        Arrays.fill(out, 0xFF000000 | colour);
        return out;
    }

    /** Leaves only: the green pixels sorted from dark to light. */
    private static int[] leaves(int[] px) {
        return Arrays.stream(px).filter(c -> c != 0 && (c >> 8 & 255) > (c >> 16 & 255) && (c >> 8 & 255) > (c & 255)).boxed()
            .sorted((a, b) -> light(a) != light(b) ? light(a) - light(b) : Integer.compare(a, b)).mapToInt(Integer::intValue).toArray();
    }
    private static int light(int c) { return (c >> 16 & 255) * 3 + (c >> 8 & 255) * 6 + (c & 255); }

    /** The shade between trees. */
    static int[] shade(int[] px) {
        int[] g = leaves(px);
        int c = g.length == 0 ? 0x183020 : g[g.length / 12];
        return flat((c >> 16 & 255) * 3 / 4 << 16 | (c >> 8 & 255) * 3 / 4 << 8 | (c & 255) * 3 / 4);
    }

    /** A tree from above: a clumpy mix of its own leaf colours that tiles without seams. */
    static int[] canopy(int[] px) {
        int[] g = leaves(px);
        if (g.length < 8) return flat(0x306838);
        int[] out = new int[256];
        for (int y = 0; y < 16; y++) for (int x = 0; x < 16; x++) {
            // Rounded tufts, offset row by row like roof tiles, with a little speckle.
            int row = y / 4, dx = Math.floorMod(x + (row & 1) * 4, 8) - 4, dy = y % 4;
            int level = 55 + (dy == 0 ? 25 : dy == 3 ? -30 : 0) - Math.abs(dx) * 5 + Math.floorMod(x * 7 + y * 13 + x * y, 5) * 4;
            out[y * 16 + x] = g[Math.max(0, Math.min(99, level)) * (g.length - 1) / 99];
        }
        return out;
    }

    /** How much of a tree tile is trunk. */
    static int trunk(int[] px) {
        int n = 0;
        for (int c : px) if (c != 0 && (c >> 16 & 255) > (c >> 8 & 255) + 8) n++;
        return n;
    }
    /** Positive when the picture carries on to the right (the left half of a tree), negative for the right half. */
    static int lean(int[] px) {
        int n = 0;
        for (int y = 0; y < 16; y++) for (int i = 0; i < 4; i++) {
            if (px[y * 16 + 15 - i] != 0) n++;
            if (px[y * 16 + i] != 0) n--;
        }
        return n;
    }
}

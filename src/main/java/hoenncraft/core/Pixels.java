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

    static int[] upsideDown(int[] px) {
        int[] out = new int[256];
        for (int i = 0; i < 256; i++) out[i] = px[(15 - (i >> 4)) * 16 + (i & 15)];
        return out;
    }

    /** A quarter of a tile (8x8), blown up to fill a whole block. */
    static int[] quarter(int[] px, int right, int low) {
        int[] out = new int[256];
        for (int i = 0; i < 256; i++) out[i] = px[(low * 8 + (i >> 5)) * 16 + right * 8 + (i >> 1 & 7)];
        return out;
    }
    /** The opposite: fills a whole tile with copies of a quarter. */
    static int[] repeat(int[] quarter) {
        int[] out = new int[256];
        for (int i = 0; i < 256; i++) out[i] = quarter[(i >> 4 & 7) * 32 + (i & 7) * 2];
        return out;
    }
    static int[] flat(int argb) {
        int[] out = new int[256];
        Arrays.fill(out, argb | 0xFF000000);
        return out;
    }

    /**
     * The quarter that a surface is mostly made of: the one that repeats the most, without glass or thick outlines.
     * Used for the sides the game never shows.
     */
    static int[] material(List<int[]> tiles) {
        Map<java.nio.IntBuffer, Integer> count = new java.util.LinkedHashMap<>();
        for (int[] t : tiles) for (int q = 0; q < 4; q++) {
            int[] part = quarter(t, q & 1, q >> 1);
            if (!seeThrough(part)) count.merge(java.nio.IntBuffer.wrap(part), 1, Integer::sum);
        }
        int[] best = null;
        double top = -1e9;
        for (Map.Entry<java.nio.IntBuffer, Integer> e : count.entrySet()) {
            int[] px = e.getKey().array();
            int dark = 0, glass = 0, min = 999, max = 0;
            for (int c : px) {
                int r = c >> 16 & 255, g = c >> 8 & 255, b = c & 255, v = Math.max(r, Math.max(g, b));
                if (v < 110) dark++;
                if (b > r + 24) glass++;
                min = Math.min(min, v);
                max = Math.max(max, v);
            }
            double score = Math.min(8, e.getValue()) - dark / 20.0 - glass / 25.0 - (max - min) / 60.0;
            if (score > top) { top = score; best = px; }
        }
        return best == null ? tiles.isEmpty() ? flat(0x909090) : fill(quarter(tiles.get(0), 0, 0)) : best;
    }

    /** Gives every see-through pixel the colour of the nearest drawn one. */
    static int[] fill(int[] px) {
        if (!seeThrough(px)) return px;
        int[] out = px.clone(), queue = new int[256];
        int n = 0;
        for (int i = 0; i < 256; i++) if (out[i] != 0) queue[n++] = i;
        if (n == 0) { Arrays.fill(out, 0xFF000000); return out; }
        for (int q = 0; q < n; q++) {
            int i = queue[q], x = i & 15, y = i >> 4;
            for (int k = 0; k < 4; k++) {
                int nx = x + (k == 0 ? 1 : k == 1 ? -1 : 0), ny = y + (k == 2 ? 1 : k == 3 ? -1 : 0), j = ny * 16 + nx;
                if (nx < 0 || ny < 0 || nx > 15 || ny > 15 || out[j] != 0) continue;
                out[j] = out[i];
                queue[n++] = j;
            }
        }
        return out;
    }

    /** Puts something solid behind the see-through parts. */
    static int[] over(int[] px, int[] behind) {
        int[] out = px.clone();
        for (int i = 0; i < 256; i++) if (out[i] == 0) out[i] = behind[i];
        return out;
    }
    /** The leaves of a tree tile, grown over any trunk or shadow colours in it. */
    static int[] leaves(int[] px) {
        int[] out = px.clone();
        for (int i = 0; i < 256; i++) if ((px[i] >> 8 & 255) <= (px[i] >> 16 & 255)) out[i] = 0;
        return solid(out) < 16 ? fill(px) : fill(out);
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

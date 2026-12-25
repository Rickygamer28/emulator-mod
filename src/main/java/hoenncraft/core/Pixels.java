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

    /**
     * A plain stretch of the same wall, taken from its outer ends where there are no windows or doors. The first pixel
     * is skipped because that is the outline.
     */
    static int[] plain(List<int[]> row) {
        int wide = row.size() * 16;
        int[] out = new int[256];
        for (int y = 0; y < 16; y++) {
            Map<Integer, Integer> count = new HashMap<>();
            for (int side = 0; side < 2; side++) for (int i = 0, seen = 0; i < wide && seen < 6; i++) {
                int x = side == 0 ? i : wide - 1 - i, c = row.get(x >> 4)[y * 16 + (x & 15)];
                if (c != 0 && seen++ > 0) count.merge(c, 1, Integer::sum);
            }
            int best = count.entrySet().stream().max(Map.Entry.<Integer, Integer>comparingByValue()
                .thenComparing(Map.Entry.comparingByKey())).map(Map.Entry::getKey).orElse(0);
            Arrays.fill(out, y * 16, y * 16 + 16, best);
        }
        return fill(out);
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

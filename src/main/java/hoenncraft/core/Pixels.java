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

    /** The dark slate blue that the game outlines everything man-made with. Rocks, cliffs and plants never use it. */
    static boolean dark(int c) { return ((c >> 16 & 255) * 3 + (c >> 8 & 255) * 6 + (c & 255)) / 10 < 105; }
    static boolean isInk(int c) {
        int r = c >> 16 & 255, g = c >> 8 & 255, b = c & 255;
        return c != 0 && r < 105 && g < 112 && b > r + 14 && b < r + 58 && b < 150 && Math.abs(r - g) < 26;
    }
    static int ink(int[] px) { int n = 0; for (int c : px) if (isInk(c)) n++; return n; }
    static int green(int[] px) {
        int n = 0;
        for (int c : px) if (c != 0 && (c >> 8 & 255) * 10 > (c >> 16 & 255) * 11 && (c >> 8 & 255) * 10 > (c & 255) * 11) n++;
        return n;
    }
    /** The deep blue of the sea. Roofs and glass are a greener blue, rock a greyer one. */
    static boolean isWet(int c) {
        int r = c >> 16 & 255, g = c >> 8 & 255, b = c & 255;
        return c != 0 && b > 90 && b * 10 > r * 16 && g * 100 <= b * 66;
    }
    /** Foam and spray around things in the water. */
    static boolean isFoam(int c) {
        int r = c >> 16 & 255, g = c >> 8 & 255, b = c & 255;
        return c != 0 && b > 185 && b > r + 14 && b >= g;
    }
    /** Takes the sea out of a picture, and any foam that is not right against the rock. */
    static void dry(int[] px) {
        for (int i = 0; i < 256; i++) if (isWet(px[i])) px[i] = 0;
        int[] was = px.clone();
        for (int i = 0; i < 256; i++) {
            if (!isFoam(was[i])) continue;
            int near = 0;
            for (int dy = -3; dy <= 3; dy++) for (int dx = -3; dx <= 3; dx++) {
                int x = (i & 15) + dx, y = (i >> 4) + dy;
                if (x >= 0 && y >= 0 && x < 16 && y < 16 && was[y * 16 + x] != 0 && !isFoam(was[y * 16 + x])) near++;
            }
            if (near < 5) px[i] = 0;
        }
    }
    /** The sand around a rock in the desert or on the beach, when nothing else is in the picture. */
    static void dust(int[] px) {
        int sand = 0, stone = 0, other = 0;
        for (int c : px) if (c != 0) { if (isSand(c)) sand++; else if (isInk(c) || (c >> 8 & 255) > (c >> 16 & 255) + 4 || (c & 255) > (c >> 16 & 255) + 10) other++; else stone++; }
        if (sand < 1 || stone < 30 || other * 12 > stone) return;
        for (int i = 0; i < 256; i++) if (isSand(px[i])) px[i] = 0;
        rinse(px);
    }
    static boolean isSand(int c) {
        int r = c >> 16 & 255, g = c >> 8 & 255, b = c & 255;
        return c != 0 && r > 180 && r >= g && g > 140 && r - b > 58 && g - b > 38;
    }
    /** The water in the shade around a brown rock is grey, and small flecks of foam are no part of it either. */
    static void rinse(int[] px) {
        int n = 0, brown = 0;
        for (int c : px) if (c != 0) { n++; if ((c >> 16 & 255) - (c & 255) > 12) brown++; }
        if (brown * 2 > n) for (boolean more = true; more; ) {
            more = false;
            for (int i = 0; i < 256; i++) {
                int c = px[i], x = i & 15, y = i >> 4;
                if (c == 0 || Math.abs((c >> 16 & 255) - (c & 255)) > 12 || Math.abs((c >> 8 & 255) - (c & 255)) > 12) continue;
                if (x == 0 || x == 15 || y == 15 || px[i - 1] == 0 || px[i + 1] == 0 || y > 0 && px[i - 16] == 0 || px[i + 16] == 0) { px[i] = 0; more = true; }
            }
        }
        boolean[] seen = new boolean[256];
        for (int s = 0; s < 256; s++) {
            if (px[s] == 0 || seen[s]) continue;
            int[] list = new int[256];
            int size = 1;
            boolean edge = false;
            list[0] = s;
            seen[s] = true;
            for (int at = 0; at < size; at++) {
                int x = list[at] & 15, y = list[at] >> 4;
                edge |= x == 0 || y == 0 || x == 15 || y == 15;
                for (int k = 0; k < 4; k++) {
                    int a = x + (k == 0 ? 1 : k == 1 ? -1 : 0), b = y + (k == 2 ? 1 : k == 3 ? -1 : 0);
                    if (a < 0 || b < 0 || a > 15 || b > 15 || px[b * 16 + a] == 0 || seen[b * 16 + a]) continue;
                    seen[b * 16 + a] = true;
                    list[size++] = b * 16 + a;
                }
            }
            if (size < (edge ? 3 : 10)) for (int at = 0; at < size; at++) px[list[at]] = 0;
        }
    }
    /** The shore along the edge of a tile of water is not something that stands in it. */
    static void unshore(int[] px) {
        for (int side = 0; side < 4; side++) {
            int deep = 0, long_ = 0;
            for (int k = 0; k < 16; k++) {
                int n = 0;
                while (n < 16 && px[spot(side, k, n)] != 0) n++;
                if (n > 0) long_++;
                if (n > deep) deep = n;
            }
            if (long_ >= 14 && deep <= 6) for (int k = 0; k < 16; k++) for (int n = 0; n <= deep; n++) px[spot(side, k, n)] = 0;
        }
    }
    private static int spot(int side, int k, int n) { return switch (side) { case 0 -> k * 16 + n; case 1 -> k * 16 + 15 - n; case 2 -> n * 16 + k; default -> (15 - n) * 16 + k; }; }
    static boolean close(int a, int b, int by) {
        return Math.abs((a >> 16 & 255) - (b >> 16 & 255)) + Math.abs((a >> 8 & 255) - (b >> 8 & 255)) + Math.abs((a & 255) - (b & 255)) <= by;
    }
    static boolean isBlack(int c) { return c != 0 && (c & 0xF8F8F8) == 0; }
    /** Stairs: nearly every row is one colour from side to side, and the rows differ. */
    static boolean striped(int[] px) {
        int rows = 0;
        java.util.Set<Integer> colours = new java.util.HashSet<>();
        for (int y = 0; y < 16; y++) {
            int most = 0, colour = 0;
            for (int x = 0; x < 16; x++) {
                int n = 0;
                for (int k = 0; k < 16; k++) if (px[y * 16 + k] == px[y * 16 + x]) n++;
                if (n > most) { most = n; colour = px[y * 16 + x]; }
            }
            if (most >= 11) { rows++; colours.add(colour); }
        }
        return rows >= 13 && colours.size() >= 3;
    }
    static int black(int[] px) { int n = 0; for (int c : px) if (isBlack(c)) n++; return n; }
    /** The nearest colour instead of the black outside of a room. */
    static int[] unblack(int[] px) {
        if (black(px) == 0 || black(px) > 240) return px;
        int[] out = px.clone();
        for (int i = 0; i < 256; i++) if (isBlack(out[i])) out[i] = 0;
        return fill(out);
    }

    /** One single colour, like the black outside of a room. */
    static boolean blank(int[] px) {
        int same = 0;
        for (int c : px) if (c == px[136] || (c & 0xFFFFFF) < 0x101010 && (px[136] & 0xFFFFFF) < 0x101010) same++;
        return same >= 250;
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
            long[] sum = new long[3];
            int inked = 0, glass = 0;
            for (int c : px) {
                for (int i = 0; i < 3; i++) sum[i] += c >> 16 - i * 8 & 255;
                if (isInk(c)) inked++;
                if ((c & 255) > (c >> 16 & 255) + 70) glass++;
            }
            // Lettering, posts and window frames differ a lot from their own average; bricks and boards do not.
            double contrast = 0;
            for (int c : px) for (int i = 0; i < 3; i++) contrast += Math.abs((c >> 16 - i * 8 & 255) - sum[i] / 256.0) / 256;
            double score = 0.5 * Math.min(6, e.getValue()) - contrast / 14 - inked / 24.0 - glass / 60.0;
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

    /** How much of a picture is the blue-green grass of open ground, with its shade; leaves are yellower. */
    static int meadow(int[] px) {
        int n = 0;
        for (int c : px) { int r = c >> 16 & 255, g = c >> 8 & 255, b = c & 255; if (g > b && b > r + 6) n++; }
        return n;
    }
    /** The same without the grass that can be reached from the edge. */
    static int[] mown(int[] px) {
        int[] out = px.clone();
        java.util.ArrayDeque<Integer> todo = new java.util.ArrayDeque<>();
        for (int k = 0; k < 16; k++) for (int i : new int[] {k, 240 + k, k * 16, k * 16 + 15}) todo.add(i);
        boolean[] seen = new boolean[256];
        while (!todo.isEmpty()) {
            int i = todo.poll();
            if (seen[i]) continue;
            seen[i] = true;
            int c = px[i], r = c >> 16 & 255, g = c >> 8 & 255, b = c & 255;
            if (c != 0 && !(g > b && b > r + 6)) continue;
            out[i] = 0;
            if ((i & 15) > 0) todo.add(i - 1);
            if ((i & 15) < 15) todo.add(i + 1);
            if (i > 15) todo.add(i - 16);
            if (i < 240) todo.add(i + 16);
        }
        return out;
    }
    /** How much of a tree tile is trunk. */
    static int trunk(int[] px) {
        int n = 0;
        // Under a coat of ash the leaves are reddish too, but not as dark.
        boolean ash = green(px) < 20;
        for (int c : px) if (c != 0 && (c >> 16 & 255) > (c >> 8 & 255) + 8 && (!ash || (c >> 16 & 255) < 120)) n++;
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

    static int colours(int[] px) { return (int) java.util.Arrays.stream(px).filter(c -> c != 0).distinct().count(); }

    /** The pixels that are the same as in the picture of the background, as far as they hang together with the edge of the tile. */
    static boolean[] around(int[] px, int[] full, int[] back) {
        boolean[] out = new boolean[256], seen = new boolean[256];
        int[] queue = new int[256];
        for (int s = 0; s < 256; s++) {
            if (seen[s] || full[s] != back[s]) continue;
            int n = 0, drawn = 0, ink = 0, other = 0;
            boolean edge = false;
            queue[n++] = s;
            seen[s] = true;
            for (int k = 0; k < n; k++) {
                int i = queue[k], x = i & 15, y = i >> 4;
                if (px[i] != 0) drawn++;
                edge |= px[i] == 0 || x == 0 || y == 0 || x == 15 || y == 15;
                for (int d = 0; d < 4; d++) {
                    int nx = x + (d == 0 ? 1 : d == 1 ? -1 : 0), ny = y + (d == 2 ? 1 : d == 3 ? -1 : 0), j = ny * 16 + nx;
                    if (nx < 0 || ny < 0 || nx > 15 || ny > 15) continue;
                    if (full[j] != back[j]) { if (px[j] != 0) { if (isInk(full[j])) ink++; else other++; } continue; }
                    if (seen[j]) continue;
                    seen[j] = true;
                    queue[n++] = j;
                }
            }
            // An object ends in a dark outline; if this does not, it is only part of the object that happens to have the same colour.
            if (drawn > 0 && edge && n >= 10 && other * 4 <= ink) for (int k = 0; k < n; k++) out[queue[k]] = true;
        }
        return out;
    }

    /** Takes out specks that are not connected to anything. */
    static void crumbs(int[] px) {
        boolean[] seen = new boolean[256];
        int[] queue = new int[256];
        for (int s = 0; s < 256; s++) {
            if (px[s] == 0 || seen[s]) continue;
            int n = 0;
            boolean edge = false;
            queue[n++] = s;
            seen[s] = true;
            for (int k = 0; k < n; k++) {
                int x = queue[k] & 15, y = queue[k] >> 4;
                edge |= x == 0 || y == 0 || x == 15 || y == 15;
                for (int dy = -1; dy <= 1; dy++) for (int dx = -1; dx <= 1; dx++) {
                    int nx = x + dx, ny = y + dy, j = ny * 16 + nx;
                    if (nx < 0 || ny < 0 || nx > 15 || ny > 15 || seen[j] || px[j] == 0) continue;
                    seen[j] = true;
                    queue[n++] = j;
                }
            }
            if (n <= (edge ? 4 : 8)) for (int k = 0; k < n; k++) px[queue[k]] = 0;
        }
    }

    /** Takes out horizontal lines of a single pixel, such as the seams of a floor. */
    static void lines(int[] px) {
        for (int y = 0; y < 16; y++) for (int x = 0; x < 16; ) {
            int end = x;
            while (end < 16 && px[y * 16 + end] != 0 && (y == 0 || px[y * 16 - 16 + end] == 0) && (y == 15 || px[y * 16 + 16 + end] == 0)) end++;
            if (end - x >= 4 && y > 0) for (int k = x; k < end; k++) px[y * 16 + k] = 0;
            x = Math.max(end, x + 1);
        }
    }
}

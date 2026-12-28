package hoenncraft.core;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/** Carves trees and roofs out of their own pictures. Two units are one pixel of the game; 16 units are one block. */
final class Carver {
    private final StringBuilder s = new StringBuilder();
    private final List<int[]> textures = new ArrayList<>();

    private void quad(String face, int[] from, int[] to, int[] uv, int[] texture) {
        int t = -1;
        for (int i = 0; i < textures.size(); i++) if (textures.get(i) == texture) t = i;
        if (t < 0) { t = textures.size(); textures.add(texture); }
        s.append(s.isEmpty() ? "" : ",").append("{\"from\":").append(Arrays.toString(from)).append(",\"to\":").append(Arrays.toString(to))
            .append(",\"faces\":{\"").append(face).append("\":{\"uv\":").append(Arrays.toString(uv)).append(",\"texture\":\"#t").append(t).append("\"}}}");
    }
    private Piece piece() { return s.isEmpty() ? null : new Piece(s.toString().replace(", ", ","), textures); }

    // ---- trees ----

    /** A round crown, for pictures that show no outline because the tree is drawn into its neighbours. */
    private static final int[] ROUND = {5, 5, 5, 8, 11, 13, 14, 15, 15, 15, 14, 13, 11, 8, 5, 3};

    /** How wide the tree is, from the ground up, in steps of two pixels: half the width of its outline in the picture. */
    static int[] profile(int[] topLeft, int[] topRight, int[] lowLeft, int[] lowRight) {
        int[] half = new int[16];
        int widest = 0, solid = 0;
        for (int i = 0; i < 16; i++) {
            int y = 31 - i * 2;
            int[] l = y < 16 ? topLeft : lowLeft, r = y < 16 ? topRight : lowRight;
            int left = 0, right = 0;
            for (int x = 0; x < 16; x++) {
                if (l[(y & 15) * 16 + x] != 0 || l[(y & 14) * 16 + x] != 0) left = Math.max(left, 16 - x);
                if (r[(y & 15) * 16 + x] != 0 || r[(y & 14) * 16 + x] != 0) right = Math.max(right, x + 1);
            }
            half[i] = Math.min(16, Math.max(left, right));
            widest = Math.max(widest, half[i]);
            if (half[i] >= 15) solid++;
        }
        boolean outline = solid <= 12 && widest >= 10 && half[0] < widest - 3 && half[15] < widest - 2;
        return outline ? half : ROUND;
    }

    /** Below the first bit of trunk the picture shows the shade around it on the grass, which is no part of the tree: all of that is trunk. */
    static void bark(int[] left, int[] right) {
        int first = 16;
        for (int y = 15; y >= 6; y--) {
            int n = 0;
            for (int x = 0; x < 5; x++) { if (isBark(left[y * 16 + 15 - x])) n++; if (isBark(right[y * 16 + x])) n++; }
            if (n >= 3) first = y;
        }
        if (first == 16) return;
        // The colours of the trunk from left to right, taken from its best row.
        int best = first, most = 0;
        for (int y = first; y < 16; y++) {
            int n = 0;
            for (int x = 0; x < 6; x++) { if (isBark(left[y * 16 + 15 - x])) n++; if (isBark(right[y * 16 + x])) n++; }
            if (n > most) { most = n; best = y; }
        }
        for (int side = 0; side < 2; side++) {
            int[] px = side == 0 ? left : right;
            int last = 0, dark = 0;
            for (int x = 0; x < 16; x++) {
                int c = px[best * 16 + (side == 0 ? 15 - x : x)];
                if (isBark(c)) { if (last == 0 || sum(c) < sum(dark == 0 ? 0xFFFFFFFF : dark)) dark = c; last = c; }
                if (last == 0) continue;
                for (int y = first; y < 16; y++) {
                    int at = y * 16 + (side == 0 ? 15 - x : x);
                    if (!isBark(px[at])) px[at] = isBark(c) && (x + y) % 3 != 0 ? c : dark;
                }
            }
        }
    }
    private static boolean isBark(int c) { int r = c >> 16 & 255, g = c >> 8 & 255, b = c & 255; return c != 0 && r > g + 8 && r - b < 90; }
    private static int sum(int c) { return (c >> 16 & 255) + (c >> 8 & 255) + (c & 255); }

    /**
     * One corner of a tree, turned around its trunk like on a potter's wheel so that it is round from every side.
     * @param from the first step of the outline that is shown: 0 for the lower half, 8 for the upper, 4 for more of the middle
     * @param facing the half of the picture on the north or south side
     * @param side the half on the west or east side
     */
    static Piece tree(int from, boolean right, boolean front, int[] half, int[] facing, int[] side, int[] plan) {
        Carver c = new Carver();
        for (int i = from; i < from + 8; ) {
            int end = i + 1;
            while (end < from + 8 && half[end] == half[i]) end++;
            int r = half[i], y0 = (i - from) * 4, y1 = (end - from) * 4, above = end < 16 ? half[end] : 0, below = i > 0 ? half[i - 1] : 99;
            if (r > 0) {
                // Two boxes make a rounded corner: wide and shallow, then narrow and deep.
                int cut = r < 5 ? 0 : Math.max(1, Math.round(r * 0.3f));
                c.corner(right, front, r, r - cut, y0, y1, facing, side, plan, above < r, below < r);
                if (cut > 0) c.corner(right, front, r - cut, r, y0, y1, facing, side, plan, above < r, below < r);
            }
            i = end;
        }
        return c.piece();
    }

    private void corner(boolean right, boolean front, int rx, int rz, int y0, int y1, int[] facing, int[] side, int[] plan, boolean top, boolean bottom) {
        int x0 = right ? 0 : 32 - rx * 2, x1 = right ? rx * 2 : 32, z0 = front ? 0 : 32 - rz * 2, z1 = front ? rz * 2 : 32;
        int v0 = 16 - y1 / 2, v1 = 16 - y0 / 2;
        // Walking around the tree, every side has the left half of the picture on your left.
        if (front) quad("south", new int[] {x0, y0, z1}, new int[] {x1, y1, z1}, new int[] {x0 / 2, v0, x1 / 2, v1}, facing);
        else quad("north", new int[] {x0, y0, z0}, new int[] {x1, y1, z0}, new int[] {16 - x1 / 2, v0, 16 - x0 / 2, v1}, facing);
        if (right) quad("east", new int[] {x1, y0, z0}, new int[] {x1, y1, z1}, new int[] {16 - z1 / 2, v0, 16 - z0 / 2, v1}, side);
        else quad("west", new int[] {x0, y0, z0}, new int[] {x0, y1, z1}, new int[] {z0 / 2, v0, z1 / 2, v1}, side);
        int[] uv = {x0 / 2, z0 / 2, x1 / 2, z1 / 2};
        if (top) quad("up", new int[] {x0, y1, z0}, new int[] {x1, y1, z1}, uv, plan);
        if (bottom) quad("down", new int[] {x0, y0, z0}, new int[] {x1, y0, z1}, uv, plan);
    }

    // ---- trees like an umbrella ----

    /** How much of a strip of the picture is brown wood. */
    static int wood(int[] px, int from, int to) {
        int n = 0;
        for (int y = 0; y < 16; y++) for (int x = from; x < to; x++) { int c = px[y * 16 + x], r = c >> 16 & 255, g = c >> 8 & 255, b = c & 255; if (r > g + 30 && g > b + 15 && r < 190) n++; }
        return n;
    }
    /** From and to in x, y and z for the whole tree, two tiles wide, and what it is made of: 0 wood, 1 leaves. */
    private static final int[][] UMBRELLA = {
        {28, 0, 12, 36, 46, 20, 0}, {24, 0, 14, 40, 4, 18, 0}, {28, 0, 9, 36, 4, 23, 0}, {14, 26, 14, 28, 30, 18, 0}, {36, 32, 14, 50, 36, 18, 0},
        {2, 30, 6, 32, 38, 26, 1}, {6, 30, 2, 28, 38, 30, 1}, {7, 38, 7, 27, 42, 25, 1},
        {32, 36, 6, 62, 44, 26, 1}, {36, 36, 2, 58, 44, 30, 1}, {37, 44, 7, 57, 48, 25, 1},
        {15, 46, 6, 49, 54, 26, 1}, {19, 46, 1, 45, 54, 31, 1}, {20, 54, 7, 44, 58, 25, 1},
    };
    private static final java.util.Map<java.util.List<Object>, int[][]> LEAVES = new java.util.concurrent.ConcurrentHashMap<>();
    /** The pictures for one kind of tree: leaves from above, from the side and from below, and wood. */
    private static int[][] skins(int[] px) {
        java.util.Map<Integer, Integer> often = new java.util.TreeMap<>();
        java.util.TreeMap<Integer, Integer> green = new java.util.TreeMap<>(), brown = new java.util.TreeMap<>();
        for (int c : px) {
            int r = c >> 16 & 255, g = c >> 8 & 255, b = c & 255, light = r + g + b;
            if (g > r + 10 && r > b + 10) { green.put(light, c); often.merge(c, 1, Integer::sum); } else if (r > g + 30 && g > b + 15 && r < 190) brown.put(light, c);
        }
        if (green.isEmpty()) green.put(400, 0xFF9CBD5A);
        if (brown.isEmpty()) brown.put(250, 0xFF9C5A31);
        List<Integer> g = new ArrayList<>(green.values()), b = new ArrayList<>(brown.values());
        int dark = g.get(0), bright = g.get(g.size() - 1), main = often.entrySet().stream().max(java.util.Map.Entry.comparingByValue()).map(java.util.Map.Entry::getKey).orElse(g.get(g.size() / 2)), mid = g.get(Math.max(0, g.indexOf(main) - 1)), wood = b.get(b.size() / 2), bark = b.get(0);
        return LEAVES.computeIfAbsent(List.of(dark, mid, main, bright, wood, bark), k -> {
            int[][] t = new int[4][256];
            for (int p = 0; p < 256; p++) {
                int x = p & 15, y = p >> 4, h = Land.hash(x, y) & 15;
                t[0][p] = h == 0 ? bright : h > 13 ? mid : main;
                t[1][p] = h < 5 ? main : h > 12 ? dark : mid;
                t[2][p] = h < 4 ? mid : dark;
                t[3][p] = x % 3 == 0 || h == 1 ? bark : wood;
            }
            return t;
        });
    }
    /** Half of such a tree for one tile. @param level 0 for the lower two blocks, 1 for the ones above */
    static Piece umbrella(boolean right, int level, int[] px) {
        int[][] skin = skins(px);
        Carver c = new Carver();
        for (int[] b : UMBRELLA) {
            int cut = right ? 32 : 0, base = level * 32;
            int x0 = Math.max(0, b[0] - cut), x1 = Math.min(32, b[3] - cut), y0 = Math.max(0, b[1] - base), y1 = Math.min(32, b[4] - base), z0 = b[2], z1 = b[5];
            if (x0 >= x1 || y0 >= y1) continue;
            int[] side = b[6] == 0 ? skin[3] : skin[1], top = b[6] == 0 ? skin[3] : skin[0], under = b[6] == 0 ? skin[3] : skin[2];
            c.quad("south", new int[] {x0, y0, z1}, new int[] {x1, y1, z1}, new int[] {x0 / 2, 16 - y1 / 2, (x1 + 1) / 2, 16 - y0 / 2}, side);
            c.quad("north", new int[] {x0, y0, z0}, new int[] {x1, y1, z0}, new int[] {x0 / 2, 16 - y1 / 2, (x1 + 1) / 2, 16 - y0 / 2}, side);
            if (b[0] - cut >= 0) c.quad("west", new int[] {x0, y0, z0}, new int[] {x0, y1, z1}, new int[] {z0 / 2, 16 - y1 / 2, (z1 + 1) / 2, 16 - y0 / 2}, side);
            if (b[3] - cut <= 32) c.quad("east", new int[] {x1, y0, z0}, new int[] {x1, y1, z1}, new int[] {z0 / 2, 16 - y1 / 2, (z1 + 1) / 2, 16 - y0 / 2}, side);
            if (b[4] <= base + 32) c.quad("up", new int[] {x0, y1, z0}, new int[] {x1, y1, z1}, new int[] {x0 / 2, z0 / 2, (x1 + 1) / 2, (z1 + 1) / 2}, top);
            if (b[1] >= base && y0 + base > 0) c.quad("down", new int[] {x0, y0, z0}, new int[] {x1, y0, z1}, new int[] {x0 / 2, z0 / 2, (x1 + 1) / 2, (z1 + 1) / 2}, under);
        }
        return c.piece();
    }

    // ---- flowers ----

    static boolean isPetal(int c) {
        int r = c >> 16 & 255, g = c >> 8 & 255, b = c & 255;
        return c != 0 && Math.max(r, b) >= 130 && (r > g + 12 || b > g + 12 || r > 205 && g > 190 && r + 12 > g);
    }
    /** How much of a picture could be leaves or wood. */
    static int leaves(int[] px) {
        int n = 0;
        for (int c : px) if (isLeaf(c) || (c >> 16 & 255) > (c >> 8 & 255) + 8 && (c >> 16 & 255) < 130) n++;
        return n;
    }
    static boolean isLeaf(int c) {
        int r = c >> 16 & 255, g = c >> 8 & 255, b = c & 255;
        return c != 0 && !isPetal(c) && g >= r - 4 && b <= Math.max(r, 80);
    }
    /** Leaves close to the ground, with the petals a little above them. Everything as thick as its picture is wide. */
    static Piece flower(int[] px) {
        Carver c = new Carver();
        int[] high = new int[256];
        for (int k = 0; k < 256; k++) high[k] = isPetal(px[k]) ? 6 : isLeaf(px[k]) ? 3 : 0;
        boolean[] done = new boolean[256];
        for (int k = 0; k < 256; k++) {
            int x = k & 15, z = k >> 4, h = high[k];
            if (h == 0) continue;
            if (done[k]) continue;
            int x1 = x + 1, z1 = z + 1;
            while (x1 < 16 && high[z * 16 + x1] == h && !done[z * 16 + x1]) x1++;
            grow:
            for (; z1 < 16; z1++) for (int i = x; i < x1; i++) if (high[z1 * 16 + i] != h || done[z1 * 16 + i]) break grow;
            for (int b = z; b < z1; b++) Arrays.fill(done, b * 16 + x, b * 16 + x1, true);
            c.quad("up", new int[] {x * 2, h, z * 2}, new int[] {x1 * 2, h, z1 * 2}, new int[] {x, z, x1, z1}, px);
        }
        // The sides, in strips as long as they stay the same.
        for (int s = 0; s < 4; s++) for (int line = 0; line < 16; line++) for (int k = 0; k < 16; ) {
            int h = side(high, s, line, k, 0), other = side(high, s, line, k, 1), end = k + 1;
            while (end < 16 && side(high, s, line, end, 0) == h && side(high, s, line, end, 1) == other) end++;
            if (other < h) {
                boolean along = s < 2;
                int x0 = along ? k : line + (s == 3 ? 1 : 0), x1 = along ? end : x0, z0 = along ? line + (s == 0 ? 1 : 0) : k, z1 = along ? z0 : end;
                c.quad(new String[] {"south", "north", "west", "east"}[s], new int[] {x0 * 2, other, z0 * 2}, new int[] {x1 * 2, h, z1 * 2},
                    s == 0 ? new int[] {k, line, end, line + 1} : s == 1 ? new int[] {end, line, k, line + 1} : s == 2 ? new int[] {k, line, end, line + 1} : new int[] {end, line, k, line + 1},
                    along ? px : turned(px));
            }
            k = end;
        }
        return c.piece();
    }
    /** How high the leaves are at one place along a line of the picture, or right beside it. */
    private static int side(int[] high, int s, int line, int k, int step) {
        int x = s < 2 ? k : line + (s == 2 ? -step : step), z = s < 2 ? line + (s == 0 ? step : -step) : k;
        return x < 0 || z < 0 || x > 15 || z > 15 ? 0 : high[z * 16 + x];
    }
    private static final java.util.Map<int[], int[]> TURNED = java.util.Collections.synchronizedMap(new java.util.WeakHashMap<>());
    private static int[] turned(int[] px) {
        return TURNED.computeIfAbsent(px, p -> { int[] t = new int[256]; for (int k = 0; k < 256; k++) t[(k & 15) * 16 + (k >> 4)] = p[k]; return t; });
    }
}

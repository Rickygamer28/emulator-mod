package hoenncraft.core;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * One whole object, such as a bed or a bookshelf, put together from its tiles. The game draws things from the front
 * and from above at once: a point z pixels down the floor and h pixels up is drawn at row z - h. Knowing how tall the
 * front is, that can be undone exactly: the front stands up and the rest becomes the top.
 */
final class Thing {
    enum Form { FLAT, WALL, STAND, BOX }
    record Spot(int x, int z, int level) { }

    /** Size in tiles, and the joined picture in pixels. */
    final int wide, deep, w, h;
    final int[] px;
    private final int[][] tiles;
    final String name;
    Form form = Form.BOX;
    int front;
    int uses;

    /** @param tiles pictures by z * wide + x, null where the object has no tile */
    Thing(int wide, int deep, int[][] tiles) {
        this.wide = wide;
        this.deep = deep;
        this.w = wide * 16;
        this.h = deep * 16;
        this.tiles = tiles;
        px = new int[w * h];
        for (int i = 0; i < tiles.length; i++) {
            if (tiles[i] == null) continue;
            for (int p = 0; p < 256; p++) px[(i / wide * 16 + (p >> 4)) * w + i % wide * 16 + (p & 15)] = tiles[i][p];
        }
        name = name(px, w);
    }

    /** A short name that only depends on the picture, so the same bed has the same name in every house. */
    static String name(int[] px, int w) {
        long hash = 0xcbf29ce484222325L ^ w;
        for (int c : px) hash = (hash ^ (c >>> 24 == 0 ? 0 : c)) * 0x100000001b3L;
        hash ^= hash >>> 29;
        String s = Long.toString(Math.floorMod(hash, 60466176L), 36).toUpperCase(java.util.Locale.ROOT);
        return "0".repeat(5 - s.length()) + s;
    }

    private boolean drawn(int x, int y) { return x >= 0 && y >= 0 && x < w && y < h && px[y * w + x] != 0; }
    private static int light(int c) { return ((c >> 16 & 255) * 3 + (c >> 8 & 255) * 6 + (c & 255)) / 10; }

    private int first() { for (int i = 0; i < px.length; i++) if (px[i] != 0) return i / w; return 0; }
    private int last() { for (int i = px.length - 1; i >= 0; i--) if (px[i] != 0) return i / w + 1; return h; }

    /**
     * Finds where the front ends and the top begins: a clear line across the object, usually with a darker front.
     * @param wallRows pixel rows at the top of the picture that lie on the back wall of the room
     */
    void measure(int wallRows, boolean tall, boolean low) {
        int top = first(), bottom = last(), size = bottom - top;
        int[] base = bases();
        int hanging = 0;
        for (int x = 0; x < w; x++) {
            int y = h - 1;
            while (y >= 0 && !drawn(x, y)) y--;
            if (y >= 0) hanging = Math.max(hanging, base[x] - y - 1);
        }
        // Whatever reaches up over the wall is a tall thing standing against it.
        if (wallRows > top + 3 && size >= 20) tall = true;
        int min = Math.max(Math.max(3, hanging + 2), wallRows > top ? wallRows - top : 0), max = Math.max(min, size - 2);
        if (tall) min = Math.max(min, size - 10);
        if (low) max = Math.max(min, Math.min(max, 14));
        double best = -9;
        front = Math.max(min, Math.min(max, tall ? size - 5 : size <= 18 ? size / 2 : 10));
        for (int s = min; s <= max; s++) {
            int columns = 0, edge = 0, n1 = 0, n2 = 0;
            long above = 0, below = 0;
            for (int x = 0; x < w; x++) {
                if (base[x] < 0 || !drawn(x, base[x] - s) || !drawn(x, base[x] - s - 1)) continue;
                columns++;
                int a = light(px[(base[x] - s - 1) * w + x]), b = light(px[(base[x] - s) * w + x]);
                if (Math.abs(a - b) > 22) edge++;
                for (int y = top; y < bottom; y++) {
                    if (!drawn(x, y)) continue;
                    if (y < base[x] - s) { above += light(px[y * w + x]); n1++; }
                    else { below += light(px[y * w + x]); n2++; }
                }
            }
            if (columns < w / 4 || n1 == 0 || n2 == 0) continue;
            double darker = Math.max(-1, Math.min(1, ((double) above / n1 - (double) below / n2) / 45));
            double score = (double) edge / columns + 0.8 * darker - Math.abs(s - (tall ? size - 5 : 10)) / 45.0;
            if (score > best) { best = score; front = s; }
        }
        if (best < 0.35) front = Math.max(min, Math.min(max, tall ? size - 5 : size <= 18 ? size / 2 : 10));
    }

    /** Plants, statues and lamps: narrow, taller than wide and without straight sides. */
    boolean isSlim() {
        int top = first(), size = last() - top, straight = 0, rows = 0, widest = 0;
        for (int y = top, before = -1; y < top + size; y++) {
            int a = 0, b = w - 1;
            while (a < w && !drawn(a, y)) a++;
            while (b >= 0 && !drawn(b, y)) b--;
            if (b < a) continue;
            rows++;
            widest = Math.max(widest, b - a + 1);
            if (a * w + b == before) straight++;
            before = a * w + b;
        }
        return widest <= 18 && size >= 19 && size > widest && straight < rows * 0.7;
    }

    /**
     * The row where every column of pixels meets the floor, or -1. Where the outline suddenly jumps up, as beside a
     * table leg, that part floats: it meets the floor as far down as the leg next to it does.
     */
    private int[] bases() {
        int[] low = new int[w], base = new int[w];
        for (int x = 0; x < w; x++) {
            low[x] = -1;
            for (int y = h - 1; y >= 0 && low[x] < 0; y--) if (drawn(x, y)) low[x] = y + 1;
            base[x] = low[x];
        }
        for (int pass = 0; pass < 2; pass++) {
            for (int x = 1; x < w; x++) lift(low, base, x - 1, x);
            for (int x = w - 2; x >= 0; x--) lift(low, base, x + 1, x);
        }
        // Nothing meets the floor further down than the lowest point of the whole object.
        int bottom = last();
        for (int x = 0; x < w; x++) base[x] = Math.min(base[x], bottom);
        return base;
    }
    private static void lift(int[] low, int[] base, int from, int to) {
        if (low[from] < 0 || low[to] < 0) return;
        int jump = low[from] - low[to], hanging = base[from] - low[from];
        // A step of a whole tile is just an object that is less deep on one side.
        int offset = Math.abs(jump) < 3 ? hanging : jump > 0 && jump < 14 ? hanging + jump : 0;
        if (low[to] + offset > base[to]) base[to] = low[to] + offset;
    }

    // ---- building the model ----

    private Map<Spot, List<String>> out;
    private Map<Spot, List<Integer>> used;

    Map<Spot, Piece> pieces() {
        out = new LinkedHashMap<>();
        used = new LinkedHashMap<>();
        if (form == Form.STAND) stand();
        else if (form == Form.BOX) solid();
        Map<Spot, Piece> result = new LinkedHashMap<>();
        out.forEach((spot, parts) -> {
            List<int[]> pictures = new ArrayList<>();
            for (int t : used.get(spot)) pictures.add(Pixels.fill(tiles[t]));
            result.put(spot, new Piece(String.join(",", parts), pictures));
        });
        return result;
    }

    private void solid() {
        int[] base = bases();
        // The solid part, seen from above: which columns of space are filled, all up to the height of the front.
        int f = front;
        boolean[] full = new boolean[w * h];
        int[] gap = new int[w];
        for (int x = 0; x < w; x++) {
            if (base[x] < 0) continue;
            int lowest = -1;
            for (int y = h - 1; y >= 0 && lowest < 0; y--) if (drawn(x, y)) lowest = y + 1;
            gap[x] = Math.min(f - 1, Math.max(0, base[x] - lowest));
            boolean any = false;
            for (int y = 0; y < base[x] - f; y++) if (drawn(x, y)) { full[(y + f) * w + x] = true; any = true; }
            if (!any) for (int z = Math.max(0, base[x] - 3); z < base[x]; z++) full[z * w + x] = true;
            // No holes between the top and the front.
            int start = -1;
            for (int z = 0; z < base[x]; z++) if (full[z * w + x]) { start = z; break; }
            for (int z = Math.max(0, start); z < base[x]; z++) full[z * w + x] = true;
        }
        // Top
        boolean[] done = new boolean[w * h];
        for (int z = 0; z < h; z++) for (int x = 0; x < w; x++) {
            if (!full[z * w + x] || done[z * w + x]) continue;
            int x1 = x + 1, z1 = z + 1, y = Math.max(0, z - f);
            while (x1 < w && x1 % 16 != 0 && full[z * w + x1] && !done[z * w + x1]) x1++;
            grow:
            for (; z1 < h && z1 % 16 != 0 && (z1 - f) % 16 != 0 && z1 - f > 0; z1++)
                for (int i = x; i < x1; i++) if (!full[z1 * w + i] || done[z1 * w + i]) break grow;
            for (int b = z; b < z1; b++) for (int a = x; a < x1; a++) done[b * w + a] = true;
            quad("up", x, x1, f, f, z, z1, x, y, x1, y + z1 - z);
        }
        // Sides
        for (int x = 0; x < w; x++) for (int z = 0; z < h; z++) {
            if (!full[z * w + x]) continue;
            if (z + 1 == h || !full[(z + 1) * w + x]) {
                if (x % 16 == 0 || !full[z * w + x - 1] || z + 1 < h && full[(z + 1) * w + x - 1] || gap[x - 1] != gap[x] || base[x - 1] != base[x]) {
                    int x1 = x + 1;
                    while (x1 % 16 != 0 && x1 < w && full[z * w + x1] && !(z + 1 < h && full[(z + 1) * w + x1]) && gap[x1] == gap[x] && base[x1] == base[x]) x1++;
                    upright("south", x, x1, z + 1, z + 1, gap[x], f, base[x], x, x1);
                }
            }
            if (z == 0 || !full[(z - 1) * w + x]) {
                if (x % 16 == 0 || !full[z * w + x - 1] || z > 0 && full[(z - 1) * w + x - 1] || base[x - 1] != base[x]) {
                    int x1 = x + 1;
                    while (x1 % 16 != 0 && x1 < w && full[z * w + x1] && !(z > 0 && full[(z - 1) * w + x1]) && base[x1] == base[x]) x1++;
                    upright("north", x, x1, z, z, 0, f, base[x], x1, x);
                }
            }
            for (int d = -1; d <= 1; d += 2) {
                if (!open(full, x + d, z)) continue;
                if (z % 16 != 0 && full[(z - 1) * w + x] && open(full, x + d, z - 1)) continue;
                int z1 = z + 1;
                while (z1 % 16 != 0 && z1 < h && full[z1 * w + x] && open(full, x + d, z1)) z1++;
                upright(d < 0 ? "west" : "east", d < 0 ? x : x + 1, d < 0 ? x : x + 1, z, z1, gap[x], f, base[x], x, x + 1);
            }
        }
    }
    private boolean open(boolean[] full, int x, int z) { return x < 0 || x >= w || !full[z * w + x]; }

    /** A flat picture with some thickness, standing on the lowest row. */
    private void stand() {
        int bottom = last();
        boolean[] done = new boolean[w * h];
        for (int y = 0; y < bottom; y++) for (int x = 0; x < w; x++) {
            if (!drawn(x, y) || done[y * w + x]) continue;
            int x1 = x + 1, y1 = y + 1;
            while (x1 < w && x1 % 16 != 0 && drawn(x1, y) && !done[y * w + x1]) x1++;
            grow:
            for (; y1 < bottom && y1 % 16 != 0; y1++) for (int i = x; i < x1; i++) if (!drawn(i, y1) || done[y1 * w + i]) break grow;
            for (int b = y; b < y1; b++) for (int a = x; a < x1; a++) done[b * w + a] = true;
            int z1 = Math.max(3, bottom), z0 = z1 - 3;
            if (z0 >> 4 != z1 - 1 >> 4) { z0 = z0 / 16 * 16 + 13; z1 = z0 + 3; }
            int lo = bottom - y1, hi = bottom - y;
            upright("south", x, x1, z1, z1, lo, hi, bottom, x, x1);
            upright("north", x, x1, z0, z0, lo, hi, bottom, x1, x);
            upright("west", x, x, z0, z1, lo, hi, bottom, x, x + 1);
            upright("east", x1, x1, z0, z1, lo, hi, bottom, x1 - 1, x1);
            quad("up", x, x1, hi, hi, z0, z1, x, y, x1, y + 1);
        }
    }

    /** A standing side from height lo to hi, cut wherever a new tile or a new level begins. */
    private void upright(String face, int x0, int x1, int z0, int z1, int lo, int hi, int base, int u0, int u1) {
        for (int a = lo; a < hi; ) {
            int b = a + 1;
            while (b < hi && b % 16 != 0 && (base - b) % 16 != 0) b++;
            quad(face, x0, x1, a, b, z0, z1, u0, base - b, u1, base - a);
            a = b;
        }
    }

    private void quad(String face, int x0, int x1, int y0, int y1, int z0, int z1, int u0, int v0, int u1, int v1) {
        int cx = (face.equals("east") ? x1 - 1 : x0) >> 4, cz = (face.equals("south") ? z1 - 1 : z0) >> 4;
        int level = (face.equals("up") ? y1 - 1 : y0) >> 4;
        int tx = Math.min(u0, u1) >> 4, ty = Math.max(0, Math.min(deep - 1, v0 >> 4));
        if (tiles[ty * wide + tx] == null) {
            // The picture ends here; borrow the nearest tile of the object in the same column.
            for (int d = 1; d < deep; d++) for (int s = -1; s <= 1; s += 2) {
                int t = ty + d * s;
                if (t < 0 || t >= deep || tiles[t * wide + tx] == null || tiles[ty * wide + tx] != null) continue;
                v0 = v0 - ty * 16 + t * 16;
                v1 = v1 - ty * 16 + t * 16;
                ty = t;
            }
            if (tiles[ty * wide + tx] == null) return;
        }
        Spot spot = new Spot(cx, cz, level);
        List<Integer> pictures = used.computeIfAbsent(spot, k -> new ArrayList<>());
        int tile = ty * wide + tx;
        if (!pictures.contains(tile)) pictures.add(tile);
        int[] uv = {u0 - tx * 16, v0 - ty * 16, u1 - tx * 16, v1 - ty * 16};
        for (int i = 0; i < 4; i++) uv[i] = Math.max(0, Math.min(16, uv[i]));
        int ox = cx * 16, oz = cz * 16, oy = level * 16;
        out.computeIfAbsent(spot, k -> new ArrayList<>()).add("{\"from\":[" + (x0 - ox) * 2 + "," + (y0 - oy) * 2 + "," + (z0 - oz) * 2
            + "],\"to\":[" + (x1 - ox) * 2 + "," + (y1 - oy) * 2 + "," + (z1 - oz) * 2 + "],\"faces\":{\"" + face + "\":{\"uv\":"
            + Arrays.toString(uv) + ",\"texture\":\"#t" + pictures.indexOf(tile) + "\"}}}");
    }
}

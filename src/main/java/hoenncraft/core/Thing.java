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
public class Thing {
    enum Form { FLAT, WALL, THIN, STAND, ROUND, BOX, SEAT }
    public record Spot(int x, int z, int level) { }

    /** Size in tiles, and the joined picture in pixels. */
    final int wide, deep, w, h;
    final int[] px;
    protected final int[][] tiles;
    /** The tiles as they are found on the map. */
    final int[][] raw;
    final String name;
    Form form = Form.BOX;
    int front;
    /** A gateway: whatever is above the opening hangs between the two sides. */
    boolean arch;
    /** An umbrella or a lamp: everything hangs above the lowest point. */
    boolean canopy;
    int uses;
    /** Known to be one thing, whatever its outline looks like. */
    boolean single;
    /** For what stands against the back wall: the row where the wall meets the floor. */
    int ground;

    /** @param tiles pictures by z * wide + x, null where the object has no tile */
    Thing(int wide, int deep, int[][] tiles) { this(wide, deep, tiles, tiles); }
    /** @param whole the same tiles with any floor still around them; only the name comes from these */
    Thing(int wide, int deep, int[][] tiles, int[][] whole) {
        this.wide = wide;
        this.deep = deep;
        this.w = wide * 16;
        this.h = deep * 16;
        this.tiles = tiles;
        raw = whole;
        px = join(tiles);
        name = name(whole == tiles ? px : join(whole), w);
    }
    private int[] join(int[][] tiles) {
        int[] px = new int[w * h];
        for (int i = 0; i < tiles.length; i++) {
            if (tiles[i] == null) continue;
            for (int p = 0; p < 256; p++) px[(i / wide * 16 + (p >> 4)) * w + i % wide * 16 + (p & 15)] = tiles[i][p];
        }
        return px;
    }

    /** A short name that only depends on the picture, so the same bed has the same name in every house. */
    static String name(int[] px, int w) {
        long hash = 0xcbf29ce484222325L ^ w;
        for (int c : px) hash = (hash ^ (c >>> 24 == 0 ? 0 : c)) * 0x100000001b3L;
        hash ^= hash >>> 29;
        String s = Long.toString(Math.floorMod(hash, 60466176L), 36).toUpperCase(java.util.Locale.ROOT);
        return "0".repeat(5 - s.length()) + s;
    }

    protected boolean drawn(int x, int y) { return x >= 0 && y >= 0 && x < w && y < h && px[y * w + x] != 0; }
    protected static int light(int c) { return ((c >> 16 & 255) * 3 + (c >> 8 & 255) * 6 + (c & 255)) / 10; }

    protected int first() { for (int i = 0; i < px.length; i++) if (px[i] != 0) return i / w; return 0; }
    protected int last() { for (int i = px.length - 1; i >= 0; i--) if (px[i] != 0) return i / w + 1; return h; }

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
        // Whatever covers much of the wall is a tall thing standing against it; a desk only touches the wall.
        if (size >= 20 && wallRows - top >= Math.max(8, size * 0.33)) tall = true;
        int min = Math.max(Math.max(3, hanging + 2), wallRows > top ? wallRows - top : 0), max = Math.max(min, size - 2);
        if (size <= 18) min = Math.max(min, Math.min(6, size / 2));
        if (tall) min = Math.max(min, Math.min(size - 10, 44));
        // Partitions and fences that run away from you are long, not high.
        max = Math.max(min, Math.min(max, 48));
        if (low) max = Math.max(min, Math.min(max, 14));
        double best = -9;
        front = Math.max(min, Math.min(max, tall ? Math.min(size - 5, 46) : size <= 18 ? size / 2 : 10));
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
            double score = (double) edge / columns + 0.8 * darker - Math.abs(s - (tall ? Math.min(size - 5, 46) : 10)) / 45.0;
            if (score > best) { best = score; front = s; }
        }
        if (best < 0.35) front = Math.max(min, Math.min(max, tall ? Math.min(size - 5, 46) : size <= 18 ? size / 2 : 10));
    }

    /** Shelves, lockers and statues that stand free in a room: one tile wide and two tall, without legs. */
    boolean isUpright() {
        int size = last() - first(), full = 0;
        if (wide > 1 || size < 26 || size > 34) return false;
        for (int x = 0; x < w; x++) if (drawn(x, last() - 1) || drawn(x, last() - 2)) full++;
        return full >= 11;
    }

    private int left(int y) { for (int x = 0; x < w; x++) if (drawn(x, y)) return x; return -1; }
    private int right(int y) { for (int x = w - 1; x >= 0; x--) if (drawn(x, y)) return x + 1; return -1; }

    /** Vases, balls and boulders: about as wide as tall, with a curved outline that is the same on both sides. */
    boolean isRound() {
        int top = first(), bottom = last(), widest = 0, even = 0, rows = 0, a0 = w, b0 = 0;
        for (int y = top; y < bottom; y++) {
            int a = left(y), b = right(y);
            if (a < 0) continue;
            a0 = Math.min(a0, a);
            b0 = Math.max(b0, b);
            widest = Math.max(widest, b - a);
        }
        for (int y = top; y < bottom; y++) {
            int a = left(y), b = right(y);
            if (a < 0) return false;
            rows++;
            if (Math.abs(a + b - a0 - b0) <= 4) even++;
        }
        int size = bottom - top;
        if (size < 9 || size > 20 || widest < 9 || widest > 22 || widest > size * 1.6) return false;
        return even >= rows * 0.75 && right(top) - left(top) <= widest - 4 && right(bottom - 1) - left(bottom - 1) <= widest - 2;
    }

    /** A rock: no dark outline, and nothing in its upper corners. */
    boolean isBoulder(boolean inside) {
        if (inside || w > 64 || h > 32 || Pixels.green(px) * 3 > Pixels.solid(px)) return false;
        int top = first(), bottom = last(), ink = 0, n = 0, widest = 0;
        for (int c : px) if (c != 0) { n++; if (Pixels.isInk(c)) ink++; }
        for (int y = top; y < bottom; y++) if (left(y) >= 0) widest = Math.max(widest, right(y) - left(y));
        if (n < 60 || ink * 8 > n || left(top) < 0) return false;
        int peak = right(top + Math.min(1, bottom - top - 1)) - left(top + Math.min(1, bottom - top - 1));
        // The corner of a cliff has its top on one side.
        int middle = left(top + Math.min(1, bottom - top - 1)) * 2 + peak;
        if (w > 32 && Math.abs(middle - left(bottom - 1) - right(bottom - 1)) > w * 0.6) return false;
        return peak <= widest * 0.72 && bottom - top >= 8;
    }

    /** A whole tree of several tiles: green, the same on both sides, and curving in towards the top. */
    boolean isBigTree() {
        if (w < 32 || w > 96 || h < 32 || Pixels.green(px) * 5 < Pixels.solid(px) * 2) return false;
        int top = first(), bottom = last(), a0 = w, b0 = 0, uneven = 0, n = 0;
        for (int y = top; y < bottom; y++) { if (left(y) < 0) return false; a0 = Math.min(a0, left(y)); b0 = Math.max(b0, right(y)); }
        for (int y = top; y < bottom; y++) { if (Math.abs(left(y) + right(y) - a0 - b0) > 5) uneven++; n += right(y) - left(y); }
        int size = bottom - top, wide = b0 - a0;
        return size >= 28 && size * 10 >= wide * 7 && uneven <= size / 6 && right(top + 1) - left(top + 1) <= wide * 0.6 && n <= size * wide * 0.92;
    }

    /**
     * An inner wall of a building: at least two tiles wide and two tall. Above it runs a thin line, and then the flat
     * top of the wall as a narrow band in one light colour.
     * @return how high it stands, or 0
     */
    int innerWall() {
        if (wide < 2 || deep != 2 || last() < 28) return 0;
        for (int[] tile : tiles) if (tile == null) return 0;
        int y = 0, cap = 0;
        // Nothing, the black around the room, and the line.
        while (y < 9 && !band(y)) {
            if (most(y) < w * 0.65 || light(colour) > 110) return 0;
            y++;
        }
        while (band(y)) { y++; cap++; }
        if (cap < 2 || cap > 5 || y > 9) return 0;
        int dark = 0;
        for (int k = last() - 4; k < last(); k++) { int n = 0; for (int x = 0; x < w; x++) if (light(px[k * w + x]) < 140) n++; dark = Math.max(dark, n); }
        return dark >= w * 0.6 ? last() - y : 0;
    }
    private int colour;
    private int most(int y) {
        Map<Integer, Integer> count = new java.util.HashMap<>();
        int most = 0;
        for (int x = 0; x < w; x++) { int c = px[y * w + x], n = count.merge(c, 1, Integer::sum); if (n > most) { most = n; colour = c; } }
        return most;
    }
    private boolean band(int y) { return most(y) >= w * 0.8 && light(colour) > 180; }

    /**
     * Stools in a line away from you hide each other's feet, and would become one long slab.
     * @return the rows where the curved outline of a new stool begins
     */
    List<Integer> stools() {
        List<Integer> rows = new ArrayList<>();
        if (single || wide != 1 || last() - first() < 24) return rows;
        for (int y = first(); y + 10 < last(); y++)
            if (ink(5, 11, y) && ink(3, 5, y + 1) && ink(11, 13, y + 1) && ink(2, 3, y + 2) && ink(13, 14, y + 2) && ink(1, 2, y + 3) && ink(14, 15, y + 3)
                && !ink(5, 11, y + 1) && !ink(1, 3, y) && !ink(13, 15, y) && !ink(1, 3, y + 4) && !ink(13, 15, y + 4)) rows.add(y);
        if (rows.size() == 1 && rows.get(0) <= first() + 3) rows.clear();
        return rows;
    }
    private boolean ink(int from, int to, int y) {
        for (int x = from; x < to; x++) if (!drawn(x, y) || !Pixels.isInk(px[y * w + x])) return false;
        return true;
    }
    /** Every stool by itself. The part that the next one hides looks like the foot of the last. */
    private void line(List<Integer> rows) {
        int bottom = last(), end = rows.get(rows.size() - 1), high = Math.min(21, bottom - end);
        for (int k = -1; k < rows.size(); k++) {
            int top = k < 0 ? first() : rows.get(k), next = k + 1 < rows.size() ? rows.get(k + 1) : bottom;
            if (k < 0 && next - top < 4) continue;
            int[][] one = new int[deep][];
            for (int y = top; y < Math.min(bottom, k < 0 ? next + 4 : k + 1 == rows.size() ? bottom : top + high); y++) for (int x = 0; x < 16; x++) {
                int r = y - top, from = k >= 0 && y >= next ? end + r : y;
                int c = r < 4 && k >= 0 && !inside(x, r) ? 0 : k < 0 && y >= next && inside(x, y - next) ? px[(next - 1) * w + x] : px[from * w + x];
                if (one[y >> 4] == null) one[y >> 4] = new int[256];
                one[y >> 4][(y & 15) * 16 + x] = c;
            }
            Thing stool = new Thing(1, deep, one);
            stool.front = Math.max(4, Math.min(k < 0 ? 9 : stool.last() - stool.first() - 12, 24));
            stool.out = out;
            stool.used = used;
            stool.solid();
        }
    }
    /** Whether a pixel in the first four rows of a stool belongs to it, and not to the one behind. */
    private static boolean inside(int x, int row) { int cut = row == 0 ? 5 : 4 - row; return x >= cut && x < 16 - cut; }

    /** Plants, statues and lamps: narrow, taller than wide and without straight sides. */
    boolean isSlim() { return wide == 1 ? slim() : true; }
    /** A row of plants is still plants. */
    boolean columnsSlim() {
        if (wide == 1) return true;
        for (int x = 0; x < wide; x++) {
            int[][] column = new int[deep][];
            boolean any = false;
            for (int z = 0; z < deep; z++) any |= (column[z] = tiles[z * wide + x]) != null;
            // Half a round table also looks slim, but it is not the same on its left and right.
            Thing one = any ? new Thing(1, deep, column) : null;
            if (one == null || !one.slim() || !one.isEven()) return false;
        }
        return true;
    }
    private boolean isEven() {
        int rows = 0, even = 0;
        for (int y = 0; y < h; y++) {
            if (left(y) < 0) continue;
            rows++;
            if (Math.abs(left(y) + right(y) - w) <= 4) even++;
        }
        return even >= rows * 0.75;
    }
    private boolean slim() {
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
        return widest <= 18 && size >= 19 && size <= 52 && size > widest && straight < rows * 0.7;
    }

    /**
     * The row where every column of pixels meets the floor, or -1. Where the outline suddenly jumps up, as beside a
     * table leg, that part floats: it meets the floor as far down as the leg next to it does.
     */
    private int[] rim;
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
        if (canopy) for (int x = 0; x < w; x++) if (low[x] >= 0) base[x] = h;
        if (arch) {
            int[] left = new int[w], right = new int[w];
            for (int x = 0; x < w; x++) left[x] = Math.max(low[x], x > 0 ? left[x - 1] : 0);
            for (int x = w - 1; x >= 0; x--) right[x] = Math.max(low[x], x < w - 1 ? right[x + 1] : 0);
            for (int x = 0; x < w; x++) if (low[x] >= 0) base[x] = Math.max(base[x], Math.min(left[x], right[x]));
        }
        // A narrow rim at the very side is just the rounded edge of a solid thing.
        int l = 0, r = w - 1;
        while (l < w && low[l] < 0) l++;
        while (r >= 0 && low[r] < 0) r--;
        for (int s = 0; s < 2; s++) {
            int from = s == 0 ? l : r, step = s == 0 ? 1 : -1, n = 0;
            while (from + n * step >= 0 && from + n * step < w && base[from + n * step] > low[from + n * step] + 2) n++;
            if (n > 0 && n <= 5) for (int k = 0; k < n; k++) low[from + k * step] = base[from + k * step];
        }
        rim = low;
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
    private Map<Spot, List<int[]>> used;

    Map<Spot, Piece> pieces() {
        begin();
        List<Integer> stools = form == Form.BOX || form == Form.STAND || form == Form.ROUND ? stools() : List.of();
        if (!stools.isEmpty()) line(stools);
        else if (form == Form.WALL) relief();
        else if (form == Form.THIN) stand();
        else if (form == Form.STAND || form == Form.ROUND) inflate();
        else if (form == Form.SEAT) seat();
        else if (form == Form.BOX) solid();
        return finish();
    }
    protected void begin() {
        out = new LinkedHashMap<>();
        used = new LinkedHashMap<>();
    }
    protected Map<Spot, Piece> finish() {
        Map<Spot, Piece> result = new LinkedHashMap<>();
        out.forEach((spot, parts) -> result.put(spot, new Piece(String.join(",", parts), used.get(spot))));
        return result;
    }
    private final Map<Integer, int[]> filled = new java.util.HashMap<>();
    private int[] picture(int tile) { return filled.computeIfAbsent(tile, t -> Pixels.fill(tiles[t])); }

    /** See-through pixels that are connected to the edge of the picture; others are holes, such as a dark screen. */
    private boolean[] outside() {
        boolean[] out = new boolean[w * h];
        int[] queue = new int[w * h];
        int n = 0;
        for (int i = 0; i < out.length; i++) {
            int x = i % w, y = i / w;
            if ((x == 0 || y == 0 || x == w - 1 || y == h - 1) && px[i] == 0) { out[i] = true; queue[n++] = i; }
        }
        for (int q = 0; q < n; q++) for (int k = 0; k < 4; k++) {
            int x = queue[q] % w + (k == 0 ? 1 : k == 1 ? -1 : 0), y = queue[q] / w + (k == 2 ? 1 : k == 3 ? -1 : 0), j = y * w + x;
            if (x < 0 || y < 0 || x >= w || y >= h || out[j] || px[j] != 0) continue;
            out[j] = true;
            queue[n++] = j;
        }
        return out;
    }

    private void solid() {
        int[] base = bases();
        // The solid part, seen from above: which columns of space are filled, all up to the height of the front.
        int f = front;
        boolean[] full = new boolean[w * h];
        // Where the part that fills a spot meets the floor. A counter with two arms has two parts in the same column.
        int[] foot = new int[w * h];
        boolean[] outside = outside();
        int[] gap = new int[w * h];
        for (int x = 0; x < w; x++) {
            if (base[x] < 0) continue;
            int end = base[x];
            for (boolean lowest = true; end > 0; lowest = false) {
                int bottom = end;
                while (bottom > 0 && !drawn(x, bottom - 1)) bottom--;
                if (bottom == 0) break;
                if (!lowest) end = bottom;
                int start = bottom, empty = 0;
                for (int y = bottom - 1; y >= 0; y--) {
                    if (drawn(x, y)) { start = y; empty = 0; }
                    else {
                        empty++;
                        // Two fences above each other have nothing between them, however thin they are.
                        if (empty >= (outside[y * w + x] ? 8 : 16) && bottom - start > f + 2 || outside[y * w + x] && empty >= f + 10) break;
                    }
                }
                int under = lowest && rim[x] < end ? Math.min(f - 1, end - bottom) : 0, z0 = Math.min(start + f, end - 3);
                for (int z = Math.max(0, z0); z < end; z++) { full[z * w + x] = true; foot[z * w + x] = end; gap[z * w + x] = under; }
                end = Math.max(0, Math.min(start, z0));
            }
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
                if (x % 16 == 0 || !full[z * w + x - 1] || z + 1 < h && full[(z + 1) * w + x - 1] || gap[z * w + x - 1] != gap[z * w + x] || foot[z * w + x - 1] != foot[z * w + x]) {
                    int x1 = x + 1;
                    while (x1 % 16 != 0 && x1 < w && full[z * w + x1] && !(z + 1 < h && full[(z + 1) * w + x1]) && gap[z * w + x1] == gap[z * w + x] && foot[z * w + x1] == foot[z * w + x]) x1++;
                    upright("south", x, x1, z + 1, z + 1, gap[z * w + x], f, foot[z * w + x], x, x1);
                }
            }
            if (z == 0 || !full[(z - 1) * w + x]) {
                if (x % 16 == 0 || !full[z * w + x - 1] || z > 0 && full[(z - 1) * w + x - 1] || foot[z * w + x - 1] != foot[z * w + x]) {
                    int x1 = x + 1;
                    while (x1 % 16 != 0 && x1 < w && full[z * w + x1] && !(z > 0 && full[(z - 1) * w + x1]) && foot[z * w + x1] == foot[z * w + x]) x1++;
                    upright("north", x, x1, z, z, 0, f, foot[z * w + x], x1, x);
                }
            }
            for (int d = -1; d <= 1; d += 2) {
                if (!open(full, x + d, z)) continue;
                if (z % 16 != 0 && full[(z - 1) * w + x] && foot[(z - 1) * w + x] == foot[z * w + x] && open(full, x + d, z - 1)) continue;
                int z1 = z + 1;
                while (z1 % 16 != 0 && z1 < h && full[z1 * w + x] && foot[z1 * w + x] == foot[z * w + x] && open(full, x + d, z1)) z1++;
                int u = plain(x, -d, foot[z * w + x] - f, foot[z * w + x]);
                upright(d < 0 ? "west" : "east", d < 0 ? x : x + 1, d < 0 ? x : x + 1, z, z1, gap[z * w + x], f, foot[z * w + x], u, u + 1);
            }
        }
    }
    /** The first column inwards that is not just the dark outline, so that sides have the colour of the thing. */
    private int plain(int x, int step, int from, int to) {
        for (int k = 0; k <= 3; k++) {
            int u = x + k * step, n = 0, dark = 0;
            for (int y = Math.max(0, from); y < to; y++) if (drawn(u, y)) { n++; if (light(px[y * w + u]) < 105) dark++; }
            if (n * 2 < to - from) break;
            if (dark * 2 < n) return u;
        }
        return x;
    }
    private boolean open(boolean[] full, int x, int z) { return x < 0 || x >= w || !full[z * w + x]; }

    /**
     * Plants, statues, balls and rocks: every row of the picture is as deep as it is wide, so the thing is round from
     * every side. Seen from the front it still is the picture.
     */
    private void inflate() {
        int bottom = last(), widest = 0;
        boolean row = wide > 1 && columnsSlim(); // several plants beside each other
        for (int x = 16; x < w && row; x += 16) {
            int touch = 0;
            for (int y = first(); y < bottom; y++) if (drawn(x - 1, y) && drawn(x, y)) touch++;
            int alike = 0, n = 0;
            for (int y = first(); y < bottom; y++) for (int k = x - 16; k < x; k++) { if (px[y * w + k] != 0) n++; if (px[y * w + k] != 0 && px[y * w + k] == px[y * w + k + 16]) alike++; }
            row = touch * 3 < bottom - first() || alike > n * 0.9; // or one thing that is two tiles wide
        }
        double[] half = new double[w * h];
        for (int y = first(); y < bottom; y++) for (int x = 0; x < w; ) {
            if (!drawn(x, y)) { x++; continue; }
            int end = x;
            // Small gaps, as between leaves, do not make it thinner.
            for (int k = x; k < (row ? (x / 16 + 1) * 16 : w) && k - end <= 2; k++) if (drawn(k, y)) end = k + 1;
            double r = (end - x) / 2.0, c = x + r;
            for (int k = x; k < end; k++) half[y * w + k] = Math.sqrt(Math.max(0, r * r - (k + 0.5 - c) * (k + 0.5 - c)));
            widest = Math.max(widest, end - x);
            x = end;
        }
        // Not wider than the ground it stands on.
        double room = Math.min(h / 2.0, Math.max(4, bottom / 2.0)), scale = Math.min(Pixels.green(px) * 3 > Pixels.solid(px) ? 0.75 : 1, room / Math.max(1, widest / 2.0));
        int middle = (int) Math.round(Math.max(Math.min(widest / 2.0 * scale, room), bottom - widest / 2.0 * scale));
        int[] deep = new int[w * h];
        for (int i = 0; i < deep.length; i++) if (px[i] != 0) deep[i] = Math.max(1, Math.min(Math.min(middle, h - middle), (int) Math.round(half[i] * scale / 1.5) * 3 / 2));
        boolean[] done = new boolean[w * h];
        for (int y = 0; y < bottom; y++) for (int x = 0; x < w; x++) {
            int d = deep[y * w + x];
            if (d == 0) continue;
            int lo = bottom - y - 1, hi = bottom - y;
            if (!done[y * w + x]) {
                int x1 = x + 1, y1 = y + 1;
                while (x1 < w && x1 % 16 != 0 && deep[y * w + x1] == d && !done[y * w + x1]) x1++;
                grow:
                for (; y1 < bottom && y1 % 16 != 0; y1++) for (int i = x; i < x1; i++) if (deep[y1 * w + i] != d || done[y1 * w + i]) break grow;
                for (int b = y; b < y1; b++) Arrays.fill(done, b * w + x, b * w + x1, true);
                upright("south", x, x1, middle + d, middle + d, bottom - y1, hi, bottom, x, x1);
                upright("north", x, x1, middle - d, middle - d, bottom - y1, hi, bottom, x1, x);
            }
            for (int s = -1; s <= 1; s += 2) {
                int beside = x + s < 0 || x + s >= w ? 0 : deep[y * w + x + s];
                if (beside < d) ring(s < 0 ? "west" : "east", s < 0 ? x : x + 1, middle, beside, d, lo, hi, bottom, inner(x, y, -s, 0));
                int over = y + s < 0 || y + s >= h ? 0 : deep[(y + s) * w + x];
                if (over >= d || s > 0 && lo == 0) continue;
                if (x % 16 != 0 && deep[y * w + x - 1] == d && deep[(y + s) * w + x - 1 < 0 ? 0 : Math.max(0, Math.min(h - 1, y + s)) * w + x - 1] == over && y + s >= 0 && y + s < h) continue;
                int x1 = x + 1;
                while (x1 < w && x1 % 16 != 0 && deep[y * w + x1] == d && (y + s < 0 || y + s >= h ? 0 : deep[(y + s) * w + x1]) == over) x1++;
                int t = s < 0 ? hi : lo;
                slab(s < 0 ? "up" : "down", x, x1, t, middle + over, middle + d, y);
                slab(s < 0 ? "up" : "down", x, x1, t, middle - d, middle - over, y);
            }
        }
    }
    /** The first pixel inwards that is not part of the dark outline, for surfaces that face away from the viewer. */
    private int inner(int x, int y, int dx, int dy) {
        for (int k = 0; k <= 3; k++) {
            int a = x + dx * k, b = y + dy * k;
            if (!drawn(a, b)) break;
            if (light(px[b * w + a]) >= 100) return dx != 0 ? a : b;
        }
        return dx != 0 ? x : y;
    }
    /** The part of a side that sticks out further than its neighbour, in front and behind. */
    private void ring(String face, int x, int middle, int from, int to, int lo, int hi, int bottom, int u) {
        for (int s = -1; s <= 1; s += 2) {
            int a = s < 0 ? middle - to : middle + from, b = s < 0 ? middle - from : middle + to;
            for (int z = a; z < b; ) {
                int end = Math.min(b, (z / 16 + 1) * 16);
                upright(face, x, x, z, end, lo, hi, bottom, u, u + 1);
                z = end;
            }
        }
    }
    /** Where a chair has its back: 'w', 'e' or 'n', or 0 for a stool. */
    char chair() {
        if (wide != 1 || deep != 1) return 0;
        int top = first(), size = last() - top, a = left(top + size / 2), b = right(top + size / 2);
        if (a < 0 || size < 10) return 0;
        int[] tops = new int[16];
        for (int x = 0; x < 16; x++) { tops[x] = 16; for (int y = 15; y >= 0; y--) if (drawn(x, y)) tops[x] = y; }
        int high = 0, lowLeft = 0, lowRight = 0;
        for (int x = 0; x < 16; x++) if (tops[x] <= top + 1) high++;
        for (int x = 0; x < 8; x++) { if (tops[x] <= top + 1) lowLeft++; if (tops[15 - x] <= top + 1) lowRight++; }
        if (high <= 6 && lowLeft > 0 && lowRight == 0) return 'w';
        if (high <= 6 && lowRight > 0 && lowLeft == 0) return 'e';
        // Seen from the front: a dark line runs across between the back and the seat.
        for (int y = top + 3; y < top + size - 3; y++) if (left(y) >= 0 && right(y) - left(y) >= 9 && ink(left(y), right(y), y)) return 'n';
        return 0;
    }
    /** Four legs, a cushion and a back, in the chair's own colours. */
    private void seat() {
        Map<Integer, Integer> count = new java.util.HashMap<>();
        for (int c : px) if (c != 0 && !Pixels.isInk(c)) count.merge(c, 1, Integer::sum);
        List<Integer> all = new ArrayList<>(count.keySet());
        all.sort((p, q) -> count.get(q) - count.get(p));
        int cloth = all.isEmpty() ? 0xFF808080 : all.get(0), shade = all.size() > 1 && count.get(all.get(1)) * 5 > count.get(cloth) ? all.get(1) : cloth;
        if (light(shade) > light(cloth)) { int c = cloth; cloth = shade; shade = c; }
        int[] soft = Pixels.flat(cloth), side = Pixels.flat(shade), wood = Pixels.flat(0xFF4A4A5E);
        char back = chair();
        if (back == 0) { // a stool or a cushion
            block(4, 12, 0, 2, 4, 12, wood, wood);
            block(2, 14, 2, 6, 2, 14, soft, side);
            block(3, 13, 6, 7, 3, 13, soft, side);
            return;
        }
        for (int k = 0; k < 4; k++) { int x = k % 2 == 0 ? 3 : 11, z = k < 2 ? 3 : 11; block(x, x + 2, 0, 4, z, z + 2, wood, wood); }
        block(3, 13, 4, 7, 3, 13, soft, side);
        switch (back) {
            case 'w' -> block(3, 5, 7, 14, 3, 13, soft, side);
            case 'e' -> block(11, 13, 7, 14, 3, 13, soft, side);
            default -> block(3, 13, 7, 14, 3, 5, soft, side);
        }
    }
    private void block(int x0, int x1, int y0, int y1, int z0, int z1, int[] top, int[] side) {
        int[] all = {0, 0, 16, 16};
        emit("up", x0, x1, y1, y1, z0, z1, 0, 0, 0, all.clone(), top);
        emit("down", x0, x1, y0, y0, z0, z1, 0, 0, 0, all.clone(), side);
        emit("south", x0, x1, y0, y1, z1, z1, 0, 0, 0, all.clone(), side);
        emit("north", x0, x1, y0, y1, z0, z0, 0, 0, 0, all.clone(), side);
        emit("west", x0, x0, y0, y1, z0, z1, 0, 0, 0, all.clone(), side);
        emit("east", x1, x1, y0, y1, z0, z1, 0, 0, 0, all.clone(), side);
    }

    private void slab(String face, int x0, int x1, int t, int z0, int z1, int y) {
        for (int z = z0; z < z1; ) {
            int end = Math.min(z1, (z / 16 + 1) * 16);
            if (face.equals("up")) { int v = inner(x0, y, 0, 1); quad("up", x0, x1, t, t, z, end, x0, v, x1, v + 1); }
            else {
                int ty = y >> 4, tx = x0 >> 4;
                if (tiles[ty * wide + tx] != null) emit("down", x0, x1, t, t, z, end, tx, z >> 4, t >> 4, new int[] {x0 & 15, y & 15, (x1 - 1 & 15) + 1, (y & 15) + 1}, picture(ty * wide + tx));
            }
            z = end;
        }
    }

    /** Furniture drawn right against the back wall: it sticks out of the wall into the cell in front of it. */
    private void relief() {
        int bottom = Math.max(ground, last()), z0 = bottom, z1 = z0 + 6;
        if (bottom - last() < 4) bottom = last();
        boolean[] done = new boolean[w * h];
        for (int y = 0; y < bottom; y++) for (int x = 0; x < w; x++) {
            if (!drawn(x, y)) continue;
            int lo = bottom - y - 1, hi = bottom - y;
            if (!drawn(x - 1, y)) upright("west", x, x, z0, z1, lo, hi, bottom, inner(x, y, 1, 0), inner(x, y, 1, 0) + 1);
            if (!drawn(x + 1, y)) upright("east", x + 1, x + 1, z0, z1, lo, hi, bottom, inner(x, y, -1, 0), inner(x, y, -1, 0) + 1);
            if (!drawn(x, y - 1)) { int v = inner(x, y, 0, 1); quad("up", x, x + 1, hi, hi, z0, z1, x, v, x + 1, v + 1); }
            if (done[y * w + x]) continue;
            int x1 = x + 1, y1 = y + 1;
            while (x1 < w && x1 % 16 != 0 && drawn(x1, y) && !done[y * w + x1]) x1++;
            grow:
            for (; y1 < bottom && y1 % 16 != 0; y1++) for (int i = x; i < x1; i++) if (!drawn(i, y1) || done[y1 * w + i]) break grow;
            for (int b = y; b < y1; b++) Arrays.fill(done, b * w + x, b * w + x1, true);
            upright("south", x, x1, z1, z1, bottom - y1, hi, bottom, x, x1);
        }
    }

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
    protected void upright(String face, int x0, int x1, int z0, int z1, int lo, int hi, int base, int u0, int u1) {
        for (int a = lo; a < hi; ) {
            int b = a + 1;
            while (b < hi && b % 16 != 0 && (base - b) % 16 != 0) b++;
            quad(face, x0, x1, a, b, z0, z1, u0, base - b, u1, base - a);
            a = b;
        }
    }

    protected void quad(String face, int x0, int x1, int y0, int y1, int z0, int z1, int u0, int v0, int u1, int v1) {
        int cx = (face.equals("east") ? x1 - 1 : x0) >> 4, cz = (face.equals("south") ? z1 - 1 : z0) >> 4;
        int level = (face.equals("up") ? y1 - 1 : y0) >> 4;
        int tx = Math.min(wide - 1, Math.min(u0, u1) >> 4), ty = Math.max(0, Math.min(deep - 1, v0 >> 4));
        if (tiles[ty * wide + tx] == null) {
            // The picture ends here; carry on with the last row of the nearest tile in the same column.
            int near = -1;
            for (int d = 1; d < deep && near < 0; d++) {
                if (ty + d < deep && tiles[(ty + d) * wide + tx] != null) near = ty + d;
                else if (ty - d >= 0 && tiles[(ty - d) * wide + tx] != null) near = ty - d;
            }
            if (near < 0) return;
            v0 = near > ty ? near * 16 : near * 16 + 15;
            v1 = v0 + 1;
            ty = near;
        }
        emit(face, x0, x1, y0, y1, z0, z1, cx, cz, level, new int[] {u0 - tx * 16, v0 - ty * 16, u1 - tx * 16, v1 - ty * 16}, picture(ty * wide + tx));
    }

    /** One rectangle with a texture of its own. */
    protected void emit(String face, int x0, int x1, int y0, int y1, int z0, int z1, int cx, int cz, int level, int[] uv, int[] texture) {
        Spot spot = new Spot(cx, cz, level);
        List<int[]> pictures = used.computeIfAbsent(spot, k -> new ArrayList<>());
        int t = 0;
        while (t < pictures.size() && pictures.get(t) != texture) t++;
        if (t == pictures.size()) pictures.add(texture);
        for (int i = 0; i < 4; i++) uv[i] = Math.max(0, Math.min(16, uv[i]));
        int ox = cx * 16, oz = cz * 16, oy = level * 16;
        out.computeIfAbsent(spot, k -> new ArrayList<>()).add("{\"from\":[" + (x0 - ox) * 2 + "," + (y0 - oy) * 2 + "," + (z0 - oz) * 2
            + "],\"to\":[" + (x1 - ox) * 2 + "," + (y1 - oy) * 2 + "," + (z1 - oz) * 2 + "],\"faces\":{\"" + face + "\":{\"uv\":"
            + Arrays.toString(uv) + ",\"texture\":\"#t" + t + "\"}}}");
    }
}

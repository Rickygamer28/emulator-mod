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
    boolean boat;
    /** A rock in the water, which never gets thinner towards its foot. */
    boolean mound;
    /** Stands a little away from the wall. */
    boolean free;
    /** How far from the wall something may end and still stand against it. */
    int reach = 40;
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

    String debug() { return "wall" + wall; }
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
        shadow();
        int top = edge(), bottom = last(), size = bottom - top;
        int[] base = bases();
        int hanging = 0;
        for (int x = 0; x < w; x++) {
            int y = h - 1;
            while (y >= 0 && !drawn(x, y)) y--;
            if (y >= 0) hanging = Math.max(hanging, base[x] - y - 1);
        }
        backed = wallRows > 0;
        wall = Math.max(0, wallRows - 16); // furniture stands in a recess of the wall, one cell deep
        // Whatever covers much of the wall is probably a tall thing standing against it, unless its picture clearly says otherwise.
        boolean leans = size >= 20 && wallRows - top >= Math.max(8, size * 0.33);
        if (even() >= 20) { tall = false; leans = false; } // a long plain surface lies flat
        int min = Math.max(3, hanging + 2), max = Math.max(min, size - 2);
        if (size <= 18) min = Math.max(min, Math.min(5, size / 2));
        if (tall) min = Math.max(min, Math.min(size - 16, 40));
        // Partitions and fences that run away from you are long, not high.
        max = Math.max(min, Math.min(max, indoors ? 30 : 48));
        if (low) max = Math.max(min, Math.min(max, 14));
        int usual = tall || leans ? Math.min(size - 5, 46) : size <= 18 ? size / 2 : 10;
        double best = -9;
        for (int s = min; s <= max; s++) {
            int columns = 0, edge = 0, n1 = 0, n2 = 0;
            long above = 0, below = 0;
            for (int x = 0; x < w; x++) {
                if (base[x] < 0 || !drawn(x, base[x] - s) || !drawn(x, base[x] - s - 1)) continue;
                columns++;
                int a = px[(base[x] - s - 1) * w + x], b = px[(base[x] - s) * w + x];
                // A dark line between the top and the front, or a clear change.
                if (Pixels.isInk(b) && !Pixels.isInk(a) || light(a) - light(b) > 22) edge++;
                for (int k = 2; k <= 6; k++) {
                    int p = drawn(x, base[x] - s - k + 1) ? px[(base[x] - s - k + 1) * w + x] : 0, q = s - k >= 0 && drawn(x, base[x] - s + k - 1) ? px[(base[x] - s + k - 1) * w + x] : 0;
                    if (p != 0 && !Pixels.isInk(p)) { above += light(p); n1++; }
                    if (q != 0 && !Pixels.isInk(q)) { below += light(q); n2++; }
                }
            }
            if (columns < w / 4 || n1 == 0) continue;
            double darker = n2 < columns / 2 ? 0.3 : Math.max(-1, Math.min(1, ((double) above / n1 - (double) below / n2) / 45));
            double score = 0.8 * edge / columns + darker - Math.abs(s - usual) / (tall ? 25.0 : leans ? 60.0 : 45.0);
            if (score > best) { best = score; front = s; }
        }
        if (best < 0.35) front = Math.max(min, Math.min(max, usual));
    }

    /** Where the back edge of the furniture is; what is above it stands on it. */
    private int edge() {
        int top = first(), bottom = last(), body = 0;
        int[] count = new int[h];
        for (int x = 0; x < w; x++) { boolean any = false; for (int y = top; y < bottom; y++) if (drawn(x, y)) { count[y]++; any = true; } if (any) body++; }
        if (bottom - top < 14 || body < 12 || count[top] >= body * 0.8) return top;
        for (int y = top + 1; y < bottom - 6; y++) if (count[y] >= body * 0.8 && count[y - 1] <= count[y] - Math.max(4, body * 0.22)) return alike(top, y) ? top : y;
        return top;
    }
    /** How many rows in a line look exactly the same. */
    private int even() {
        int best = 0, run = 0;
        for (int y = first() + 1; y < last(); y++) {
            boolean same = true, any = false;
            for (int x = 0; x < w && same; x++) { int a = px[y * w + x], b = px[(y - 1) * w + x]; same = a == b; any |= a != 0; }
            run = same && any ? run + 1 : 0;
            best = Math.max(best, run);
        }
        return best;
    }
    /** An arm of the same counter has the same surface as the rest of it. */
    private boolean alike(int top, int row) {
        java.util.Set<Integer> below = new java.util.HashSet<>();
        for (int y = row; y < Math.min(h, row + 6); y++) for (int x = 0; x < w; x++) if (drawn(x, y) && !Pixels.isInk(px[y * w + x])) below.add(px[y * w + x]);
        int n = 0, same = 0;
        for (int y = top; y < row; y++) for (int x = 0; x < w; x++) if (drawn(x, y) && !Pixels.isInk(px[y * w + x])) { n++; if (below.contains(px[y * w + x])) same++; }
        // What stands there reaches down past the edge, so some of its colours are always found below it.
        int own = 0, m = 0;
        for (int y = row; y < Math.min(h, row + 6); y++) for (int x = 0; x < w; x++) if (drawn(x, y) && !drawn(x, row - 1) && !Pixels.isInk(px[y * w + x])) { m++; boolean up = false; for (int k = top; k < row && !up; k++) for (int j = 0; j < w && !up; j++) up = px[k * w + j] == px[y * w + x]; if (up) own++; }
        return n > 0 && same > n * 0.6 && own > m * 0.5;
    }
    /** The shadow under a table fills the space between its legs with one plain colour. That space is empty. */
    private void shadow() {
        int bottom = last();
        if (w < 16 || bottom < 10) return;
        int inked = 0;
        for (int x = 0; x < w; x++) { int y = low(x); if (y > 0 && y >= bottom - 3 && Pixels.isInk(px[(y - 1) * w + x])) inked++; }
        if (inked < 4) return;
        for (int x = 0; x < w; ) {
            int y = low(x) - 1, c = y < 0 ? 0 : px[y * w + x], x1 = x + 1;
            if (c == 0 || Pixels.isInk(c)) { x++; continue; }
            while (x1 < w && low(x1) - 1 >= bottom - 4 && px[(low(x1) - 1) * w + x1] == c) x1++;
            if (x1 - x >= 5 && y >= bottom - 4) {
                int most = 0;
                boolean plain = true;
                for (int k = x; k < x1 && plain; k++) { int v = low(k) - 1, n = 0; while (v >= 0 && px[v * w + k] == c) { v--; n++; } most = Math.max(most, n); plain = v >= 0 && Pixels.isInk(px[v * w + k]) && n <= 9; }
                if (plain && most >= 2) for (int k = x; k < x1; k++) for (int v = low(k) - 1; v >= 0 && px[v * w + k] == c; v--) wipe(k, v);
            }
            x = x1;
        }
    }
    private int low(int x) { for (int y = h - 1; y >= 0; y--) if (drawn(x, y)) return y + 1; return 0; }
    private void wipe(int x, int y) {
        px[y * w + x] = 0;
        int t = (y >> 4) * wide + (x >> 4);
        tiles[t] = tiles[t].clone();
        tiles[t][(y & 15) * 16 + (x & 15)] = 0;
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
    boolean isBoulder(boolean inside, boolean wet) {
        if (inside || w > 64 || h > 32 || Pixels.green(px) * 3 > Pixels.solid(px)) return false;
        int top = first(), bottom = last(), ink = 0, n = 0, widest = 0;
        for (int c : px) if (c != 0) { n++; if (Pixels.isInk(c)) ink++; }
        for (int y = top; y < bottom; y++) if (left(y) >= 0) widest = Math.max(widest, right(y) - left(y));
        if (n < 60 || !wet && ink * 8 > n || left(top) < 0) return false;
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
        else if (form == Form.STAND && isPlant()) plant();
        else if (form == Form.SEAT && chair() == 0 && roundSeat()) { }
        else if ((form == Form.ROUND || form == Form.SEAT && chair() == 0) && drum()) { }
        else if (form == Form.STAND || form == Form.ROUND) { if (mound) spread(); inflate(); }
        else if (form == Form.SEAT && chair() != 0) seat();
        else if (form == Form.SEAT) { form = Form.BOX; measure(0, false, false); solid(); form = Form.SEAT; }
        else if (form == Form.BOX) furniture();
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
    /** Rows of the picture that lie on the back wall, and how far this part is lifted onto something else. */
    private int wall, lift, shift;
    private boolean backed;

    // ---- things that stand on furniture ----

    /** The furniture itself, and everything that stands on it as a thing of its own: a computer on a desk, a box on a shelf. */
    private void furniture() {
        List<boolean[]> items = arch || canopy || single && front < 12 ? List.of() : items();
        if (items.isEmpty()) { solid(); return; }
        int[] under = px.clone();
        for (boolean[] item : items) for (int i = 0; i < item.length; i++) if (item[i]) under[i] = 0;
        int[] base = bases();
        // The surface carries on beneath what stands on it.
        for (int y = back; y < h; y++) for (int x = 0; x < w; x++) {
            if (under[y * w + x] != 0 || px[y * w + x] == 0 || base[x] < 0) continue;
            int found = 0;
            for (int d = 1; d < w && found == 0; d++) for (int k = -1; k <= 1 && found == 0; k += 2) {
                int u = x + d * k;
                if (u >= 0 && u < w && under[y * w + u] != 0 && pattern.contains(under[y * w + u])) found = under[y * w + u];
            }
            under[y * w + x] = found != 0 ? found : surface;
        }
        part(under, front, Form.BOX, 0, 0).solid();
        for (boolean[] item : items) {
            int[] own = new int[w * h];
            for (int i = 0; i < own.length; i++) if (item[i]) own[i] = px[i];
            Thing t = part(own, 0, Form.BOX, 0, 0);
            int size = t.last() - t.first(), foot = t.last();
            t.edgeRow = back;
            boolean round = t.isRound() && size <= 14;
            t.measure(0, false, false);
            t.front = Math.max(3, t.first() < back - 4 ? size - 4 : t.highest() ? Math.max(t.front, (int) (size * 0.55)) : Math.min(t.front, 4));
            t.lift = front;
            int floor = 0;
            for (int x = 0; x < w; x++) if (base[x] >= 0) floor = Math.max(floor, base[x]);
            t.shift = Math.max(0, Math.min(front, floor - 1 - foot));
            if (round) t.inflate(); else t.solid();
        }
    }
    /** Does this show a front that is darker than its top, or a screen, so that it stands up? */
    private boolean highest() {
        int top = first(), bottom = last(), nu = 0, nl = 0;
        if (edgeRow > 0 && top < edgeRow - 4) return true;
        long up = 0, low = 0;
        for (int y = top; y < bottom; y++) for (int x = 0; x < w; x++) if (drawn(x, y)) { if (y < top + (bottom - top) * 0.45) { up += light(px[y * w + x]); nu++; } else if (y >= bottom - (bottom - top) * 0.45) { low += light(px[y * w + x]); nl++; } }
        return nu > 0 && nl > 0 && (double) up / nu - (double) low / nl >= 14;
    }
    private int edgeRow;
    private Thing part(int[] own, int front, Form form, int lift, int shift) {
        int[][] cut = new int[tiles.length][];
        for (int i = 0; i < cut.length; i++) {
            int[] tile = new int[256];
            boolean any = false;
            for (int p = 0; p < 256; p++) any |= (tile[p] = own[(i / wide * 16 + (p >> 4)) * w + i % wide * 16 + (p & 15)]) != 0;
            if (any) cut[i] = tile;
        }
        Thing t = new Thing(wide, deep, cut);
        t.front = front;
        t.form = form;
        t.lift = lift;
        t.shift = shift;
        t.wall = wall;
        t.backed = backed;
        t.single = single;
        t.free = free;
        t.reach = reach;
        t.out = out;
        t.used = used;
        t.made = made;
        t.indoors = indoors;
        t.surface = surface;
        t.pattern = pattern;
        return t;
    }

    static boolean DEBUG = Boolean.getBoolean("debug");
    private int back, surface;
    private List<boolean[]> items() {
        int[] base = bases();
        int top = first(), bottom = last(), body = 0;
        for (int x = 0; x < w; x++) if (base[x] >= 0) body++;
        back = top;
        if (bottom - top < 14 || body < 12) return List.of();
        // What sticks out above the back edge of the furniture.
        back = Math.max(top, Math.min(edge(), bottom - front - 1));
        Map<Integer, Integer> colours = new java.util.HashMap<>();
        Map<Integer, Integer> near = new java.util.HashMap<>(), front4 = new java.util.HashMap<>();
        int left = 0, right = w;
        while (left < w && base[left] < 0) left++;
        while (right > left && base[right - 1] < 0) right--;
        int all = 0;
        for (int y = back; y < bottom; y++) for (int x = 0; x < w; x++) {
            int c = px[y * w + x];
            if (c == 0 || y >= base[x] - front || Pixels.isInk(c)) continue;
            colours.merge(c, 1, Integer::sum);
            all++;
            // Along its front edge and its sides the surface is usually free.
            if (x < left + 4 || x >= right - 4) near.merge(c, 1, Integer::sum);
            else if (y >= base[x] - front - 4) front4.merge(c, 1, Integer::sum);
        }
        if (all < 24) { back = top; return List.of(); }
        if (near.values().stream().mapToInt(n -> n).sum() < 14) front4.forEach((c, n) -> near.merge(c, n, Integer::sum));
        surface = (near.isEmpty() ? colours : near).entrySet().stream().max(Map.Entry.comparingByValue()).get().getKey();
        int nears = Math.max(1, near.values().stream().mapToInt(n -> n).sum());
        pattern = new java.util.HashSet<>(java.util.Set.of(surface));
        near.forEach((c, n) -> { if (n >= nears * 0.08) pattern.add(c); });
        boolean[] mask = new boolean[w * h], line = new boolean[w * h];
        for (int y = top; y < bottom; y++) for (int x = 0; x < w; x++) {
            int c = px[y * w + x];
            if (c == 0 || y >= base[x] - front) continue;
            if (y < back) { mask[y * w + x] = true; continue; }
            if (Pixels.isInk(c)) {
                boolean rim = y >= base[x] - front - 1 || !drawn(x - 1, y) || !drawn(x + 1, y) || y == back;
                line[y * w + x] = !rim;
            } else mask[y * w + x] = Math.abs((c >> 16 & 255) - (surface >> 16 & 255)) + Math.abs((c >> 8 & 255) - (surface >> 8 & 255)) + Math.abs((c & 255) - (surface & 255)) > 70 && near.getOrDefault(c, 0) < nears * 0.08;
        }
        for (int pass = 0; pass < 1; pass++) {
            boolean[] more = mask.clone();
            for (int y = 1; y < h - 1; y++) for (int x = 0; x < w; x++) if (line[y * w + x] && !mask[y * w + x])
                for (int d = 0; d < 9 && !more[y * w + x]; d++) { int u = x + d % 3 - 1; if (u >= 0 && u < w && mask[(y + d / 3 - 1) * w + u]) more[y * w + x] = true; }
            mask = more;
        }
        List<boolean[]> found = new ArrayList<>();
        boolean[] done = new boolean[w * h];
        for (int s = 0; s < mask.length; s++) {
            if (!mask[s] || done[s]) continue;
            boolean[] one = new boolean[w * h];
            java.util.ArrayDeque<Integer> queue = new java.util.ArrayDeque<>();
            queue.add(s);
            done[s] = true;
            int x0 = w, x1 = 0, y0 = h, y1 = 0, over = 0;
            boolean up5 = false;
            while (!queue.isEmpty()) {
                int i = queue.poll(), x = i % w, y = i / w;
                one[i] = true;
                x0 = Math.min(x0, x); x1 = Math.max(x1, x + 1); y0 = Math.min(y0, y); y1 = Math.max(y1, y + 1);
                if (y < back) over++;
                up5 |= y < back - 4;
                for (int d = 1; d < 9; d += 2) {
                    int u = x + d % 3 - 1, v = y + d / 3 - 1;
                    if (u < 0 || v < 0 || u >= w || v >= h || !mask[v * w + u] || done[v * w + u]) continue;
                    done[v * w + u] = true;
                    queue.add(v * w + u);
                }
            }
            if (!up5) over = 0;
            // The surface showing through belongs to it when it is enclosed.
            int area = close(one, x0, y0, x1, y1);
            if (DEBUG) System.out.println(name + " part " + x0 + "-" + x1 + " " + y0 + "-" + y1 + " area " + area + " over " + over + " back " + back + " surface " + Integer.toHexString(surface));
            int wideIt = x1 - x0, highIt = y1 - y0;
            if (area < 24 || wideIt < 5 || highIt < 5 || wideIt > body * 0.85 && over == 0) continue;
            if (area < wideIt * highIt * 0.45) continue;
            if (over < 12) {
                // A sink is dark where it goes down, at the back; what stands on top is dark at the bottom, on its front.
                long up = 0, low = 0;
                int nu = 0, nl = 0, ink = 0, round = 0;
                long rim = 0, core = 0;
                int cores = 0;
                for (int y = y0; y < y1; y++) for (int x = x0; x < x1; x++) {
                    if (!one[y * w + x]) continue;
                    int l = light(px[y * w + x]);
                    if (y < y0 + highIt * 0.45) { up += l; nu++; } else if (y >= y1 - highIt * 0.45) { low += l; nl++; }
                    if (x == x0 || x == x1 - 1 || y == y0 || y == y1 - 1 || !one[y * w + x - 1] || !one[y * w + x + 1] || !one[(y - 1) * w + x] || !one[(y + 1) * w + x]) { round++; rim += l; if (Pixels.isInk(px[y * w + x])) ink++; } else { core += l; cores++; }
                }
                if (nu == 0 || nl == 0 || cores == 0) continue;
                if (DEBUG) System.out.println("   up " + (nu == 0 ? 0 : up / nu) + " low " + (nl == 0 ? 0 : low / nl) + " ring " + (round == 0 ? 0 : rim / round) + " core " + (cores == 0 ? 0 : core / cores) + " ink " + ink + "/" + round);
                boolean ringed = ink >= round * 0.45, high = (double) up / nu - (double) low / nl >= 14;
                if (!ringed && (double) core / cores - (double) rim / round < 22) continue;
                if (!high) {
                    // Flat things such as a book lie on top; what is dark just below its upper edge is a hole.
                    long head = 0, rest = 0;
                    int heads = 0, rests = 0;
                    for (int y = y0 + 1; y < y1; y++) for (int x = x0; x < x1; x++) if (one[y * w + x] && !Pixels.isInk(px[y * w + x])) { if (y <= y0 + 3) { head += light(px[y * w + x]); heads++; } else { rest += light(px[y * w + x]); rests++; } }
                    if (!ringed || area < 44 || highIt < 8 || heads == 0 || rests == 0 || (double) head / heads + 20 < (double) rest / rests) continue;
                }
            }
            found.add(one);
        }
        if (found.stream().noneMatch(o -> { for (int i = 0; i < back * w; i++) if (o[i]) return true; return false; }) && back > top) {
            // Whatever is above the back edge did not make a thing of its own.
            back = top;
        }
        return found;
    }
    private int close(boolean[] one, int x0, int y0, int x1, int y1) {
        int ww = x1 - x0 + 2, hh = y1 - y0 + 2, area = 0;
        boolean[] outside = new boolean[ww * hh];
        java.util.ArrayDeque<Integer> queue = new java.util.ArrayDeque<>();
        queue.add(0);
        outside[0] = true;
        while (!queue.isEmpty()) {
            int i = queue.poll(), x = i % ww, y = i / ww;
            for (int d = 0; d < 4; d++) {
                int u = x + (d == 0 ? 1 : d == 1 ? -1 : 0), v = y + (d == 2 ? 1 : d == 3 ? -1 : 0);
                if (u < 0 || v < 0 || u >= ww || v >= hh || outside[v * ww + u]) continue;
                int a = u + x0 - 1, b = v + y0 - 1;
                if (a >= x0 && a < x1 && b >= y0 && b < y1 && one[b * w + a]) continue;
                outside[v * ww + u] = true;
                queue.add(v * ww + u);
            }
        }
        for (int y = y0; y < y1; y++) for (int x = x0; x < x1; x++) if (!outside[(y - y0 + 1) * ww + x - x0 + 1] && drawn(x, y)) { one[y * w + x] = true; area++; }
        return area;
    }

    // ---- sides that the game never shows ----

    private Map<java.nio.IntBuffer, int[]> made = new java.util.HashMap<>();
    private int[] rows;
    private int ink = 0xFF404058;
    /** The colours of a side, from the floor up: those of the front, without its doors, books and buttons. */
    private void finishes(int[] base) {
        rows = new int[front];
        Map<Integer, Integer> all = new java.util.HashMap<>(), lines = new java.util.HashMap<>();
        for (int x = 0; x < w; x++) for (int v = 0; v < front; v++) if (base[x] >= 0 && drawn(x, base[x] - 1 - v)) {
            int c = px[(base[x] - 1 - v) * w + x];
            (Pixels.isInk(c) ? lines : all).merge(c, 1, Integer::sum);
        }
        if (all.isEmpty()) for (int c : px) if (c != 0 && !Pixels.isInk(c)) all.merge(c, 1, Integer::sum);
        int body = all.isEmpty() ? 0xFF606078 : all.entrySet().stream().max(Map.Entry.<Integer, Integer>comparingByValue().thenComparing(Map.Entry.comparingByKey())).get().getKey();
        if (!lines.isEmpty()) ink = lines.entrySet().stream().max(Map.Entry.<Integer, Integer>comparingByValue().thenComparing(Map.Entry.comparingByKey())).get().getKey();
        for (int v = 0; v < front; v++) {
            Map<Integer, Integer> row = new java.util.HashMap<>();
            int n = 0, dark = 0;
            for (int x = 0; x < w; x++) if (base[x] >= 0 && drawn(x, base[x] - 1 - v)) {
                int c = px[(base[x] - 1 - v) * w + x];
                n++;
                if (Pixels.isInk(c)) dark++; else row.merge(c, 1, Integer::sum);
            }
            var most = row.entrySet().stream().max(Map.Entry.<Integer, Integer>comparingByValue().thenComparing(Map.Entry.comparingByKey()));
            rows[v] = n == 0 ? body : dark >= n * 0.8 ? ink : most.isPresent() && most.get().getValue() >= n * 0.55 ? most.get().getKey() : body;
        }
    }
    /**
     * A side or a back, from u0 to u1 along the floor and lo to hi in height.
     * @param open whether the side ends at u0 and at u1, where the game would draw a dark edge
     */
    private void side(String face, int x0, int x1, int z0, int z1, int lo, int hi, boolean openA, boolean openB) {
        int len = Math.max(x1 - x0, z1 - z0);
        for (int a = lo; a < hi; ) {
            int b = Math.min(hi, (a / 16 + 1) * 16);
            int[] t = new int[256];
            for (int y = 0; y < 16; y++) for (int u = 0; u < 16; u++) {
                int v = Math.max(a, Math.min(b - 1, b - 1 - y)), c = v < rows.length ? rows[v] : rows[rows.length - 1];
                boolean end = u == 0 && openA || u >= len - 1 && openB;
                if (end || v == front - 1 || v == 0) c = ink;
                else if (c != ink && v + 1 < rows.length && (rows[v + 1] == ink || v + 1 == front - 1)) c = shade(c, 0.86);
                else if (c != ink && (u == 1 && openA)) c = shade(c, 1.1);
                t[y * 16 + u] = c;
            }
            int[] own = t;
            t = made.computeIfAbsent(java.nio.IntBuffer.wrap(own), k -> own);
            int cx = (face.equals("east") ? x1 - 1 : x0) >> 4, cz = (face.equals("south") ? z1 - 1 : z0) >> 4;
            emit(face, x0, x1, a, b, z0, z1, cx, cz, a >> 4, new int[] {0, 0, len, b - a}, t);
            a = b;
        }
    }
    static int shade(int c, double by) {
        int r = (int) Math.min(255, (c >> 16 & 255) * by), g = (int) Math.min(255, (c >> 8 & 255) * by), b = (int) Math.min(255, (c & 255) * by);
        return 0xFF000000 | r << 16 | g << 8 | b;
    }

    /** Rocks, hedges and flower beds: nobody drew a dark edge down their sides. */
    private boolean natural(int[] base) {
        if (lift > 0) return false;
        int l = 0, r = w - 1, n = 0;
        while (l < w && base[l] < 0) l++;
        while (r >= 0 && base[r] < 0) r--;
        if (r - l < 4) return false;
        // Furniture has edges that are clearly darker than what is between them.
        long side = 0, middle = 0;
        int inner = 0;
        for (int x = l; x <= r; x++) if (base[x] >= 0) for (int v = 1; v < front - 1; v++) if (drawn(x, base[x] - 1 - v)) {
            int c = light(px[(base[x] - 1 - v) * w + x]);
            if (x == l || x == r) { n++; side += c; } else { inner++; middle += c; }
        }
        return Pixels.green(px) * 2 > Pixels.solid(px) || n > 0 && inner > 0 && (double) middle / inner - (double) side / n < 22;
    }

    /** A board on legs, when the picture shows legs with nothing between them. */
    private boolean table(int[] base) {
        if (arch || canopy || lift > 0 || front < 5) return false;
        int l = 0, r = w - 1, under = 0, foot = 0, start = h;
        while (l < w && base[l] < 0) l++;
        while (r >= 0 && base[r] < 0) r--;
        if (r - l < 11) return false;
        for (int x = l; x <= r; x++) { if (base[x] < 0) return false; foot = Math.max(foot, base[x]); start = Math.min(start, top(x)); under = Math.max(under, base[x] - rim[x]); }
        for (int x = l; x <= r; x++) if (foot - base[x] > 2 || top(x) - start > 5) return false;
        under = Math.min(under, front - 2);
        if (under < 2) return false;
        List<int[]> legs = new ArrayList<>();
        for (int x = l; x <= r; x++) if (base[x] - rim[x] < under - 1) { if (legs.isEmpty() || legs.get(legs.size() - 1)[1] != x) legs.add(new int[] {x, x + 1}); else legs.get(legs.size() - 1)[1] = x + 1; }
        int wideLegs = 0;
        for (int[] leg : legs) wideLegs += leg[1] - leg[0];
        if (legs.size() < 2 || wideLegs > (r + 1 - l) * 0.55) return false;
        int z0 = Math.min(start + front, foot - 6), z1 = foot;
        if (backed && z0 > wall) z0 = wall;
        for (int z = z0; z < z1; ) {
            int end = Math.min(z1, (z / 16 + 1) * 16);
            for (int x = l; x <= r; ) {
                int x1 = Math.min(r + 1, (x / 16 + 1) * 16);
                for (int a = z; a < end; a++) {
                    // Every row of the picture where it belongs; what reaches further back repeats the last one.
                    int v = Math.max(start + 1, a - front), b = a + 1;
                    while (b < end && (v == start + 1 ? Math.max(start + 1, b - front) == v : (b - front) % 16 != 0)) b++;
                    boolean still = v == start + 1 && b - a > 1;
                    quad("up", x, x1, front, front, a, b, x, v, x1, still ? v + 1 : v + b - a);
                    a = b - 1;
                }
                int[] dark = Pixels.flat(shade(rows[Math.min(rows.length - 1, under)], 0.8));
                int[] bottom = made.computeIfAbsent(java.nio.IntBuffer.wrap(dark), k -> dark);
                emit("down", x, x1, under, under, z, end, x >> 4, z >> 4, under >> 4, new int[] {0, 0, 16, 16}, bottom);
                x = x1;
            }
            side("west", l, l, z, end, under, front, z == z0, end == z1);
            side("east", r + 1, r + 1, z, end, under, front, end == z1, z == z0);
            z = end;
        }
        for (int x = l; x <= r; ) {
            int x1 = Math.min(r + 1, (x / 16 + 1) * 16);
            upright("south", x, x1, z1, z1, under, front, foot, x, x1);
            side("north", x, x1, z0, z0, under, front, x1 == r + 1, x == l);
            x = x1;
        }
        for (int[] leg : legs) for (int k = 0; k < 2; k++) for (int x = leg[0]; x < leg[1]; ) {
            int x1 = Math.min(leg[1], (x / 16 + 1) * 16), thick = Math.min(3, (z1 - z0) / 2), a = k == 0 ? z1 - thick : z0, b = a + thick;
            if (a >> 4 != b - 1 >> 4) { a = k == 0 ? (b - 1 >> 4) * 16 : a; if (k == 1) b = (a / 16 + 1) * 16; }
            upright("south", x, x1, b, b, 0, under, foot, x, x1);
            upright("north", x, x1, a, a, 0, under, foot, x1, x);
            int u = plain(x, 1, foot - under, foot);
            upright("west", x, x, a, b, 0, under, foot, u, u + 1);
            upright("east", x1, x1, a, b, 0, under, foot, u, u + 1);
            x = x1;
        }
        return true;
    }

    // ---- plants ----

    /** Leaves in a pot, or a bush. */
    private boolean isPlant() {
        if (w > 48 || !columnsSlim() && wide > 1) return false;
        int leaves = 0, n = 0;
        for (int y = first(); y < first() + (last() - first()) * 0.55; y++) for (int x = 0; x < w; x++) if (drawn(x, y)) { n++; if (isLeaf(px[y * w + x])) leaves++; }
        return n > 30 && leaves * 5 >= n * 2;
    }
    private static boolean isLeaf(int c) { int r = c >> 16 & 255, g = c >> 8 & 255, b = c & 255; return g > r + 12 && g > b + 12; }
    /** Wall and floor that show between the leaves and beside the pot are not part of the plant. */
    private void weed() {
        java.util.ArrayDeque<Integer> todo = new java.util.ArrayDeque<>();
        boolean[] seen = new boolean[w * h];
        for (int i = 0; i < seen.length; i++) { int x = i % w, y = i / w; if (px[i] == 0 || x == 0 || y == 0 || x == w - 1 || y == h - 1) todo.add(i); }
        while (!todo.isEmpty()) {
            int i = todo.poll(), x = i % w, y = i / w;
            if (seen[i] || px[i] != 0 && (Pixels.isInk(px[i]) || isLeaf(px[i]))) continue;
            seen[i] = true;
            if (px[i] != 0) wipe(x, y);
            if (x > 0) todo.add(i - 1);
            if (x < w - 1) todo.add(i + 1);
            if (y > 0) todo.add(i - w);
            if (y < h - 1) todo.add(i + w);
        }
    }
    /** The pot is round. The leaves are the game's own picture, crossed four times, so they look full from every side. */
    private void plant() {
        if (indoors) weed();
        int bottom = last();
        for (int tx = 0; tx < wide; tx++) {
            int left = w, right = -1, widest = 0, pot = bottom;
            for (int y = 0; y < bottom; y++) for (int x = tx * 16; x < tx * 16 + 16; x++) if (drawn(x, y)) { left = Math.min(left, x); right = Math.max(right, x + 1); }
            if (right < 0) continue;
            for (int y = bottom - 1; y >= 0; y--) {
                int leaves = 0, n = 0, a = -1, b = -1;
                for (int x = tx * 16; x < tx * 16 + 16; x++) if (drawn(x, y)) { n++; if (a < 0) a = x; b = x + 1; if (isLeaf(px[y * w + x])) leaves++; }
                if (n == 0 || leaves * 3 >= n) break;
                pot = y;
                widest = Math.max(widest, b - a);
            }
            int half = Math.max(4, widest / 2), cz = Math.max(half, bottom - half), cx = (left + right) / 2;
            if (cz >> 4 != (bottom - 1) >> 4 && (bottom & 15) >= 3) cz = Math.max(cz, (bottom - 1 >> 4) * 16 + 1);
            if (pot < bottom) {
                int[] own = new int[w * h];
                for (int y = pot; y < bottom; y++) {
                    // Floor that shows beside the pot ends at its outline.
                    int a = tx * 16, b = a + 16;
                    while (a < b && !(drawn(a, y) && Pixels.isInk(px[y * w + a]))) a++;
                    while (b > a && !(drawn(b - 1, y) && Pixels.isInk(px[y * w + b - 1]))) b--;
                    for (int x = a; x < b; x++) own[y * w + x] = px[y * w + x];
                }
                part(own, 0, Form.STAND, 0, 0).inflate();
            }
            for (int turn = 0; turn < 4; turn++) for (int lo = bottom - pot; lo < bottom - first(); ) {
                int hi = lo + 1;
                while (hi < bottom - first() && hi % 16 != 0 && (bottom - hi) % 16 != 0) hi++;
                int row = bottom - hi, ty = row >> 4;
                if (tiles[ty * wide + tx] != null) leaf(tiles[ty * wide + tx], tx, cx, cz, lo, hi, row & 15, turn, pot);
                lo = hi;
            }
        }
    }
    private void leaf(int[] tile, int tx, int cx, int cz, int lo, int hi, int row, int turn, int pot) {
        int[] own = tile.clone();
        int[] t = made.computeIfAbsent(java.nio.IntBuffer.wrap(own), k -> own);
        Spot spot = new Spot(tx, cz >> 4, lo >> 4);
        List<int[]> pictures = used.computeIfAbsent(spot, k -> new ArrayList<>());
        int n = 0;
        while (n < pictures.size() && pictures.get(n) != t) n++;
        if (n == pictures.size()) pictures.add(t);
        int oy = (lo >> 4) * 16, z = (cz & 15) * 2, x = (cx - tx * 16) * 2;
        String uv = "\"uv\":[0," + row + ",16," + (row + hi - lo) + "],\"texture\":\"#t" + n + "\"", back = "\"uv\":[16," + row + ",0," + (row + hi - lo) + "],\"texture\":\"#t" + n + "\"";
        if (turn == 2) {
            // This one runs away from the viewer and may reach into the next cell.
            int from = z - x, to = from + 32, cut = Math.min(32, to);
            half(spot, pictures, t, x, (lo - oy) * 2, (hi - oy) * 2, from, cut, 0, (cut - from) / 2, row, row + hi - lo);
            if (to > 32 && spot.z() + 1 < deep) {
                Spot next = new Spot(tx, spot.z() + 1, spot.level());
                half(next, used.computeIfAbsent(next, k -> new ArrayList<>()), t, x, (lo - oy) * 2, (hi - oy) * 2, 0, to - 32, (cut - from) / 2, 16, row, row + hi - lo);
            }
            return;
        }
        String at = "{\"from\":[0," + (lo - oy) * 2 + "," + z + "],\"to\":[32," + (hi - oy) * 2 + "," + z + "],";
        String angle = turn == 0 ? "" : "\"rotation\":{\"origin\":[" + x + ",0," + z + "],\"axis\":\"y\",\"angle\":" + (turn == 1 ? 45 : -45) + "},";
        out.computeIfAbsent(spot, k -> new ArrayList<>()).add(at + angle + "\"shade\":false,\"faces\":{\"south\":{" + uv + "},\"north\":{" + back + "}}}");
    }
    private void half(Spot spot, List<int[]> pictures, int[] t, int x, int y0, int y1, int z0, int z1, int u0, int u1, int v0, int v1) {
        int n = 0;
        while (n < pictures.size() && pictures.get(n) != t) n++;
        if (n == pictures.size()) pictures.add(t);
        out.computeIfAbsent(spot, k -> new ArrayList<>()).add("{\"from\":[" + x + "," + y0 + "," + z0 + "],\"to\":[" + x + "," + y1 + "," + z1 + "],\"shade\":false,\"faces\":{\"west\":{\"uv\":[" + u0 + "," + v0 + "," + u1 + "," + v1
            + "],\"texture\":\"#t" + n + "\"},\"east\":{\"uv\":[" + u1 + "," + v0 + "," + u0 + "," + v1 + "],\"texture\":\"#t" + n + "\"}}}");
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
        finishes(base);
        boolean natural = natural(base);
        if (!natural) trim(base);
        if (!natural && table(base)) return;
        // The solid part, seen from above: which columns of space are filled, all up to the height of the front.
        int f = front;
        boolean[] full = new boolean[w * h];
        // Where the part that fills a spot meets the floor. A counter with two arms has two parts in the same column.
        int[] foot = new int[w * h];
        boolean[] outside = outside();
        int[] gap = new int[w * h], stretched = new int[w], paint = new int[w * h];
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
        // Against the back wall there is no gap behind it.
        if (backed && !free && lift == 0 && !arch && !canopy) for (int x = 0; x < w; x++) {
            int z = wall;
            while (z < h && z < wall + reach && !full[z * w + x]) z++;
            if (z >= h || !full[z * w + x] || z == wall) continue;
            int v = Math.max(first(), z - f), foots = foot[z * w + x];
            // Not the dark edge at the back, but the surface in front of it, with its pattern.
            for (int k = 1; k <= 4; k++) if (drawn(x, v + k) && v + k < foots - f && !Pixels.isInk(px[(v + k) * w + x]) && !line(v + k)) { v += k; break; }
            int n = 1;
            while (n < 6 && v + n < foots - f && drawn(x, v + n) && !Pixels.isInk(px[(v + n) * w + x]) && major(v + n) == major(v)) n++;
            // The line where the picture ends is no longer an edge.
            int end = z;
            while (end < z + 3 && end + 1 < foots && drawn(x, end - f) && (Pixels.isInk(px[(end - f) * w + x]) || line(end - f))) end++;
            if (end == z + 3 || end + 2 >= foots) end = z;
            z = end;
            for (int k = wall; k < z; k++) {
                full[k * w + x] = true;
                foot[k * w + x] = foots;
                gap[k * w + x] = gap[z * w + x];
                int r = (z - 1 - k) % (2 * n);
                if (drawn(x, v)) paint[k * w + x] = k == wall ? ink : common(plainly(px[(v + (r < n ? r : 2 * n - 1 - r)) * w + x]), v + (r < n ? r : 2 * n - 1 - r));
            }
            stretched[x] = z;
        }
        painted(paint, f);
        // Top
        boolean[] done = new boolean[w * h];
        for (int z = 0; z < h; z++) for (int x = 0; x < w; x++) {
            if (!full[z * w + x] || done[z * w + x] || z < stretched[x]) continue;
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
                    if (natural) upright("north", x, x1, z, z, 0, f, foot[z * w + x], x1, x);
                    else side("north", x, x1, z, z, gap[z * w + x], f, x1 == w || !full[z * w + x1], x == 0 || !full[z * w + x - 1]);
                }
            }
            for (int d = -1; d <= 1; d += 2) {
                if (!open(full, x + d, z)) continue;
                if (z % 16 != 0 && full[(z - 1) * w + x] && foot[(z - 1) * w + x] == foot[z * w + x] && open(full, x + d, z - 1)) continue;
                int z1 = z + 1;
                while (z1 % 16 != 0 && z1 < h && full[z1 * w + x] && foot[z1 * w + x] == foot[z * w + x] && open(full, x + d, z1)) z1++;
                boolean start = z == 0 || !full[(z - 1) * w + x], end = z1 == h || !full[z1 * w + x];
                if (natural) {
                    // A rock or a hedge looks the same from the side: its own front, turned around the corner.
                    int len = z1 - z, u = d < 0 ? x : Math.max(0, x + 1 - len);
                    if (u >> 4 != u + len - 1 >> 4 || u + len > w || !drawn(u + len - 1, foot[z * w + x] - 1)) u = Math.max(0, (Math.min(w - 1, x) >> 4) * 16);
                    upright(d < 0 ? "west" : "east", d < 0 ? x : x + 1, d < 0 ? x : x + 1, z, z1, gap[z * w + x], f, foot[z * w + x], u, u + len);
                } else side(d < 0 ? "west" : "east", d < 0 ? x : x + 1, d < 0 ? x : x + 1, z, z1, gap[z * w + x], f, d < 0 ? start : end, d < 0 ? end : start);
            }
        }
    }
    /** The colours of the surface itself; anything else is something on it. */
    private java.util.Set<Integer> pattern = java.util.Set.of();
    private int plainly(int c) { return pattern.isEmpty() || pattern.contains(c) ? c : surface; }
    /** Is this whole row clearly darker than the surface in front of it? */
    private boolean line(int row) {
        return lines.computeIfAbsent(row, r -> {
            long own = 0, next = 0;
            int a = 0, b = 0;
            for (int x = 0; x < w; x++) {
                if (drawn(x, r)) { own += light(px[r * w + x]); a++; }
                if (drawn(x, r + 2)) { next += light(px[(r + 2) * w + x]); b++; }
            }
            return a > 0 && a <= w / 8 && b > w / 2 || a >= 10 && b >= 10 && next / b - own / a > 45;
        });
    }
    private final Map<Integer, Boolean> lines = new java.util.HashMap<>();
    /** A single speck in a row would become a line across the whole top. */
    private int common(int c, int row) {
        int all = 0, own = 0, most = 0, best = major(row);
        for (int x = 0; x < w; x++) if (drawn(x, row)) { all++; if (px[row * w + x] == c) own++; if (px[row * w + x] == best) most++; }
        return all >= 16 && own <= 2 && most * 2 >= all ? best : c;
    }
    /** The most common colour of a row. */
    private int major(int row) {
        return majors.computeIfAbsent(row, r -> {
            Map<Integer, Integer> count = new java.util.TreeMap<>();
            for (int x = 0; x < w; x++) if (drawn(x, r)) count.merge(px[r * w + x], 1, Integer::sum);
            int best = 0;
            for (Map.Entry<Integer, Integer> e : count.entrySet()) if (e.getValue() > count.getOrDefault(best, 0)) best = e.getKey();
            return best;
        });
    }
    private final Map<Integer, Integer> majors = new java.util.HashMap<>();
    /** A level surface made up here, pixel by pixel as seen from above; 0 is open. */
    private void painted(int[] paint, int high) {
        for (int cz = 0; cz < deep; cz++) for (int cx = 0; cx < wide; cx++) {
            int[] own = new int[256];
            int x0 = 16, x1 = 0, z0 = 16, z1 = 0;
            for (int p = 0; p < 256; p++) {
                int x = p & 15, z = p >> 4, c = paint[(cz * 16 + z) * w + cx * 16 + x];
                if (c == 0) continue;
                own[p] = c;
                x0 = Math.min(x0, x); x1 = Math.max(x1, x + 1); z0 = Math.min(z0, z); z1 = Math.max(z1, z + 1);
            }
            if (x1 <= x0) continue;
            int[] t = made.computeIfAbsent(java.nio.IntBuffer.wrap(own), k -> own);
            emit("up", cx * 16 + x0, cx * 16 + x1, high, high, cz * 16 + z0, cz * 16 + z1, cx, cz, high - 1 >> 4, new int[] {x0, z0, x1, z1}, t);
        }
    }
    /** The rounded corners of the outline would make the edge of a top look nibbled. */
    private void trim(int[] base) {
        int l = 0, r = w - 1;
        while (l < w && base[l] < 0) l++;
        while (r >= 0 && base[r] < 0) r--;
        for (int s = 0; s < 2; s++) {
            int from = s == 0 ? l : r, step = s == 0 ? 1 : -1, in = from + 4 * step;
            if (in < 0 || in >= w || r - l < 9 || base[in] < 0) return;
            int top = top(in);
            for (int k = 0; k < 4; k++) {
                int x = from + k * step, y = top(x);
                if (y >= h || y <= top || y - top > 3) continue;
                for (int j = top; j < y; j++) { px[j * w + x] = px[y * w + x]; int[] t = tiles[(j >> 4) * wide + (x >> 4)]; if (t != null) { t = tiles[(j >> 4) * wide + (x >> 4)] = t.clone(); t[(j & 15) * 16 + (x & 15)] = px[y * w + x]; } }
            }
        }
    }
    private int top(int x) { for (int y = 0; y < h; y++) if (drawn(x, y)) return y; return h; }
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
    /** The picture shows the round edge of a rock from above; what stands in the water is as wide there as anywhere. */
    private void spread() {
        int l = w, r = -1;
        for (int y = first(); y < last(); y++) {
            if (left(y) < 0) continue;
            int from = left(y), to = right(y) - 1;
            // It even spreads out a little more towards the water.
            boolean wider = y % 3 == 0 && r >= 0 && from >= l && to <= r;
            l = Math.max(0, Math.min(l - (wider ? 1 : 0), from));
            r = Math.min(w - 1, Math.max(r + (wider ? 1 : 0), to));
            // Past its own end, a row repeats itself backwards.
            for (int x = from - 1; x >= l; x--) px[y * w + x] = px[y * w + Math.min(to, 2 * from - x)];
            for (int x = to + 1; x <= r; x++) px[y * w + x] = px[y * w + Math.max(l, 2 * to - x)];
        }
    }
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
        if (axis > 0) { middle = axis; scale = 1; }
        int[] deep = new int[w * h];
        for (int i = 0; i < deep.length; i++) if (px[i] != 0) deep[i] = Math.max(1, Math.min(Math.min(middle, h - middle), (int) Math.round(half[i] * scale / 1.5) * 3 / 2));
        if (boat) {
            // A sailing boat: a slender hull, and above it sails as thin as cloth.
            int hull = bottom;
            while (hull > first() && right(hull - 1) - left(hull - 1) >= widest * 0.8) hull--;
            for (int i = 0; i < deep.length; i++) if (px[i] != 0) deep[i] = i / w < hull ? 1 : Math.max(2, Math.min(Math.min(middle, h - middle), (int) Math.round(half[i] * 0.42)));
        }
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
    /** Railings and gates: bars with nothing in between. */
    boolean isRailing() {
        int top = first(), bottom = last(), holes = 0, all = 0;
        if (bottom - top < 9 || bottom - top > 18) return false;
        boolean[] outside = outside();
        for (int y = top; y < bottom; y++) for (int x = 0; x < w; x++) { all++; if (!drawn(x, y)) holes++; }
        int bars = 0, runs = 0, y = top + (bottom - top) / 2;
        for (int x = 0; x < w; x++) if (!drawn(x, y)) { runs++; } else if (x > 0 && !drawn(x - 1, y)) bars++;
        return holes * 100 >= all * 22 && bars * 16 >= w && runs >= w * 0.3 && right(bottom - 1) - left(bottom - 1) >= w * 0.8 && right(top + 1) - left(top + 1) >= w * 0.8;
    }
    /** Floor or a rug that shows around a chair ends at its outline. */
    void bare() {
        boolean[] seen = new boolean[w * h];
        java.util.ArrayDeque<Integer> queue = new java.util.ArrayDeque<>();
        List<Integer> gone = new ArrayList<>();
        for (int x = 0; x < w; x++) for (int y = 0; y < h; y++) if ((x == 0 || y == 0 || x == w - 1 || y == h - 1) && !(drawn(x, y) && Pixels.isInk(px[y * w + x]))) { seen[y * w + x] = true; queue.add(y * w + x); }
        while (!queue.isEmpty()) {
            int i = queue.poll(), x = i % w, y = i / w;
            if (px[i] != 0) gone.add(i);
            for (int k = 0; k < 4; k++) {
                int u = x + (k == 0 ? 1 : k == 1 ? -1 : 0), v = y + (k == 2 ? 1 : k == 3 ? -1 : 0), j = v * w + u;
                if (u < 0 || v < 0 || u >= w || v >= h || seen[j] || px[j] != 0 && Pixels.isInk(px[j])) continue;
                seen[j] = true;
                queue.add(j);
            }
        }
        if (gone.size() > Pixels.solid(px) * 0.45) return;
        for (int i : gone) wipe(i % w, i / w);
    }
    /** Stools, bins and pots: round, with a level top that the game draws as an oval. */
    private boolean drum() {
        if (!indoors || !isRound() || chair() != 0) return false;
        int top = first(), bottom = last(), widest = 0, at = top;
        for (int y = top; y < bottom; y++) { int n = right(y) - left(y); if (n > widest) { widest = n; at = y; } }
        for (int y = top; y < bottom; y++) if (right(y) - left(y) >= widest - 1) { at = y; break; }
        int half = Math.max(2, at - top), rim = Math.min(bottom - 4, top + 2 * half);
        if (bottom - at < half * 1.7 || rim <= top + 3 || right(bottom - 1) - left(bottom - 1) < 4) return false;
        int high = bottom - rim, l = left(at), r = right(at), z0 = Math.max(0, Math.min(h - widest, bottom - widest));
        axis = z0 + widest / 2;
        int[] paint = new int[w * h];
        double radius = widest / 2.0;
        for (int z = 0; z < widest; z++) for (int x = l; x < r; x++) {
            double dx = x + 0.5 - (l + r) / 2.0, dz = z + 0.5 - radius;
            if (dx * dx + dz * dz > radius * radius || z0 + z >= h) continue;
            int y = Math.min(rim, top + z * (rim - top + 1) / widest), c = 0;
            for (int d = 0; d < 8 && c == 0; d++) for (int k = -1; k <= 1 && c == 0; k += 2) if (drawn(x + d * k, y) && (dx * dx + dz * dz > (radius - 1.2) * (radius - 1.2) || !Pixels.isInk(px[y * w + x + d * k]))) c = px[y * w + x + d * k];
            paint[(z0 + z) * w + x] = c == 0 ? 0xFF808090 : c;
        }
        int[] own = new int[w * h];
        for (int y = rim; y < bottom; y++) for (int x = 0; x < w; x++) own[y * w + x] = px[y * w + x];
        Thing body = part(own, 0, Form.STAND, 0, 0);
        body.axis = axis;
        body.inflate();
        painted(paint, high);
        return true;
    }
    private int axis;
    boolean indoors;
    /** A seat with a back at its side, drawn with an outline, as opposed to any other shape that is higher on one side. */
    boolean isChair() {
        if ("we".indexOf(chair()) < 0) return false;
        int middle = 0, inked = 0, n = 0, a = 16, b = 0;
        for (int y = 0; y < 16; y++) for (int x = 0; x < 16; x++) if (drawn(x, y)) {
            n++;
            if (Pixels.isInk(px[y * w + x])) inked++;
            if (x > 4 && x < 11 && y > 5 && y < 12) middle++;
            a = Math.min(a, x);
            b = Math.max(b, x + 1);
        }
        int lines = 0;
        for (int y = 6; y < 12; y++) if (left(y) >= 0 && Pixels.isInk(px[y * w + left(y)]) && Pixels.isInk(px[y * w + right(y) - 1])) lines++;
        return middle >= 33 && last() - first() >= 12 && b - a >= 11 && inked * 100 >= n * 14 && inked * 100 <= n * 62 && lines >= 4;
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
        if (isRound() || right(top + size - 2) - left(top + size - 2) < 8) return 0;
        // Seen from the front: a dark line runs across between the back and the seat.
        for (int y = top + 3; y < top + size - 3; y++) if (left(y) >= 0 && right(y) - left(y) >= 9 && ink(left(y), right(y), y)) return 'n';
        return 0;
    }
    /** Four legs, a cushion and a back, in the chair's own colours. */
    /** A round seat on a foot: the picture shows it from above, closed by a dark line, with the foot below that. */
    private boolean mostlyInk(int y) {
        int n = 0, all = 0;
        for (int x = left(y); x < right(y); x++) if (drawn(x, y)) { all++; if (Pixels.isInk(px[y * w + x])) n++; }
        return n >= 5 && n * 4 >= all * 3;
    }
    private boolean roundSeat() {
        int top = first(), bottom = last(), widest = 0, wideAt = top;
        if (w != 16 || h != 16) return false;
        for (int y = top; y < bottom; y++) if (left(y) >= 0 && right(y) - left(y) > widest) { widest = right(y) - left(y); wideAt = y; }
        int split = -1;
        for (int y = wideAt + 2; y < bottom - 1 && split < 0; y++) if (left(y) >= 0 && right(y) - left(y) < widest - 1 && mostlyInk(y)) split = y;
        if (split < 0 || widest < 9 || split - top < 6 || right(top) - left(top) > widest - 3) return false;
        int l = left(wideAt), r = right(wideAt), rim = Math.max(top + 4, split - 2), near = Math.min(3, (r - l) / 4), a = 2, b = 14, c = 5, d = 11, low = 5, high = 8;
        int[] picture = picture(0), wood = Pixels.flat(0xFF4A4A5E);
        int[] side = {l + near, rim, r - near, split};
        // The seat, with its corners cut off, and the foot under it.
        textured(c, d, low, high, a, b, new int[] {l + near, top, r - near, rim}, side, side, side, picture);
        textured(a, c, low, high, 4, 12, new int[] {l, top + 2, l + near, rim - 1}, side, side, side, picture);
        textured(d, b, low, high, 4, 12, new int[] {r - near, top + 2, r, rim - 1}, side, side, side, picture);
        int[] foot = {left(split + 1) + 1, split + 1, Math.max(left(split + 1) + 2, right(split + 1) - 1), Math.max(split + 2, bottom - 1)};
        textured(5, 11, 1, low, 5, 11, foot, foot, foot, foot, picture);
        block(4, 12, 0, 1, 4, 12, wood, wood);
        return true;
    }
    private void seat() {
        char way = chair();
        int[] picture = picture(0);
        int top = first(), bottom = last(), l = 16, r = 0;
        for (int x = 0; x < 16; x++) for (int y = 0; y < 16; y++) if (drawn(x, y)) { l = Math.min(l, x); r = Math.max(r, x + 1); }
        // The columns of the back, and those of the seat beside it.
        int a = l, b = r, s0 = l, s1 = r, edge = top;
        if (way != 'n') {
            int[] tops = new int[16];
            for (int x = 0; x < 16; x++) tops[x] = top(x);
            a = 16; b = 0;
            for (int x = 0; x < 16; x++) if (tops[x] <= top + 1) { a = Math.min(a, x); b = Math.max(b, x + 1); }
            if (way == 'w') { a = l; s0 = b; } else { b = r; s1 = a; }
            edge = 16;
            for (int x = s0; x < s1; x++) edge = Math.min(edge, tops[x]);
        } else for (int y = top + 3; y < bottom - 3; y++) if (left(y) >= 0 && right(y) - left(y) >= 9 && ink(left(y), right(y), y)) { edge = y; break; }
        // Where the seat ends and its front begins, and where the legs begin.
        int split = Math.min(bottom - 3, edge + Math.max(3, (bottom - edge) / 2)), legs = bottom, drop = 14;
        for (int y = edge + 3; y < bottom - 2; y++) { int d = brightness(s0, s1, y - 1) - brightness(s0, s1, y); if (d > drop) { drop = d; split = y; } }
        for (int y = split + 1; y < bottom; y++) { int dark = 0; for (int x = s0; x < s1; x++) if (!drawn(x, y) || Pixels.isInk(px[y * w + x])) dark++; if (dark >= (s1 - s0) * 0.7) { legs = y; break; } }
        int foot = 0xFF4A4A5E, thick = Math.max(2, Math.min(4, legs - split)), stand = Math.max(3, Math.min(5, bottom - legs + 1)), seat = stand + thick, high = way == 'n' ? Math.max(6, Math.min(9, edge - top + 2)) : 8;
        int[] wood = Pixels.flat(foot);
        int[] on = {s0, edge, s1, split}, before = {s0, split, s1, Math.max(split + 1, legs)};
        for (int k = 0; k < 4; k++) { int x = k % 2 == 0 ? 3 : 11, z = k < 2 ? 3 : 11; block(x, x + 2, 0, stand, z, z + 2, wood, wood); }
        textured(2, 14, stand, seat, 2, 14, on, before, before, before, picture);
        if (way == 'n') {
            int[] face = {l, top, r, edge};
            textured(2, 14, seat, seat + high, 2, 5, new int[] {l, top, r, top + 2}, face, face, new int[] {l, top, l + 3, edge}, picture);
        } else {
            int[] end = {a, top, b, split};
            int x0 = way == 'w' ? 2 : 14 - 3, x1 = x0 + 3;
            textured(x0, x1, seat, seat + high, 2, 14, new int[] {a, top, b, top + 2}, end, end, on, picture);
        }
    }
    private int brightness(int from, int to, int y) {
        int n = 0, sum = 0;
        for (int x = from; x < to; x++) if (drawn(x, y) && !Pixels.isInk(px[y * w + x])) { n++; sum += light(px[y * w + x]); }
        return n * 3 < to - from ? 0 : sum / n;
    }
    private void textured(int x0, int x1, int y0, int y1, int z0, int z1, int[] top, int[] south, int[] north, int[] sides, int[] picture) {
        emit("up", x0, x1, y1, y1, z0, z1, 0, 0, 0, top.clone(), picture);
        emit("down", x0, x1, y0, y0, z0, z1, 0, 0, 0, top.clone(), picture);
        emit("south", x0, x1, y0, y1, z1, z1, 0, 0, 0, south.clone(), picture);
        emit("north", x0, x1, y0, y1, z0, z0, 0, 0, 0, north.clone(), picture);
        emit("west", x0, x0, y0, y1, z0, z1, 0, 0, 0, sides.clone(), picture);
        emit("east", x1, x1, y0, y1, z0, z1, 0, 0, 0, sides.clone(), picture);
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
        int bottom = Math.max(ground, last()), z0 = bottom, z1 = z0 + (bottom - last() < 4 ? 6 : 2); // pictures and windows are flat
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

    /** Cuts what was moved wherever a new cell or a new level begins. */
    private void raised(String face, int x0, int x1, int y0, int y1, int z0, int z1, int cx, int[] uv, int[] texture) {
        int cy = (y0 >> 4) * 16 + 16, cz = (z0 >> 4) * 16 + 16;
        if (y1 > cy) {
            int v = uv[1] + (y1 - cy) * (uv[3] - uv[1]) / (y1 - y0);
            raised(face, x0, x1, cy, y1, z0, z1, cx, new int[] {uv[0], uv[1], uv[2], v}, texture);
            raised(face, x0, x1, y0, cy, z0, z1, cx, new int[] {uv[0], v, uv[2], uv[3]}, texture);
            return;
        }
        if (z1 > cz) {
            boolean flat = face.equals("up") || face.equals("down"), turned = face.equals("east") || face.equals("down");
            int from = flat ? uv[1] : uv[0], to = flat ? uv[3] : uv[2], cut = turned ? from + (z1 - cz) * (to - from) / (z1 - z0) : from + (cz - z0) * (to - from) / (z1 - z0);
            int[] near = flat ? new int[] {uv[0], from, uv[2], cut} : new int[] {from, uv[1], cut, uv[3]}, far = flat ? new int[] {uv[0], cut, uv[2], to} : new int[] {cut, uv[1], to, uv[3]};
            raised(face, x0, x1, y0, y1, z0, cz, cx, turned ? far : near, texture);
            raised(face, x0, x1, y0, y1, cz, z1, cx, turned ? near : far, texture);
            return;
        }
        int keep = lift, level = (face.equals("up") ? y1 - 1 : y0) >> 4, cell = (face.equals("south") && z1 > 0 ? z1 - 1 : z0) >> 4;
        lift = 0;
        emit(face, x0, x1, y0, y1, z0, z1, cx, Math.min(deep - 1, cell), Math.max(0, level), uv, texture);
        lift = keep;
    }

    /** One rectangle with a texture of its own. */
    protected void emit(String face, int x0, int x1, int y0, int y1, int z0, int z1, int cx, int cz, int level, int[] uv, int[] texture) {
        if (lift > 0) {
            // Standing on something: higher, and that much further to the front.
            raised(face, x0, x1, y0 + lift, y1 + lift, z0 + shift, z1 + shift, cx, uv, texture);
            return;
        }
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

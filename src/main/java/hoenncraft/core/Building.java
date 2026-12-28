package hoenncraft.core;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;

/**
 * A building, raised from its picture one row of pixels at a time. Going up the picture, a row of wall goes straight
 * up, a row of flat roof goes straight back, and a sloping roof does a bit of both. Seen from the game's own angle the
 * result therefore is the picture again, whatever the building looks like: upper floors, domes and spires included.
 */
final class Building extends Thing {
    /** An upper floor: a strip of wall above part of the roof, between two dark lines. */
    record Floor(int left, int right, int top, int bottom) { }

    /** Rows of pixels at the top that hang over open ground behind the building. */
    private final int overhang;
    private int[] roof;
    /** The last row of roof; everything below is the front wall. -1 when it is all wall. */
    int eave;
    boolean flat, rounded, dome;
    final List<Floor> floors = new ArrayList<>();
    /** The name of the picture without the part that hangs over open ground. */
    final String title;
    /** How high the building stands, in pixels, by z * w + x. */
    private final int[] height;

    /** The shape as the pictures suggest it; a correction may follow. */
    Building(int wide, int deep, int[][] tiles, int overhang) {
        super(wide, deep, tiles);
        this.overhang = overhang;
        this.title = overhang == 0 ? name : name(Arrays.copyOfRange(px, overhang * w, px.length), w);
        this.height = new int[w * h];
        study();
    }

    /** A front wall this many pixels high (0 for all of it), with a flat or a sloping roof. */
    void correct(int front, boolean flat) {
        int bottom = mainRow();
        int before = eave;
        eave = front <= 0 || front >= bottom - first() - 1 ? -1 : bottom - 1 - front;
        if (eave != before) floors.clear();
        this.flat = flat;
    }
    /** An upper floor that is hard to see in the picture. */
    void addFloor(int left, int right, int top, int bottom) { floors.add(new Floor(left, right, top + overhang, bottom + overhang)); }
    /** Where a tile with this name lies in the picture, or null. */
    int[] find(String tile) {
        for (int i = 0; i < tiles.length; i++) if (tiles[i] != null && name(tiles[i], 16).equals(tile)) return new int[] {i % wide * 16, i / wide * 16 - overhang};
        return null;
    }
    int wallHeight() { return eave < 0 ? mainRow() - first() : mainRow() - 1 - eave; }

    /** The row where most of the front meets the ground. A sign or a porch may reach further down. */
    private int mainRow() {
        int[] rows = new int[h + 1];
        for (int x = 0; x < w; x++) for (int y = h - 1; y >= 0; y--) if (drawn(x, y)) { rows[y + 1]++; break; }
        int best = 0;
        for (int y = 1; y <= h; y++) if (rows[y] >= rows[best]) best = y;
        return best == 0 ? h : best;
    }

    /** What stands behind the building shows in the corners of its top tiles; this takes those colours out. */
    static void trim(int[][] parts, int wide, java.util.Set<Integer> behind) {
        if (behind.isEmpty()) return;
        int deep = parts.length / wide, w = wide * 16, h = deep * 16;
        for (int x = 0; x < w; x++) for (int y = 0; y < h; y++) {
            int[] p = parts[(y >> 4) * wide + (x >> 4)];
            int i = (y & 15) * 16 + (x & 15);
            if (p == null || p[i] == 0) continue;
            if (!behind.contains(p[i])) break;
            p[i] = 0;
        }
    }

    /** Cells you can walk into, under the building. */
    private boolean[] openings;
    void open(boolean[] cells) { openings = cells; }
    int openings() { return Arrays.hashCode(openings); }
    private boolean isOpen(int x, int z) { return openings != null && z >= 0 && z < h && openings[(z >> 4) * wide + (x >> 4)]; }
    /** How high the entrance at this column of pixels is, or 0. */
    private int[] gate;

    /** A pyramid: steps this deep and high, around this column, reaching this far to each side. */
    private int stepDeep, stepHigh, centre, spread;
    void steps(int deep, int high, int centre, int spread) {
        rounded = true;
        floors.clear();
        stepDeep = Math.max(2, deep);
        stepHigh = high;
        this.centre = centre;
        this.spread = Math.max(8, spread);
    }

    /** Parts of the picture that were marked by hand: 1 front, 2 flat top, 3 sloping. */
    private byte[] marked;
    void mark(int what, int left, int top, int right, int bottom) {
        if (marked == null) marked = new byte[w * h];
        for (int y = Math.max(0, top + overhang); y < Math.min(h, bottom + overhang); y++) for (int x = Math.max(0, left); x < Math.min(w, right); x++) marked[y * w + x] = (byte) what;
        rounded = false;
    }
    private int mark(int x, int y) { return marked == null ? 0 : marked[y * w + x]; }

    // ---- reading the picture ----

    private record Line(int y, int left, int right) { }

    private List<Line> lines(int top, int bottom) {
        List<Line> found = new ArrayList<>();
        for (int y = top; y < bottom; y++) {
            boolean[] dark = new boolean[w];
            for (int x = 0; x < w; x++) dark[x] = drawn(x, y) && light(px[y * w + x]) < 108;
            for (int x = 1; x < w - 1; x++) if (!dark[x] && dark[x - 1] && dark[x + 1]) dark[x] = true;
            for (int x = 0, start = -1; x <= w; x++) {
                boolean d = x < w && dark[x];
                if (d && start < 0) start = x;
                if (!d && start >= 0) { if (x - start >= 16) found.add(new Line(y, start, x)); start = -1; }
            }
        }
        return found;
    }

    private void study() {
        int top = first(), bottom = mainRow(), left = w, right = 0;
        for (int x = 0; x < w; x++) for (int y = top; y < bottom; y++) if (drawn(x, y)) { left = Math.min(left, x); right = Math.max(right, x + 1); }
        int across = right - left;
        List<Line> lines = lines(top, bottom);
        eave = -2;
        for (int y = bottom - 14; y > top + 3 && eave == -2; y--) {
            int sum = 0;
            for (Line l : lines) if (l.y == y) sum += l.right - l.left;
            if (sum >= across * 0.62) eave = y;
        }
        // Nothing that looks like the edge of a roof: a low building gets one two tiles up, a tall one is all front.
        if (eave == -2) eave = bottom - top <= 36 || bottom - top >= 78 && !narrows(top, bottom) ? -1 : Math.max(top + 2, bottom - 33);
        if (eave < 0) for (int y = bottom - 14; y > top + 10 && eave < 0; y--) {
            int first = common(y);
            boolean plain = first != 0;
            for (int k = 1; k < 9 && plain; k++) plain = common(y - k) == first;
            if (plain) eave = y;
        }
        rounded = isDome();

        if (eave > 0) {
            for (Line low : lines) for (Line high : lines) {
                int gap = low.y - high.y, l = Math.max(low.left, high.left), r = Math.min(low.right, high.right);
                if (gap < 4 || gap > 24 || low.y > eave - 5 || r - l < 24 || r - l < across * 0.38 || r - l > across * 0.93) continue;
                if (r - l < 0.8 * Math.max(low.right - low.left, high.right - high.left)) continue;
                if (floors.stream().anyMatch(f -> f.top < low.y && f.bottom > high.y)) continue;
                if (!standsOut(l, r, high.y + 1, low.y, top)) continue;
                floors.add(new Floor(l, r, high.y + 1, low.y + 1));
            }
            flat = framed(left, right, top) || plainRoof(top);
            if (flat) floors.clear();
        }
    }

    /** The colour that fills nearly the whole row, or 0. */
    private int common(int y) {
        Map<Integer, Integer> count = new java.util.HashMap<>();
        for (int x = 0; x < w; x++) if (drawn(x, y)) count.merge(px[y * w + x], 1, Integer::sum);
        for (Map.Entry<Integer, Integer> e : count.entrySet()) if (e.getValue() >= w * 0.8) return e.getKey();
        return 0;
    }

    /** Does the outline get narrower towards the top, as a dome or a spire does? */
    private boolean narrows(int top, int bottom) {
        int a = 0, b = 0;
        for (int x = 0; x < w; x++) { if (drawn(x, top + 3)) a++; if (drawn(x, bottom - 20)) b++; }
        return a < b * 0.7;
    }

    /** A strip of wall is lighter than the lines around it and differs from the roof it sits in. */
    private boolean standsOut(int l, int r, int y0, int y1, int top) {
        long[] in = new long[4], out = new long[4];
        int dark = 0;
        for (int y = top; y < eave; y++) for (int x = 0; x < w; x++) {
            if (!drawn(x, y)) continue;
            int c = px[y * w + x];
            boolean inside = y >= y0 && y < y1 && x >= l && x < r;
            if (inside && light(c) < 108) dark++;
            if (light(c) < 108) continue;
            long[] sum = inside ? in : out;
            sum[0] += c >> 16 & 255; sum[1] += c >> 8 & 255; sum[2] += c & 255; sum[3]++;
        }
        if (in[3] == 0 || out[3] == 0 || dark > (r - l) * (y1 - y0) * 0.55) return false;
        double d = 0;
        for (int i = 0; i < 3; i++) d += Math.abs((double) in[i] / in[3] - (double) out[i] / out[3]);
        return d > 48;
    }

    /** Cabins and shafts seen from outside: a wall with nothing but one colour behind it. */
    private boolean plainRoof(int top) {
        Map<Integer, Integer> count = new java.util.HashMap<>();
        int n = 0, most = 0;
        for (int y = top; y < eave - 4; y++) for (int x = 0; x < w; x++) if (drawn(x, y)) { n++; most = Math.max(most, count.merge(px[y * w + x], 1, Integer::sum)); }
        return n > 0 && most > n * 0.8;
    }

    /** A flat roof has a raised edge all around, so there is one straight line close to each side and none between. */
    private boolean framed(int left, int right, int top) {
        if (right - left < 40) return false;
        double[] share = new double[w];
        int y0 = top + 2, y1 = Math.max(top + 6, eave - 8);
        for (int x = left; x < right - 1; x++) {
            int n = 0, step = 0;
            for (int y = y0; y < y1; y++) {
                if (!drawn(x, y) || !drawn(x + 1, y)) continue;
                n++;
                if (Math.abs(light(px[y * w + x]) - light(px[y * w + x + 1])) > 22) step++;
            }
            if (n > (y1 - y0) * 0.7) share[x] = (double) step / n;
        }
        double a = 0, b = 0;
        for (int x = left + 2; x < left + 11; x++) a = Math.max(a, share[x]);
        for (int x = right - 12; x < right - 3; x++) b = Math.max(b, share[x]);
        double[] middle = Arrays.copyOfRange(share, left + 14, right - 15);
        Arrays.sort(middle);
        double m = 0;
        for (int i = 1; i <= 4 && i <= middle.length; i++) m += middle[middle.length - i] / 4;
        return a >= 0.9 && b >= 0.9 && m <= 0.5;
    }

    // ---- raising it ----

    /** Where each column of pixels meets the ground, its highest pixel, and the edge of the roof above it. */
    private int[] groundRow, topRow, eaves;
    /** Where most of the front stands. */
    private int base;

    private void measureColumns() {
        groundRow = new int[w];
        topRow = new int[w];
        eaves = new int[w];
        int bottom = last();
        for (int x = 0; x < w; x++) {
            topRow[x] = -1;
            groundRow[x] = -1;
            for (int y = 0; y < h; y++) if (drawn(x, y)) { if (topRow[x] < 0) topRow[x] = y; groundRow[x] = y + 1; }
            eaves[x] = eave;
        }
        base = mainRow();
        gate = new int[w];
        for (int x = 0; x < w; x++) if (groundRow[x] > 0 && groundRow[x] < base && isOpen(x, base - 1)) { gate[x] = base - groundRow[x]; groundRow[x] = base; }
        // The very edge of a roof sticks out over the wall. It gets a wall of its own, so nothing floats.
        for (int x = 0; x < w; x++) if (groundRow[x] > 0 && groundRow[x] < base && groundRow[x] <= Math.max(eave + 3, base - 20) && tiles[(base - 1 >> 4) * wide + (x >> 4)] != null) groundRow[x] = base;
        // A porch that sticks out has its own, lower roof edge.
        if (eave > 0) for (int x = 0; x < w; ) {
            if (groundRow[x] < base + 8) { x++; continue; }
            int end = x;
            while (end < w && groundRow[end] >= base + 8) end++;
            for (int i = x; i < end; i++) eaves[i] = eave + groundRow[i] - base;
            for (Line l : lines(eave + 1, bottom - 20))
                if (Math.min(l.right, end) - Math.max(l.left, x) >= (end - x) * 0.8) for (int i = x; i < end; i++) eaves[i] = l.y;
            x = end;
        }
    }

    private boolean isWall(int x, int y) {
        if (mark(x, y) != 0) return mark(x, y) == 1;
        if (y > eave) return true;
        for (Floor f : floors) if (x >= f.left && x < f.right && y >= f.top && y < f.bottom) return true;
        return false;
    }

    /** For every spot on top: which row of the picture lies there, or -1 for plain roof. */
    private int[] cover;
    /** A stretch of front: its plane, the pixels it covers going up, and the picture row at its top. */
    private record Rise(int z, int from, int to, int row) { }

    Map<Spot, Piece> raise() {
        begin();
        mend();
        measureColumns();
        materials();
        cover = new int[w * h];
        List<List<Rise>> rises = new ArrayList<>();
        plainRows();
        if (rounded) turn(rises);
        else for (int x = 0; x < w; x++) {
            List<Rise> up = new ArrayList<>();
            rises.add(up);
            if (groundRow[x] < 0) continue;
            int ground = groundRow[x], out = ground - base, bevel = out < 0 && out >= -16 ? -out : 0, back = Math.max(0, Math.min(base - 4, backOf(x) + bevel));
            int z = Math.min(ground, base), start = z, tall = 0, slope = 0, lowest = z, under = -1;
            List<Integer> profile = new ArrayList<>();
            for (int y = z - 1; y >= topRow[x]; y--) {
                // Where the front turns the corner it lies further back, and so does the edge of the roof above it.
                if (isWall(x, y) || y > eave - bevel && y <= eave && eave > 0 && mark(x, y) == 0 || z <= back || (mark(x, y) == 3 || !flat && mark(x, y) == 0) && slope++ % 3 == 0) {
                    // Something standing on the roof, such as a mast: it is not as deep as the building.
                    if (mark(x, y) != 1 || z == start) under = -1; else if (under < 0) under = tall;
                    climb(up, z, tall++, y);
                    continue;
                }
                under = -1;
                z--;
                height[z * w + x] = tall;
                cover[z * w + x] = y;
                profile.add(tall);
                lowest = z;
            }
            int left = lowest - back, depth = profile.size();
            if (flat && marked == null && depth > 0 && left > 0) stretch(x, start, back, tall);
            // All front and no roof: a flat top the full depth. Otherwise the back mirrors the front.
            else for (int k = 0; k < left; k++) {
                int at = depth == 0 || flat ? tall : profile.get(Math.max(0, Math.min(depth - 1, (int) ((left - k - 0.5) * depth / left))));
                if (under >= 0 && k >= 14) at = under;
                height[(lowest - 1 - k) * w + x] = Math.max(1, at);
                cover[(lowest - 1 - k) * w + x] = -1;
            }
            if (out > 0) {
                // A porch: its own front and a flat top, as deep as it sticks out.
                int edge = Math.max(topRow[x] - 1, eaves[x]);
                // A tall front that is all wall ends level with the rest of the building.
                if (eave < 0) edge = Math.max(edge, topRow[x] + out - 1);
                tall = 0;
                for (int y = ground - 1; y > edge; y--) climb(up, ground, tall++, y);
                for (z = ground - 1; z >= base; z--) {
                    height[z * w + x] = Math.max(1, tall);
                    cover[z * w + x] = eave > 0 && z - tall >= topRow[x] ? z - tall : -1;
                }
            }
        }
        if (!rounded) even();
        clear();
        windows();
        gates();
        tops();
        fronts(rises);
        sides();
        return finish();
    }

    private boolean mended;
    /** A tree in front of a corner of the roof leaves a hole in the picture. The other end of the same roof fills it. */
    private void mend() {
        if (mended || marked != null) return;
        mended = true;
        int roofRows = Math.max(0, eave) / 16;
        for (int ty = 0; ty < roofRows; ty++) for (int tx = 0; tx < wide; tx++) {
            int i = ty * wide + tx, o = ty * wide + wide - 1 - tx, below = i + wide, other = o + wide;
            if (tiles[i] != null && Pixels.solid(tiles[i]) > 0 || o == i || tiles[o] == null || Pixels.solid(tiles[o]) < 60 || tiles[below] == null || tiles[other] == null) continue;
            int same = 0;
            for (int p = 0; p < 256; p++) if (Math.abs(light(tiles[below][p]) - light(tiles[other][p / 16 * 16 + 15 - p % 16])) < 30) same++;
            // The roof has to carry on up there: its first row is no edge.
            int inked = 0;
            for (int p = 0; p < 16; p++) if (tiles[below][p] == 0 || Pixels.isInk(tiles[below][p])) inked++;
            if (same < 150 || inked > 10) continue;
            int[] made = new int[256];
            for (int p = 0; p < 256; p++) made[p] = tiles[o][p / 16 * 16 + 15 - p % 16];
            put(i, made);
        }
        // And where the roof just goes on below, so does it above.
        for (int d = -1; d <= 1; d += 2) for (int ty = 0; ty < roofRows; ty++) for (int k = 1; k < wide; k++) {
            int tx = d > 0 ? k : wide - 1 - k, i = ty * wide + tx, o = i - d;
            if (tiles[i] != null && Pixels.solid(tiles[i]) > 0 || tiles[o] == null || Pixels.solid(tiles[o]) < 200 || tiles[i + wide] == null || !Arrays.equals(tiles[i + wide], tiles[o + wide])) continue;
            put(i, tiles[o].clone());
        }
    }
    private void put(int i, int[] made) {
            int tx = i % wide, ty = i / wide;
            tiles[i] = made;
            for (int p = 0; p < 256; p++) px[(ty * 16 + p / 16) * w + tx * 16 + p % 16] = made[p];
    }
    /** The back of a roof is made up, column by column. Here a column that came out higher or lower than those beside it falls in line. */
    private void even() {
        for (int z = 0; z < h; z++) {
            int[] was = Arrays.copyOfRange(height, z * w, z * w + w);
            for (int x = 0; x < w; x++) {
                if (was[x] == 0 || cover[z * w + x] >= 0) continue;
                int r = 0;
                while (r < 6 && x - r - 1 >= 0 && x + r + 1 < w && was[x - r - 1] > 0 && was[x + r + 1] > 0 && cover[z * w + x - r - 1] < 0 && cover[z * w + x + r + 1] < 0) r++;
                if (r < 2) continue;
                int[] near = Arrays.copyOfRange(was, x - r, x + r + 1);
                int n = near.length;
                Arrays.sort(near);
                if (Math.abs(near[n / 2] - was[x]) <= 8) height[z * w + x] = near[n / 2];
            }
        }
    }

    /** Left edge of the building in a row of the picture, going by its dark outline, or -1. Cliffs behind it have none. */
    private int edgeLeft(int y) { for (int x = 0; x < w; x++) if (Pixels.isInk(px[y * w + x])) return x; return -1; }
    private int edgeRight(int y) { for (int x = w - 1; x >= 0; x--) if (Pixels.isInk(px[y * w + x])) return x + 1; return -1; }

    /** A tower with a spire or a round hut: the outline runs to a point, smoothly and the same on both sides. */
    private boolean isDome() {
        int top = first(), bottom = last(), before = -1, uneven = 0, rows = 0, narrowest = w;
        if (w < 40 || w > 100 || bottom - top < 40) return false;
        for (int y = bottom - 24; y >= top; y--) {
            int a = edgeLeft(y), b = edgeRight(y);
            if (a < 0) break;
            rows++;
            if (Math.abs(a - (w - b)) > 5) uneven++;
            if (before >= 0 && a - before > 9) return false;
            before = a;
            narrowest = Math.min(narrowest, b - a);
        }
        return rows > 10 && uneven <= rows / 8 && narrowest <= w * 0.35;
    }

    /**
     * Round buildings are turned around their middle. The outline is what you see at the depth of the middle, so a row
     * that is r wide to each side says how high the building is at that distance from the middle.
     */
    private void turn(List<List<Rise>> rises) {
        double reach = stepDeep > 0 ? spread : w / 2.0, deep = Math.min(reach, (base - overhang) / 2.0), middle = base - deep, r = reach;
        double[] high = new double[(int) reach + 2];
        int top = first();
        // The doors need something upright to stand in.
        Arrays.fill(high, Math.min(dome ? 12 : 28, middle));
        for (int y = base - 24; y >= top; y--) {
            int a = edgeLeft(y), b = edgeRight(y);
            if (a >= 0) r = Math.min(r, Math.max(1, (b - a) / 2.0));
            if (r < 3) break;
            for (int d = 0; d <= r; d++) high[d] = Math.max(high[d], middle - y);
        }
        for (int z = overhang; z < base; z++) for (int x = 0; x < w; x++) {
            if (tiles[(z >> 4) * wide + (x >> 4)] == null) continue;
            double dx = Math.abs(x + 0.5 - (stepDeep > 0 ? centre : reach)), dz = Math.abs(z + 0.5 - middle) * reach / deep, d = Math.max(Math.max(dx, dz), stepDeep > 0 ? 0 : (dx + dz) / 1.4142);
            if (d > reach) continue;
            int t = (int) high[(int) d];
            if (stepDeep > 0) t = stepHigh * (1 + (int) ((reach - d) / stepDeep));
            if (dome && dx < 17 && z > middle) t = Math.max(t, 28);
            height[z * w + x] = t;
            int seen = z + 0.5 < middle ? (int) (2 * middle) - 1 - z : z;
            cover[z * w + x] = seen - t >= top ? seen - t : top;
        }
        for (int x = 0; x < w; x++) {
            List<Rise> up = new ArrayList<>();
            rises.add(up);
            for (int z = (int) middle; z < base; z++) {
                int t = height[z * w + x], before = z + 1 < h ? height[(z + 1) * w + x] : 0;
                if (t > before) up.add(new Rise(z + 1, before, t, Math.max(0, z + 1 - t)));
            }
        }
    }

    /** Buildings end where their last tile does; behind that is somebody else's ground. */
    private int backOf(int x) {
        for (int row = overhang >> 4; row < deep; row++) if (tiles[row * wide + (x >> 4)] != null) return row * 16;
        return overhang;
    }
    /** Nothing stands on tiles that are not part of the building. */
    private void clear() {
        for (int z = 0; z < h; z++) for (int x = 0; x < w; x++) if (z < overhang || tiles[(z >> 4) * wide + (x >> 4)] == null && !isOpen(x, z)) height[z * w + x] = 0;
    }

    private static void climb(List<Rise> up, int z, int t, int y) {
        Rise last = up.isEmpty() ? null : up.get(up.size() - 1);
        if (last != null && last.z == z && last.to == t && last.row == y + 1) up.set(up.size() - 1, new Rise(z, last.from, t + 1, y));
        else up.add(new Rise(z, t, t + 1, y));
    }

    /** Rows of a flat roof that can be repeated without showing: no edges or lines in them. */
    private int plainFrom, plainRows;
    private void plainRows() {
        if (!flat || eave < 0) return;
        int top = first(), n = Math.max(1, eave - top);
        // Compared in five strips, so something standing on one side of the roof is noticed too.
        double[][] mean = new double[5][h];
        for (int y = top; y < eave; y++) for (int k = 0; k < 5; k++) {
            int count = 0;
            for (int x = w / 10 + w * k * 4 / 25; x < w / 10 + w * (k + 1) * 4 / 25; x++) if (drawn(x, y)) { mean[k][y] += light(px[y * w + x]); count++; }
            mean[k][y] /= Math.max(1, count);
        }
        for (int size : new int[] {16, 8, 4, 2, 1}) {
            if (size > n) continue;
            double best = 1e9;
            for (int y = top; y + size <= eave; y++) {
                double off = 0;
                for (int k = 0; k < 5; k++) {
                    double sum = 0, wrong = 0;
                    for (int i = 0; i < size; i++) sum += mean[k][y + i] / size;
                    for (int i = 0; i < size; i++) wrong = Math.max(wrong, Math.abs(mean[k][y + i] - sum));
                    off = Math.max(off, wrong + (sum < 110 ? 50 : 0));
                }
                off += Math.abs(y + size / 2 - (top + eave) / 2) / 50.0;
                if (off < best) { best = off; plainFrom = y; }
            }
            plainRows = size;
            if (best < 14 || size == 1) return;
        }
    }

    /** Makes a flat roof reach the back: the far edge moves there and the middle carries on. */
    private void stretch(int x, int front, int back, int tall) {
        for (int z = front - 1; z >= back; z--) {
            int y = z - tall;
            boolean far = z - back < plainFrom - topRow[x];
            height[z * w + x] = tall;
            int dark = 0;
            if (!far && y < plainFrom) for (int a = x & ~15; a < (x | 15) + 1; a++) for (int b = plainFrom; b < plainFrom + plainRows; b++) if (light(px[b * w + a]) < 125) dark++;
            if (dark * 10 > plainRows * 16 * 4) { cover[z * w + x] = -1; continue; } // something stands there
            cover[z * w + x] = far ? topRow[x] + z - back : y >= plainFrom && y <= eave ? y : plainFrom + Math.floorMod(y - plainFrom, plainRows);
        }
    }

    // ---- the sides ----

    private int[] strip;
    private int band;
    private final Map<Integer, int[]> layers = new java.util.HashMap<>();

    /**
     * Side walls continue the front: the plainest stretch of it, eight pixels wide, carries on around the building
     * with its skirting and trims at the same height.
     */
    private void materials() {
        int top = Math.max(0, Math.min(base - 8, Math.max(first(), eave + 1))), rows = base - top;
        double[] score = new double[w / 8];
        List<Map<Integer, Integer>> common = new ArrayList<>();
        for (int y = top; y < base; y++) {
            Map<Integer, Integer> count = new java.util.HashMap<>();
            for (int x = 0; x < w; x++) if (drawn(x, y)) count.merge(px[y * w + x], 1, Integer::sum);
            common.add(count);
        }
        int best = 0;
        double usual = 0;
        for (int y = top; y < base; y++) for (int x = 0; x < w; x++) usual += light(px[y * w + x]) / (double) (w * Math.max(1, rows));
        // Nor is it what the shadow in a doorway is made of, however much of the front that takes.
        int[] lights = new int[w * Math.max(0, rows)];
        for (int i = 0; i < lights.length; i++) lights[i] = light(px[top * w + i]);
        Arrays.sort(lights);
        if (lights.length > 0) usual = Math.max(usual, lights[lights.length * 4 / 5] * 0.72);
        for (int s = 0; s < score.length; s++) {
            double bright = 0;
            for (int y = top; y < base; y++) for (int x = s * 8; x < s * 8 + 8; x++) {
                int c = px[y * w + x];
                bright += light(c) / (8.0 * Math.max(1, rows));
                boolean glass = (c & 255) > (c >> 16 & 255) + 60;
                score[s] += c == 0 ? -1 : (double) common.get(y - top).get(c) / w - (glass ? 0.12 : 0) - (Pixels.isInk(c) && y > top + 3 && y < base - 3 ? 0.25 : 0);
            }
            // Dark pillars and doorways are not what a wall is made of.
            if (bright < usual * 0.85) score[s] -= rows;
            if (score[s] > score[best]) best = s;
        }
        strip = new int[rows * 8];
        for (int y = 0; y < rows; y++) for (int x = 0; x < 8; x++) strip[y * 8 + x] = px[(top + y) * w + best * 8 + x];
        // Half a window or half a door is no wall: then the cleanest single column of the front stands for all of it.
        int cut = 0;
        for (int y = 0; y < rows; y++) {
            int dark = 0, glass = 0;
            for (int x = 0; x < 8; x++) { if (Pixels.isInk(strip[y * 8 + x])) dark++; if (isGlass(strip[y * 8 + x])) glass++; }
            if (glass > 0 || dark > 0 && dark < 8) cut++;
        }
        if (cut > 3) {
            int clean = -1;
            double most = -1e9, share = 0;
            double[] shares = new double[w];
            for (int x = 0; x < w; x++) {
                for (int y = 0; y < rows; y++) shares[x] += common.get(y).getOrDefault(px[(top + y) * w + x], 0) / (double) (w * rows);
                share = Math.max(share, shares[x]);
            }
            for (int x = 0; x < w; x++) {
                double sum = 0, bright = 0;
                for (int y = 0; y < rows; y++) {
                    int c = px[(top + y) * w + x], before = y == 0 ? c : px[(top + y - 1) * w + x];
                    sum += c == 0 ? -5 : 1.8 * common.get(y).get(c) / w - (isGlass(c) ? 0.8 : 0) - (Pixels.isInk(c) && y > 3 && y < rows - 3 ? 1.5 : 0) - (c != before && y > 3 && y < rows - 3 ? 0.4 : 0);
                    bright += light(c) / (double) rows;
                }
                if (bright < usual * 0.85 || shares[x] < share * 0.5) sum -= rows;
                if (sum > most) { most = sum; clean = x; }
            }
            for (int y = 0; y < rows; y++) Arrays.fill(strip, y * 8, y * 8 + 8, px[(top + y) * w + clean]);
        }
        window(top, rows);
        // Above the front, on gables, the plainest eight rows of it repeat.
        band = Math.max(0, rows / 2 - 4);
        double least = 1e9;
        for (int y = 2; y + 8 <= rows - 2; y++) {
            double sum = Math.abs(y + 4 - rows / 2.0) / 40;
            long mean = 0;
            for (int i = 0; i < 64; i++) mean += light(strip[y * 8 + i]);
            for (int i = 0; i < 64; i++) sum += Math.abs(light(strip[y * 8 + i]) - mean / 64.0) / 64 + (Pixels.isInk(strip[y * 8 + i]) ? 1 : 0);
            if (sum < least) { least = sum; band = y; }
        }
        if (eave > 0) {
            List<int[]> over = new ArrayList<>();
            for (int t = 0; t < tiles.length; t++) if (tiles[t] != null && t / wide * 16 + 12 <= eave) over.add(tiles[t]);
            // Rock or leaves in the corners are not what the roof is made of; right above the front there are none.
            java.util.Set<Integer> middle = new java.util.HashSet<>();
            int lowest = 0;
            for (int t = 0; t < tiles.length; t++) if (over.contains(tiles[t])) lowest = t / wide;
            for (int t = 0; t < tiles.length; t++) if (over.contains(tiles[t]) && t / wide == lowest && t % wide >= wide / 4 && t % wide < wide - wide / 4) for (int c : tiles[t]) middle.add(c);
            List<int[]> own = new ArrayList<>();
            for (int[] tile : over) {
                int n = 0, in = 0;
                for (int c : tile) if (c != 0) { n++; if (middle.contains(c)) in++; }
                if (in >= n * 0.75) own.add(tile);
            }
            if (!own.isEmpty()) over = own;
            for (int t = 0; over.isEmpty() && t < tiles.length; t++) if (tiles[t] != null) over.add(tiles[t]);
            roof = Pixels.repeat(Pixels.material(over));
        } else {
            long[] sum = new long[4];
            for (int c : strip) if (c != 0 && !Pixels.isInk(c)) { sum[0] += c >> 16 & 255; sum[1] += c >> 8 & 255; sum[2] += c & 255; sum[3]++; }
            long n = Math.max(1, sum[3]) * 10;
            roof = Pixels.flat((int) (sum[0] * 8 / n) << 16 | (int) (sum[1] * 8 / n) << 8 | (int) (sum[2] * 8 / n));
        }
    }
    private static boolean isGlass(int c) { return (c & 255) > (c >> 16 & 255) + 60; }

    /** A whole window of the front, sixteen wide and as high as the wall, or null; and its highest row above the ground. */
    private int[] window;
    private int windowTop;
    private boolean[] westGlass, eastGlass, northGlass;

    /** Looks for a window that is complete, with wall below it, and for the places around the building where it can go too. */
    private void window(int top, int rows) {
        window = null;
        java.util.Set<Integer> wall = new java.util.HashSet<>(List.of(0));
        for (int c : strip) if (!Pixels.isInk(c)) wall.add(c);
        int[] best = null;
        // Where a window touches the door frame, only the edges of its tiles keep them apart.
        for (int within = 0; within < 2 && best == null; within++) {
        boolean[] seen = new boolean[rows * w];
        for (int at = 0; at < rows * w; at++) {
            if (seen[at] || wall.contains(px[top * w + at])) continue;
            int x0 = at % w, x1 = x0, y0 = at / w, y1 = y0, blue = 0, red = 0, n = 0;
            java.util.ArrayDeque<Integer> todo = new java.util.ArrayDeque<>(List.of(at));
            seen[at] = true;
            while (!todo.isEmpty()) {
                int p = todo.poll(), x = p % w, y = p / w, c = px[top * w + p];
                n++;
                if ((c & 255) > (c >> 16 & 255) + 8 && !Pixels.isInk(c)) blue++;
                if ((c >> 16 & 255) > (c >> 8 & 255) + 100 && (c >> 16 & 255) > (c & 255) + 100) red++;
                x0 = Math.min(x0, x); x1 = Math.max(x1, x); y0 = Math.min(y0, y); y1 = Math.max(y1, y);
                for (int b = Math.max(0, y - 1); b <= Math.min(rows - 1, y + 1); b++) for (int a = Math.max(0, x - 1); a <= Math.min(w - 1, x + 1); a++)
                    if (!seen[b * w + a] && (within == 0 || a >> 4 == x >> 4) && !wall.contains(px[(top + b) * w + a])) { seen[b * w + a] = true; todo.add(b * w + a); }
            }
            int across = x1 - x0 + 1, high = y1 - y0 + 1;
            if (across < 8 || across > 16 || high < 8 || high > 22 || y0 < 1 || y1 > rows - 6 || n < across * high * 0.7 || blue < n * 0.25 || red > n * 0.08) continue;
            if (best == null || across * high > (best[1] - best[0] + 1) * (best[3] - best[2] + 1)) best = new int[] {x0, x1, y0, y1};
        }
        }
        if (best == null) return;
        window = new int[rows * 16];
        for (int y = 0; y < rows; y++) for (int x = 0; x < 16; x++) window[y * 16 + x] = strip[y * 8 + (x & 7)];
        int from = (16 - (best[1] - best[0] + 1)) / 2;
        for (int y = best[2]; y <= best[3]; y++) for (int x = best[0]; x <= best[1]; x++) if (px[(top + y) * w + x] != 0) window[y * 16 + from + x - best[0]] = px[(top + y) * w + x];
        windowTop = rows - best[2];
    }
    /** The places around the building where a window can go. */
    private void windows() {
        westGlass = new boolean[h / 16];
        eastGlass = new boolean[h / 16];
        northGlass = new boolean[wide];
        for (int k = 0; window != null && k < 3; k++) {
            int cells = k == 2 ? wide : h / 16;
            boolean[] fits = new boolean[cells];
            int first = cells, last = -1;
            for (int c = 0; c < cells; c++) {
                int edge = -1;
                fits[c] = true;
                for (int q = 0; q < 16; q++) {
                    int e = outermost(k, c * 16 + q);
                    if (e >= 0) { first = Math.min(first, c); last = c; }
                    int tall = e < 0 ? 0 : k == 2 ? height[e * w + c * 16 + q] : height[(c * 16 + q) * w + e];
                    if (e < 0 || q > 0 && e != edge || tall < windowTop + 1) fits[c] = false;
                    edge = e;
                }
            }
            int n = last - first + 1;
            for (int c = first; c <= last; c++) {
                int near = Math.min(c - first, last - c);
                (k == 0 ? westGlass : k == 1 ? eastGlass : northGlass)[c] = fits[c] && near > 0 && (n <= 4 || near % 2 == 1);
            }
        }
    }
    /** The outermost part of the building seen from the west (0), the east (1) or the north (2), or -1. */
    private int outermost(int side, int at) {
        if (side == 2) { for (int z = 0; z < h; z++) if (height[z * w + at] > 0) return z; }
        else for (int x = 0; x < w; x++) { int a = side == 0 ? x : w - 1 - x; if (height[at * w + a] > 0) return a; }
        return -1;
    }
    private boolean glazed(String face, int x0, int x1, int z0, int cx, int cz) {
        if (window == null) return false;
        return switch (face) {
            case "north" -> northGlass[cx] && outermost(2, x0) == z0;
            case "west" -> westGlass[cz] && outermost(0, z0) == x0;
            case "east" -> eastGlass[cz] && outermost(1, z0) == x1 - 1;
            default -> false;
        };
    }

    /** Sixteen rows of side wall, counted in steps of sixteen from the ground. */
    private int[] layer(int level) { return layer(level, false); }
    private int[] layer(int level, boolean glazed) {
        if (glazed) {
            int rows = strip.length / 8;
            int[] out = layer(level).clone();
            for (int v = 0; v < 16; v++) { int y = rows - 1 - (level * 16 + 15 - v); if (y >= 1) System.arraycopy(window, y * 16, out, v * 16, 16); }
            return Pixels.fill(out);
        }
        return layers.computeIfAbsent(level, l -> {
            int rows = strip.length / 8;
            int[] out = new int[256];
            for (int v = 0; v < 16; v++) {
                int t = l * 16 + 15 - v, y = rows - 1 - t;
                if (y < 1) y = Math.min(rows - 1, band + Math.floorMod(-t, 8));
                for (int u = 0; u < 16; u++) out[v * 16 + u] = strip[y * 8 + (u & 7)];
            }
            return Pixels.fill(out);
        });
    }

    /** How many blocks (8 pixels each) are filled at a block of this building. */
    int blocks(int bx, int bz) {
        int most = 0;
        for (int z = bz * 8; z < bz * 8 + 8; z += 3) for (int x = bx * 8; x < bx * 8 + 8; x += 3) if (z < h && x < w) most = Math.max(most, height[z * w + x]);
        return (most + 6) / 8;
    }

    private void tops() {
        boolean[] done = new boolean[w * h];
        for (int z = 0; z < h; z++) for (int x = 0; x < w; x++) {
            int i = z * w + x, t = height[i], c = cover[i];
            if (t == 0 || done[i]) continue;
            int x1 = x + 1, z1 = z + 1;
            while (x1 < w && x1 % 16 != 0 && height[z * w + x1] == t && cover[z * w + x1] == c && !done[z * w + x1]) x1++;
            grow:
            for (; z1 < h && z1 % 16 != 0 && (c < 0 || (c + z1 - z) % 16 != 0); z1++)
                for (int a = x; a < x1; a++) if (height[z1 * w + a] != t || cover[z1 * w + a] != (c < 0 ? -1 : c + z1 - z) || done[z1 * w + a]) break grow;
            for (int b = z; b < z1; b++) Arrays.fill(done, b * w + x, b * w + x1, true);
            if (c >= 0 && tiles[(c >> 4) * wide + (x >> 4)] != null) quad("up", x, x1, t, t, z, z1, x, c, x1, c + z1 - z);
            else emit("up", x, x1, t, t, z, z1, x >> 4, z >> 4, t - 1 >> 4, new int[] {x & 15, z & 15, (x1 - 1 & 15) + 1, (z1 - 1 & 15) + 1}, roof);
        }
    }

    private void fronts(List<List<Rise>> rises) {
        for (int x = 0; x < w; x++) for (Rise r : rises.get(x)) {
            if (x % 16 != 0 && rises.get(x - 1).contains(r) && gate[x - 1] == gate[x]) continue;
            int x1 = x + 1;
            while (x1 < w && x1 % 16 != 0 && rises.get(x1).contains(r) && gate[x1] == gate[x]) x1++;
            for (int t = r.z == base ? Math.max(r.from, gate[x]) : r.from; t < r.to; ) {
                int y = r.row + r.to - 1 - t, end = t + 1;
                while (end < r.to && end % 16 != 0 && (r.row + r.to - end) % 16 != 0) end++;
                int low = r.row + r.to - end;
                if (tiles[(y >> 4) * wide + (x >> 4)] != null) quad("south", x, x1, t, end, r.z, r.z, x, low, x1, y + 1);
                else material("south", x, x1, t, end, r.z, r.z, null);
                t = end;
            }
        }
    }

    /** The inside of an entrance: its back, its two sides and its ceiling. */
    private void gates() {
        for (int x = 0; x < w; x++) {
            if (gate[x] == 0) continue;
            int back = base - 1;
            while (back >= 0 && isOpen(x, back)) back--;
            back++;
            int x1 = x + 1;
            while (x1 < w && x1 % 16 != 0 && gate[x1] == gate[x]) x1++;
            if (x % 16 == 0 || gate[x - 1] != gate[x]) {
                stack("south", x, x1, 0, gate[x], back, back, null);
                for (int z = back; z < base; z = (z / 16 + 1) * 16)
                    emit("down", x, x1, gate[x], gate[x], z, Math.min(base, (z / 16 + 1) * 16), x >> 4, z >> 4, gate[x] >> 4, new int[] {0, 0, 16, 16}, shade());
            }
            for (int d = -1; d <= 1; d += 2) {
                int beside = x + d < 0 || x + d >= w ? 0 : gate[x + d];
                if (beside >= gate[x]) continue;
                for (int z = back; z < base; z = (z / 16 + 1) * 16)
                    stack(d < 0 ? "east" : "west", d < 0 ? x : x + 1, d < 0 ? x : x + 1, beside, gate[x], z, Math.min(base, (z / 16 + 1) * 16), null);
            }
        }
    }
    private int[] shade;
    private int[] shade() { return shade == null ? shade = Pixels.flat(0x4A4A5A) : shade; }

    /** Everything the game never shows: left, right, back, and the sides of upper floors. */
    private void sides() {
        for (int z = 0; z < h; z++) for (int x = 0; x < w; x++) {
            int t = height[z * w + x];
            if (t == 0) continue;
            for (int d = -1; d <= 1; d += 2) {
                int beside = x + d < 0 || x + d >= w ? 0 : height[z * w + x + d];
                if (beside >= t) continue;
                if (z % 16 != 0 && height[(z - 1) * w + x] == t && (x + d < 0 || x + d >= w ? 0 : height[(z - 1) * w + x + d]) == beside) continue;
                int z1 = z + 1;
                while (z1 < h && z1 % 16 != 0 && height[z1 * w + x] == t && (x + d < 0 || x + d >= w ? 0 : height[z1 * w + x + d]) == beside) z1++;
                stack(d < 0 ? "west" : "east", d < 0 ? x : x + 1, d < 0 ? x : x + 1, beside, t, z, z1, beside > 0 && (t - beside < 4 || beside >= wallHeight() && marked == null && floors.isEmpty()) ? roof : null);
            }
            int behind = z == 0 ? 0 : height[(z - 1) * w + x];
            if (behind < t) run("north", x, z, t, behind, z);
            int before = z + 1 == h ? 0 : height[(z + 1) * w + x];
            // The back slope is lower towards the back, so its steps face north; only odd shapes need a south side here.
            if (before < t && cover[z * w + x] < 0 && before > 0) run("south", x, z, t, before, z + 1);
        }
    }
    private void run(String face, int x, int z, int t, int low, int at) {
        int step = face.equals("north") ? -1 : 1;
        if (x % 16 != 0 && height[z * w + x - 1] == t && near(x - 1, z + step) == low) return;
        int x1 = x + 1;
        while (x1 < w && x1 % 16 != 0 && height[z * w + x1] == t && near(x1, z + step) == low) x1++;
        stack(face, x, x1, low, t, at, at, low > 0 && t - low < 4 ? roof : null);
    }
    private int near(int x, int z) { return z < 0 || z >= h ? 0 : height[z * w + x]; }

    private void stack(String face, int x0, int x1, int low, int high, int z0, int z1, int[] texture) {
        for (int t = low; t < high; ) {
            int end = Math.min(high, (t / 16 + 1) * 16);
            material(face, x0, x1, t, end, z0, z1, texture);
            t = end;
        }
    }

    /** @param texture null for the building's own wall */
    private void material(String face, int x0, int x1, int y0, int y1, int z0, int z1, int[] texture) {
        boolean along = x1 > x0;
        int a = along ? x0 : z0, b = along ? x1 : z1, v1 = 16 - (y0 & 15);
        int cx = (face.equals("east") ? x1 - 1 : x0) >> 4, cz = (face.equals("south") ? z1 - 1 : z0) >> 4;
        emit(face, x0, x1, y0, y1, z0, z1, cx, cz, y0 >> 4, new int[] {a & 15, v1 - (y1 - y0), (b - 1 & 15) + 1, v1}, texture == null ? layer(y0 >> 4, glazed(face, x0, x1, z0, cx, cz)) : texture);
    }
}

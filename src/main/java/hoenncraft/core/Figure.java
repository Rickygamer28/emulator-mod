package hoenncraft.core;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 * A person or thing from the game as a little 3D model. The game has a picture of everybody from the front, the back
 * and the side; carving a block with the front and the side picture leaves the figure itself, coloured from all four sides.
 */
public final class Figure {
    /** A coloured rectangle, in pixels of the picture; x to the east, y up, z to the south, facing south. */
    public record Quad(char face, float x0, float y0, float z0, float x1, float y1, float z1, int rgb) { }

    /** Standing still, and the two steps. */
    public final List<List<Quad>> poses = new ArrayList<>();
    public final int wide, high;
    /** Balls, rocks and boats look the same whichever way they point. */
    public final boolean thing;

    private record Shot(int[] px, boolean flip) { }
    private final Rom rom;
    private final int info, palette;

    private Figure(Book book, int info) {
        this.rom = book.rom;
        this.info = info;
        wide = Math.max(8, Math.min(64, rom.s16(info + 8)));
        high = Math.max(8, Math.min(64, rom.s16(info + 10)));
        thing = (rom.u8(info + 12) & 0x40) != 0;
        palette = book.palette(rom.u16(info + 2));
        if (palette < 0) return;
        if (thing) { poses.add(mesh(round(inner(picture(0))))); return; }
        Shot[][] all = new Shot[4][3]; // south, north, west and east; still and two steps
        for (int d = 0; d < 4; d++) {
            int[] still = frames(d, 1), walk = frames(4 + d, 4);
            all[d][0] = shot(still.length > 0 ? still[0] : d < 3 ? d : -3); // the right side is often the left one mirrored
            all[d][1] = walk.length > 0 ? shot(walk[0]) : all[d][0];
            all[d][2] = walk.length > 2 ? shot(walk[2]) : all[d][1];
        }
        if (wide == 16 && person(all[0][0], all[1][0], all[2][0], all[3][0])) return;
        parts.clear();
        for (int p = 0; p < 3; p++) poses.add(mesh(carve(soft(all[0][p]), soft(all[1][p]), soft(all[2][p]), soft(all[3][p]))));
    }

    /** Its pictures from the front, the back and the left, side by side. */
    int[] sides() {
        int[] out = new int[wide * 3 * high];
        for (int d = 0; d < 3; d++) {
            int[] still = thing ? new int[0] : frames(d, 1), px = picture(still.length > 0 ? Math.abs(still[0]) : thing ? 0 : d);
            for (int y = 0; y < high; y++) System.arraycopy(px, y * wide, out, y * wide * 3 + d * wide, wide);
        }
        return out;
    }

    public static Figure of(Book book, int id) {
        int info = book.figure(id);
        if (info < 0) return null;
        Figure f = new Figure(book, info);
        return f.poses.isEmpty() && f.parts.isEmpty() ? null : f;
    }

    /** The picture numbers of one of the game's animations; mirrored ones are negative, minus one. */
    private int[] frames(int animation, int most) {
        int list = rom.ptr(info + 0x18), at = list < 0 ? -1 : rom.ptr(list + animation * 4);
        int[] out = new int[most];
        int n = 0;
        for (; at >= 0 && n < most; n++, at += 4) {
            int image = rom.u16(at);
            if (image > 60) break;
            out[n] = (rom.u8(at + 2) & 0x40) != 0 ? -image - 1 : image;
        }
        return Arrays.copyOf(out, n);
    }
    /** From pictures that are not in a game file: front, back and left. */
    Figure(int[] front, int[] back, int[] left) {
        rom = null;
        info = palette = 0;
        wide = 16;
        high = front.length / 16;
        thing = false;
        person(new Shot(front, false), new Shot(back, false), new Shot(left, false), new Shot(left, true));
    }
    private Shot shot(int n) { return new Shot(picture(n < 0 ? -n - 1 : n), n < 0); }

    private int[] picture(int n) {
        int[] px = new int[wide * high];
        int table = rom.ptr(info + 0x1C), at = table < 0 ? -1 : rom.ptr(table + n * 8);
        if (at < 0) at = table < 0 ? -1 : rom.ptr(table);
        if (at < 0) return px;
        for (int y = 0; y < high; y++) for (int x = 0; x < wide; x++) {
            int o = at + ((y >> 3) * (wide >> 3) + (x >> 3)) * 32 + (y & 7) * 4 + ((x & 7) >> 1), i = (x & 1) == 0 ? rom.u8(o) & 15 : rom.u8(o) >> 4;
            if (i == 0) continue;
            int c = rom.u16(palette + i * 2);
            px[y * wide + x] = 0xFF000000 | (c & 31) * 255 / 31 << 16 | (c >> 5 & 31) * 255 / 31 << 8 | (c >> 10 & 31) * 255 / 31;
        }
        return px;
    }

    /** A drawn person has a dark line all around. In 3D that would be a black frame, so it takes the colour beside it. */
    private int[] inner(int[] px) {
        int[] out = px.clone();
        for (int y = 0; y < high; y++) for (int x = 0; x < wide; x++) {
            int c = px[y * wide + x];
            if (c == 0 || !dark(c) || !(open(px, x - 1, y) || open(px, x + 1, y) || open(px, x, y - 1))) continue;
            int best = 0;
            for (int r = 1; r <= 3 && best == 0; r++) for (int[] d : new int[][] {{1, 0}, {-1, 0}, {0, 1}, {1, 1}, {-1, 1}}) {
                int a = x + d[0] * r, b = y + d[1] * r, o = a < 0 || a >= wide || b >= high ? 0 : px[b * wide + a];
                if (o != 0 && !dark(o)) { best = o; break; }
            }
            if (best != 0) out[y * wide + x] = best;
        }
        return out;
    }
    private boolean open(int[] px, int x, int y) { return x < 0 || y < 0 || x >= wide || px[y * wide + x] == 0; }
    private static boolean dark(int c) { return Thing.light(c) < 75; }
    private int at(Shot s, int x, int y) { return x < 0 || y < 0 || x >= wide || y >= high ? 0 : s.px[y * wide + (s.flip ? wide - 1 - x : x)]; }

    /** Solid pixels with a colour for each side: south, north, west, east. */
    private final class Solid {
        final boolean[] full = new boolean[wide * high * wide];
        boolean at(int x, int y, int z) { return x >= 0 && y >= 0 && z >= 0 && x < wide && y < high && z < wide && full[(y * wide + z) * wide + x]; }
        void put(int x, int y, int z) { full[(y * wide + z) * wide + x] = true; }
        final int[] south = new int[wide * high], north = new int[wide * high], west = new int[wide * high], east = new int[wide * high];
    }

    private Solid carve(Shot front, Shot back, Shot left, Shot right) {
        Solid s = new Solid();
        for (int y = 0; y < high; y++) {
            int a = wide, b = -1, c = wide, d = -1;
            for (int x = 0; x < wide; x++) {
                if (at(front, x, y) != 0) { a = Math.min(a, x); b = Math.max(b, x); }
                if (at(left, x, y) != 0) { c = Math.min(c, x); d = Math.max(d, x); }
            }
            if (b < 0) continue;
            if (d < 0) { c = wide / 2 - 2; d = wide / 2 + 1; }
            double mx = (a + b) / 2.0, mz = (c + d) / 2.0, rx = (b - a + 1) / 2.0 + 0.2, rz = (d - c + 1) / 2.0 + 0.2;
            for (int x = a; x <= b; x++) {
                int f = at(front, x, y);
                s.south[y * wide + x] = f;
                int behind = at(back, wide - 1 - x, y);
                s.north[y * wide + x] = behind != 0 ? behind : f;
                if (f == 0) continue;
                for (int k = c; k <= d; k++) {
                    boolean seen = at(left, k, y) != 0 || c == wide / 2 - 2;
                    // Rounded corners, so nobody looks like a box.
                    if (seen && Math.pow(Math.abs(x - mx) / rx, 3) + Math.pow(Math.abs(k - mz) / rz, 3) <= 1) s.put(x, y, wide - 1 - k);
                }
            }
            for (int k = 0; k < wide; k++) {
                s.west[y * wide + wide - 1 - k] = at(left, k, y);
                s.east[y * wide + k] = at(right, k, y);
            }
        }
        return s;
    }

    // ---- people ----

    /** One limb: it swings forwards (1) or backwards (-1) around a point while walking, or keeps still (0). */
    public record Part(List<Quad> quads, float x, float y, float z, int swing) { }
    /** The parts of a person, or nothing for animals and things, which have poses instead. */
    public final List<Part> parts = new ArrayList<>();
    /** How high it stands, in the same units as the quads. */
    public float tall;

    // The picture is the shape: whatever sticks out of somebody (a hat, pigtails, a wide skirt, a round belly, a bent
    // back) sticks out of the figure too. Seen from the side, k counts from the front of the body to its back.

    private int[] first, last, near, far;
    /** Where the front and the side picture show something; the gap between two buns stays a gap. */
    private boolean[][] seen;
    /** The columns that carry a part from top to bottom: the head without its ponytail, the trunk without its rucksack. */
    private int[] core(Shot s, int y0, int y1) {
        int[] n = new int[wide];
        int most = 0;
        for (int x = 0; x < wide; x++) { for (int y = y0; y <= y1; y++) if (at(s, x, y) != 0) n[x]++; most = Math.max(most, n[x]); }
        int a = 0, b = wide - 1;
        while (a < b && n[a] < most * 0.5) a++;
        while (b > a && n[b] < most * 0.5) b--;
        return new int[] {a, b};
    }
    private static boolean oval(double x, double z, double a, double b, double c, double d, double power) {
        return Math.pow(Math.abs(x - (a + b) / 2) / ((b - a + 1) / 2 + 0.15), power) + Math.pow(Math.abs(z - (c + d) / 2) / ((d - c + 1) / 2 + 0.15), power) <= 1;
    }
    /** Is this spot inside a part, given its columns from the front (f) and from the side (l)? */
    private boolean inside(int x, int y, int k, int[] f, int[] l, double power) {
        int a = first[y], b = last[y], c = near[y], d = far[y];
        if (x < a || x > b || k < c || k > d || !seen[0][y * wide + x] || !seen[1][y * wide + k]) return false;
        boolean wing = x < f[0] || x > f[1], tail = k < l[0] || k > l[1];
        int over = Math.max(0, f[0] - a) + Math.max(0, b - f[1]), out = Math.max(0, l[0] - c) + Math.max(0, d - l[1]);
        // The brim of a hat goes all the way around.
        if (over >= 2 && out >= 2 && l[0] > c && d > l[1]) return oval(x, k, a, b, c, d, 2.3);
        double mx = (f[0] + f[1]) / 2.0, mk = (l[0] + l[1]) / 2.0;
        if (wing && tail) return false;
        if (wing) return Math.abs(k - mk) <= 2;
        if (tail) return Math.abs(x - mx) <= (f[1] - f[0] + 1) * (k > l[1] ? 0.25 : 0.33);
        return oval(x, k, Math.max(a, f[0]), Math.min(b, f[1]), Math.max(c, l[0]), Math.min(d, l[1]), power);
    }

    /** Head, body, arms and legs, cut out of the figure that the four pictures show. @return false when this does not look like a person */
    private boolean person(Shot rawFront, Shot rawBack, Shot rawLeft, Shot rawRight) {
        Shot front = soft(rawFront), back = soft(rawBack), left = soft(rawLeft), right = soft(rawRight);
        int top = high, foot = -1;
        for (int y = 0; y < high; y++) for (int x = 0; x < wide; x++) if (at(front, x, y) != 0) { top = Math.min(top, y); foot = Math.max(foot, y); }
        int rows = foot - top + 1;
        if (rows < 12) return false;
        first = new int[high]; last = new int[high]; near = new int[high]; far = new int[high];
        for (int y = 0; y < high; y++) {
            first[y] = near[y] = wide;
            last[y] = far[y] = -1;
            for (int x = 0; x < wide; x++) {
                if (at(front, x, y) != 0) { first[y] = Math.min(first[y], x); last[y] = Math.max(last[y], x); }
                if (at(left, x, y) != 0) { near[y] = Math.min(near[y], x); far[y] = Math.max(far[y], x); }
            }
        }
        // Where the side picture ends a row early, the next row shows the depth.
        for (int y = foot - 1; y >= top; y--) if (far[y] < 0 && far[y + 1] >= 0) { near[y] = Math.min(wide / 2, near[y + 1] + 1); far[y] = Math.max(wide / 2, far[y + 1] - 1); }
        for (int y = top + 1; y <= foot; y++) if (far[y] < 0) { near[y] = near[y - 1]; far[y] = far[y - 1]; }
        if (far[top] < 0) return false;
        seen = new boolean[2][high * wide];
        for (int y = top; y <= foot; y++) {
            boolean any = false;
            for (int x = 0; x < wide; x++) { seen[0][y * wide + x] = at(front, x, y) != 0; any |= seen[1][y * wide + x] = at(left, x, y) != 0; }
            if (!any) for (int x = near[y]; x <= far[y]; x++) seen[1][y * wide + x] = true;
        }
        // The neck is where the outline first draws in below the face.
        int neck = top + (int) Math.round(rows * 0.6), widest = 0;
        for (int y = top; y <= top + rows * 0.5; y++) widest = Math.max(widest, last[y] - first[y]);
        for (int y = top + (int) Math.round(rows * 0.5); y <= top + rows * 0.68; y++) if (last[y] - first[y] <= widest - 4) { neck = y + 1; break; }
        int[] f = core(front, top, neck - 1), l = core(left, top, neck - 1);
        if (f[1] - f[0] < 5) return false;
        int mid = (f[0] + f[1] + 1) / 2;
        float cx = wide / 2F;

        // Below a skirt or a coat only the feet move. Trousers part where the picture has a gap or a dark line.
        int hip = neck + (int) Math.round((foot - neck + 1) * 0.55);
        while (hip < foot - 1 && joined(rawFront, hip, mid)) hip++;

        // ---- head ----
        Solid head = new Solid();
        for (int y = top; y < neck; y++) for (int x = 0; x < wide; x++) for (int k = 0; k < wide; k++) if (inside(x, y, k, f, l, 2.7)) head.put(x, y, wide - 1 - k);
        paint(head, front, back, blind(front, left, top, neck), blind(front, right, top, neck), top, neck);
        clean(head, neck - 1, -1, top);
        parts.add(new Part(mesh(head, foot), cx, foot + 1 - neck, cx, 0));

        // ---- trunk and arms ----
        int arm = 3;
        for (int y = neck; y < hip; y++) if (last[y] - first[y] + 1 < 11) arm = 2;
        int[] deep = core(left, neck, hip - 1);
        double middle = (deep[0] + deep[1]) / 2.0;
        // Hands end the arms.
        int hand = Math.min(foot - 1, neck + (int) Math.round((foot - neck + 1) * 0.62));
        Solid trunk = new Solid(), one = new Solid(), two = new Solid();
        for (int y = neck; y < hip; y++) {
            boolean arms = y <= hand && last[y] - first[y] >= arm * 2 + 3;
            int a = first[y] + (arms ? arm : 0), b = last[y] - (arms ? arm : 0);
            int[] g = {a, b};
            for (int k = 0; k < wide; k++) {
                for (int x = a; x <= b; x++) if (inside(x, y, k, g, deep, 3.2)) trunk.put(x, y, wide - 1 - k);
                if (arms && Math.abs(k - middle) <= 1.6) for (int x = 0; x < arm; x++) { one.put(first[y] + x, y, wide - 1 - k); two.put(last[y] - x, y, wide - 1 - k); }
            }
        }
        for (Solid part : new Solid[] {trunk, one, two}) { paint(part, front, back, left, right, neck, hip); clean(part, neck, 1, hip); }
        // The side picture has the arm in front of the trunk; behind the arm goes on what the front shows beside it.
        for (int y = neck; y < hip; y++) for (int k = deep[0]; k <= deep[1]; k++) if (y <= hand && last[y] - first[y] >= arm * 2 + 3) {
            trunk.west[y * wide + wide - 1 - k] = beside(front, first[y] + arm, 1, y);
            trunk.east[y * wide + wide - 1 - k] = beside(front, last[y] - arm, -1, y);
        }
        parts.add(new Part(mesh(trunk, foot), cx, foot + 1 - hip, cx, 0));
        int shoulder = neck + 1;
        float mz = (float) (wide - 0.5 - middle);
        parts.add(new Part(mesh(one, foot), Math.min(cx - 3.5F, first[shoulder] + arm / 2F), foot + 1 - neck, mz, 1));
        parts.add(new Part(mesh(two, foot), Math.max(cx + 3.5F, last[shoulder] + 1 - arm / 2F), foot + 1 - neck, mz, -1));

        // ---- legs ----
        int[] step = core(left, hip, foot);
        Solid[] legs = {new Solid(), new Solid()};
        for (int y = hip; y <= foot; y++) for (int x = first[y]; x <= last[y]; x++) for (int k = near[y]; k <= far[y]; k++) {
            if (at(front, x, y) == 0) continue;
            boolean right0 = x >= mid;
            int a = right0 ? Math.max(mid, first[y]) : first[y], b = right0 ? last[y] : Math.min(mid - 1, last[y]);
            if (oval(x, k, a, b, near[y], far[y], 4)) legs[right0 ? 1 : 0].put(x, y, wide - 1 - k);
        }
        for (int side = 0; side < 2; side++) {
            paint(legs[side], front, back, left, right, hip, foot + 1);
            parts.add(new Part(mesh(legs[side], foot), cx - 2 + side * 4, foot + 1 - hip, (float) (wide - 0.5 - (step[0] + step[1]) / 2.0), side == 0 ? -1 : 1));
        }
        tall = rows;
        return true;
    }
    /** Without the line around the outside, whatever its colour: the edge looks like what is right behind it. */
    private Shot soft(Shot s) {
        int[] px = s.px, out = px.clone();
        for (int y = 0; y < high; y++) for (int x = 0; x < wide; x++) {
            int c = px[y * wide + x];
            if (c == 0) continue;
            boolean l = open(px, x - 1, y), r = open(px, x + 1, y), u = open(px, x, y - 1);
            if (!l && !r && !u) continue;
            int best = 0;
            double most = Thing.light(c) * 1.12 + 6;
            // Straight inwards first: a sleeve is often no brighter than its outline, only of another colour.
            if (l != r) for (int step = 1; step <= 2 && best == 0; step++) {
                int o = at(new Shot(px, false), x + (l ? step : -step), y);
                if (o != 0 && o != c && Thing.light(o) >= Thing.light(c)) best = o;
            }
            for (int step = 1; step <= 2 && best == 0; step++) for (int[] d : new int[][] {{l && !r ? 1 : r && !l ? -1 : 0, 0}, {l && !r ? 1 : r && !l ? -1 : 0, 1}, {0, 1}}) {
                int a = x + d[0] * step, b = y + d[1] * step, o = d[0] == 0 && d[1] == 0 || a < 0 || a >= wide || b >= high ? 0 : px[b * wide + a];
                if (o == 0 || Thing.light(o) < most) continue;
                best = o;
                break;
            }
            if (best != 0) out[y * wide + x] = best;
        }
        return new Shot(out, s.flip);
    }
    /** The eyes are on the front of the face; the side pictures have theirs too, which would make four. */
    private Shot blind(Shot front, Shot side, int top, int neck) {
        int[] out = side.px.clone();
        int low = -1;
        for (int y = neck - 1; y > top + (neck - top) / 3 && low < 0; y--) {
            int n = 0;
            for (int x = first[y] + 2; x <= last[y] - 2; x++) if (dark(at(front, x, y)) && !dark(at(front, x - 1, y)) && !dark(at(front, x + 1, y))) n++;
            if (n >= 2) low = y;
        }
        for (int y = Math.max(top, low - 2); low >= 0 && y <= low; y++) for (int k = near[y]; k <= Math.min(near[y] + 5, far[y]); k++) {
            int before = at(side, k - 1, y), after = at(side, k + 1, y);
            if (!dark(at(side, k, y)) && !(before != 0 && after != 0 && apart(before, after) < 90 && apart(before, at(side, k, y)) > 150)) continue;
            int c = before != 0 && !dark(before) && !dark(at(side, k, y)) ? before : 0;
            for (int q = k - 1; q >= near[y] && c == 0; q--) if (!dark(at(side, q, y))) c = at(side, q, y);
            for (int b = y + 1; b < neck && c == 0; b++) if (at(side, k, b) != 0 && !dark(at(side, k, b))) c = at(side, k, b);
            if (c != 0) out[y * wide + (side.flip ? wide - 1 - k : k)] = c;
        }
        return new Shot(out, side.flip);
    }
    private static int apart(int a, int b) { return Math.abs((a >> 16 & 255) - (b >> 16 & 255)) + Math.abs((a >> 8 & 255) - (b >> 8 & 255)) + Math.abs((a & 255) - (b & 255)); }
    /** Do both halves hang together in this row, as in a skirt? */
    private boolean joined(Shot s, int y, int mid) {
        for (int x = mid - 1; x <= mid; x++) { int c = at(s, x, y); if (c == 0 || dark(c)) return false; }
        return last[y] - first[y] >= 7;
    }
    /** The colour next to an arm, skipping the line that is drawn between the two. */
    private int beside(Shot s, int x, int way, int y) {
        for (int i = 0; i < 4; i++) { int c = at(s, x + i * way, y); if (c != 0 && !dark(c)) return c; }
        return at(s, x, y);
    }
    /** Every side wears its own picture; where that has nothing, the nearest colour in the same row, or the front. */
    private void paint(Solid s, Shot front, Shot back, Shot left, Shot right, int from, int to) {
        for (int y = from; y < to; y++) for (int i = 0; i < wide; i++) {
            s.south[y * wide + i] = close(front, i, y);
            int n = close(back, wide - 1 - i, y);
            s.north[y * wide + i] = n != 0 ? n : s.south[y * wide + i];
            s.west[y * wide + wide - 1 - i] = close(left, i, y);
            s.east[y * wide + i] = close(right, i, y);
        }
    }
    private int close(Shot s, int x, int y) {
        for (int r = 0; r < wide; r++) for (int way = -1; way <= 1; way += 2) { int c = at(s, x + r * way, y); if (c != 0) return c; }
        return 0;
    }
    /** The dark line between two parts belongs to neither: it takes the colour of the next row of its own part. */
    private void clean(Solid s, int y, int way, int end) {
        for (int[] px : new int[][] {s.south, s.north, s.west, s.east}) for (int x = 0; x < wide; x++) {
            // A line runs on to at least one side; an eye does not.
            if (!dark(px[y * wide + x]) || !(x > 0 && dark(px[y * wide + x - 1])) && !(x < wide - 1 && dark(px[y * wide + x + 1]))) continue;
            for (int r = 1; r <= 3; r++) {
                int b = y + r * way;
                if (way < 0 ? b < end : b >= end) break;
                if (px[b * wide + x] != 0 && !dark(px[b * wide + x])) { px[y * wide + x] = px[b * wide + x]; break; }
            }
        }
    }

    /** Things with a single picture are as deep as they are wide. */
    private Solid round(int[] px) {
        Solid s = new Solid();
        for (int y = 0; y < high; y++) {
            int a = wide, b = -1;
            for (int x = 0; x < wide; x++) if (px[y * wide + x] != 0) { a = Math.min(a, x); b = Math.max(b, x); }
            double r = (b - a + 1) / 2.0, m = (a + b) / 2.0, flat = wide > 32 ? 0.5 : 0.9;
            for (int x = a; x <= b; x++) {
                int c = px[y * wide + x];
                s.south[y * wide + x] = s.north[y * wide + x] = c;
                if (c == 0) continue;
                int deep = (int) Math.round(Math.sqrt(Math.max(0.3, r * r - (x - m) * (x - m))) * flat);
                for (int k = -Math.max(1, deep); k < Math.max(1, deep); k++) if (wide / 2 + k >= 0 && wide / 2 + k < wide) s.put(x, y, wide / 2 + k);
            }
        }
        return s;
    }

    private List<Quad> mesh(Solid s) {
        int foot = 0;
        for (int i = 0; i < s.full.length; i++) if (s.full[i]) foot = Math.max(foot, i / (wide * wide));
        return mesh(s, foot);
    }
    private List<Quad> mesh(Solid s, int foot) {
        List<Quad> out = new ArrayList<>();
        for (int y = 0; y < high; y++) {
            int up = foot - y;
            for (int z = 0; z < wide; z++) for (int x = 0; x < wide; x++) {
                if (!s.at(x, y, z)) continue;
                // Runs of one colour become one rectangle.
                for (int k = 0; k < 4; k++) {
                    char face = "snud".charAt(k);
                    int c = face(s, face, x, y, z);
                    if (c == 0 || x > 0 && face(s, face, x - 1, y, z) == c) continue;
                    int end = x + 1;
                    while (end < wide && face(s, face, end, y, z) == c) end++;
                    out.add(new Quad(face, x, up, z, end, up + 1, z + 1, c & 0xFFFFFF));
                }
                for (int k = 0; k < 2; k++) {
                    char face = "we".charAt(k);
                    int c = face(s, face, x, y, z);
                    if (c == 0 || z > 0 && face(s, face, x, y, z - 1) == c) continue;
                    int end = z + 1;
                    while (end < wide && face(s, face, x, y, end) == c) end++;
                    out.add(new Quad(face, x, up, z, x + 1, up + 1, end, c & 0xFFFFFF));
                }
            }
        }
        return out;
    }
    /** The colour of one side of one pixel, or 0 if nobody can see it. */
    private int face(Solid s, char face, int x, int y, int z) {
        if (!s.at(x, y, z)) return 0;
        int i = y * wide + x, west = s.west[y * wide + z], east = s.east[y * wide + z] != 0 ? s.east[y * wide + z] : west;
        return switch (face) {
            case 's' -> s.at(x, y, z + 1) ? 0 : s.south[i];
            case 'n' -> s.at(x, y, z - 1) ? 0 : s.north[i];
            case 'w' -> s.at(x - 1, y, z) ? 0 : west != 0 ? west : s.south[i];
            case 'e' -> s.at(x + 1, y, z) ? 0 : east != 0 ? east : s.south[i];
            case 'u' -> s.at(x, y - 1, z) ? 0 : z >= wide / 2 ? s.south[i] : s.north[i];
            default -> s.at(x, y + 1, z) ? 0 : s.south[i];
        };
    }
}

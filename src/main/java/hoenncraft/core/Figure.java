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
        for (int p = 0; p < 3; p++) poses.add(mesh(carve(lined(all[0][p]), lined(all[1][p]), lined(all[2][p]), lined(all[3][p]))));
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
    private Shot lined(Shot s) { return new Shot(inner(s.px), s.flip); }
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

    private static boolean ink(int c) { return (c & 0xFF) < 48 && (c >> 8 & 0xFF) < 48 && (c >> 16 & 0xFF) < 48; }
    private static boolean skin(int c) { int r = c >> 16 & 255, g = c >> 8 & 255, b = c & 255; return c != 0 && r > 150 && r > g + 14 && g > b + 8 && r - b > 40 && g * 10 > r * 5 && b * 10 > r * 4; }

    /** A rectangle cut out of a picture, with the drawn outlines and the empty corners painted over. */
    private int[] cut(Shot s, int x0, int x1, int y0, int y1) {
        int w = x1 - x0 + 1, h = y1 - y0 + 1;
        int[] raw = new int[w * h];
        for (int y = 0; y < h; y++) for (int x = 0; x < w; x++) {
            int c = at(s, x0 + x, y0 + y);
            raw[y * w + x] = c != 0 && ink(c) && !black(s, x0 + x, y0 + y) ? 0 : c;
        }
        return filled(raw, w, h);
    }
    /** Empty pixels take the nearest colour, looking sideways first. */
    private static int[] filled(int[] raw, int w, int h) {
        int[] out = raw.clone();
        for (int y = 0; y < h; y++) for (int x = 0; x < w; x++) {
            if (raw[y * w + x] != 0) continue;
            int best = 0;
            double near = 1e9;
            for (int b = 0; b < h; b++) for (int a = 0; a < w; a++) {
                int c = raw[b * w + a];
                // Rather from the middle than from the edge, and rather from above than from below.
                double d = Math.abs(a - x) + Math.abs(b - y) * 1.3 + (b > y ? 0.1 : 0) + Math.abs(a - (w - 1) / 2.0) * 0.01;
                if (c != 0 && d < near) { near = d; best = c; }
            }
            out[y * w + x] = best == 0 ? 0xFF303038 : best;
        }
        return out;
    }
    /** Something that really is black, rather than a line around something else. */
    private boolean black(Shot s, int x, int y) {
        for (int b = y - 1; b <= y + 1; b++) for (int a = x - 1; a <= x + 1; a++) {
            boolean all = true;
            for (int j = -1; j <= 1 && all; j++) for (int i = -1; i <= 1 && all; i++) { int c = at(s, a + i, b + j); all = c != 0 && ink(c); }
            if (all) return true;
        }
        return false;
    }

    /** First and last column with something in it, without the outline; null when these rows are empty. */
    private int[] reach(Shot s, int y0, int y1) {
        int a = wide, b = -1;
        for (int y = y0; y <= y1; y++) for (int x = 0; x < wide; x++) if (at(s, x, y) != 0) { a = Math.min(a, x); b = Math.max(b, x); }
        return b < a ? null : b - a < 5 ? new int[] {a, b} : new int[] {a + 1, b - 1};
    }

    /** Head, body, arms and legs as boxes that wear the four pictures. @return false when this does not look like a person */
    private boolean person(Shot front, Shot back, Shot left, Shot right) {
        int top = high, foot = -1;
        for (int y = 0; y < high; y++) for (int x = 0; x < wide; x++) if (at(front, x, y) != 0) { top = Math.min(top, y); foot = Math.max(foot, y); }
        int rows = foot - top + 1;
        if (rows < 12) return false;
        // The neck is where the outline first draws in below the face.
        int neck = top + (int) Math.round(rows * 0.6), widest = 0;
        for (int y = top; y <= top + rows * 0.5; y++) { int[] r = reach(front, y, y); if (r != null) widest = Math.max(widest, r[1] - r[0]); }
        for (int y = top + (int) Math.round(rows * 0.5); y <= top + rows * 0.68; y++) { int[] r = reach(front, y, y); if (r != null && r[1] - r[0] <= widest - 4) { neck = y + 1; break; } }
        int[] f = reach(front, top, neck - 1), l = reach(left, top, neck - 1), n = reach(back, top, neck - 1);
        if (f == null || f[1] - f[0] < 5) return false;
        if (l == null) l = f;
        if (n == null) n = f;
        top++;
        double k = Math.max(0.6, Math.min(1, rows / 21.0));
        int body = (int) Math.round(7 * k), legs = (int) Math.round(5 * k);
        int hw = Math.min(12, f[1] - f[0] + 1) / 2 * 2, hd = Math.max(8, Math.min(11, l[1] - l[0] + 1)), hh = neck - top;
        float cx = wide / 2F;

        // ---- head ----
        int[] face = squeeze(cut(front, f[0], f[1], top, neck - 1), f[1] - f[0] + 1, hh, hw, hh);
        eyes(front, face, f, top, neck, hw);
        int[] nape = squeeze(cut(back, n[0], n[1], top, neck - 1), n[1] - n[0] + 1, hh, hw, hh);
        int[] west = squeeze(cut(left, l[0], l[1], top, neck - 1), l[1] - l[0] + 1, hh, hd, hh);
        int[] r = reach(right, top, neck - 1);
        int[] east = r == null ? mirrored(west, hd) : squeeze(cut(right, r[0], r[1], top, neck - 1), r[1] - r[0] + 1, hh, hd, hh);
        parts.add(new Part(box(hw, hh, hd, face, nape, west, east, 1, cx - hw / 2F, legs + body, cx - hd / 2F, 1), cx, legs + body, cx, 0));

        // ---- body, with the arms painted out of the way ----
        int hip = neck + (int) Math.round((foot - neck + 1) * 0.58), mid = (f[0] + f[1] + 1) / 2;
        int[] sides = reach(left, neck, hip - 1);
        int sw = sides == null ? 0 : sides[1] - sides[0] + 1, bh = hip - neck;
        int[] flank = sides == null ? null : cut(left, sides[0], sides[1], neck, hip - 1);
        int[] chest = squeeze(cut(front, mid - 4, mid + 3, neck, hip - 1), 8, bh, 8, body), spine = squeeze(cut(back, mid - 4, mid + 3, neck, hip - 1), 8, bh, 8, body);
        int[] flat = flank == null ? column(chest, 8, body, 0, 5) : squeeze(flank, sw, bh, 5, body);
        parts.add(new Part(box(8, body, 5, chest, spine, flat, mirrored(flat, 5), 0, cx - 4, legs, cx - 2.5F, 1), cx, legs, cx, 0));

        // ---- arms: the outermost columns ----
        for (int side = 0; side < 2; side++) {
            int[] sleeve = new int[body];
            for (int y = 0; y < body; y++) {
                int row = neck + y * bh / body, c = 0;
                int[] e = reach(front, row, row);
                for (int q = 0; e != null && q < 4 && c == 0; q++) { int o = at(front, side == 0 ? e[0] + q : e[1] - q, row); if (o != 0 && !ink(o)) c = o; }
                // Below the hand comes the hip, which is no part of the arm.
                if (y > 0 && skin(sleeve[y - 1]) && y >= body / 2) c = sleeve[y - 1];
                sleeve[y] = c != 0 ? c : y > 0 ? sleeve[y - 1] : chest[side == 0 ? 0 : 7];
            }
            int[] sleeve3 = new int[3 * body];
            for (int y = 0; y < body; y++) Arrays.fill(sleeve3, y * 3, y * 3 + 3, sleeve[y]);
            float x = side == 0 ? cx - 7 : cx + 4;
            parts.add(new Part(box(3, body, 3, sleeve3, sleeve3, sleeve3, sleeve3, 0, x, legs, cx - 1.5F, 1), x + 1.5F, legs + body - 1, cx, side == 0 ? 1 : -1));
        }

        // ---- legs ----
        int lh = Math.max(1, foot - hip);
        int[] shin = squeeze(cut(front, mid - 4, mid + 3, hip, hip + lh - 1), 8, lh, 8, legs), calf = squeeze(cut(back, mid - 4, mid + 3, hip, hip + lh - 1), 8, lh, 8, legs);
        for (int side = 0; side < 2; side++) {
            int[] a = squeeze(part(shin, 8, legs, side * 4, 4), 4, legs, 4, legs), b = part(calf, 8, legs, 4 - side * 4, 4), w = column(a, 4, legs, side == 0 ? 0 : 3, 4);
            parts.add(new Part(box(4, legs, 4, a, b, w, w, 0, cx - 4 + side * 4, 0, cx - 2, 0.98F), cx - 2 + side * 4, legs, cx, side == 0 ? -1 : 1));
        }
        tall = legs + body + hh;
        return true;
    }

    /** Eyes are the short dark strokes with skin beside them, one on each side of the middle. */
    private void eyes(Shot front, int[] face, int[] f, int top, int neck, int hw) {
        int w = f[1] - f[0] + 1, score = 0, one = -1, two = -1, seen = 0;
        int[] mark = new int[wide];
        for (int y = top; y < neck; y++) for (int x = f[0]; x <= f[1]; x++) {
            if (skin(at(front, x, y))) seen++;
            if (!ink(at(front, x, y)) || at(front, x, y) == 0) continue;
            mark[x] += (skin(at(front, x - 1, y)) ? 2 : 0) + (skin(at(front, x + 1, y)) ? 2 : 0);
        }
        if (seen < 10) return;
        for (int a = f[0]; a <= f[1]; a++) for (int gap = 3; gap <= 6; gap++) {
            int b = a + gap;
            if (b > f[1] || Math.abs(a + b - f[0] - f[1]) > 1) continue;
            int both = Math.min(mark[a], mark[b]) * 4 + mark[a] + mark[b] - Math.abs(gap - 5);
            if (Math.min(mark[a], mark[b]) > 0 && both > score) { score = both; one = a; two = b; }
        }
        if (one < 0) return;
        int last = -1;
        for (int y = neck - 1; y > top && last < 0; y--) if (ink(at(front, one, y)) && ink(at(front, two, y)) && at(front, one, y) != 0 && at(front, two, y) != 0 && (skin(at(front, one + 1, y)) || skin(at(front, one - 1, y))) && (skin(at(front, two - 1, y)) || skin(at(front, two + 1, y)))) last = y;
        if (last < 0) return;
        for (int x : new int[] {one, two}) for (int y = last; y > last - 2; y--) {
            int u = (x - f[0]) * hw / w;
            face[(y - top) * hw + u] = 0xFF1C1C28;
        }
    }

    private static int[] squeeze(int[] px, int w, int h, int toW, int toH) {
        int[] out = new int[toW * toH];
        for (int y = 0; y < toH; y++) for (int x = 0; x < toW; x++) out[y * toW + x] = px[Math.min(h - 1, (2 * y + 1) * h / (2 * toH)) * w + Math.min(w - 1, (2 * x + 1) * w / (2 * toW))];
        return out;
    }
    private static int[] mirrored(int[] px, int w) { int[] out = new int[px.length]; for (int i = 0; i < px.length; i++) out[i] = px[i / w * w + w - 1 - i % w]; return out; }
    private static int[] part(int[] px, int w, int h, int from, int n) { int[] out = new int[n * h]; for (int i = 0; i < out.length; i++) out[i] = px[i / n * w + from + i % n]; return out; }
    private static int[] column(int[] px, int w, int h, int x, int n) { int[] out = new int[n * h]; for (int i = 0; i < out.length; i++) out[i] = px[i / n * w + x]; return out; }

    /**
     * A box of pixels. The pictures are seen from outside: west has the front on its left, east on its right.
     * @param round how far the corners are cut off
     */
    private static List<Quad> box(int w, int h, int d, int[] south, int[] north, int[] west, int[] east, int round, float x, float y, float z, float size) {
        java.util.function.IntPredicate solid = i -> {
            int a = i & 255, b = i >> 8 & 255, c = i >> 16 & 255;
            if (a >= w || b >= h || c >= d) return false;
            int edges = (a == 0 || a == w - 1 ? 1 : 0) + (b == 0 || round > 0 && b == h - 1 ? 1 : 0) + (c == 0 || c == d - 1 ? 1 : 0);
            return round == 0 || edges < 2;
        };
        List<Quad> out = new ArrayList<>();
        java.util.Map<Integer, Integer> strips = new java.util.HashMap<>();
        for (int b = 0; b < h; b++) for (int c = 0; c < d; c++) for (int a = 0; a < w; a++) {
            if (!solid.test(a | b << 8 | c << 16)) continue;
            int s = south[b * w + a], n = north[b * w + w - 1 - a], l = west[b * d + d - 1 - c], r = east[b * d + c];
            // Seen from above, the front half wears the front's colours and the back half the back's.
            int under = Math.min(h - 1, b + (round > 0 && b == 0 ? 1 : 0)), t = c >= d / 2 ? south[under * w + a] : north[under * w + w - 1 - a];
            boolean[] open = {!solid.test(a | b << 8 | (c + 1 & 255) << 16), !solid.test(a | b << 8 | (c - 1 & 255) << 16), !solid.test((a - 1 & 255) | b << 8 | c << 16), !solid.test((a + 1 & 255) | b << 8 | c << 16), !solid.test(a | (b - 1 & 255) << 8 | c << 16), !solid.test(a | (b + 1 & 255) << 8 | c << 16)};
            int[] colours = {s, n, l, r, t, s};
            for (int k = 0; k < 6; k++) {
                if (!open[k]) continue;
                // Neighbours of one colour become one strip.
                boolean deep = k == 2 || k == 3;
                int row = k << 24 | b << 16 | (deep ? a : c) << 8, at = deep ? c : a, colour = colours[k] & 0xFFFFFF;
                Integer before = strips.get(row | at - 1 & 255);
                Quad q = before == null ? null : out.get(before);
                if (q != null && q.rgb() == colour) {
                    out.set(before, new Quad(q.face(), q.x0(), q.y0(), q.z0(), x + (a + 1) * size, q.y1(), z + (c + 1) * size, colour));
                    strips.put(row | at, before);
                } else {
                    strips.put(row | at, out.size());
                    out.add(new Quad("snweud".charAt(k), x + a * size, y + (h - 1 - b) * size, z + c * size, x + (a + 1) * size, y + (h - b) * size, z + (c + 1) * size, colour));
                }
            }
        }
        return out;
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
        List<Quad> out = new ArrayList<>();
        int foot = 0;
        for (int i = 0; i < s.full.length; i++) if (s.full[i]) foot = Math.max(foot, i / (wide * wide));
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

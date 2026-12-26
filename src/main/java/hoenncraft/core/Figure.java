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
    public record Quad(char face, int x0, int y0, int z0, int x1, int y1, int z1, int rgb) { }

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
        if (thing) { poses.add(mesh(round(picture(0)))); return; }
        Shot[][] all = new Shot[4][3]; // south, north, west and east; still and two steps
        for (int d = 0; d < 4; d++) {
            int[] still = frames(d, 1), walk = frames(4 + d, 4);
            all[d][0] = shot(still.length > 0 ? still[0] : d < 3 ? d : -3); // the right side is often the left one mirrored
            all[d][1] = walk.length > 0 ? shot(walk[0]) : all[d][0];
            all[d][2] = walk.length > 2 ? shot(walk[2]) : all[d][1];
        }
        for (int p = 0; p < 3; p++) poses.add(mesh(carve(all[0][p], all[1][p], all[2][p], all[3][p])));
    }

    public static Figure of(Book book, int id) {
        int info = book.figure(id);
        if (info < 0) return null;
        Figure f = new Figure(book, info);
        return f.poses.isEmpty() ? null : f;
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
        return inner(px);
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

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

    /**
     * One corner of a tree, turned around its trunk like on a potter's wheel so that it is round from every side.
     * @param facing the half of the picture on the north or south side
     * @param side the half on the west or east side
     */
    static Piece tree(boolean high, boolean right, boolean front, int[] half, int[] facing, int[] side, int[] plan) {
        Carver c = new Carver();
        int from = high ? 8 : 0;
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

    // ---- roofs ----

    /** Roof height above the walls, in units, at a depth counted in steps of a quarter block from the front. */
    static int roofHeight(int step, int steps, int ridge) {
        if (step < ridge) return (step + 1) * 2;
        int back = steps - ridge;
        return Math.max(2, 2 * (int) Math.round((double) ridge * (steps - 1 - step + 1) / (back + 1)));
    }

    /** Fetches one tile of roof picture: 0 is the row just above the wall. */
    interface Rows { int[] tile(int row); }

    /**
     * One block of roof. Seen from the game's own angle a slope shows its rise as well as its depth, so the picture is
     * laid over both; that is what makes it look exactly like the original from there.
     * @param s blocks from the front, @param base height of this block above the walls, in units
     */
    static Piece roof(int s, int deep, int ridge, int base, int sx, boolean west, boolean east, Rows art, int[] back, int[] wall) {
        Carver c = new Carver();
        int steps = deep * 4;
        for (int j = 0; j < 4; j++) {
            int step = s * 4 + j, h = roofHeight(step, steps, ridge), z1 = 16 - j * 4, z0 = z1 - 4, y = h - base;
            int before = step == 0 ? 0 : roofHeight(step - 1, steps, ridge), after = step + 1 == steps ? 0 : roofHeight(step + 1, steps, ridge);
            int u = sx * 8;
            if (step < ridge) {
                int px = step * 3;
                c.strip("south", z1, z1, y - 2, y, u, px, 1, art);
                c.strip("up", z0, z1, y, y, u, px + 1, 2, art);
            } else {
                int v = Math.floorMod(-step * 2, 16);
                c.quad("up", new int[] {0, y, z0}, new int[] {16, y, z1}, new int[] {u, v, u + 8, v + 2}, back);
            }
            if (after < h) {
                int low = Math.max(after, base) - base, rows = (y - low + 1) / 2;
                if (y > low) c.quad("north", new int[] {0, low, z0}, new int[] {16, y, z0}, new int[] {u + 8, 0, u, Math.min(16, rows)}, back);
            }
            if (before < h && step >= ridge) c.quad("south", new int[] {0, Math.max(0, before - base), z1}, new int[] {16, y, z1}, new int[] {u, 0, u + 8, 2}, back);
            int[] side = {0, Math.max(0, 16 - y), 4, 16};
            for (int k = 0; k < y; k += 16) {
                int hi = Math.min(y, k + 16);
                int[] uv = {z0, 16 - (hi - k), z1, 16};
                if (west) c.quad("west", new int[] {0, k, z0}, new int[] {0, hi, z1}, uv, wall);
                if (east) c.quad("east", new int[] {16, k, z0}, new int[] {16, hi, z1}, new int[] {16 - z1, 16 - (hi - k), 16 - z0, 16}, wall);
            }
        }
        return c.piece();
    }

    /** A strip of the roof picture, starting px pixels above the wall. Cut in two where one tile ends and the next begins. */
    private void strip(String face, int z0, int z1, int y0, int y1, int u, int px, int size, Rows art) {
        int first = Math.min(size, 16 - px % 16);
        for (int done = 0; done < size; ) {
            int n = done == 0 ? first : size - done, at = px + done, v1 = 16 - at % 16;
            int[] uv = {u, v1 - n, u + 8, v1};
            if (face.equals("up")) quad("up", new int[] {0, y0, z1 - (done + n) * 2}, new int[] {16, y0, z1 - done * 2}, uv, art.tile(at / 16));
            else quad("south", new int[] {0, y0 + done * 2, z1}, new int[] {16, y0 + (done + n) * 2, z1}, uv, art.tile(at / 16));
            done += n;
        }
    }
}

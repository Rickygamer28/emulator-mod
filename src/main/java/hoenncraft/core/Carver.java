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
}

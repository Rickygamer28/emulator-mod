package hoenncraft.core;

import java.util.HashMap;
import java.util.Map;

/**
 * The moving stairs of the Pokemon Centers. The game draws them from above, leaning into the side wall. Here they stand
 * in the room: steps between two glass sides with a red handrail, going up or down through an opening in the wall.
 */
final class Escalator extends Thing {
    /** Where the steps begin, how wide they are and how thick the sides are, in pixels of the game. */
    private static final int FOOT = 22, BACK = 16, FRONT = 32, SIDE = 4, HIGH = 11;
    private final int[] glass, shine, rail, metal, step, line, dark;

    /** @param px the two tiles beside the wall with the steps, and those above and below them */
    Escalator(int[]... px) {
        super(2, 3, new int[6][]);
        int[] sum = {0xFF8CB5AD, 0xFFC6DED6, 0xFFFF6331, 0xFF4F4D63}, far = {90, 90, 110, 70};
        for (int k = 0; k < sum.length; k++) {
            Map<Integer, Integer> count = new HashMap<>();
            for (int[] tile : px) for (int c : tile) if (apart(c, sum[k]) < far[k]) count.merge(c, 1, Integer::sum);
            int most = 0;
            for (Map.Entry<Integer, Integer> e : count.entrySet()) if (e.getValue() > most) { most = e.getValue(); sum[k] = e.getKey(); }
        }
        glass = Pixels.flat(sum[0]);
        shine = Pixels.flat(sum[1]);
        rail = Pixels.flat(sum[2]);
        metal = Pixels.flat(sum[3]);
        line = Pixels.flat(shade(sum[3], 1.75));
        step = Pixels.flat(shade(sum[3], 1.18));
        dark = Pixels.flat(0xFF24222E);
    }
    private static int apart(int a, int b) { return Math.abs((a >> 16 & 255) - (b >> 16 & 255)) + Math.abs((a >> 8 & 255) - (b >> 8 & 255)) + Math.abs((a & 255) - (b & 255)); }

    /** By cell, from the one at the wall behind the steps; level -1 is below the floor. */
    Map<Spot, Piece> build(boolean up) {
        begin();
        int start = up ? FOOT : 16, run = 4, rise = 3;
        // The plate in front, with its grooves.
        for (int x = start; x < 32; x++) face("up", x, x + 1, 1, 1, BACK, FRONT, (x & 1) == 0 || x == 31 ? metal : line);
        face("east", 32, 32, 0, 1, BACK, FRONT, metal);
        for (int k = 0; start - k * run > 1; k++) {
            int x1 = start - k * run, x0 = Math.max(1, x1 - run), high = up ? (k + 1) * rise : -(k + 1) * rise;
            if (x1 - 1 > x0) face("up", x0, x1 - 1, high, high, BACK, FRONT, step);
            face("up", x1 - 1, x1, high, high, BACK, FRONT, line);
            if (up) face("east", x1, x1, high - rise, high, BACK, FRONT, metal);
        }
        // Through the wall it goes on in the dark. A little in front of the blocks, or the two would flicker.
        face("east", 1, 1, up ? 0 : -16, up ? 40 : 26, BACK, FRONT, dark);
        if (!up) {
            face("south", 1, 15, -16, 0, BACK + 1, BACK + 1, dark);
            face("north", 1, 15, -16, 0, FRONT - 1, FRONT - 1, dark);
            face("west", 15, 15, -16, 0, BACK, FRONT, dark);
        }
        for (int s = 0; s < 2; s++) {
            int z0 = s == 0 ? BACK - SIDE : FRONT, z1 = z0 + SIDE;
            for (int x = 0; x < 32; x += 2) {
                int way = Math.max(0, start - x - 1) * rise / run, at = up ? way : -way, low = Math.max(0, up ? at : 0), top = at + HIGH;
                // Rounded off at the end.
                if (x == 30) top -= 3; else if (x == 28) top -= 1;
                if (top <= 0) continue;
                int skirt = Math.min(top, low + 3);
                box(x, x + 2, 0, skirt, z0, z1, metal);
                if (top - 2 > skirt) {
                    int band = Math.min(top - 2, skirt + 3);
                    box(x, x + 2, skirt, band, z0 + 1, z1 - 1, glass);
                    if (top - 2 > band) box(x, x + 2, band, top - 2, z0 + 1, z1 - 1, shine);
                }
                box(x, x + 2, Math.max(0, top - 2), top - 1, z0, z1, metal);
                box(x, x + 2, Math.max(0, top - 3), top, z0 + 1, z1 - 1, rail);
            }
        }
        return finish();
    }

    private void box(int x0, int x1, int y0, int y1, int z0, int z1, int[] c) {
        if (y1 <= y0) return;
        face("up", x0, x1, y1, y1, z0, z1, c);
        face("south", x0, x1, y0, y1, z1, z1, c);
        face("north", x0, x1, y0, y1, z0, z0, c);
        face("east", x1, x1, y0, y1, z0, z1, c);
        face("west", x0, x0, y0, y1, z0, z1, c);
    }
    /** One side, cut wherever a new cell or a new level begins. */
    private void face(String face, int x0, int x1, int y0, int y1, int z0, int z1, int[] c) {
        if (x1 - x0 > 0) for (int cut = (Math.floorDiv(x0, 16) + 1) * 16; cut < x1; ) { face(face, x0, cut, y0, y1, z0, z1, c); face(face, cut, x1, y0, y1, z0, z1, c); return; }
        if (y1 - y0 > 0) for (int cut = (Math.floorDiv(y0, 16) + 1) * 16; cut < y1; ) { face(face, x0, x1, y0, cut, z0, z1, c); face(face, x0, x1, cut, y1, z0, z1, c); return; }
        if (z1 - z0 > 0) for (int cut = (Math.floorDiv(z0, 16) + 1) * 16; cut < z1; ) { face(face, x0, x1, y0, y1, z0, cut, c); face(face, x0, x1, y0, y1, cut, z1, c); return; }
        int cx = face.equals("east") && x0 > 0 ? x0 - 1 >> 4 : Math.min(1, x0 >> 4), cz = Math.min(2, face.equals("south") && z0 > 0 ? z0 - 1 >> 4 : z0 >> 4);
        int level = Math.floorDiv(y0 == y1 ? y0 - 1 : y0, 16);
        if (y0 == y1 && y0 == 0) level = 0;
        emit(face, x0, x1, y0, y1, z0, z1, cx, cz, level, new int[] {0, 0, 16, 16}, c);
    }
}

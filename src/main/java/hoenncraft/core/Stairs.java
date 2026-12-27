package hoenncraft.core;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Stairs to another floor. The game draws them as a striped tile in an opening of the back wall. Here they become real
 * steps that lead up or down through that opening, and on into the wall behind it.
 */
final class Stairs extends Thing {
    private static final int STEPS = 4, RISE = 3, DROP = 2;
    private final int[] tread, riser, dark;

    private Stairs(int[] px, int light, int shade, int hole) {
        super(1, 1, new int[][] {px});
        tread = Pixels.flat(light);
        riser = Pixels.flat(shade);
        dark = Pixels.flat(hole);
    }

    /** @return 1 for stairs up, -1 for stairs down, 0 for an ordinary opening */
    static int direction(int[] px) {
        int inked = 0, stripes = 0, before = 0;
        for (int y = 0; y < 16; y++) {
            int c = row(px, y);
            if (Pixels.isInk(c)) inked++;
            else if (c != before) stripes++;
            before = c;
        }
        return stripes >= 4 && inked <= 8 ? 1 : inked >= 11 && stripes >= 1 && Pixels.isInk(row(px, 0)) && !Pixels.isBlack(row(px, 0)) ? -1 : 0;
    }
    /** The colour that fills most of a row, leaving out the slanting side. */
    private static int row(int[] px, int y) {
        Map<Integer, Integer> count = new HashMap<>();
        int best = 0, most = 0;
        for (int x = 3; x < 13; x++) { int n = count.merge(px[y * 16 + x], 1, Integer::sum); if (n > most) { most = n; best = px[y * 16 + x]; } }
        return best;
    }
    static Stairs of(int[] px) {
        int light = 0, shade = 0, hole = 0xFF303040;
        for (int y = 0; y < 16; y++) {
            int c = row(px, y);
            if (Pixels.isInk(c)) { hole = c; continue; }
            if (light == 0 || light(c) > light(light)) light = c;
            if (shade == 0 || light(c) < light(shade)) shade = c;
        }
        return new Stairs(px, light, shade, hole);
    }

    /**
     * The steps in one cell, by level; -1 is below the floor.
     * @param further whether this is the second cell, inside the wall
     */
    Map<Spot, Piece> steps(boolean up, boolean further) {
        begin();
        for (int k = 0; k < STEPS; k++) {
            int n = further ? k + STEPS : k, z1 = 16 - k * 4, z0 = z1 - 4;
            if (up) {
                int high = (n + 1) * RISE;
                level("up", 0, 16, high, high, z0, z1, tread);
                upright("south", high - RISE, high, z1, riser);
            } else {
                int low = -(n + 1) * DROP;
                // The edge of each step catches the eye, or they would melt into one slope.
                level("up", 0, 16, low, low, z0 + 1, z1, tread);
                level("up", 0, 16, low, low, z0, z0 + 1, riser);
            }
        }
        if (further) upright("south", up ? STEPS * 2 * RISE - 1 : -16, 24, 1, dark); // a little in front of the blocks around it, or the two would flicker
        if (!up) for (int x = 1; x <= 15; x += 14) emit(x == 1 ? "east" : "west", x, x, -16, 0, 0, 16, 0, 0, -1, new int[] {0, 0, 16, 16}, dark);
        return finish();
    }
    private void level(String face, int x0, int x1, int y0, int y1, int z0, int z1, int[] texture) {
        emit(face, x0, x1, y0, y1, z0, z1, 0, 0, Math.max(-1, Math.floorDiv(y1 - 1, 16)), new int[] {0, 0, 16, 16}, texture);
    }
    private void upright(String face, int lo, int hi, int z, int[] texture) {
        for (int a = lo; a < hi; ) {
            int b = Math.min(hi, (Math.floorDiv(a, 16) + 1) * 16);
            emit(face, 0, 16, a, b, z, z, 0, 0, Math.floorDiv(a, 16), new int[] {0, 0, 16, 16}, texture);
            a = b;
        }
    }
    /** The upper edge of the frame around the opening, hanging above the first step. */
    static Map<Spot, Piece> frame(int[] wall) {
        int[] px = wall.clone(), queue = new int[256];
        int n = 0;
        for (int x = 4; x < 12; x++) if (Pixels.isInk(px[240 + x])) { px[240 + x] = 0; queue[n++] = 240 + x; }
        for (int q = 0; q < n; q++) for (int d : new int[] {1, -1, 16, -16}) {
            int j = queue[q] + d;
            if (j < 0 || j > 255 || Math.abs(d) == 1 && j / 16 != queue[q] / 16 || px[j] == 0 || !Pixels.isInk(px[j])) continue;
            px[j] = 0;
            queue[n++] = j;
        }
        // Only what is below the full block of wall.
        for (int p = 0; p < 128; p++) px[p] = 0;
        if (Pixels.solid(px) < 8 || Pixels.solid(px) > 120) return Map.of();
        Stairs s = new Stairs(px, 0xFFFFFFFF, 0xFFFFFFFF, 0xFFFFFFFF);
        s.begin();
        s.emit("south", 0, 16, 16, 24, 16, 16, 0, 0, 1, new int[] {0, 8, 16, 16}, px);
        s.emit("north", 0, 16, 16, 24, 15, 15, 0, 0, 1, new int[] {16, 8, 0, 16}, px);
        return s.finish();
    }
    /** The deck of a bridge, seen from every side. */
    static Map<Spot, Piece> deck(int[] px) {
        Stairs s = new Stairs(px, 0xFFFFFFFF, 0xFFFFFFFF, 0xFFFFFFFF);
        s.begin();
        s.emit("up", 0, 16, 16, 16, 0, 16, 0, 0, 0, new int[] {0, 0, 16, 16}, px);
        s.emit("down", 0, 16, 15, 15, 0, 16, 0, 0, 0, new int[] {0, 0, 16, 16}, px);
        s.emit("south", 0, 16, 15, 16, 16, 16, 0, 0, 0, new int[] {0, 15, 16, 16}, px);
        s.emit("north", 0, 16, 15, 16, 0, 0, 0, 0, 0, new int[] {0, 0, 16, 1}, px);
        s.emit("west", 0, 0, 15, 16, 0, 16, 0, 0, 0, new int[] {0, 0, 1, 16}, px);
        s.emit("east", 16, 16, 15, 16, 0, 16, 0, 0, 0, new int[] {15, 0, 16, 16}, px);
        return s.finish();
    }
    /** Two low steps in one block, in the picture of the ground; they hang from the block above. Ways up: 0 east, 1 west, 2 north, 3 south. */
    static Piece slope(int[] px, int way) {
        int x0 = way == 0 ? 8 : 0, x1 = way == 1 ? 8 : 16, z0 = way == 3 ? 8 : 0, z1 = way == 2 ? 8 : 16;
        return new Piece(step(0, 16, -16, -8, 0, 16) + "," + step(x0, x1, -8, 0, z0, z1), List.of(px));
    }
    private static String step(int x0, int x1, int y0, int y1, int z0, int z1) {
        int v0 = y0 == -16 ? 8 : 0, v1 = v0 + 8;
        return "{\"from\":[" + x0 + "," + y0 + "," + z0 + "],\"to\":[" + x1 + "," + y1 + "," + z1 + "],\"faces\":{" + face("up", x0, z0, x1, z1) + "," + face("south", x0, v0, x1, v1) + ","
            + face("north", 16 - x1, v0, 16 - x0, v1) + "," + face("west", z0, v0, z1, v1) + "," + face("east", 16 - z1, v0, 16 - z0, v1) + "}}";
    }
    private static String face(String name, int u0, int v0, int u1, int v1) { return "\"" + name + "\":{\"uv\":[" + u0 + "," + v0 + "," + u1 + "," + v1 + "],\"texture\":\"#t0\"}"; }
}

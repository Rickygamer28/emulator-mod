package hoenncraft.core;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Ground that rises by one block, a pixel at a time. A slope is as long as a tile, joins up at the corners, and is kept
 * as the height (0 to 15) of 8 by 8 columns for each block. Every form that can come up has a number.
 */
public final class Slope {
    /** Neighbours that are one block higher. */
    static final int EAST = 1, WEST = 2, NORTH = 4, SOUTH = 8, NORTH_EAST = 16, NORTH_WEST = 32, SOUTH_EAST = 64, SOUTH_WEST = 128;

    public static final List<int[]> FORMS;
    private static final int[][] NUMBER = new int[5][256];
    static {
        List<int[]> forms = new ArrayList<>();
        Map<String, Integer> known = new HashMap<>();
        // Four blocks of a tile, and the short slope that fits in a single block.
        for (int part = 0; part < 5; part++) for (int high = 0; high < 256; high++) {
            int[] h = new int[64];
            for (int z = 0; z < 8; z++) for (int x = 0; x < 8; x++) {
                int e = part < 4 ? (part >> 1) * 8 + x : x * 2 + 1, w = 15 - (part < 4 ? e : x * 2), s = part < 4 ? (part & 1) * 8 + z : z * 2 + 1, n = 15 - (part < 4 ? s : z * 2), top = 0;
                int[] each = {e, w, n, s, Math.min(n, e), Math.min(n, w), Math.min(s, e), Math.min(s, w)};
                for (int k = 0; k < 8; k++) if ((high >> k & 1) != 0) top = Math.max(top, each[k]);
                h[z * 8 + x] = top;
            }
            NUMBER[part][high] = known.computeIfAbsent(Arrays.toString(h), k -> { forms.add(h); return forms.size() - 1; });
        }
        FORMS = List.copyOf(forms);
    }
    private Slope() {}

    /** The form for one block of a tile (sx, sz), or for a block on its own. Number 0 is flat ground. */
    static int of(boolean tile, int sx, int sz, int high) { return NUMBER[tile ? sx * 2 + sz : 4][high]; }

    /** The ground's picture on the slope, and tall grass (the whole tile's, or null) standing on it. All of it hangs from the block above. */
    static Piece look(int form, int[] ground, int[] blades, int sx, int sz) {
        // A touch darker than level ground, so that you see the land rise.
        if (form != 0) { ground = ground.clone(); for (int i = 0; i < ground.length; i++) if (ground[i] != 0) ground[i] = Thing.shade(ground[i], 0.93); }
        int[] h = FORMS.get(form);
        StringBuilder s = new StringBuilder();
        boolean[] done = new boolean[64];
        if (form != 0) for (int z = 0; z < 8; z++) for (int x = 0; x < 8; x++) {
            int y = h[z * 8 + x], x1 = x + 1, z1 = z + 1;
            if (done[z * 8 + x] || y == 0) continue;
            while (x1 < 8 && h[z * 8 + x1] == y && !done[z * 8 + x1]) x1++;
            grow: for (; z1 < 8; z1++) for (int k = x; k < x1; k++) if (h[z1 * 8 + k] != y || done[z1 * 8 + k]) break grow;
            for (int b = z; b < z1; b++) for (int a = x; a < x1; a++) done[b * 8 + a] = true;
            box(s, h, x, x1, z, z1, y);
        }
        if (blades == null) return new Piece(s.toString(), List.of(ground));
        // The same upright rows as on level ground, following the slope four pixels at a time.
        for (int z = 7; z < 16; z += 8) for (int x = 0; x < 16; x += 4) {
            int y = h[z / 2 * 8 + x / 2 + 1] - 16, u = sx * 8 + x / 2;
            String uv = "{\"uv\":[" + u + "," + sz * 8 + "," + (u + 2) + "," + (sz * 8 + 8) + "],\"texture\":\"#t1\"}";
            add(s, "{\"from\":[" + x + "," + y + "," + z + "],\"to\":[" + (x + 4) + "," + (y + 16) + "," + z + "],\"shade\":false,\"faces\":{\"north\":" + uv + ",\"south\":" + uv + "}}");
        }
        for (int z = 0; z < 16; z += 4) {
            int y = h[(z / 2 + 1) * 8 + 7] - 16, u = sz * 8 + z / 2;
            String uv = "{\"uv\":[" + u + "," + sx * 8 + "," + (u + 2) + "," + (sx * 8 + 8) + "],\"texture\":\"#t1\"}";
            add(s, "{\"from\":[15," + y + "," + z + "],\"to\":[15," + (y + 16) + "," + (z + 4) + "],\"shade\":false,\"faces\":{\"west\":" + uv + ",\"east\":" + uv + "}}");
        }
        return new Piece(s.toString(), List.of(ground, blades));
    }

    /** The little steps are as bright as the ground, so that they read as one surface. */
    private static final String SOFT = "\"shade\":false,";
    private static void box(StringBuilder s, int[] h, int x, int x1, int z, int z1, int y) {
        int n = y, o = y, w = y, e = y;
        for (int k = x; k < x1; k++) { n = Math.min(n, z == 0 ? 0 : h[(z - 1) * 8 + k]); o = Math.min(o, z1 == 8 ? 0 : h[z1 * 8 + k]); }
        for (int k = z; k < z1; k++) { w = Math.min(w, x == 0 ? 0 : h[k * 8 + x - 1]); e = Math.min(e, x1 == 8 ? 0 : h[k * 8 + x1]); }
        int a = x * 2, b = x1 * 2, c = z * 2, d = z1 * 2;
        // The top, then each side as far down as it shows, in the colours right behind its edge.
        add(s, "{\"from\":[" + a + "," + (y - 16) + "," + c + "],\"to\":[" + b + "," + (y - 16) + "," + d + "],\"faces\":{" + face("up", a, c, b, d) + "}}");
        if (n < y) add(s, "{\"from\":[" + a + "," + (n - 16) + "," + c + "],\"to\":[" + b + "," + (y - 16) + "," + c + "]," + SOFT + "\"faces\":{" + face("north", b, c, a, c + 1) + "}}");
        if (o < y) add(s, "{\"from\":[" + a + "," + (o - 16) + "," + d + "],\"to\":[" + b + "," + (y - 16) + "," + d + "]," + SOFT + "\"faces\":{" + face("south", a, d - 1, b, d) + "}}");
        if (w < y) add(s, "{\"from\":[" + a + "," + (w - 16) + "," + c + "],\"to\":[" + a + "," + (y - 16) + "," + d + "]," + SOFT + "\"faces\":{\"west\":{\"uv\":[" + a + "," + c + "," + (a + 1) + "," + d + "],\"texture\":\"#t0\",\"rotation\":90}}}");
        if (e < y) add(s, "{\"from\":[" + b + "," + (e - 16) + "," + c + "],\"to\":[" + b + "," + (y - 16) + "," + d + "]," + SOFT + "\"faces\":{\"east\":{\"uv\":[" + (b - 1) + "," + c + "," + b + "," + d + "],\"texture\":\"#t0\",\"rotation\":270}}}");
    }
    private static String face(String name, int u0, int v0, int u1, int v1) { return "\"" + name + "\":{\"uv\":[" + u0 + "," + v0 + "," + u1 + "," + v1 + "],\"texture\":\"#t0\"}"; }
    private static void add(StringBuilder s, String element) { s.append(s.length() > 0 ? "," : "").append(element); }
}

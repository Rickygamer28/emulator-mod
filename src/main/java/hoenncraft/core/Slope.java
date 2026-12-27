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

    /**
     * The ground's picture on the slope, and tall grass (the whole tile's picture, or null) standing on it. All of it
     * hangs from the block above.
     */
    static Piece look(int form, int[] ground, int[] blades, boolean tall, int sx, int sz) {
        int[] h = FORMS.get(form), flat = new int[64];
        StringBuilder s = new StringBuilder();
        // A touch darker than level ground, so that you see the land rise. The little steps are as bright as the
        // rest, so that they read as one surface.
        int[] shaded = ground.clone();
        for (int i = 0; i < shaded.length; i++) if (shaded[i] != 0) shaded[i] = Thing.shade(shaded[i], 0.93);
        if (form != 0) relief(s, h, flat, 8, 2, 0, 0, "#t0", -16, false);
        if (blades == null) return new Piece(s.toString(), List.of(shaded));
        int[] all = plant(blades, tall), up = new int[64];
        for (int i = 0; i < 64; i++) { int p = all[(sz * 8 + i / 8) * 16 + sx * 8 + i % 8]; up[i] = p == 0 ? 0 : Math.min(32, h[i] + p); }
        relief(s, up, h, 8, 1, sx * 8, sz * 8, "#t1", -16, true);
        return new Piece(s.toString(), List.of(shaded, blades));
    }
    /** Tall grass on level ground: a low plant for a whole tile. */
    static Piece grass(int[] blades, boolean tall) {
        StringBuilder s = new StringBuilder();
        relief(s, plant(blades, tall), new int[256], 16, 1, 0, 0, "#t0", 0, true);
        return new Piece(s.toString(), List.of(blades));
    }
    /** From above it is the game's picture; the leaves fan out from the middle, where they are highest. */
    private static int[] plant(int[] blades, boolean tall) {
        int[] h = new int[256];
        for (int z = 0; z < 16; z++) for (int x = 0; x < 16; x++) {
            if (blades[z * 16 + x] == 0) continue;
            double far = Math.hypot(x - 7.5, z - 7.5);
            h[z * 16 + x] = far < 3 ? 7 : far < 5 ? 5 : far < 7.5 ? 3 : 2;
            if (tall) h[z * 16 + x] *= 2;
        }
        return h;
    }

    /** Columns of n by n, each two pixels wide, from the floor up to h; equal ones side by side become one box. */
    private static void relief(StringBuilder s, int[] h, int[] floor, int n, int texel, int u, int v, String picture, int down, boolean shade) {
        boolean[] done = new boolean[n * n];
        for (int z = 0; z < n; z++) for (int x = 0; x < n; x++) {
            int y = h[z * n + x], x1 = x + 1, z1 = z + 1;
            if (done[z * n + x] || y <= floor[z * n + x]) continue;
            while (x1 < n && h[z * n + x1] == y && !done[z * n + x1]) x1++;
            grow: for (; z1 < n; z1++) for (int k = x; k < x1; k++) if (h[z1 * n + k] != y || done[z1 * n + k]) break grow;
            int north = y, south = y, west = y, east = y;
            for (int k = x; k < x1; k++) {
                north = Math.min(north, z == 0 ? floor[k] : Math.max(floor[z * n + k], h[(z - 1) * n + k]));
                south = Math.min(south, z1 == n ? floor[(n - 1) * n + k] : Math.max(floor[(z1 - 1) * n + k], h[z1 * n + k]));
            }
            for (int k = z; k < z1; k++) {
                west = Math.min(west, x == 0 ? floor[k * n] : Math.max(floor[k * n + x], h[k * n + x - 1]));
                east = Math.min(east, x1 == n ? floor[k * n + n - 1] : Math.max(floor[k * n + x1 - 1], h[k * n + x1]));
                for (int a = x; a < x1; a++) done[k * n + a] = true;
            }
            int a = x * 2, b = x1 * 2, c = z * 2, d = z1 * 2, top = y + down, ua = u + x * texel, ub = u + x1 * texel, vc = v + z * texel, vd = v + z1 * texel;
            // The top, then each side as far down as it shows, in the colours right behind its edge.
            flat(s, a, top, c, b, top, d, shade, "up", ua, vc, ub, vd, picture, 0);
            if (north < y) flat(s, a, north + down, c, b, top, c, shade, "north", ub, vc, ua, vc + 1, picture, 0);
            if (south < y) flat(s, a, south + down, d, b, top, d, shade, "south", ua, vd - 1, ub, vd, picture, 0);
            if (west < y) flat(s, a, west + down, c, a, top, d, shade, "west", ua, vc, ua + 1, vd, picture, 90);
            if (east < y) flat(s, b, east + down, c, b, top, d, shade, "east", ub - 1, vc, ub, vd, picture, 270);
        }
    }
    private static void flat(StringBuilder s, int x0, int y0, int z0, int x1, int y1, int z1, boolean shade, String side, int u0, int v0, int u1, int v1, String picture, int turn) {
        s.append(s.length() > 0 ? "," : "").append("{\"from\":[").append(x0).append(',').append(y0).append(',').append(z0).append("],\"to\":[").append(x1).append(',').append(y1).append(',').append(z1).append("],")
            .append(shade ? "" : "\"shade\":false,").append("\"faces\":{\"").append(side).append("\":{\"uv\":[").append(u0).append(',').append(v0).append(',').append(u1).append(',').append(v1)
            .append("],\"texture\":\"").append(picture).append('"').append(turn == 0 ? "" : ",\"rotation\":" + turn).append("}}}");
    }
}

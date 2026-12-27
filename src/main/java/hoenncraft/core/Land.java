package hoenncraft.core;

import java.util.Arrays;
import java.util.List;

/**
 * How high the land rises and how deep the sea goes where nobody can walk. The game is flat and seen from above, so
 * close to every path all stays as drawn; further away forests climb hills, rocks become mountains and the sea gets deep.
 */
final class Land {
    static final byte KEPT = 0, TREE = 1, ROCK = 2, SEA = 3, MEADOW = 4;
    private static final int TOP = 44;
    final int x0, z0, w, d;
    private final byte[] type;
    private final float[] lift, depth, wild;
    private final int[] relief;
    private final List<GameMap> maps;

    Land(World world, List<GameMap> maps, int margin) {
        this.maps = maps;
        int a = Integer.MAX_VALUE, b = Integer.MAX_VALUE, c = Integer.MIN_VALUE, e = Integer.MIN_VALUE;
        for (GameMap m : maps) { a = Math.min(a, m.worldX); b = Math.min(b, m.worldZ); c = Math.max(c, m.worldX + m.width); e = Math.max(e, m.worldZ + m.depth); }
        x0 = a - margin;
        z0 = b - margin;
        // A damaged file can place maps absurdly far apart.
        w = (int) Math.min(6000, (long) c - a + 2 * margin);
        d = (int) Math.min(6000, (long) e - b + 2 * margin);
        type = new byte[w * d];
        Arrays.fill(type, (byte) -1);
        float[] map = new float[w * d], sea = new float[w * d];
        wild = new float[w * d];
        Arrays.fill(map, 1e6F);
        for (GameMap m : maps) for (int i = 0; i < m.kind.length; i++) {
            if (!holds(m.worldX + i % m.width, m.worldZ + i / m.width)) continue;
            int at = (m.worldZ - z0 + i / m.width) * w + m.worldX - x0 + i % m.width;
            map[at] = 0;
            type[at] = switch (m.kind[i]) {
                case TREE -> TREE;
                case ROCK -> ROCK;
                case WATER -> SEA;
                default -> KEPT;
            };
        }
        for (int i = 0; i < type.length; i++) if (type[i] < 0) {
            GameMap m = nearest(maps, x0 + i % w, z0 + i / w);
            type[i] = switch (m.borderKind[border(m, x0 + i % w, z0 + i / w)]) {
                case TREE -> TREE;
                case ROCK, SOLID -> ROCK;
                case WATER -> SEA;
                default -> MEADOW;
            };
        }
        for (int i = 0; i < type.length; i++) {
            wild[i] = type[i] == KEPT || type[i] == SEA ? 0 : 1e6F;
            sea[i] = type[i] == SEA ? 1e6F : 0;
        }
        spread(map);
        spread(wild);
        spread(sea);
        lift = new float[w * d];
        depth = new float[w * d];
        for (int i = 0; i < type.length; i++) {
            int x = x0 + i % w, z = z0 + i / w;
            if (type[i] == SEA) {
                depth[i] = 3 + Math.min(12, Math.max(0, sea[i] - 1.5F) * 0.8F) * (0.55F + 0.8F * noise(x, z, 9));
                continue;
            }
            if (wild[i] <= 1.5F) continue;
            float far = Math.min(1, Math.max(0, (map[i] - 5) / 42)), ridge = 1 - Math.abs(2 * noise(x + 900, z, 38) - 1);
            far = far * far * (3 - 2 * far) * ridge * (0.45F + 0.75F * noise(x, z + 700, 17)) * 42;
            float near = type[i] == ROCK
                ? Math.min(20, (wild[i] - 1) * 1.8F * (0.45F + 1.0F * noise(x, z, 6)))
                : Math.min(10, (wild[i] - 2) * 0.6F * (0.25F + 1.2F * noise(x, z, 13)));
            lift[i] = near + far;
        }
        relief = hills(world, map);
        // Rounds off the seams between forest and rock.
        float[] soft = lift.clone();
        for (int z = 1; z < d - 1; z++) for (int x = 1; x < w - 1; x++) {
            int i = z * w + x;
            if (type[i] == SEA || type[i] == KEPT) continue;
            float sum = 0;
            for (int k = 0; k < 9; k++) sum += lift[i + (k / 3 - 1) * w + k % 3 - 1];
            soft[i] = lift[i] * 0.4F + sum / 9 * 0.6F;
        }
        for (int i = 0; i < soft.length; i++) lift[i] = Math.min(TOP, Math.min(soft[i], Math.max(0, (wild[i] - 1.45F) * (type[i] == ROCK ? 3 : 1.5F))));
    }

    // ---- ground you can walk on ----

    private int[] parent;
    private int find(int i) { while (parent[i] != i) i = parent[i] = parent[parent[i]]; return i; }
    private void join(int i, int j) { i = find(i); j = find(j); if (i != j) parent[Math.max(i, j)] = Math.min(i, j); }

    /**
     * Gives the flat routes their ups and downs. The land above a ledge is higher than the land below it, open country
     * rolls a little, and everything in between becomes a slope. Towns, houses, shores, bridges and stairs stay level.
     */
    private int[] hills(World world, float[] far) {
        int n = w * d;
        parent = new int[n];
        float[] g = new float[n], want = new float[n];
        boolean[] fixed = new boolean[n];
        byte[] ledge = new byte[n];
        for (int i = 0; i < n; i++) { parent[i] = i; fixed[i] = far[i] > 7 || type[i] == SEA || i % w < 1 || i % w >= w - 1 || i < w || i >= n - w; }
        for (GameMap m : maps) {
            boolean wide = m.type != 1 && m.type != 2;
            for (int i = 0; i < m.kind.length; i++) {
                int x = m.worldX + i % m.width, z = m.worldZ + i / m.width;
                if (!holds(x, z)) continue;
                int at = at(x, z);
                want[at] = wide ? Math.max(0, noise(x, z, 23) * 4.2F - 0.9F) : 0;
                if (fixed[at]) continue;
                int[] around = {at - 1, at + 1, at - w, at + w};
                if (m.kind[i] == GameMap.Kind.LEDGE) ledge[at] = (byte) (m.behaviour[i] - 55);
                if (m.house[i] != null || m.canopy[i] != null || m.isWarpCell(i % m.width, i / m.width) || m.ramp[i] != null || m.under[i] >= 0 || m.kind[i] == GameMap.Kind.BRIDGE
                    || !m.blocked[i] && (m.elevation[i] == 0 || m.elevation[i] == 15)) for (int j : around) if (type[j] != SEA) join(at, j);
                for (int k = 0; k < 2; k++) {
                    int j = m.index(i % m.width + (k == 0 ? 1 : 0), i / m.width + k);
                    if (j >= 0 && m.thing[i] != null && m.thing[i] == m.thing[j]) join(at, k == 0 ? at + 1 : at + w);
                }
            }
        }
        for (int i = 0; i < n; i++) if (type[i] == TREE && !fixed[i]) {
            World.Tree t = world.treeAt(x0 + i % w, z0 + i / w);
            for (int x : new int[] {t.leftX(), t.rightX()}) for (int z : new int[] {t.crown(), t.trunk()}) if (holds(x, z) && type[at(x, z)] == TREE) join(i, at(x, z));
        }
        // The shore is level with the sea.
        boolean[] shore = fixed.clone();
        for (int i = w; i < n - w; i++) if (type[i] == SEA) for (int k = 0; k < 9; k++) { int j = i + (k / 3 - 1) * w + k % 3 - 1; if (j >= 0 && j < n) shore[j] = true; }
        for (int i = 0; i < n; i++) g[i] = shore[i] ? 0 : want[i];
        for (int round = 0; round < 90; round++) for (int k = 0; k < n; k++) {
            int i = (round & 1) == 0 ? k : n - 1 - k;
            if (shore[i]) continue;
            float sum = 0;
            for (int way = 0; way < 4; way++) { int j = i + (way == 0 ? 1 : way == 1 ? -1 : way == 2 ? -w : w); sum += g[j] + STEP * (above(ledge[j], way ^ 1) - above(ledge[i], way)); }
            g[i] = sum / 4 * 0.93F + want[i] * 0.07F;
        }
        // Whole blocks, never more than one up or down from a cell to the next.
        int[] h = new int[n];
        for (int i = 0; i < n; i++) h[i] = shore[i] ? 0 : Math.max(0, Math.min(9, Math.round(g[i])));
        for (int i = 0; i < n; i++) { int r = find(i); h[r] = Math.min(h[r], h[i]); }
        for (boolean more = true, back = false; more; back = !back) {
            more = false;
            for (int k = 0; k < n; k++) {
                int i = back ? n - 1 - k : k, r = find(i), x = i % w;
                for (int way = 0; way < 4; way++) {
                    if (way == 0 && x == w - 1 || way == 1 && x == 0 || way == 2 && i < w || way == 3 && i >= n - w) continue;
                    int j = i + (way == 0 ? 1 : way == 1 ? -1 : way == 2 ? -w : w), limit = h[find(j)] + (above(ledge[i], way) > 0 ? 0 : 1);
                    if (h[r] > limit) { h[r] = limit; more = true; }
                }
            }
        }
        int[] out = new int[n];
        for (int i = 0; i < n; i++) out[i] = h[find(i)];
        parent = null;
        return out;
    }
    private static final float STEP = 1.9F;
    /** Is the side of a ledge in this direction (east, west, north, south) the upper one? */
    private static int above(byte ledge, int way) {
        return switch (ledge) {
            case 1 -> way == 1; case 2 -> way == 0; case 3 -> way == 3; case 4 -> way == 2;
            case 5 -> way == 1 || way == 3; case 6 -> way == 0 || way == 3; case 7 -> way == 1 || way == 2; case 8 -> way == 0 || way == 2;
            default -> false;
        } ? 1 : 0;
    }
    int relief(int x, int z) { return holds(x, z) ? relief[at(x, z)] : 0; }
    /** Passes the new heights on to the maps, once. */
    void raise() {
        java.util.Set<House> done = java.util.Collections.newSetFromMap(new java.util.IdentityHashMap<>());
        for (GameMap m : maps) for (int i = 0; i < m.height.length; i++) {
            int up = relief(m.worldX + i % m.width, m.worldZ + i / m.width);
            if (m.house[i] != null && done.add(m.house[i])) m.house[i].floor += up;
            if (up == 0) continue;
            m.height[i] += up;
            if (m.ramp[i] != null) for (int k = 0; k < 4; k++) m.ramp[i][k] += up;
            if (m.under[i] >= 0) m.under[i] += up;
        }
    }

    static int border(GameMap n, int x, int z) { return Math.floorMod(z - n.worldZ, 2) * 2 + Math.floorMod(x - n.worldX, 2); }
    static GameMap nearest(List<GameMap> maps, int x, int z) {
        GameMap best = maps.get(0);
        long least = Long.MAX_VALUE;
        for (GameMap m : maps) {
            long dx = Math.max(0, Math.max(m.worldX - x, x - (m.worldX + m.width - 1))), dz = Math.max(0, Math.max(m.worldZ - z, z - (m.worldZ + m.depth - 1))), dist = dx * dx + dz * dz;
            if (dist < least) { least = dist; best = m; }
        }
        return best;
    }

    /** Fills in how far every cell is from the nearest zero, in cells. */
    private void spread(float[] f) {
        float s = 1.4142F;
        for (int z = 0; z < d; z++) for (int x = 0; x < w; x++) {
            int i = z * w + x;
            if (x > 0) f[i] = Math.min(f[i], f[i - 1] + 1);
            if (z > 0) {
                f[i] = Math.min(f[i], f[i - w] + 1);
                if (x > 0) f[i] = Math.min(f[i], f[i - w - 1] + s);
                if (x < w - 1) f[i] = Math.min(f[i], f[i - w + 1] + s);
            }
        }
        for (int z = d - 1; z >= 0; z--) for (int x = w - 1; x >= 0; x--) {
            int i = z * w + x;
            if (x < w - 1) f[i] = Math.min(f[i], f[i + 1] + 1);
            if (z < d - 1) {
                f[i] = Math.min(f[i], f[i + w] + 1);
                if (x < w - 1) f[i] = Math.min(f[i], f[i + w + 1] + s);
                if (x > 0) f[i] = Math.min(f[i], f[i + w - 1] + s);
            }
        }
    }

    boolean holds(int x, int z) { return x >= x0 && z >= z0 && x < x0 + w && z < z0 + d; }
    private int at(int x, int z) { return Math.max(0, Math.min(d - 1, z - z0)) * w + Math.max(0, Math.min(w - 1, x - x0)); }
    /** How many blocks the ground of a cell is raised. */
    int lift(int x, int z) { return Math.round(lift[at(x, z)]); }
    /** The same for one block of it, so that slopes and cliffs are not made of squares. */
    int lift(int x, int z, int sx, int sz) {
        int own = at(x, z);
        if (lift[own] < 0.5F) return 0;
        float side = lift[at(x + (sx == 0 ? -1 : 1), z)], back = lift[at(x, z + (sz == 0 ? -1 : 1))], both = lift[at(x + (sx == 0 ? -1 : 1), z + (sz == 0 ? -1 : 1))];
        float mean = lift[own] * 0.5625F + side * 0.1875F + back * 0.1875F + both * 0.0625F;
        return Math.max(0, Math.round(mean + (lift[own] > 3 ? (hash(x * 2 + sx, z * 2 + sz) & 3) * 0.5F - 0.75F : 0)));
    }
    int depth(int x, int z) { return Math.max(3, Math.round(depth[at(x, z)])); }
    /** How far it is to the nearest place that looks the way the game drew it. */
    float wild(int x, int z) { return wild[at(x, z)]; }

    static int hash(int x, int z) {
        int h = x * 374761393 + z * 668265263;
        h = (h ^ h >>> 13) * 1274126177;
        return h ^ h >>> 16;
    }
    /** Smooth hills between 0 and 1; size is how many cells they are wide. */
    static float noise(int x, int z, int size) {
        int gx = Math.floorDiv(x, size), gz = Math.floorDiv(z, size);
        float fx = Math.floorMod(x, size) / (float) size, fz = Math.floorMod(z, size) / (float) size;
        fx = fx * fx * (3 - 2 * fx);
        fz = fz * fz * (3 - 2 * fz);
        float a = spot(gx, gz, size), b = spot(gx + 1, gz, size), c = spot(gx, gz + 1, size), e = spot(gx + 1, gz + 1, size);
        return (a + (b - a) * fx) * (1 - fz) + (c + (e - c) * fx) * fz;
    }
    private static float spot(int x, int z, int seed) { return (hash(x + seed * 7919, z - seed * 104729) & 0xFFFF) / 65535F; }
}

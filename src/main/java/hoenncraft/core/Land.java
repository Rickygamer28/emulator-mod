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
            type[at] = m.isLava(i) ? KEPT : switch (m.kind[i]) {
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
                ? Math.min(20, (wild[i] - 1) * 1.8F * (0.45F + 1.0F * noise(x, z, 6))) * (map[i] == 0 ? 1 : Math.min(1, map[i] / 8))
                : Math.min(10, (wild[i] - 2) * 0.6F * (0.25F + 1.2F * noise(x, z, 13)));
            lift[i] = near + far;
        }
        relief = hills(world, map);
        // Rounds off the seams between forest and rock.
        float[] soft = lift.clone();
        for (int z = 1; z < d - 1; z++) for (int x = 1; x < w - 1; x++) {
            int i = z * w + x;
            if (type[i] == SEA || type[i] == KEPT || looks[i] != null) continue;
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

    /** What a cell is for the lie of the land: scenery, a path, water, or a ledge. Level ones take no slope. */
    private static final byte OPEN = 1, WET = 2, STEEP = 3;
    private byte[] ground, ledge, dear;
    private boolean[] level, lip;
    /** Slopes that are already there: bit 0 to 3 for the way up from this cell. */
    private byte[] climbs;
    private short[][] flow;
    private static final int NEVER = 1000, WORTH = 90;
    /** The sea is this high, so that nothing needs to be lower than 0. */
    private int sea;
    int sea() { return sea; }

    /**
     * Gives the flat routes their ups and downs, the way the game means them. Above a ledge the land is one block higher
     * than below it, and everything else is level. As you can always walk around a ledge, there has to be a slope
     * somewhere: it goes where the way is narrowest, which is mostly from the end of the ledge to the next tree or rock.
     * When there is no good place for one, the ledge is just a low step.
     */
    private int[] hills(World world, float[] far) {
        int n = w * d;
        parent = new int[n];
        ground = new byte[n];
        ledge = new byte[n];
        dear = new byte[n];
        level = new boolean[n];
        lip = new boolean[n];
        climbs = new byte[n];
        flow = new short[4][n];
        for (int i = 0; i < n; i++) parent[i] = i;
        for (GameMap m : maps) for (int i = 0; i < m.kind.length; i++) {
            int mx = i % m.width, mz = i / m.width, x = m.worldX + mx, z = m.worldZ + mz;
            if (!holds(x, z) || edge(at(x, z))) continue;
            int at = at(x, z);
            boolean town = m.type == 1 || m.type == 2;
            if (m.kind[i] == GameMap.Kind.LEDGE) { ground[at] = STEEP; ledge[at] = (byte) (m.behaviour[i] - 55); }
            else if (m.kind[i] == GameMap.Kind.WATER) ground[at] = WET;
            else if (m.walkable(mx, mz) || m.isWarpCell(mx, mz)) ground[at] = OPEN;
            if (town) dear[at] += 2;
            lip[at] = m.lip[i];
            // Houses, bridges, stairs and shallows stand on level ground.
            boolean firm = m.house[i] != null || m.isWarpCell(mx, mz) || m.ramp[i] != null || m.under[i] >= 0 || m.kind[i] == GameMap.Kind.BRIDGE || m.kind[i] == GameMap.Kind.SHALLOW
                || !m.blocked[i] && (m.elevation[i] == 0 || m.elevation[i] == 15);
            if (firm) for (int k = 0; k < 9; k++) level[at + (k / 3 - 1) * w + k % 3 - 1] = true;
            if (m.thing[i] != null || m.canopy[i] != null) { if (!m.blocked[i]) level[at] = true; for (int k = 0; k < 9; k++) dear[at + (k / 3 - 1) * w + k % 3 - 1]++; }
            for (int k = 0; k < 2; k++) {
                int j = m.index(mx + (k == 0 ? 1 : 0), mz + k), to = k == 0 ? at + 1 : at + w;
                if (j < 0) continue;
                if (m.thing[i] != null && m.thing[i] == m.thing[j] && !(m.kind[i] == GameMap.Kind.SOLID && Cliff.spans(m.thing[i]) && m.cliff().look(i) != null) || m.house[i] != null && m.house[i] == m.house[j] || m.isLava(i) && m.isLava(j)) join(at, to);
                // What the game already drew higher keeps its own shape.
                if (m.height[i] != m.height[j]) level[at] = level[to] = true;
            }
        }
        for (int i = 0; i < n; i++) if (type[i] == TREE && ground[i] == 0 && !edge(i)) {
            World.Tree t = world.treeAt(x0 + i % w, z0 + i / w);
            for (int x : new int[] {t.leftX(), t.rightX()}) for (int z : new int[] {t.crown(), t.trunk()}) if (holds(x, z) && type[at(x, z)] == TREE && ground[at(x, z)] == 0) join(i, at(x, z));
        }
        int[] h = new int[n];
        boolean[] seen = new boolean[n];
        for (int i = 0; i < n; i++) if (ledge[i] > 0 && !seen[i]) {
            List<Integer> all = new java.util.ArrayList<>(List.of(i));
            seen[i] = true;
            // Ledges that nearly touch are one edge with a gap in it.
            for (int k = 0; k < all.size(); k++) for (int q = 0; q < 49; q++) {
                int c = all.get(k), dx = q % 7 - 3, dz = q / 7 - 3, j = c + dz * w + dx;
                boolean across = above(ledge[c], 0) + above(ledge[c], 1) > 0;
                if (j < 0 || j >= n || ledge[j] == 0 || seen[j] || Math.abs(across ? dx : dz) > 1 && above(ledge[c], across ? 0 : 2) == above(ledge[j], across ? 0 : 2) && above(ledge[c], across ? 1 : 3) == above(ledge[j], across ? 1 : 3) || !fits(c, j)) continue;
                // Two edges side by side, one step after the other, are two edges.
                if (across && dx != 0 && above(ledge[c], 0) == above(ledge[j], 0) && above(ledge[c], 1) == above(ledge[j], 1) && (alike(c, c + dx, 0) || alike(j, j - dx, 0))) continue;
                if (!across && dz != 0 && above(ledge[c], 2) == above(ledge[j], 2) && above(ledge[c], 3) == above(ledge[j], 3) && (alike(c, c + dz * w, 2) || alike(j, j - dz * w, 2))) continue;
                seen[j] = true;
                all.add(j);
            }
            edges++;
            if (terrace(all, h)) kept++;
            else flat.add(i);
        }
        survey();
        crags(h);
        settle(h);
        paths = new boolean[n];
        for (int i = 0; i < n; i++) paths[i] = ground[i] == OPEN || ground[i] == WET;
        parent = null; ground = ledge = dear = climbs = null; level = lip = null; flow = null;
        return h;
    }
    /** Ledges with the same height on both sides, for a look at why. */
    final List<Integer> flat = new java.util.ArrayList<>();
    final StringBuilder why = new StringBuilder();
    String flats() { StringBuilder b = new StringBuilder(); for (int i : flat) b.append(' ').append(x0 + i % w).append(',').append(z0 + i / w); return b.toString(); }
    private boolean alike(int a, int b, int way) { return b >= 0 && b < ledge.length && ledge[b] > 0 && above(ledge[a], way) == above(ledge[b], way) && above(ledge[a], way + 1) == above(ledge[b], way + 1); }
    /** How many cliffs beside a path became real ones, and how many there are. */
    int lifted, crags;
    /** Where the game keeps the paths above and below a cliff on one level, the upper one rises here too, with a slope where the stairs are. */
    private void crags(int[] h) {
        int n = w * d;
        for (int i = 0; i < n; i++) if (looks[i] != null && looks[i].steep() && ground[i] == 0) {
            int x = looks[i].x(), z = looks[i].z();
            ledge[i] = (byte) (x < 0 ? z > 0 ? 5 : z < 0 ? 7 : 1 : x > 0 ? z > 0 ? 6 : z < 0 ? 8 : 2 : z > 0 ? 3 : 4);
        }
        boolean[] seen = new boolean[n];
        for (int s = 0; s < n; s++) {
            if (seen[s] || looks[s] == null || !looks[s].steep() || ground[s] != 0) continue;
            List<Integer> all = new java.util.ArrayList<>(List.of(s));
            seen[s] = true;
            for (int k = 0; k < all.size(); k++) for (int q = 0; q < 9; q++) {
                int j = all.get(k) + (q / 3 - 1) * w + q % 3 - 1;
                if (seen[j] || looks[j] == null || !looks[j].steep() || ground[j] != 0 || !fits(all.get(k), j)) continue;
                seen[j] = true;
                all.add(j);
            }
            for (int rise = 0; rise < TERRACE; rise++) {
                java.util.Set<Integer> high = new java.util.LinkedHashSet<>(), low = new java.util.HashSet<>();
                for (int i : all) for (int way = 0; way < 4; way++) {
                    if (above(ledge[i], way) == 0 || above(ledge[i], way ^ 1) > 0) continue;
                    int a = beyond(i, way), b = beyond(i, way ^ 1);
                    if (a < 0 || b < 0 || own[a] + h[a] - own[b] - h[b] != rise) continue;
                    high.add(a);
                    low.add(b);
                }
                high.removeAll(low);
                if (high.isEmpty() || low.isEmpty()) break;
                crags++;
                if (!raise(new java.util.HashSet<>(all), high, low, h)) break;
                lifted++;
            }
        }
    }
    /** The first path on that side of a cliff, across the rest of the cliff; or -1. */
    private int beyond(int i, int way) {
        for (int k = 0, j = i + step(way); k < 4 && !edge(j); k++, j += step(way)) {
            if (ground[j] == OPEN) return j;
            if (looks[j] == null || !looks[j].steep()) return -1;
        }
        return -1;
    }
    private boolean edge(int i) { return i % w < 1 || i % w >= w - 1 || i < w || i >= w * d - w; }
    private int step(int way) { return way == 0 ? 1 : way == 1 ? -1 : way == 2 ? -w : w; }
    /** Do two ledges side by side belong together, with the same land above them? */
    private boolean fits(int i, int j) {
        for (int way = 0; way < 4; way++) if (j == i + step(way) && (above(ledge[i], way) > 0 || above(ledge[j], way ^ 1) > 0)) return false;
        if (ledge[i] == ledge[j]) return true;
        for (int way = 0; way < 4; way++) if (above(ledge[i], way) > 0 && above(ledge[j], way) > 0) return true;
        return false;
    }

    /** What it costs when the land goes up from b to a, with a slope on b. */
    private int price(int a, int b, int way) {
        if (ground[a] == WET || ground[b] == WET || ground[a] == STEEP || ground[b] == STEEP || level[a] || level[b]) return NEVER;
        if ((climbs[a] & 1 << way) != 0 || (climbs[b] & 1 << (way ^ 1)) != 0) return NEVER;
        int cost = 2 + dear[b];
        for (int k = 0; k < 4; k++) { int j = b + step(k); if (climbs[b] != 0 || climbs[j] != 0) { cost += 4; break; } }
        return cost;
    }
    /** Lifts the land above one ledge, by the cheapest line that parts it from the land below. */
    /** How many ledges there are, and how many became real edges; for the self-test. */
    int edges, kept;
    private boolean terrace(List<Integer> cells, int[] h) {
        java.util.Set<Integer> own = new java.util.HashSet<>(cells), high = new java.util.LinkedHashSet<>(), low = new java.util.HashSet<>(cells);
        for (int i : cells) for (int way = 0; way < 4; way++) {
            int j = i + step(way);
            if (ground[j] == 0 || own.contains(j)) continue;
            (above(ledge[i], way) > 0 ? high : low).add(j);
        }
        // No thin ridges: a few steps back the land is just as high, and in front just as low.
        for (int i : cells) for (int way = 0; way < 4; way++) {
            boolean up = above(ledge[i], way) > 0;
            if (!up && above(ledge[i], way ^ 1) == 0) continue;
            for (int k = 1, j = i + step(way); k <= 3 && !edge(j) && ground[j] == OPEN; k++, j += step(way)) (up ? high : low).add(j);
        }
        high.removeAll(cells);
        for (int i : high) if (low.contains(i)) { why.append(" both"); return false; }
        if (high.isEmpty()) why.append(" none");
        return !high.isEmpty() && raise(own, high, low, h);
    }
    private boolean raise(java.util.Set<Integer> own, java.util.Set<Integer> high, java.util.Set<Integer> low, int[] h) {
        List<Integer> touched = new java.util.ArrayList<>();
        int n = w * d, total = 0;
        boolean fine = false;
        byte[] from = new byte[n];
        int[] queue = new int[n];
        while (true) {
            int head = 0, tail = 0, end = -1;
            for (int i : high) { from[i] = 5; queue[tail++] = i; }
            search:
            while (head < tail) {
                int i = queue[head++];
                for (int way = 0; way < 4; way++) {
                    int j = i + step(way);
                    if (ground[j] == 0 || from[j] != 0 || barred(i, j, way, own)) continue;
                    if (price(i, j, way) - flow[way][i] <= 0) continue;
                    from[j] = (byte) (way + 1);
                    if (low.contains(j)) { end = j; break search; }
                    queue[tail++] = j;
                }
            }
            if (end < 0) {
                // The land that can still be reached is what goes up.
                fine = true;
                for (int k = 0; k < tail; k++) h[queue[k]]++;
                for (int k = 0; k < tail; k++) for (int way = 0; way < 4; way++) {
                    int i = queue[k], j = i + step(way);
                    if (ground[j] != 0 && from[j] == 0 && !barred(i, j, way, own)) climbs[j] |= 1 << (way ^ 1);
                }
                break;
            }
            int least = NEVER;
            for (int j = end; from[j] != 5; j -= step(from[j] - 1)) least = Math.min(least, price(j - step(from[j] - 1), j, from[j] - 1) - flow[from[j] - 1][j - step(from[j] - 1)]);
            for (int j = end; from[j] != 5; ) {
                int way = from[j] - 1, i = j - step(way);
                flow[way][i] += least;
                flow[way ^ 1][j] -= least;
                touched.add(i);
                touched.add(j);
                j = i;
            }
            total += least;
            if (total > WORTH) { why.append(" dear"); break; }
            for (int k = 0; k < tail; k++) from[queue[k]] = 0;
            from[end] = 0;
        }
        for (int i : touched) for (int way = 0; way < 4; way++) flow[way][i] = 0;
        return fine;
    }
    /** From the land above a ledge onto the ledge itself: that is the jump, not a way to walk. Other ledges stay whole. */
    private boolean barred(int i, int j, int way, java.util.Set<Integer> own) {
        return own.contains(j) && above(ledge[j], way ^ 1) > 0 || own.contains(i) && above(ledge[i], way) > 0;
    }

    // ---- mountains ----

    /** What the pictures say about each cell of a mountain; null elsewhere. */
    private Cliff.Look[] looks;
    /** The height that the game itself gives a cell, before the land is raised. */
    private int[] own;
    private boolean[] gate;
    private static final int TERRACE = 2;
    private void survey() {
        int n = w * d;
        looks = new Cliff.Look[n];
        own = new int[n];
        gate = new boolean[n];
        for (GameMap m : maps) {
            Cliff cliff = m.cliff();
            for (int i = 0; i < m.kind.length; i++) {
                int x = m.worldX + i % m.width, z = m.worldZ + i / m.width;
                if (!holds(x, z) || edge(at(x, z))) continue;
                looks[at(x, z)] = cliff.look(i);
                own[at(x, z)] = m.height[i];
                gate[at(x, z)] = m.isWarpCell(i % m.width, i / m.width);
            }
        }
        // A boulder or two are no mountain.
        boolean[] seen = new boolean[n];
        for (int s = 0; s < n; s++) {
            if (looks[s] == null || seen[s]) continue;
            List<Integer> all = new java.util.ArrayList<>(List.of(s));
            seen[s] = true;
            int steep = 0;
            for (int k = 0; k < all.size(); k++) {
                if (looks[all.get(k)].steep()) steep++;
                for (int way = 0; way < 4; way++) { int j = all.get(k) + step(way); if (looks[j] != null && !seen[j]) { seen[j] = true; all.add(j); } }
            }
            if (all.size() < 8 || steep < 4) for (int i : all) looks[i] = null;
        }
    }
    /** How much higher the top of cell j is than the top of its neighbour i, or NEVER when the pictures do not say. */
    private int climb(int i, int j, int way) {
        Cliff.Look a = looks[i], b = looks[j];
        int dx = way == 0 ? 1 : way == 1 ? -1 : 0, dz = way == 2 ? -1 : way == 3 ? 1 : 0;
        boolean from = a != null && a.steep(), to = b != null && b.steep();
        int up = from ? a.x() * dx + a.z() * dz : 0, on = to ? b.x() * dx + b.z() * dz : 0;
        if (!from && !to) return way == 2 && a != null && a.lip() ? -TERRACE : way == 3 && b != null && b.lip() ? TERRACE : 0;
        if (from && !to) return up > 0 ? 0 : up < 0 ? -TERRACE : NEVER;
        if (!from) return on > 0 ? TERRACE : on < 0 ? 0 : NEVER;
        if (up > 0 && on > 0) return TERRACE;
        if (up < 0 && on < 0) return -TERRACE;
        return up < 0 && on >= 0 || up == 0 && on > 0 ? NEVER : 0;
    }

    /** Finds the heights that agree best with all the cliffs in the pictures, starting from the paths, whose heights are known. */
    private void terraces(float[] g, boolean[] firm) {
        int n = w * d, count = 0;
        // The mountains themselves, and what stands on them or right beside them.
        byte[] far = new byte[n];
        int[] cells = new int[n];
        for (int i = 0; i < n; i++) if (looks[i] != null) { far[i] = 1; cells[count++] = i; }
        for (int k = 0; k < count; k++) if (far[cells[k]] < 12) for (int way = 0; way < 4; way++) { int j = cells[k] + step(way); if (!edge(j) && far[j] == 0 && !firm[j]) { far[j] = (byte) (far[cells[k]] + 1); cells[count++] = j; } }
        java.util.Arrays.sort(cells, 0, count);
        int[] to = new int[count * 4];
        for (int k = 0; k < count; k++) for (int way = 0; way < 4; way++) {
            int i = cells[k], j = i + step(way), up = looks[i] == null && looks[j] == null ? 0 : climb(j, i, way ^ 1);
            to[k * 4 + way] = up == NEVER ? NEVER : looks[i] == null && looks[j] == null ? 0 : up + own[j] - own[i];
        }
        for (int round = 0; round < 700; round++) for (int q = 0; q < count; q++) {
            int k = (round & 1) == 0 ? q : count - 1 - q, i = cells[k];
            if (firm[i]) continue;
            float sum = 0, links = 0;
            for (int way = 0; way < 4; way++) if (to[k * 4 + way] != NEVER) {
                int j = i + step(way);
                // Forests beside a mountain follow it, not the other way round.
                float much = looks[i] == null || looks[j] != null || firm[j] ? 1 : 0.02F;
                sum += (g[j] + to[k * 4 + way]) * much;
                links += much;
            }
            if (links == 0) continue;
            float next = g[i] + 1.7F * (sum / links - g[i]);
            g[i] = Math.max(-own[i], Math.min(TOP + 2, next));
        }
        for (int i = 0; i < n; i++) if (looks[i] != null) lift[i] = 0;
    }

    /** Measures everything from the sea, and brings the scenery in line with the paths beside it. */
    private void settle(int[] h) {
        int n = w * d, tail = 0;
        int[] part = new int[n], queue = new int[n];
        boolean[] free = new boolean[n];
        // Pieces of land that hang together, over ledges as well.
        List<int[]> parts = new java.util.ArrayList<>();
        for (int i = 0; i < n; i++) if (ground[i] != 0 && part[i] == 0) {
            int head = 0, size = 0;
            boolean door = false, stone = false;
            tail = 0;
            queue[tail++] = i;
            part[i] = parts.size() + 1;
            java.util.Map<Integer, Integer> waters = new java.util.HashMap<>();
            while (head < tail) {
                int c = queue[head++];
                door |= gate[c] || ground[c] == STEEP;
                for (int way = 0; way < 4; way++) stone |= looks[c + step(way)] != null;
                if (ground[c] == WET) waters.merge(h[c], 1, Integer::sum);
                for (int way = 0; way < 4; way++) { int j = c + step(way); if (ground[j] != 0 && part[j] == 0) { part[j] = part[i]; queue[tail++] = j; } }
            }
            int most = waters.entrySet().stream().max(java.util.Map.Entry.<Integer, Integer>comparingByValue().thenComparing(java.util.Map.Entry.comparingByKey())).map(java.util.Map.Entry::getKey).orElse(0);
            // A bit of ground up on a mountain that nobody can get to goes up with the mountain.
            if (stone && !door && waters.isEmpty() && tail <= 300) {
                for (int k = 0; k < tail; k++) { part[queue[k]] = 0; ground[queue[k]] = 0; free[queue[k]] = true; join(queue[k], i); }
                continue;
            }
            parts.add(new int[] {tail, waters.isEmpty() ? 0 : 1, most});
        }
        // The biggest piece with water sets the level of the sea; the others follow what is next to them.
        int main = -1;
        for (int i = 0; i < parts.size(); i++) if (main < 0 || parts.get(i)[1] > parts.get(main)[1] || parts.get(i)[1] == parts.get(main)[1] && parts.get(i)[0] > parts.get(main)[0]) main = i;
        boolean[] done = new boolean[parts.size() + 1], firm = new boolean[n];
        int[] near = new int[n];
        Arrays.fill(near, Integer.MIN_VALUE);
        List<List<Integer>> cells = new java.util.ArrayList<>();
        for (int i = 0; i <= parts.size(); i++) cells.add(new java.util.ArrayList<>());
        for (int i = 0; i < n; i++) if (part[i] > 0) cells.get(part[i]).add(i);
        tail = 0;
        if (main >= 0) { done[main + 1] = true; for (int i : cells.get(main + 1)) { near[i] = h[i] - parts.get(main)[2]; queue[tail++] = i; } }
        else { near[0] = 0; queue[tail++] = 0; }
        for (int head = 0; head < tail; head++) {
            int i = queue[head], x = i % w;
            for (int way = 0; way < 4; way++) {
                if (way == 0 && x == w - 1 || way == 1 && x == 0 || way == 2 && i < w || way == 3 && i >= n - w) continue;
                int j = i + step(way);
                if (near[j] != Integer.MIN_VALUE) continue;
                if (part[j] == 0) { near[j] = near[i]; queue[tail++] = j; continue; }
                done[part[j]] = true;
                int by = near[i] - h[j];
                for (int c : cells.get(part[j])) if (near[c] == Integer.MIN_VALUE) { near[c] = h[c] + by; queue[tail++] = c; }
            }
        }
        // Houses, things and trees stand on one height each.
        java.util.Map<Integer, java.util.Map<Integer, Integer>> votes = new java.util.HashMap<>();
        for (int i = 0; i < n; i++) if (ground[i] == 0 && (find(i) != i || type[i] == KEPT)) votes.computeIfAbsent(find(i), k -> new java.util.HashMap<>()).merge(near[i], 1, Integer::sum);
        // So do things on a mountain, as long as no path runs beside them.
        java.util.Set<Integer> high = new java.util.HashSet<>(), beside = new java.util.HashSet<>();
        for (int i = 0; i < n; i++) if (ground[i] == 0 && type[i] == KEPT && !edge(i)) for (int way = 0; way < 4; way++) { if (looks[i + step(way)] != null) high.add(find(i)); if (ground[i + step(way)] != 0) beside.add(find(i)); }
        for (int i = 0; i < n; i++) if (ground[i] == 0 && type[i] == KEPT && high.contains(find(i)) && !beside.contains(find(i))) free[i] = true;
        float[] g = new float[n];
        for (int i = 0; i < n; i++) {
            g[i] = near[i];
            firm[i] = ground[i] != 0 || type[i] == KEPT && !free[i];
            if (ground[i] == 0 && type[i] == SEA) { firm[i] = true; boolean lake = false; for (int k = 0; k < 4 && !edge(i); k++) lake |= ground[i + step(k)] == WET; if (!lake) g[i] = 0; }
            if (edge(i)) { firm[i] = true; g[i] = 0; }
        }
        for (int i = 0; i < n; i++) if (firm[i] && ground[i] == 0 && type[i] == KEPT && !edge(i))
            g[i] = votes.get(find(i)).entrySet().stream().max(java.util.Map.Entry.<Integer, Integer>comparingByValue().thenComparing(e -> -e.getKey())).get().getKey();
        for (int round = 0; round < 80; round++) for (int k = 0; k < n; k++) {
            int i = (round & 1) == 0 ? k : n - 1 - k;
            if (!firm[i]) g[i] = (g[i - 1] + g[i + 1] + g[i - w] + g[i + w]) / 4;
        }
        terraces(g, firm);
        float[] sum = new float[n];
        int[] count = new int[n];
        for (int i = 0; i < n; i++) { sum[find(i)] += g[i]; count[find(i)]++; }
        int lowest = 0;
        for (int i = 0; i < n; i++) { h[i] = Math.round(firm[i] ? g[i] : sum[find(i)] / count[find(i)]); lowest = Math.min(lowest, h[i]); }
        for (int i = 0; i < n; i++) if (lip[i]) { int top = Integer.MIN_VALUE; for (int way = 0; way < 4; way++) if (ground[i + step(way)] == OPEN) top = Math.max(top, h[i + step(way)]); if (top != Integer.MIN_VALUE) h[i] = top; }
        sea = Math.min(16, -lowest);
        for (int i = 0; i < n; i++) h[i] = Math.max(0, h[i] + sea);
    }
    /** Is the side of a ledge in this direction (east, west, north, south) the upper one? */
    private static int above(byte ledge, int way) {
        return switch (ledge) {
            case 1 -> way == 1; case 2 -> way == 0; case 3 -> way == 3; case 4 -> way == 2;
            case 5 -> way == 1 || way == 3; case 6 -> way == 0 || way == 3; case 7 -> way == 1 || way == 2; case 8 -> way == 0 || way == 2;
            default -> false;
        } ? 1 : 0;
    }
    /** Is this cell part of a mountain whose shape is known? */
    boolean mountain(int x, int z) { return holds(x, z) && looks[at(x, z)] != null; }
    /** Is this a piece of cliff that is no higher than the path in front of it? */
    boolean ridge(int x, int z) {
        if (!mountain(x, z)) return false;
        Cliff.Look l = looks[at(x, z)];
        for (int k = 1; k <= 2; k++) {
            int j = at(x - l.x() * k, z - l.z() * k), i = at(x, z);
            if (paths[j]) return own[j] + relief[j] >= own[i] + relief[i];
        }
        return false;
    }
    private boolean[] paths;
    int relief(int x, int z) { return holds(x, z) ? relief[at(x, z)] : sea; }
    /** Passes the new heights on to the maps, once. */
    void raise() {
        // All water that hangs together is level, whatever is around it. Only waterfalls join two heights.
        boolean[] wet = new boolean[relief.length], seen = new boolean[relief.length];
        for (GameMap m : maps) for (int i = 0; i < m.kind.length; i++) {
            int x = i % m.width, z = i / m.width;
            if (holds(m.worldX + x, m.worldZ + z) && m.behaviour[i] != 19 && (m.kind[i] == GameMap.Kind.WATER || m.isWetCell(x, z))) wet[at(m.worldX + x, m.worldZ + z)] = true;
        }
        for (int s = 0; s < wet.length; s++) {
            if (!wet[s] || seen[s]) continue;
            java.util.ArrayList<Integer> all = new java.util.ArrayList<>(java.util.List.of(s));
            java.util.Map<Integer, Integer> count = new java.util.TreeMap<>();
            seen[s] = true;
            for (int k = 0; k < all.size(); k++) {
                int i = all.get(k);
                count.merge(relief[i], 1, Integer::sum);
                for (int way = 0; way < 4; way++) {
                    int j = i + step(way);
                    if (j < 0 || j >= wet.length || way < 2 && j / w != i / w || !wet[j] || seen[j]) continue;
                    seen[j] = true;
                    all.add(j);
                }
            }
            int level = count.entrySet().stream().max(java.util.Map.Entry.<Integer, Integer>comparingByValue().thenComparing(java.util.Map.Entry.comparingByKey())).get().getKey();
            for (int i : all) relief[i] = level;
        }
        // A house stands as high as the ground in front of it, whatever is behind it.
        java.util.Map<House, java.util.Map<Integer, Integer>> front = new java.util.IdentityHashMap<>();
        for (GameMap m : maps) for (int i = 0; i + m.width < m.height.length; i++) if (m.house[i] != null && m.house[i + m.width] != m.house[i] && m.walkable(i % m.width, i / m.width + 1))
            front.computeIfAbsent(m.house[i], k -> new java.util.TreeMap<>()).merge(relief(m.worldX + i % m.width, m.worldZ + i / m.width + 1), m.isWarpCell(i % m.width, i / m.width) ? 50 : 1, Integer::sum);
        for (GameMap m : maps) for (int i = 0; i < m.height.length; i++) if (m.house[i] != null && front.containsKey(m.house[i]) && holds(m.worldX + i % m.width, m.worldZ + i / m.width))
            relief[at(m.worldX + i % m.width, m.worldZ + i / m.width)] = front.get(m.house[i]).entrySet().stream().max(java.util.Map.Entry.comparingByValue()).get().getKey();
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

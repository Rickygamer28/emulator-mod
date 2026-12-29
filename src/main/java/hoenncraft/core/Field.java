package hoenncraft.core;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;

/**
 * What stands around a battle. The middle is always level and open; from there on it is the real land around the player:
 * the same trees, houses, rocks and cliffs, where they really are. Whatever is too close is moved outwards, and where
 * there is little to see, more of what grows nearby is added. Nothing here changes the world; it is only drawn.
 */
public final class Field {
    /** A block to draw. Its position counts from the middle of the battle and the level of the ground; bits of faces: up, north, south, west, east. */
    public record Put(String block, int x, int y, int z, int faces) { }
    public static final int ALL = 63, FAR = 34;
    /** How far from the middle everything is level and empty. */
    public final int open;
    private static final int MOST = 90000;

    /** 0 under the open sky, 1 in a cave, 2 in a building, 3 at the bottom of the sea. */
    public final int kind;
    /** The battle takes place on water. */
    public final boolean water;
    /** The plain ground, for the four blocks of a cell, or null on water. */
    public final String[] ground;
    /** What the ground looks like further away, by (z + FAR) * SIDE + x + FAR: null as in the middle, "" for water. */
    public final String[] floor = new String[SIDE * SIDE];
    public static final int SIDE = FAR * 2;
    public final List<Put> blocks = new ArrayList<>();
    /** In a building: what its walls are made of, from the floor up, for two columns beside each other. */
    public final String[][] wall;
    /** In a building: how far away the walls are. */
    public static final int ROOM = 14;

    private final World world;
    private final int bx, by, bz;
    private final double fx, fz;
    private final Map<Long, String[]> columns = new HashMap<>();
    private final Random random;
    private int size;

    private record Prop(String kind, int x0, int z0, int x1, int z1, List<Put> parts, int size) {
        double cx() { return (x0 + x1 + 1) / 2.0; }
        double cz() { return (z0 + z1 + 1) / 2.0; }
        double half() { return Math.max(x1 - x0 + 1, z1 - z0 + 1) / 2.0; }
        /** The closest it gets to the middle. */
        double near(double mx, double mz) { double dx = Math.max(0, Math.max(x0 + mx, -(x1 + 1 + mx))), dz = Math.max(0, Math.max(z0 + mz, -(z1 + 1 + mz))); return Math.sqrt(dx * dx + dz * dz); }
    }

    /**
     * @param x the middle of the battle in blocks, and y the first block above the ground there
     * @param fx the direction from the player's side to the other
     * @param spots where they stand, counted from the middle: x, z and how much room they need
     */
    public Field(World world, int x, int y, int z, double fx, double fz, List<double[]> spots) {
        this.world = world;
        bx = x; by = y; bz = z;
        double l = Math.sqrt(fx * fx + fz * fz);
        this.fx = l == 0 ? 0 : fx / l;
        this.fz = l == 0 ? -1 : fz / l;
        double apart = 0;
        for (double[] s : spots) apart = Math.max(apart, Math.hypot(s[0], s[1]));
        open = (int) Math.max(11, Math.min(20, apart + 6));
        random = new Random(x * 73856093L ^ z * 19349663L);
        World.Cell cell = world.cell(x, z);
        GameMap m = cell == null ? null : cell.map();
        kind = m == null ? 0 : m.inside() ? 2 : m.type == 5 ? 3 : m.cave() ? 1 : 0;
        // The most common piece of ground around here, a whole cell at a time.
        Map<List<String>, Integer> count = new HashMap<>();
        int wet = 0, dry = 0;
        for (int dz = -4; dz <= 4; dz++) for (int dx = -4; dx <= 4; dx++) {
            List<String> four = new ArrayList<>();
            for (int k = 0; k < 4; k++) {
                int a = ((x >> 1) + dx) * 2 + k % 2 - bx, b = ((z >> 1) + dz) * 2 + k / 2 - bz;
                String s = at(a, -1, b);
                if (isWater(s) || isWater(at(a, -2, b)) && !solid(s)) wet++;
                else if (solid(s) && !solid(at(a, 0, b))) { four.add(s); dry++; }
            }
            if (four.size() == 4) count.merge(four, dx * dx + dz * dz < 5 ? 3 : 1, Integer::sum);
        }
        water = wet > dry;
        List<String> most = water ? null : count.entrySet().stream().max(Map.Entry.<List<String>, Integer>comparingByValue().thenComparing(e -> e.getKey().toString())).map(Map.Entry::getKey).orElse(null);
        if (most == null && !water) {
            // Not one whole cell that is level: then the nearest piece of ground will do.
            String any = null;
            for (int r = 0; r <= 12 && any == null; r++) for (int dz = -r; dz <= r && any == null; dz++) for (int dx = -r; dx <= r && any == null; dx++) for (int dy = 0; dy > -4; dy--) {
                String s = at(dx, dy, dz);
                if (solid(s) && s.startsWith("hoenncraft:") && !solid(at(dx, dy + 1, dz))) { any = s; break; }
            }
            if (any != null) most = List.of(any, any, any, any);
        }
        ground = most == null ? null : most.toArray(new String[0]);
        wall = kind == 2 ? walls() : null;
        List<Prop> all = props();
        if (kind == 2) furnish(all); else land(all, spots);
        columns.clear();
    }

    // ---- reading the world ----

    private String[] column(int x, int z) { return columns.computeIfAbsent((long) x << 32 ^ z & 0xFFFFFFFFL, k -> world.column(bx + x, bz + z)); }
    private String at(int x, int y, int z) { String[] c = column(x, z); return by + y < 0 || by + y >= c.length ? null : c[by + y]; }
    private static boolean isWater(String b) { return b != null && (b.contains("water") || b.startsWith("seagrass")); }
    /** Ground and rock, as opposed to things that stand on it. */
    private static boolean solid(String b) { return b != null && (b.startsWith("hoenncraft:ground_") || b.equals("dirt") || b.equals("stone") || b.equals("bedrock") || b.equals("sand") || b.equals("gravel") || b.equals("sandstone") || b.equals("grass_block") || b.equals("smooth_stone")); }
    private static boolean thing(String b) { return b != null && (b.startsWith("hoenncraft:object_") || b.startsWith("hoenncraft:over_") || b.startsWith("hoenncraft:building_") || b.startsWith("hoenncraft:grass_")); }

    /** Everything that stands around here, each thing whole. */
    private List<Prop> props() {
        List<Prop> out = new ArrayList<>();
        Set<List<Object>> seen = new HashSet<>();
        int reach = FAR / 2 + 1;
        GameMap home = kind == 2 ? world.cell(bx, bz).map() : null;
        for (int dz = -reach; dz <= reach; dz++) for (int dx = -reach; dx <= reach; dx++) {
            World.Standing p = world.standing((bx >> 1) + dx, (bz >> 1) + dz, home);
            if (p == null || !seen.add(List.of(p.kind(), p.x0(), p.z0(), p.x1(), p.z1()))) continue;
            if (p.x1() - p.x0() > 16 || p.z1() - p.z0() > 16) continue;
            int x0 = p.x0() * 2 - bx, z0 = p.z0() * 2 - bz, x1 = p.x1() * 2 + 1 - bx, z1 = p.z1() * 2 + 1 - bz, low = 999, size = 0;
            List<Put> parts = new ArrayList<>();
            for (int z = z0; z <= z1; z++) for (int x = x0; x <= x1; x++) {
                String[] c = column(x, z);
                for (int y = 1; y < c.length; y++) if (thing(c[y])) { parts.add(new Put(c[y], x, y - by, z, ALL)); low = Math.min(low, y - by); size += world.art.weight(c[y]); }
            }
            if (!parts.isEmpty()) out.add(new Prop(p.kind(), x0, z0, x1, z1, parts, size));
        }
        return out;
    }

    // ---- under the open sky and in caves ----

    /** How high the land stands at a place outside the open circle: 0 is level with the battle, less is lower. */
    private int height(int x, int z) {
        int h = 0;
        if (!solid(at(x, -1, z))) { while (h > -12 && !solid(at(x, h - 1, z)) && !isWater(at(x, h - 1, z))) h--; return h; }
        while (h < 24 && solid(at(x, h, z))) h++;
        return h;
    }
    private static double far(int x, int z) { return Math.sqrt((x + 0.5) * (x + 0.5) + (z + 0.5) * (z + 0.5)); }
    /** It rises gently towards the outside, so that nobody fights at the bottom of a pit. */
    private int most(double d) { return (int) Math.max(0, Math.min(kindly(d), kind == 1 ? 11 : 20)); }
    private double kindly(double d) { return (d - open) * 0.9 + 1; }

    private void land(List<Prop> all, List<double[]> spots) {
        List<int[]> taken = new ArrayList<>();
        List<Prop> keep = new ArrayList<>(), push = new ArrayList<>();
        for (Prop p : all) {
            if (p.kind.equals("grass") || p.kind.equals("flower")) { if (p.near(0, 0) >= open) keep.add(p); continue; }
            if (p.near(0, 0) >= open - 0.5) keep.add(p); else push.add(p);
        }
        Comparator<Prop> first = Comparator.comparingDouble(p -> p.near(0, 0) * (p.cx() * fx + p.cz() * fz > 0 ? 1 : 1.9));
        keep.sort(Comparator.<Prop>comparingInt(p -> p.kind.equals("house") ? 0 : 1).thenComparing(first));
        push.sort(Comparator.<Prop>comparingInt(p -> p.kind.equals("house") ? 0 : 1).thenComparing(first));
        // What was in the way stands a little further out, in the same direction.
        int pushed = 0;
        for (Prop p : push) {
            if (pushed >= 14) break;
            double d = Math.sqrt(p.cx() * p.cx() + p.cz() * p.cz()), a = d < 0.5 ? Math.atan2(fz, fx) : Math.atan2(p.cz(), p.cx());
            for (int t = 0; t < 10; t++) {
                double r = open + 1 + p.half() * 1.3 + (t % 3) * 2.5, b = a + (t % 2 == 0 ? 1 : -1) * (t / 2) * 0.35;
                if (settle(p, (int) Math.round(Math.cos(b) * r - p.cx()), (int) Math.round(Math.sin(b) * r - p.cz()), taken, keep)) { pushed++; break; }
            }
        }
        int standing = pushed;
        List<Prop> plants = new ArrayList<>(), tufts = new ArrayList<>(), flowers = new ArrayList<>();
        for (Prop p : all) (p.kind.equals("grass") ? tufts : p.kind.equals("flower") ? flowers : plants).add(p);
        plants.removeIf(p -> !p.kind.equals("tree") && !p.kind.equals("rock"));
        for (Prop p : keep) {
            if (size + p.size > MOST) continue;
            if (clash(taken, p.x0, p.z0, p.x1, p.z1)) continue;
            int up = 99;
            for (int z = p.z0; z <= p.z1; z++) for (int x = p.x0; x <= p.x1; x++) up = Math.min(up, shown(x, z));
            int real = p.parts.stream().mapToInt(Put::y).min().orElse(0);
            add(p, 0, (p.kind.equals("house") ? Math.max(0, up) : Math.min(Math.max(real, 0), Math.max(0, up))) - real, 0);
            if (!p.kind.equals("grass") && !p.kind.equals("flower")) standing++;
        }
        // An empty plain still has something growing on it.
        for (int t = 0; t < 60 && standing < 16 && !plants.isEmpty(); t++) {
            Prop p = plants.get(random.nextInt(plants.size()));
            double a = Math.atan2(fz, fx) + random.nextGaussian() * 1.1, r = open + 2 + p.half() + random.nextDouble() * 15;
            if (settle(p, (int) Math.round(Math.cos(a) * r - p.cx()), (int) Math.round(Math.sin(a) * r - p.cz()), taken, keep)) standing++;
        }
        strew(tufts, 34, spots, taken);
        strew(flowers, 10, spots, taken);
        terrain(taken);
    }
    /** Grass and flowers of the same kind between the fighters and the edge, but not under anybody's feet. */
    private void strew(List<Prop> what, int n, List<double[]> spots, List<int[]> taken) {
        what.removeIf(p -> p.near(0, 0) > 9);
        for (int t = 0; t < n * 3 && n > 0 && !what.isEmpty(); t++) {
            Prop p = what.get(random.nextInt(what.size()));
            double a = random.nextDouble() * Math.PI * 2, r = 4 + random.nextDouble() * (open - 4);
            int x = (int) Math.round(Math.cos(a) * r / 2) * 2, z = (int) Math.round(Math.sin(a) * r / 2) * 2;
            boolean free = true;
            for (double[] s : spots) free &= Math.hypot(x + 1 - s[0], z + 1 - s[1]) > s[2] + 1.6;
            // Not in front of the camera, which stands behind the player's side.
            free &= (x + 1) * fx + (z + 1) * fz > -1 || Math.abs((x + 1) * fz - (z + 1) * fx) > 5;
            if (!free || clash(taken, x, z, x + 1, z + 1)) continue;
            taken.add(new int[] {x, z, x + 1, z + 1});
            add(p, x - p.x0, -p.parts.stream().mapToInt(Put::y).min().orElse(0), z - p.z0);
            n--;
        }
    }
    private boolean settle(Prop p, int dx, int dz, List<int[]> taken, List<Prop> keep) {
        int x0 = p.x0 + dx, z0 = p.z0 + dz, x1 = p.x1 + dx, z1 = p.z1 + dz;
        if (size + p.size > MOST || x0 < -FAR || z0 < -FAR || x1 >= FAR || z1 >= FAR || clash(taken, x0, z0, x1, z1)) return false;
        boolean house = p.kind.equals("house");
        if (!house) for (Prop k : keep) if (x0 <= k.x1 && x1 >= k.x0 && z0 <= k.z1 && z1 >= k.z0) return false;
        if (!house) for (int z = z0; z <= z1; z++) for (int x = x0; x <= x1; x++) if (shown(x, z) != 0 || isWater(at(x, -1, z))) return false;
        taken.add(new int[] {x0, z0, x1, z1});
        add(p, dx, -p.parts.stream().mapToInt(Put::y).min().orElse(0), dz);
        return true;
    }
    private static boolean clash(List<int[]> taken, int x0, int z0, int x1, int z1) {
        for (int[] t : taken) if (x0 <= t[2] && x1 >= t[0] && z0 <= t[3] && z1 >= t[1]) return true;
        return false;
    }
    private void add(Prop p, int dx, int dy, int dz) {
        size += p.size;
        for (Put q : p.parts) blocks.add(new Put(q.block, q.x + dx, q.y + dy, q.z + dz, ALL));
    }

    private final Map<Long, Integer> heights = new HashMap<>();
    private int shown(int x, int z) {
        double d = far(x, z);
        if (d < open || d >= FAR) return 0;
        return heights.computeIfAbsent((long) x << 32 ^ z & 0xFFFFFFFFL, k -> Math.min(height(x, z), most(d)));
    }
    /** Cliffs and mountains outside the circle, and the paths and lakes there. */
    private void terrain(List<int[]> taken) {
        for (int z = -FAR; z < FAR; z++) for (int x = -FAR; x < FAR; x++) {
            double d = far(x, z);
            if (d < open || d >= FAR) continue;
            boolean level = clash(taken, x, z, x, z);
            int h = level ? 0 : shown(x, z);
            if (h <= 0) {
                String top = at(x, h - 1, z);
                if (!level) floor[(z + FAR) * SIDE + x + FAR] = isWater(top) || isWater(at(x, h - 2, z)) ? "" : solid(top) && !top.equals("dirt") ? top : null;
                continue;
            }
            int[] beside = {level(x, z - 1, taken), level(x, z + 1, taken), level(x - 1, z, taken), level(x + 1, z, taken)};
            String rock = null;
            for (int y = Math.min(h, 23); y >= 0 && rock == null; y--) if (solid(at(x, y, z)) && at(x, y, z).startsWith("hoenncraft:")) rock = at(x, y, z);
            if (rock == null) rock = ground == null ? null : ground[(x + bx & 1) + (z + bz & 1) * 2];
            for (int y = 0; y < h; y++) {
                int faces = y == h - 1 ? 1 : 0;
                for (int k = 0; k < 4; k++) if (beside[k] <= y) faces |= 2 << k;
                String b = at(x, y, z);
                if (faces == 0 || b == null) continue;
                // Bare earth below a tree or a path looks like what lies on top of it.
                if (!b.startsWith("hoenncraft:")) b = rock;
                if (b == null) continue;
                blocks.add(new Put(b, x, y, z, faces));
            }
        }
    }
    private int level(int x, int z, List<int[]> taken) { return clash(taken, x, z, x, z) ? 0 : Math.max(0, shown(x, z)); }

    // ---- in a building ----

    /** The most common piece of its back wall. */
    private String[][] walls() {
        Map<List<String>, Integer> count = new HashMap<>();
        GameMap m = world.cell(bx, bz).map();
        for (int lz = 0; lz < m.depth - 1; lz++) for (int lx = 0; lx < m.width; lx++) {
            if (!m.isWall(lx, lz) || m.isWall(lx, lz + 1)) continue;
            int x = (m.worldX + lx) * 2 - bx, z = (m.worldZ + lz) * 2 + 1 - bz;
            if (solid(at(x, 0, z + 1)) || solid(at(x + 1, 0, z + 1)) || !solid(at(x, -1, z + 1))) continue;
            List<String> stack = new ArrayList<>();
            for (int k = 0; k < 2; k++) for (int y = 0; y < 4; y++) if (solid(at(x + k, y, z)) && at(x + k, y, z).startsWith("hoenncraft:")) stack.add(at(x + k, y, z));
            if (stack.size() == 8) count.merge(stack, 1, Integer::sum);
        }
        List<String> most = count.entrySet().stream().max(Map.Entry.<List<String>, Integer>comparingByValue().thenComparing(e -> e.getKey().toString())).map(Map.Entry::getKey).orElse(null);
        return most == null ? null : new String[][] {most.subList(0, 4).toArray(new String[0]), most.subList(4, 8).toArray(new String[0])};
    }

    /** The furniture of the room, moved to its walls. */
    private void furnish(List<Prop> all) {
        List<int[]> taken = new ArrayList<>();
        all.removeIf(p -> p.x1 - p.x0 > 9 || p.z1 - p.z0 > 9);
        all.sort(Comparator.comparingDouble(p -> p.near(0, 0)));
        int n = 0;
        for (Prop p : all) {
            if (n >= 26 || size + p.size > MOST) break;
            double most = Math.max(0.5, Math.max(Math.abs(p.cx()), Math.abs(p.cz())));
            for (int t = 0; t < 8; t++) {
                // Along the wall behind it, or beside it.
                double r = ROOM - 0.5 - p.half() - (t % 2) * 3, x = p.cx() / most * r, z = p.cz() / most * r, slide = (t / 2) * 3 * (t % 4 < 2 ? 1 : -1);
                if (Math.abs(x) > Math.abs(z)) z = Math.max(-r, Math.min(r, z + slide)); else x = Math.max(-r, Math.min(r, x + slide));
                int dx = (int) Math.round(x - p.cx()), dz = (int) Math.round(z - p.cz()), x0 = p.x0 + dx, z0 = p.z0 + dz, x1 = p.x1 + dx, z1 = p.z1 + dz;
                if (x0 < -ROOM || z0 < -ROOM || x1 >= ROOM || z1 >= ROOM || Math.hypot(x, z) - p.half() < 6 || clash(taken, x0 - 1, z0 - 1, x1 + 1, z1 + 1)) continue;
                // The way of the camera stays free.
                double along = x * fx + z * fz;
                if (along < -3 && Math.abs(x * fz - z * fx) < 5) continue;
                taken.add(new int[] {x0, z0, x1, z1});
                add(p, dx, -Math.min(0, p.parts.stream().mapToInt(Put::y).min().orElse(0)), dz);
                n++;
                break;
            }
        }
    }
}

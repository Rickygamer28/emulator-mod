package hoenncraft.core;

import java.io.IOException;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** Every map laid out in one big world: Hoenn itself around 0,0 and all interiors far to the east. */
public final class World {
    public static final int GROUND = 64, FLOOR = 58, HEIGHT = 128;
    private static final int INTERIORS_X = 20000, GAP = 64;
    private static final int LITTLEROOT_GROUP = 0, LITTLEROOT_MAP = 9;

    public record Spot(double x, double y, double z) {}

    public final List<GameMap> maps = new ArrayList<>();
    private final Map<Integer, GameMap> byId = new HashMap<>();
    private final Map<Long, List<GameMap>> byChunk = new HashMap<>();
    private final List<GameMap> outdoors = new ArrayList<>();
    private final GameMap home;

    public World(Rom rom) throws IOException {
        Tiles tiles = new Tiles(rom);
        int[][] headers = rom.findMaps();
        for (int g = 0; g < headers.length; g++) for (int m = 0; m < headers[g].length; m++) {
            if (headers[g][m] < 0) continue;
            GameMap map;
            try {
                map = new GameMap(rom, tiles, g, m, headers[g][m]);
            } catch (RuntimeException broken) {
                continue; // One damaged map should not cost us the rest of the region.
            }
            maps.add(map);
            byId.put(g << 8 | m, map);
        }
        home = map(LITTLEROOT_GROUP, LITTLEROOT_MAP);
        if (home == null) throw new IOException("Littleroot Town is missing from this file");

        Set<GameMap> placed = new HashSet<>();
        outdoors.addAll(join(home, placed));
        int x = INTERIORS_X, z = 0, rowDepth = 0;
        for (GameMap m : outdoors) m.outdoors = true;
        for (GameMap start : maps) {
            if (placed.contains(start)) continue;
            List<GameMap> area = join(start, placed);
            int minX = 0, minZ = 0, maxX = 0, maxZ = 0;
            for (GameMap m : area) {
                minX = Math.min(minX, m.worldX);
                minZ = Math.min(minZ, m.worldZ);
                maxX = Math.max(maxX, m.worldX + m.width);
                maxZ = Math.max(maxZ, m.worldZ + m.depth);
            }
            if (x > INTERIORS_X + 3000) { x = INTERIORS_X; z += rowDepth + GAP; rowDepth = 0; }
            for (GameMap m : area) { m.worldX += x - minX; m.worldZ += z - minZ; }
            x += maxX - minX + GAP;
            rowDepth = Math.max(rowDepth, maxZ - minZ);
        }
        for (GameMap m : maps)
            for (int cx = m.worldX >> 4; cx <= m.worldX + m.width - 1 >> 4; cx++)
                for (int cz = m.worldZ >> 4; cz <= m.worldZ + m.depth - 1 >> 4; cz++)
                    byChunk.computeIfAbsent(key(cx, cz), k -> new ArrayList<>()).add(m);
    }

    /** Follows the game's own map edges, so neighbouring routes line up exactly. */
    private List<GameMap> join(GameMap start, Set<GameMap> placed) {
        List<GameMap> area = new ArrayList<>();
        ArrayDeque<GameMap> queue = new ArrayDeque<>();
        start.worldX = start.worldZ = 0;
        placed.add(start);
        queue.add(start);
        while (!queue.isEmpty()) {
            GameMap a = queue.poll();
            area.add(a);
            for (GameMap.Link l : a.links) {
                GameMap b = map(l.group(), l.map());
                if (b == null || l.direction() < 1 || l.direction() > 4 || !placed.add(b)) continue;
                switch (l.direction()) {
                    case 1 -> { b.worldX = a.worldX + l.offset(); b.worldZ = a.worldZ + a.depth; }
                    case 2 -> { b.worldX = a.worldX + l.offset(); b.worldZ = a.worldZ - b.depth; }
                    case 3 -> { b.worldX = a.worldX - b.width; b.worldZ = a.worldZ + l.offset(); }
                    default -> { b.worldX = a.worldX + a.width; b.worldZ = a.worldZ + l.offset(); }
                }
                queue.add(b);
            }
        }
        return area;
    }

    private static long key(int cx, int cz) { return (long) cx << 32 | cz & 0xFFFFFFFFL; }
    public GameMap map(int group, int num) { return byId.get(group << 8 | num); }

    public GameMap at(int x, int z) {
        List<GameMap> here = byChunk.get(key(x >> 4, z >> 4));
        if (here != null) for (GameMap m : here) if (m.index(x - m.worldX, z - m.worldZ) >= 0) return m;
        return null;
    }

    // ---- turning a position into blocks ----

    /** The blocks at one x/z, indexed by y. Null means air. */
    public String[] column(int x, int z) {
        String[] c = new String[HEIGHT];
        GameMap m = at(x, z);
        if (m != null) {
            int lx = x - m.worldX, lz = z - m.worldZ, i = m.index(lx, lz);
            if (m.house[i] != null) buildHouse(c, m, lx, lz, i);
            else build(c, m, x, z, m.kind[i], m.colour[i], m.height[i], m.rise[i]);
            if (m.house[i] == null && m.isWarpCell(lx, lz)) decorateWarp(c, m, lx, lz, i);
        } else if (x < INTERIORS_X - 5000) {
            GameMap n = nearest(x, z);
            int i = (Math.floorMod(z - n.worldZ, 2)) * 2 + Math.floorMod(x - n.worldX, 2);
            GameMap.Kind k = n.borderKind[i];
            build(c, n, x, z, k, n.borderColour[i], 0, 3);
        } else if (besideMap(x, z)) {
            // Invisible walls, so nobody walks off the edge of a room.
            for (int y = FLOOR; y < GROUND + 24; y++) c[y] = "barrier";
        }
        return c;
    }

    private boolean besideMap(int x, int z) {
        for (int dz = -1; dz <= 1; dz++) for (int dx = -1; dx <= 1; dx++) if (at(x + dx, z + dz) != null) return true;
        return false;
    }

    private static int noise(int x, int z) {
        int h = x * 374761393 + z * 668265263;
        h = (h ^ h >>> 13) * 1274126177;
        return (h ^ h >>> 16) & 0x7FFFFFFF;
    }

    private GameMap.Kind kindAt(int x, int z) {
        GameMap m = at(x, z);
        if (m != null) return m.kind[m.index(x - m.worldX, z - m.worldZ)];
        GameMap n = nearest(x, z);
        return n.borderKind[Math.floorMod(z - n.worldZ, 2) * 2 + Math.floorMod(x - n.worldX, 2)];
    }

    /** Four cells share one trunk, and every tree has its own height. */
    private void tree(String[] c, GameMap m, int x, int z, int top) {
        if (m.inside()) { c[top + 1] = "oak_leaves"; return; }
        int seed = noise(x >> 1, z >> 1), tall = 4 + seed % 3;
        String leaves = seed / 3 % 7 == 0 ? "spruce_leaves" : seed / 3 % 7 == 1 ? "birch_leaves" : "oak_leaves";
        boolean trunk = (x & 1) == 0 && (z & 1) == 0 || kindAt(x & ~1, z & ~1) != GameMap.Kind.TREE;
        if (trunk) {
            for (int y = 1; y < tall; y++) c[top + y] = leaves.replace("leaves", "log");
            c[top + tall] = c[top + tall + 1] = leaves;
            return;
        }
        for (int y = tall - 1; y <= tall - noise(x, z) % 2; y++) c[top + y] = leaves;
        c[top + tall - 1] = leaves;
        // The edge of a wood still has to stop you, just as it does in the game.
        for (int dz = -1; dz <= 1; dz++) for (int dx = -1; dx <= 1; dx++) {
            GameMap.Kind k = kindAt(x + dx, z + dz);
            if (k == GameMap.Kind.TREE) continue;
            c[top + 1] = noise(z, x) % 4 == 0 ? "flowering_azalea_leaves" : leaves;
            for (int y = 2; y < tall - 1; y++) c[top + y] = "barrier";
            return;
        }
    }

    private void buildHouse(String[] c, GameMap m, int x, int z, int i) {
        House h = m.house[i];
        int top = GROUND + h.floor() / 2, tall = h.width() >= 8 ? 4 : 3;
        int south = m.run(x, z, 0, 1), north = m.run(x, z, 0, -1), east = m.run(x, z, 1, 0), west = m.run(x, z, -1, 0);
        c[FLOOR] = "bedrock";
        for (int y = FLOOR + 1; y < top; y++) c[y] = "dirt";
        c[top] = "stone_bricks";
        boolean front = south == 0, side = east == 0 || west == 0, edge = front || north == 0 || side;
        boolean corner = side && (front || north == 0);
        for (int y = 1; y <= tall; y++) c[top + y] = corner ? "stripped_spruce_log" : edge ? h.wall() : "ochre_froglight";
        boolean window = !corner && (front ? (x - h.doorX() & 1) == 1 : side && (south & 1) == 1);
        if (window) c[top + 2] = "glass";

        int step = Math.min(3, Math.min(south, north));
        boolean ridge = Math.abs(south - north) <= 1 || Math.min(south, north) >= 3;
        for (int y = 0; y < step; y++) c[top + tall + 1 + y] = side ? h.wall() : h.roof();
        c[top + tall + 1 + step] = h.roofStairs() == null || ridge ? h.roof() : h.roofStairs() + (south < north ? "[facing=north]" : "[facing=south]");

        if (m.isWarpCell(x, z)) {
            c[top] = "polished_andesite";
            c[top + 1] = "spruce_door[facing=north,half=lower]";
            c[top + 2] = "spruce_door[facing=north,half=upper]";
        }
    }

    /** What the sign, bookshelf or machine at x/z says, or null. */
    public String text(int x, int z) {
        GameMap m = at(x, z);
        return m == null ? null : m.text[m.index(x - m.worldX, z - m.worldZ)];
    }

    private GameMap nearest(int x, int z) {
        GameMap best = home;
        long bestD = Long.MAX_VALUE;
        for (GameMap m : outdoors) {
            long dx = Math.max(0, Math.max(m.worldX - x, x - (m.worldX + m.width - 1)));
            long dz = Math.max(0, Math.max(m.worldZ - z, z - (m.worldZ + m.depth - 1)));
            long dist = dx * dx + dz * dz;
            if (dist < bestD) { bestD = dist; best = m; }
        }
        return best;
    }

    private void build(String[] c, GameMap m, int x, int z, GameMap.Kind kind, int colour, int half, int rise) {
        if (kind == GameMap.Kind.VOID) {
            if (!m.outdoors) for (int y = FLOOR; y < GROUND + 24; y++) c[y] = "barrier";
            return;
        }
        c[FLOOR] = "bedrock";
        int top = GROUND + half / 2;
        boolean slab = (half & 1) == 1;
        if (kind == GameMap.Kind.WATER || kind == GameMap.Kind.SHALLOW) {
            int bed = kind == GameMap.Kind.WATER ? GROUND - 3 : GROUND - 2;
            for (int y = FLOOR + 1; y < bed; y++) c[y] = "stone";
            c[bed] = "sandstone";
            for (int y = bed + 1; y < GROUND; y++) c[y] = "water";
            return;
        }
        if (kind == GameMap.Kind.BRIDGE) {
            for (int y = FLOOR + 1; y < GROUND - 3; y++) c[y] = "stone";
            c[GROUND - 3] = "sandstone";
            c[GROUND - 2] = c[GROUND - 1] = "water";
            c[top] = "spruce_planks";
            return;
        }
        boolean built = m.inside();
        String fill = built || m.cave() ? "stone" : "dirt";
        for (int y = FLOOR + 1; y < top; y++) c[y] = fill;
        String surface = switch (kind) {
            case SAND -> "sand";
            case ICE -> "packed_ice";
            case TREE, GRASS, LONG_GRASS, LEDGE, SIGN -> built ? Colours.built(colour) : "grass_block";
            case ROCK -> Colours.rock(colour, noise(x, z));
            default -> built || kind == GameMap.Kind.SOLID ? Colours.built(colour) : Colours.ground(colour);
        };
        c[top] = surface;
        if (surface.equals("sand") || surface.equals("red_sand") || surface.equals("gravel")) c[top - 1] = "sandstone";
        if (slab) c[top + 1] = built ? "smooth_stone_slab" : "stone_slab";
        switch (kind) {
            case GRASS -> c[top + 1] = "short_grass";
            case LONG_GRASS -> c[top + 1] = "fern";
            case LEDGE -> { c[top] = "dirt"; c[top + 1] = "grass_block"; }
            case TREE -> tree(c, m, x, z, top);
            case SIGN -> c[top + 1] = "oak_sign";
            case ROCK -> { for (int y = 1; y <= rise; y++) c[top + y] = Colours.rock(colour, noise(x + y * 31, z)); }
            case SOLID -> { for (int y = 1; y <= rise; y++) c[top + y] = surface; }
            default -> { }
        }
    }

    private void decorateWarp(String[] c, GameMap m, int lx, int lz, int i) {
        int top = GROUND + m.height[i] / 2;
        if (!m.isDoor(lx, lz)) {
            if (c[top + 1] == null) c[top + 1] = "red_carpet";
            return;
        }
        // Leave a two-high opening and carry the wall on above it.
        c[top] = "polished_andesite";
        c[top + 1] = c[top + 2] = null;
        int above = m.index(lx, lz - 1);
        if (above < 0 || m.rise[above] == 0) return;
        String wall = m.kind[above] == GameMap.Kind.ROCK ? Colours.rock(m.colour[above], noise(lx, lz)) : Colours.built(m.colour[above]);
        int wallTop = GROUND + m.height[above] / 2 + m.rise[above];
        for (int y = top + 3; y <= Math.max(wallTop, top + 3); y++) c[y] = wall;
    }

    /** The names of all blocks that can appear, so they can be checked against the real game. */
    public static List<String> blockNames() {
        List<String> names = Colours.all();
        names.addAll(List.of("barrier", "bedrock", "stone", "dirt", "sandstone", "water", "spruce_planks", "sand", "packed_ice", "grass_block",
            "smooth_stone_slab", "stone_slab", "short_grass", "fern", "oak_log", "oak_leaves", "polished_andesite", "red_carpet",
            "spruce_leaves", "birch_leaves", "flowering_azalea_leaves", "spruce_log", "birch_log", "oak_sign", "glass", "ochre_froglight",
            "stripped_spruce_log", "stone_bricks", "cobblestone", "cobbled_deepslate", "tuff",
            "spruce_door[facing=north,half=lower]", "spruce_door[facing=north,half=upper]"));
        names.addAll(House.names());
        return names;
    }

    // ---- moving around ----

    public Spot start() {
        return home.warps.length > 0 ? arrive(home, home.warps[0].x(), home.warps[0].z()) : centre(home);
    }

    /** Where to stand after arriving at a cell: in front of a door, or on the cell itself. */
    private Spot arrive(GameMap m, int x, int z) {
        if (m.isDoor(x, z) && m.walkable(x, z + 1)) z++;
        return m.walkable(x, z) ? stand(m, x, z) : centre(m);
    }

    private Spot stand(GameMap m, int x, int z) {
        return new Spot(m.worldX + x + 0.5, GROUND + 1 + m.height[m.index(x, z)] / 2.0, m.worldZ + z + 0.5);
    }

    private Spot centre(GameMap m) {
        int cx = m.width / 2, cz = m.depth / 2, bx = cx, bz = cz, best = Integer.MAX_VALUE;
        for (int z = 0; z < m.depth; z++) for (int x = 0; x < m.width; x++) {
            int dist = Math.abs(x - cx) + Math.abs(z - cz);
            if (dist < best && m.walkable(x, z) && !m.isWarpCell(x, z)) { best = dist; bx = x; bz = z; }
        }
        return stand(m, bx, bz);
    }

    public boolean isWarp(int x, int z) { return warpAt(x, z) != null; }

    private GameMap.Warp warpAt(int x, int z) {
        GameMap m = at(x, z);
        if (m == null || !m.isWarpCell(x - m.worldX, z - m.worldZ)) return null;
        for (GameMap.Warp w : m.warps) if (w.x() == x - m.worldX && w.z() == z - m.worldZ) return w;
        return null;
    }

    /** Where the door at x/z leads. Null means "back the way you came" (lifts, link rooms and so on). */
    public Spot destination(int x, int z) {
        GameMap.Warp w = warpAt(x, z);
        if (w == null || w.dynamic()) return null;
        GameMap to = map(w.group(), w.map());
        if (to == null) return null;
        if (w.warpId() >= to.warps.length) return centre(to);
        GameMap.Warp t = to.warps[w.warpId()];
        return arrive(to, t.x(), t.z());
    }

    /** Where to put someone who comes back out through the warp at x/z. */
    public Spot comeBack(int x, int z) {
        GameMap m = at(x, z);
        return m == null ? start() : arrive(m, x - m.worldX, z - m.worldZ);
    }
}

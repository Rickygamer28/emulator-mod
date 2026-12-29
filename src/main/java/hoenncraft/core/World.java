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
    public static final int GROUND = 64, FLOOR = 44, HEIGHT = 128;
    private static final int INTERIORS_X = 20000, GAP = 260;
    /** One tile of the game is this many blocks wide. Everything public here takes block positions. */
    public static final int SCALE = 2;
    private static final int LITTLEROOT_GROUP = 0, LITTLEROOT_MAP = 9;

    public record Spot(double x, double y, double z) {}

    public final List<GameMap> maps = new ArrayList<>();
    private final Map<Integer, GameMap> byId = new HashMap<>();
    private final Map<Long, List<GameMap>> byChunk = new HashMap<>();
    private final List<GameMap> outdoors = new ArrayList<>();
    private final GameMap home;
    public final Art art = new Art();
    /** The shape of the land: Hoenn itself first, then the woods and mountain tops that are maps of their own. */
    List<Land> lands() { return lands; }
    private final List<Land> lands = new ArrayList<>();
    private final Map<Land, List<GameMap>> landMaps = new HashMap<>();
    /** The maps whose land is being shaped at the moment. */
    private List<GameMap> shaping;
    private Land land(int x, int z) {
        if (x < INTERIORS_X - 5000) return lands.isEmpty() ? null : lands.get(0);
        for (int i = 1; i < lands.size(); i++) if (lands.get(i).holds(x, z)) return lands.get(i);
        return null;
    }

    /** What the overview pictures show. */
    record TileInfo(int[] picture, GameMap.Kind kind) { }
    final Finder finder;
    public final Book book;
    /** Tiles that some script puts down, by map: they need their pictures too. */
    private final Map<Integer, Set<Integer>> laterTiles;
    final Map<String, House> houses = new java.util.LinkedHashMap<>();
    final Map<String, TileInfo> blockedTiles = new java.util.TreeMap<>();

    public World(Rom rom) throws IOException { this(rom, new Rules(List.of())); }

    public World(Rom rom, Rules rules) throws IOException {
        book = new Book(rom);
        Tiles tiles = new Tiles(rom);
        int[][] headers = rom.findMaps();
        for (int g = 0; g < headers.length; g++) for (int m = 0; m < headers[g].length; m++) {
            if (headers[g][m] < 0) continue;
            GameMap map;
            try {
                map = new GameMap(rom, tiles, rules, g, m, headers[g][m]);
            } catch (RuntimeException broken) {
                continue; // One damaged map should not cost us the rest of the region.
            }
            maps.add(map);
            byId.put(g << 8 | m, map);
        }
        home = map(LITTLEROOT_GROUP, LITTLEROOT_MAP);
        if (home == null) throw new IOException("Littleroot Town is missing from this file");

        Set<GameMap> placed = new HashSet<>();
        List<List<GameMap>> areas = new ArrayList<>();
        outdoors.addAll(join(home, placed));
        int x = INTERIORS_X, z = 0, rowDepth = 0;
        for (GameMap m : outdoors) m.outdoors = true;
        for (GameMap start : maps) {
            if (placed.contains(start)) continue;
            List<GameMap> area = join(start, placed);
            areas.add(area);
            int minX = 0, minZ = 0, maxX = 0, maxZ = 0;
            for (GameMap m : area) {
                minX = Math.min(minX, m.worldX);
                minZ = Math.min(minZ, m.worldZ);
                maxX = Math.max(maxX, m.worldX + m.width);
                maxZ = Math.max(maxZ, m.worldZ + m.depth);
            }
            if (x > INTERIORS_X + 8000) { x = INTERIORS_X; z += rowDepth + GAP; rowDepth = 0; }
            for (GameMap m : area) { m.worldX += x - minX; m.worldZ += z - minZ; }
            x += maxX - minX + GAP;
            rowDepth = Math.max(rowDepth, maxZ - minZ);
        }
        for (GameMap m : maps)
            for (int cx = m.worldX >> 4; cx <= m.worldX + m.width - 1 >> 4; cx++)
                for (int cz = m.worldZ >> 4; cz <= m.worldZ + m.depth - 1 >> 4; cz++)
                    byChunk.computeIfAbsent(key(cx, cz), k -> new ArrayList<>()).add(m);
        finder = new Finder(maps, rules);
        for (GameMap m : maps) for (int i = 0; i < m.kind.length; i++) {
            if (m.house[i] != null) houses.putIfAbsent(m.house[i].model.title, m.house[i]);
            else if (!m.inside() && (m.kind[i] == GameMap.Kind.TREE || m.kind[i] == GameMap.Kind.ROCK || m.kind[i] == GameMap.Kind.SOLID && m.thing[i] == null && Pixels.solid(m.cutout(m.id[i])) >= 20))
                blockedTiles.putIfAbsent(m.tileName(m.id[i]), new TileInfo(m.picture(m.id[i]), m.kind[i]));
        }
        lands.add(new Land(this, outdoors, 110));
        for (List<GameMap> area : areas) if (area.stream().anyMatch(GameMap::openAir)) { shaping = area; Land l = new Land(this, area, 70); lands.add(l); landMaps.put(l, area); }
        for (Land l : lands) l.raise();
        findPeak();
        laterTiles = book.complete ? Crawler.tiles(this) : Map.of();
        numberPictures();
    }

    /** How much was found, for the log. */
    public String summary() {
        return finder.things.size() + " different objects, " + houses.size() + " buildings, " + blockedTiles.size() + " tree and rock tiles"
            + (finder.failed.isEmpty() ? "" : ", left flat: " + finder.failed)
            + ", ground " + art.used(Art.Family.GROUND) + ", over " + art.used(Art.Family.OVER) + ", refused " + art.refused()
            + (troubles == 0 ? "" : ", " + troubles + " plain spots, first: " + trouble);
    }

    /** Visits everything once, always in the same order, so each picture always gets the same block. */
    private void numberPictures() {
        List<GameMap> order = new ArrayList<>(outdoors);
        for (GameMap m : maps) if (!m.outdoors) order.add(m);
        for (GameMap m : order) {
            for (int z = 0; z < m.depth * 2; z++) for (int x = 0; x < m.width * 2; x++) column(m.worldX * 2 + x, m.worldZ * 2 + z);
            if (m.inside()) for (int z = -2; z < m.depth * 2 + 2; z++) for (int x = -2; x < m.width * 2 + 2; x++) if (x < 0 || z < 0 || x >= m.width * 2 || z >= m.depth * 2) column(m.worldX * 2 + x, m.worldZ * 2 + z);
            if (m.cave()) for (int z = -2; z < m.depth * 2 + 2; z++) for (int x = -2; x < m.width * 2 + 2; x++) if (x < 0 || z < 0 || x >= m.width * 2 || z >= m.depth * 2) column(m.worldX * 2 + x, m.worldZ * 2 + z);
            if (m.outdoors || m.openAir()) for (int z = -8; z < m.depth * 2 + 8; z++) for (int x = -8; x < m.width * 2 + 8; x++) if (x < 0 || z < 0 || x >= m.width * 2 || z >= m.depth * 2) column(m.worldX * 2 + x, m.worldZ * 2 + z);
            if (m.outdoors || m.openAir()) for (int i = 0; i < 16; i++)
                build(new String[HEIGHT], m, m.worldX, m.worldZ, i >> 2 & 1, i >> 3, m.borderKind[i & 3], m.borderId[i & 3], 0, 1);
        }
        for (GameMap m : order) for (int t : laterTiles.getOrDefault(m.key(), Set.of())) for (int q = 0; q < 4; q++) replaced(new String[HEIGHT], m, 0, t >> 1, (t & 1) != 0, q >> 1, q & 1);
        // Tiles that the game puts down in its own machine code: cracked ice, and the switches and beams of the electric gym.
        extra(15, 0, 0x20E);
        for (int id : new int[] {0x205, 0x206, 0x21A, 0x220, 0x221, 0x222, 0x223, 0x230, 0x231, 0x232, 0x233, 0x238, 0x239, 0x23A, 0x23B, 0x251}) extra(10, 0, id);
        for (int id : new int[] {0x228, 0x229, 0x22A, 0x22B, 0x240, 0x241, 0x242, 0x243, 0x248, 0x249, 0x250}) extra(10, 0, id | 0x400);
        art.close();
    }
    private void extra(int group, int num, int tile) {
        GameMap m = map(group, num);
        if (m != null && book.complete) for (int q = 0; q < 4; q++) replaced(new String[HEIGHT], m, 0, tile & 0x3FF, tile >= 0x400, q >> 1, q & 1);
    }

    private record Joint(GameMap from, GameMap to, GameMap.Link link, int open, int turn) { }
    /**
     * Follows the game's own map edges, so neighbouring routes line up exactly. Not all of the game's round trips add up:
     * a few come out two tiles off. Roads are joined first, then the sea, so such a gap ends up where nobody walks.
     */
    private List<GameMap> join(GameMap start, Set<GameMap> placed) {
        List<GameMap> area = new ArrayList<>();
        java.util.PriorityQueue<Joint> queue = new java.util.PriorityQueue<>(java.util.Comparator.<Joint>comparingInt(j -> -j.open).thenComparingInt(Joint::turn));
        int turn = 0;
        start.worldX = start.worldZ = 0;
        placed.add(start);
        for (GameMap a = start; a != null; ) {
            area.add(a);
            for (GameMap.Link l : a.links) {
                GameMap b = map(l.group(), l.map());
                if (b != null && l.direction() >= 1 && l.direction() <= 4 && !placed.contains(b)) queue.add(new Joint(a, b, l, open(a, b, l), turn++));
            }
            a = null;
            while (a == null && !queue.isEmpty()) {
                Joint j = queue.poll();
                if (!placed.add(j.to)) continue;
                int[] at = corner(j.from, j.to, j.link);
                a = j.to;
                a.worldX = j.from.worldX + at[0];
                a.worldZ = j.from.worldZ + at[1];
            }
        }
        return area;
    }
    /** Where a neighbour begins, seen from a map: below it, above it, to the left or to the right. */
    private static int[] corner(GameMap a, GameMap b, GameMap.Link l) {
        return switch (l.direction()) {
            case 1 -> new int[] {l.offset(), a.depth};
            case 2 -> new int[] {l.offset(), -b.depth};
            case 3 -> new int[] {-b.width, l.offset()};
            default -> new int[] {a.width, l.offset()};
        };
    }
    /** 2 when you can walk from one map to the other, 1 when you can swim, 0 when only the scenery meets. */
    private static int open(GameMap a, GameMap b, GameMap.Link l) {
        int[] at = corner(a, b, l);
        boolean upright = l.direction() < 3;
        int best = 0;
        for (int i = 0; i < (upright ? a.width : a.depth); i++) {
            int x = upright ? i : l.direction() == 3 ? 0 : a.width - 1, z = !upright ? i : l.direction() == 2 ? 0 : a.depth - 1;
            int u = (upright ? x : l.direction() == 3 ? -1 : a.width) - at[0], v = (!upright ? z : l.direction() == 2 ? -1 : a.depth) - at[1];
            if (a.isOpenWater(x, z) && b.isOpenWater(u, v)) best = Math.max(best, 1);
            else if (a.walkable(x, z) && b.walkable(u, v)) return 2;
        }
        return best;
    }
    /** The cell that lies beyond the edge of a map, the way the game counts: from neighbour to neighbour. */
    public Cell beyond(GameMap m, int x, int z) {
        for (int hop = 0; hop < 12; hop++) {
            if (m.index(x, z) >= 0) return new Cell(m, x, z);
            GameMap next = null;
            for (GameMap.Link l : m.links) {
                GameMap b = map(l.group(), l.map());
                if (b == null || l.direction() < 1 || l.direction() > 4) continue;
                boolean there = switch (l.direction()) { case 1 -> z >= m.depth; case 2 -> z < 0; case 3 -> x < 0; default -> x >= m.width; };
                int[] at = corner(m, b, l);
                int along = l.direction() < 3 ? x - at[0] : z - at[1];
                if (!there || along < 0 || along >= (l.direction() < 3 ? b.width : b.depth)) continue;
                next = b;
                x -= at[0];
                z -= at[1];
                break;
            }
            if (next == null) return null;
            m = next;
        }
        return null;
    }

    private static long key(int cx, int cz) { return (long) cx << 32 | cz & 0xFFFFFFFFL; }
    public GameMap map(int group, int num) { return byId.get(group << 8 | num); }

    /** The map at a tile (not block) position. */
    private GameMap at(int x, int z) {
        List<GameMap> here = byChunk.get(key(x >> 4, z >> 4));
        if (here != null) for (GameMap m : here) if (m.index(x - m.worldX, z - m.worldZ) >= 0) return m;
        return null;
    }

    // ---- turning a position into blocks ----

    private int troubles;
    private String trouble;
    int troubles() { return troubles; }

    /** Which part of which object or building a block shows; x, y and z say how far the block is from the corner of that part. */
    public record Owner(String name, Thing.Spot spot, java.util.Set<Thing.Spot> all, int x, int y, int z) { }
    private final ThreadLocal<Map<Integer, Owner>> notes = new ThreadLocal<>();
    private void note(int y, String name, Thing.Spot spot, Map<Thing.Spot, Piece> model, int dx, int dy, int dz) {
        Map<Integer, Owner> list = notes.get();
        if (list != null) list.put(y, new Owner(name, spot, model.keySet(), dx, dy, dz));
    }
    /** What the block at this place belongs to, when it is one of the wanted objects; otherwise null. */
    public Owner owner(int blockX, int blockY, int blockZ, java.util.Set<String> wanted) {
        Cell cell = cell(blockX, blockZ);
        if (cell == null) return null;
        GameMap m = cell.map();
        int i = m.index(cell.x(), cell.z());
        House h = m.house[i] != null ? m.house[i] : m.canopy[i];
        boolean any = h != null && wanted.contains(h.model.title);
        for (GameMap.Placed p : m.pieces.getOrDefault(i, java.util.List.of())) any |= wanted.contains(p.name());
        if (!any) return null;
        Map<Integer, Owner> list = new HashMap<>();
        notes.set(list);
        try { column(blockX, blockZ); } finally { notes.remove(); }
        Owner found = list.get(blockY);
        return found != null && wanted.contains(found.name()) ? found : null;
    }
    /** The names of everything that can be replaced. */
    public java.util.Set<String> names() {
        java.util.Set<String> all = new java.util.HashSet<>(finder.projects.keySet());
        for (House h : houses.values()) all.add(h.model.title);
        return all;
    }

    /** The blocks at one x/z, indexed by y. Null means air. */
    public String[] column(int blockX, int blockZ) {
        try {
            return compose(blockX, blockZ);
        } catch (RuntimeException e) {
            // Leave a plain spot rather than losing the whole world.
            troubles++;
            if (trouble == null) trouble = e + " at " + blockX + ", " + blockZ + " in " + (e.getStackTrace().length > 0 ? e.getStackTrace()[0] : "?");
            String[] c = new String[HEIGHT];
            foundation(c, GROUND);
            c[GROUND] = "smooth_stone";
            return c;
        }
    }

    private String[] compose(int blockX, int blockZ) {
        String[] c = new String[HEIGHT];
        int x = blockX >> 1, z = blockZ >> 1, sx = blockX & 1, sz = blockZ & 1;
        GameMap m = at(x, z);
        if (m != null) {
            int lx = x - m.worldX, lz = z - m.worldZ, i = m.index(lx, lz);
            if (m.house[i] != null) house(c, m, lx, lz, sx, sz, i);
            else if (touchDoor(x, z)) opening(c, m, lx, lz, sx, sz, i);
            else build(c, m, x, z, sx, sz, m.kind[i], m.id[i], m.height(i, sx, sz), m.rise[i]);
            if (!m.inside() && m.house[i] == null) { bank(c, m, lx, lz, sx, sz); slope(c, m, lx, lz, sx, sz); }
            if (m.inside()) room(c, m, lx, lz, sx, sz);
            else if (m.cave()) cave(c, m, lx, lz, sx, sz);
        } else if (x < INTERIORS_X - 5000) {
            GameMap n = nearest(x, z);
            int i = border(n, x, z);
            build(c, n, x, z, sx, sz, n.borderKind[i], n.borderId[i], relief(x, z), 1);
        } else if (land(x, z) instanceof Land l) {
            GameMap n = Land.nearest(landMaps.get(l), x, z);
            int i = border(n, x, z);
            build(c, n, x, z, sx, sz, n.borderKind[i] == GameMap.Kind.VOID ? GameMap.Kind.GROUND : n.borderKind[i], n.borderKind[i] == GameMap.Kind.VOID ? n.plain() : n.borderId[i], relief(x, z), 1);
            // Nobody walks off the map.
            if (besideMap(x, z)) for (int y = GROUND + 1; y < GROUND + 24; y++) if (c[y] == null) c[y] = "barrier";
        } else if (besideCave(x, z) instanceof GameMap cave) {
            cave(c, cave, x - cave.worldX, z - cave.worldZ, sx, sz);
        } else if (besideRoom(x, z) instanceof GameMap room) {
            room(c, room, x - room.worldX, z - room.worldZ, sx, sz);
        } else if (besideMap(x, z)) {
            // Invisible walls, so nobody walks off the edge of a room.
            for (int y = FLOOR; y < GROUND + 24; y++) c[y] = "barrier";
        }
        seal(c, m, x, z, sx, sz);
        return c;
    }

    // ---- invisible walls ----

    /** How far an invisible wall rises above the ground beside it. */
    private static final int TALL = 5;
    private static final String FULL = "hoenncraft:edge[way=15]", WET = "hoenncraft:edge[way=15,waterlogged=true]";
    /** Can somebody be here at all, by the rules of the game: on foot, swimming, or jumping down a ledge? */
    public static boolean passable(GameMap m, int i) {
        int x = i % m.width, z = i / m.width;
        return m.walkable(x, z) || m.isOpenWater(x, z) || m.kind[i] == GameMap.Kind.LEDGE;
    }
    /**
     * Does the game let you go from cell i of one map to cell j right beside it? Ways are 0 south, 1 north, 2 west and
     * 3 east. Two pieces of ground at different levels do not join, not even where they touch.
     */
    public static boolean crosses(GameMap a, int i, GameMap b, int j, int way) {
        if (!passable(b, j)) return false;
        int p = a.behaviour[i], q = b.behaviour[j];
        if (Behaviour.shut(p, way) || Behaviour.shut(q, way ^ 1)) return false;
        boolean from = a.kind[i] == GameMap.Kind.LEDGE, to = b.kind[j] == GameMap.Kind.LEDGE;
        if (from && to) return true;
        if (to) return Behaviour.down(q, way);
        if (from) return Behaviour.down(p, way) || Behaviour.down(p, way ^ 1); // on, or back before jumping
        boolean swim = a.isOpenWater(i % a.width, i / a.width), sea = b.isOpenWater(j % b.width, j / b.width);
        int e = a.elevation[i], f = b.elevation[j];
        if (swim && sea) return true;
        if (swim != sea) { int shore = swim ? f : e; return shore == 0 || shore == 1 || shore == 3 || shore == 15; }
        return e == f || e == 0 || f == 0 || e == 15 || f == 15;
    }
    /** Closes everything the game does not let you walk on, and the lines the game does not let you cross. */
    private void seal(String[] c, GameMap m, int x, int z, int sx, int sz) {
        int i = m == null ? -1 : m.index(x - m.worldX, z - m.worldZ);
        if (i >= 0 && passable(m, i)) edges(c, m, i, x, z, sx, sz);
        else {
            int high = -1;
            for (int q = 0; q < 9; q++) {
                GameMap n = at(x + q % 3 - 1, z + q / 3 - 1);
                int j = n == null ? -1 : n.index(x + q % 3 - 1 - n.worldX, z + q / 3 - 1 - n.worldZ);
                if (j >= 0 && passable(n, j)) high = Math.max(high, n.height[j]);
            }
            if (high >= 0) for (int y = FLOOR + 1; y <= GROUND + high + TALL && y < HEIGHT; y++) {
                if (c[y] == null) c[y] = FULL;
                else if (c[y].equals("water") || c[y].equals("seagrass")) c[y] = WET;
            }
        }
        for (int y = 0; y < HEIGHT; y++) if ("barrier".equals(c[y])) c[y] = FULL;
    }
    /** Thin walls along the sides of a cell that lead to ground the game does not join to it. */
    private void edges(String[] c, GameMap m, int i, int x, int z, int sx, int sz) {
        if (Behaviour.isWarp(m.behaviour[i])) return;
        int way = 0;
        for (int k : new int[] {sz == 1 ? 0 : 1, sx == 0 ? 2 : 3}) {
            int nx = x + (k == 2 ? -1 : k == 3 ? 1 : 0), nz = z + (k == 0 ? 1 : k == 1 ? -1 : 0);
            GameMap n = at(nx, nz);
            int j = n == null ? -1 : n.index(nx - n.worldX, nz - n.worldZ);
            if (j < 0 || !passable(n, j) || Behaviour.isWarp(n.behaviour[j])) continue;
            boolean open = crosses(m, i, n, j, k) || crosses(n, j, m, i, k ^ 1);
            // Nobody falls off the side of a bridge.
            if (open && m.under[i] >= 0) open = Math.abs(n.height[j] - m.height[i]) < 2;
            if (!open) way |= 1 << k;
        }
        if (way == 0) return;
        int top = GROUND + m.height(i, sx, sz);
        for (int y = top + 1; y < top + TALL && y < HEIGHT; y++) if (c[y] == null) c[y] = "hoenncraft:edge[way=" + way + "]";
    }

    private static int border(GameMap n, int x, int z) { return Math.floorMod(z - n.worldZ, 2) * 2 + Math.floorMod(x - n.worldX, 2); }

    private boolean besideMap(int x, int z) {
        for (int dz = -1; dz <= 1; dz++) for (int dx = -1; dx <= 1; dx++) if (at(x + dx, z + dz) != null) return true;
        return false;
    }

    // ---- slopes ----

    /** Where the ground drops off beside a tile, rock shows instead of bare earth. */
    private void bank(String[] c, GameMap m, int x, int z, int sx, int sz) {
        int i = m.index(x, z), own = m.height(i, sx, sz), top = GROUND + own;
        if (peak == null || m.under[i] >= 0) return;
        boolean drop = false;
        for (int q = 0; q < 9 && !drop; q++) {
            int j = m.index(x + q % 3 - 1, z + q / 3 - 1);
            drop = j >= 0 && j != i && (m.under[j] >= 0 || m.height[j] <= own - 2);
        }
        if (!drop) return;
        for (int y = Math.max(FLOOR + 1, top - 5); y < top; y++) if ("dirt".equals(c[y]) && rock(peak, peakTile, peak.picture(peakTile), y, sx, sz) instanceof String r) c[y] = r;
    }
    private int relief(int x, int z) { Land l = land(x, z); return l == null ? 0 : l.relief(x, z); }
    /** The height of the ground where somebody can walk at a block, or a very low number. */
    private int surface(GameMap from, int fromCell, int blockX, int blockZ) {
        GameMap m = at(blockX >> 1, blockZ >> 1);
        if (m == null) return -999;
        int x = (blockX >> 1) - m.worldX, z = (blockZ >> 1) - m.worldZ, i = m.index(x, z);
        if (!m.walkable(x, z) || m.kind[i] == GameMap.Kind.LEDGE || m.kind[i] == GameMap.Kind.SHALLOW) return -999;
        int a = from.elevation[fromCell], b = m.elevation[i];
        return a == b || a == 0 || b == 0 || a == 15 || b == 15 ? m.height(i, blockX & 1, blockZ & 1) : -999;
    }
    /** Which form of slope a block gets: its ground rises towards whatever is one block higher next to it. */
    private int form(GameMap m, int x, int z, int sx, int sz) {
        int i = m.index(x, z), own = m.height(i, sx, sz), high = 0, cx = (m.worldX + x) * 2, cz = (m.worldZ + z) * 2, bx = cx + sx, bz = cz + sz;
        boolean tile = m.ramp[i] == null;
        // A slope takes the whole tile where that is level, and a single block where it is not.
        int w = (tile ? cx : bx) - 1, e = tile ? cx + 2 : bx + 1, n = (tile ? cz : bz) - 1, s = tile ? cz + 2 : bz + 1;
        int[][] around = {{e, bz}, {w, bz}, {bx, n}, {bx, s}, {e, n}, {w, n}, {e, s}, {w, s}};
        for (int k = 0; k < 8; k++) if (surface(m, i, around[k][0], around[k][1]) == own + 1) high |= 1 << k;
        return high == 0 ? 0 : Slope.of(tile, sx, sz, high);
    }
    /** Where the ground beside a tile is one higher, it slopes up to it, and tall grass goes up with it. */
    private void slope(String[] c, GameMap m, int x, int z, int sx, int sz) {
        int i = m.index(x, z), top = GROUND + m.height(i, sx, sz);
        if (!m.walkable(x, z) || m.kind[i] == GameMap.Kind.LEDGE || m.kind[i] == GameMap.Kind.SHALLOW || m.under[i] >= 0 || c[top] == null) return;
        boolean grass = m.kind[i] == GameMap.Kind.GRASS || m.kind[i] == GameMap.Kind.LONG_GRASS;
        if (!grass && c[top + 1] != null || c[top + 2] != null) return;
        int form = form(m, x, z, sx, sz);
        int[] blades = null;
        if (grass) {
            boolean any = false;
            for (int q = 0; q < 4; q++) any |= form(m, x, z, q >> 1, q & 1) != 0;
            if (!any) return;
            blades = m.blades(m.id[i]);
            int n = Pixels.solid(blades);
            if (n < 8 || n > 230) blades = null;
        }
        if (form == 0 && blades == null) return;
        String look = art.block(Art.Family.OVER, Slope.look(form, Pixels.quarter(m.floor(grass && blades != null ? m.plain() : m.id[i]), sx, sz), blades, m.kind[i] == GameMap.Kind.LONG_GRASS, sx, sz));
        if (look == null) return;
        c[top + 1] = form == 0 ? null : "hoenncraft:slope[form=" + form + "]";
        c[top + 2] = look;
    }

    // ---- rooms ----

    private GameMap besideRoom(int x, int z) {
        for (int dz = -1; dz <= 1; dz++) for (int dx = -1; dx <= 1; dx++) if (at(x + dx, z + dz) instanceof GameMap m && m.inside()) return m;
        return null;
    }
    /** The game only draws the back wall. This closes the other sides with the same wallpaper and puts a ceiling with lamps on top. */
    private void room(String[] c, GameMap m, int x, int z, int sx, int sz) {
        int high = m.ceiling();
        if (m.open(x, z)) {
            // Even light everywhere, by day and by night.
            if (sx == 0 && sz == 0 && c[GROUND + 2] == null) c[GROUND + 2] = "light[level=" + (high > 4 ? 15 : 14) + "]";
            top(c, m, x, z, sx, sz, high);
            return;
        }
        int i = m.index(x, z);
        if (i >= 0 && m.isWall(x, z)) {
            // Where only the upper half of the wall is drawn, the rest is as plain as above it.
            for (int y = 2; y < 4; y++) if (c[GROUND + 1 + y] == null) extend(c, m, y, y + 1);
            extend(c, m, 4, high);
            top(c, m, x, z, sx, sz, high);
            return;
        }
        java.util.Arrays.fill(c, null);
        boolean near = false;
        for (int dz = -1; dz <= 1; dz++) for (int dx = -1; dx <= 1; dx++) near |= m.open(x + dx, z + dz) || m.stairwell(x + dx, z + dz);
        if (!near) return;
        foundation(c, GROUND);
        c[GROUND] = ground(m, m.plain(), sx, sz);
        top(c, m, x, z, sx, sz, high);
        int from = 0;
        if (m.isExit(x, z)) {
            // The way out: an opening with daylight behind it.
            for (int y = 1; y <= 3; y++) c[GROUND + y] = "barrier";
            from = 3;
        }
        int[] low = m.wallpaper(1), up = m.wallpaper(0), cap = Pixels.flat(up[8]);
        for (int y = from; y < 4; y++) {
            int half = 1 - (y & 1), row = y;
            c[GROUND + 1 + y] = remember(m, 16 + y, 0, sx, sz, () -> {
                int[] px = row < 2 ? low : up;
                return solid(new Art.Skin(Pixels.quarter(px, sx, half), Pixels.quarter(px, 1 - sx, half), Pixels.quarter(px, sz, half), Pixels.quarter(px, 1 - sz, half), cap));
            });
        }
        extend(c, m, 4, high);
    }
    private void extend(String[] c, GameMap m, int from, int to) {
        for (int y = from; y < to; y++) c[GROUND + 1 + y] = remember(m, 20, 0, 0, 0, () -> solid(Art.Skin.all(Pixels.flat(m.wallpaper(0)[8]))));
    }
    private void top(String[] c, GameMap m, int x, int z, int sx, int sz, int high) {
        c[GROUND + high + 1] = ceiling(m, x, z, sx, sz);
        c[GROUND + high + 2] = "smooth_stone";
    }
    private String ceiling(GameMap m, int x, int z, int sx, int sz) {
        boolean lamp = Math.floorMod(x, 4) == 1 && Math.floorMod(z, 4) == 2 && m.open(x, z);
        return remember(m, lamp ? 22 : 21, 0, sx, sz, () -> {
            int c = m.wallpaper(0)[8], base = 0xFF000000;
            for (int k = 0; k < 24; k += 8) base |= lamp ? 0xFF << k : (int) ((c >> k & 255) * 0.35 + 232 * 0.65) << k;
            int[] px = new int[256];
            for (int p = 0; p < 256; p++) {
                boolean edge = (p & 15) == (sx == 0 ? 0 : 15) && (lamp || sx == 0) || p >> 4 == (sz == 0 ? 0 : 15) && (lamp || sz == 0);
                px[p] = edge ? Thing.shade(base, lamp ? 0.72 : 0.9) : base;
            }
            return solid(new Art.Skin(px, px, px, px, px, Shape.CEILING));
        });
    }

    /** Remembers the answer for one kind of block on one map. */
    private static String remember(GameMap m, int what, int id, int sx, int sz, java.util.function.Supplier<String> make) {
        return m.names.computeIfAbsent((long) what << 32 | id << 2 | sx << 1 | sz, k -> make.get());
    }

    private String ground(GameMap m, int id, int sx, int sz) {
        return remember(m, 0, id, sx, sz, () -> {
            String b = art.block(Art.Family.GROUND, Pixels.quarter(m.floor(id), sx, sz));
            return b == null ? m.inside() ? "smooth_stone" : "grass_block" : b;
        });
    }

    /** The floor under an object, with the shadows and patterns that the game shows around it. */
    private String cleared(GameMap m, int x, int z, int sx, int sz) {
        if (!m.inside()) return ground(m, m.soil(x, z) == m.plain() ? m.floorUnder(x, z) : m.soil(x, z), sx, sz);
        return remember(m, 8, m.index(x, z), sx, sz, () -> {
            String b = art.block(Art.Family.GROUND, Pixels.quarter(m.floorPicture(x, z), sx, sz));
            return b == null ? "smooth_stone" : b;
        });
    }

    private String solid(Art.Skin skin) {
        String b = art.block(skin.shape() == Shape.CUBE ? Art.Family.GROUND : Art.Family.MODEL, skin);
        return b == null ? "stone" : b;
    }

    /** A block out of a tile that stands upright and looks the same from every side. */
    private String upright(int[] px, int sx, int sz, int low, int[] top) {
        return solid(new Art.Skin(Pixels.quarter(px, sx, low), Pixels.quarter(px, 1 - sx, low),
            Pixels.quarter(px, sz, low), Pixels.quarter(px, 1 - sz, low), top));
    }

    /**
     * A ledge that drops to the side is drawn half as ground and half as the rock below it. Seen from above there is
     * ground up to the edge, and the rock is the side of the block.
     */
    static int[] brink(int[] px, boolean west) {
        int[] from = west ? mirrored(px) : px, out = from.clone();
        java.util.Set<Integer> ground = new java.util.HashSet<>();
        for (int p = 0; p < 256; p++) if ((p & 15) < 3) ground.add(from[p]);
        int edge = 3;
        for (; edge < 16; edge++) {
            int n = 0;
            for (int y = 0; y < 16; y++) if (ground.contains(from[y * 16 + edge])) n++;
            if (n < 8) break;
        }
        if (edge < 5 || edge > 12) return px;
        for (int y = 0; y < 16; y++) for (int x = edge - 1; x < 16; x++) out[y * 16 + x] = from[y * 16 + (x < 13 ? x % (edge - 1) : edge + x - 13)];
        return west ? mirrored(out) : out;
    }
    private static int[] mirrored(int[] px) {
        int[] out = new int[256];
        for (int p = 0; p < 256; p++) out[p] = px[p ^ 15];
        return out;
    }

    private static void foundation(String[] c, int top) {
        c[FLOOR] = "bedrock";
        for (int y = FLOOR + 1; y < top; y++) c[y] = "dirt";
    }
    private String pitch(GameMap m, int tile) { return art.block(Art.Family.GROUND, Art.Skin.all(Pixels.flat(m.picture(tile)[136]))); }
    private static boolean besidePit(GameMap m, int lx, int lz, int sx, int sz) {
        for (int d = 0; d < 9; d++) {
            int i = m.index(Math.floorDiv(lx * 2 + sx + d % 3 - 1, 2), Math.floorDiv(lz * 2 + sz + d / 3 - 1, 2));
            if (i >= 0 && m.pit.get(i)) return true;
        }
        return false;
    }
    private static void barrier(String[] c, int from, int to) {
        for (int y = from; y <= to; y++) if (c[y] == null) c[y] = "barrier";
    }

    /** x and z are the tile; sx and sz say which quarter of it. */
    private void build(String[] c, GameMap m, int x, int z, int sx, int sz, GameMap.Kind kind, int id, int height, int rise) {
        if (kind == GameMap.Kind.VOID) {
            if (!m.outdoors) for (int y = FLOOR; y < GROUND + 24; y++) c[y] = "barrier";
            return;
        }
        int top = GROUND + height, lx = x - m.worldX, lz = z - m.worldZ;
        boolean corner = sx == 0 && sz == 0;
        if (lx >= 0 && lz >= 0 && lx < m.width && lz < m.depth && m.pit.get(m.index(lx, lz))) {
            // The hole itself: deep, dark and out of reach.
            foundation(c, top - 6);
            c[top - 6] = pitch(m, id);
            for (int y = top + 1; y < top + 6; y++) c[y] = "hoenncraft:edge[way=15]";
            return;
        }
        foundation(c, top);
        if (!m.pit.isEmpty() && besidePit(m, lx, lz, sx, sz)) for (int y = top - 6; y < top; y++) c[y] = y >= top - 3 ? ground(m, m.plain(), sx, sz) : pitch(m, m.id[m.pit.nextSetBit(0)]);
        switch (kind) {
            case WATER -> sea(c, m, id, x, z, sx, sz, top);
            case GRASS, LONG_GRASS -> {
                int[] blades = m.blades(id);
                int n = Pixels.solid(blades);
                if (n < 8 || n > 230) { c[top] = ground(m, id, sx, sz); return; }
                c[top] = ground(m, m.plain(), sx, sz);
                if (corner) c[top + 1] = art.block(Art.Family.OVER, Slope.grass(blades, kind == GameMap.Kind.LONG_GRASS));
            }
            case LEDGE -> {
                c[top] = "dirt";
                int[] px = m.picture(id);
                int i = m.index(lx, lz);
                // A ledge you jump down from: the upper half of the picture is its top, the lower half its front.
                boolean south = i >= 0 && m.behaviour[i] == Behaviour.LEDGE_SOUTH;
                int way = i < 0 ? 0 : m.behaviour[i] - Behaviour.LEDGE_SOUTH + 3;
                c[top + 1] = remember(m, south ? 2 : 3, id, sx, sz, () -> {
                    if (south) return upright(px, sx, sz, 1, Pixels.quarter(px, sx, 0));
                    int[] side = Pixels.quarter(px, sx, sz);
                    return solid(new Art.Skin(side, side, side, side, way > 1 ? side : Pixels.quarter(brink(px, way == 1), sx, sz)));
                });
                if (i >= 0) c[top + 2] = "hoenncraft:ledge[way=" + (m.behaviour[i] - 56) + "]";
            }
            case TREE -> {
                if (m.inside()) { object(c, m, lx, lz, sx, sz, top); return; }
                tree(c, m, x, z, sx, sz, top);
            }
            case ROCK, SOLID, SIGN -> {
                if (!m.inside() && !m.cave() && m.isLava(m.index(lx, lz))) c[top] = ground(m, id, sx, sz);
                else if (m.index(lx, lz) >= 0 && m.thing[m.index(lx, lz)] == null && land(x, z) instanceof Land l && l.mountain(x, z)) terrace(c, m, l, lx, lz, sx, sz, top);
                else if (rise == 0) cliffEdge(c, m, lx, lz, sx, sz, top, id);
                else if (m.isWall(lx, lz) && m.niche[m.index(lx, lz)]) {
                    c[top] = ground(m, m.plain(), sx, sz);
                    pieces(c, m, m.index(lx, lz), sx, sz, top, Art.Family.OBJECT, false);
                    barrier(c, top + 1, top + 4);
                } else if (m.isWall(lx, lz)) wall(c, m, lx, lz, sx, sz, top);
                else if (m.index(lx, lz) >= 0 && m.isLoose(lx, lz)) object(c, m, lx, lz, sx, sz, top);
                else {
                    int[] px = m.stone(id);
                    c[top] = rock(m, id, px, 0, sx, sz);
                    Land land = m.cave() || m.inside() ? null : land(x, z);
                    // Rock goes on upwards, into a mountain.
                    int high = 2 + (land == null ? 0 : land.lift(x, z, sx, sz));
                    for (int y = 1; y <= high && top + y < HEIGHT - 1; y++) c[top + y] = rock(m, id, px, y, sx, sz);
                }
            }
            default -> {
                if (m.index(lx, lz) < 0 && land(x, z) instanceof Land land) {
                    // Meadows around the map roll into hills as well.
                    int high = land.lift(x, z, sx, sz);
                    foundation(c, top + high);
                    c[top + high] = ground(m, id, sx, sz);
                    return;
                }
                int here = m.index(lx, lz);
                if (here >= 0 && m.under[here] >= 0) { bridge(c, m, here, sx, sz, top); return; }
                if (m.index(lx, lz) >= 0 && m.raised[m.index(lx, lz)]) c[top] = cleared(m, lx, lz, sx, sz);
                else c[top] = ground(m, m.index(lx, lz) >= 0 && (m.bare[m.index(lx, lz)] || !m.inside() && Pixels.solid(m.overhead(id)) > 60 && m.soil(lx, lz) != m.plain()) ? m.soil(lx, lz) : id, sx, sz);
                if (m.index(lx, lz) < 0) return;
                int climb = m.stairs(lx, lz);
                if (climb != 0) {
                    int[] over = m.wallPicture(lx, lz - 1);
                    c[top + 4] = lintel(over, sx);
                    steps(c, m, id, climb, false, sx, sz, top);
                    if (corner) Stairs.frame(over).forEach((spot, piece) -> c[top + 1 + spot.level() * 2] = art.block(Art.Family.OVER, piece));
                    if (climb > 0) c[top] = ground(m, m.floorUnder(lx, lz), sx, sz);
                    return;
                }
                Integer moving = m.moving.get(m.index(lx, lz));
                if (moving != null) {
                    if (moving < 0) c[top] = c[top - 1] = null;
                    barrier(c, moving < 0 ? top - 1 : top + 1, top + 2);
                }
                pieces(c, m, m.index(lx, lz), sx, sz, top, Art.Family.OVER, false);
                if (corner && c[top + 1] == null && m.isFlower(lx, lz)) c[top + 1] = art.block(Art.Family.OVER, m.flower(id));
                House above = m.canopy[m.index(lx, lz)];
                if (corner && above != null) for (int level = 0; level < 24 && GROUND + above.floor + 1 + level * 2 < HEIGHT; level++) {
                    int at = GROUND + above.floor + 1 + level * 2;
                    Piece piece = above.pieces.get(new Thing.Spot(lx - above.x, lz - above.z, level));
                    if (piece != null && at > top) {
                        c[at] = art.block(Art.Family.OVER, piece);
                        note(at, above.model.title, new Thing.Spot(lx - above.x, lz - above.z, level), above.pieces, 0, 0, 0);
                    }
                }
            }
        }
    }

    /** A thin deck with room to walk underneath. */
    private void bridge(String[] c, GameMap m, int i, int sx, int sz, int top) {
        int low = GROUND + m.under[i];
        for (int y = low; y < top; y++) c[y] = null;
        if (m.pier[i]) {
            sea(c, m, m.underTile[i], m.worldX + i % m.width, m.worldZ + i / m.width, sx, sz, low);
            // Posts at the sides of the pier.
            if (m.post(i, sx, sz)) for (int y = top - 1; y > FLOOR && (y >= low || "water".equals(c[y])); y--) c[y] = "dark_oak_fence[waterlogged=" + (y <= low) + "]";
        } else if (m.overWater(i)) {
            sea(c, m, m.water, m.worldX + i % m.width, m.worldZ + i / m.width, sx, sz, low);
        } else {
            foundation(c, low);
            c[low] = ground(m, m.underTile[i], sx, sz);
        }
        c[top] = "hoenncraft:deck";
        if (sx == 0 && sz == 0) Stairs.deck(m.picture(m.id[i]), m.isWetTile(m.id[i])).forEach((spot, piece) -> c[top - 1] = art.block(Art.Family.OVER, piece));
    }

    /** Real steps through the opening of a wall. Going down, they need a hole in the floor. */
    private void steps(String[] c, GameMap m, int id, int climb, boolean further, int sx, int sz, int top) {
        if (climb < 0) c[top] = c[top - 1] = null;
        if (sx == 0 && sz == 0) Stairs.of(m.picture(id)).steps(climb > 0, further).forEach((spot, piece) -> c[top + 1 + spot.level() * 2] = art.block(Art.Family.OVER, piece));
        if (climb < 0) barrier(c, top - 1, top);
        if (further) barrier(c, top + 1, top + 3);
    }
    /** The full block of wall above an opening. */
    private String lintel(int[] wall, int sx) {
        int[] px = Pixels.unblack(wall), cap = Pixels.flat(px[8]);
        return solid(new Art.Skin(Pixels.quarter(px, sx, 0), cap, cap, cap, cap));
    }

    private void sea(String[] c, GameMap m, int id, int x, int z, int sx, int sz, int top) {
        Land land = land(x, z);
        int bx = x * 2 + sx, bz = z * 2 + sz, deep = land == null ? 3 : Math.min(top - FLOOR - 2, land.depth(x, z) + (land.depth(x, z) > 4 ? Land.hash(bx, bz) & 1 : 0)), roll = Land.hash(bz, bx) >>> 8 & 63;
        java.util.Arrays.fill(c, FLOOR + 1, top, null);
        for (int y = FLOOR + 1; y < top - deep; y++) c[y] = "dirt";
        // Sand, with gravel and rocks here and there, and grass where the light still reaches.
        float patch = Land.noise(x, z, 7);
        c[top - deep] = patch > 0.72F ? "gravel" : patch < 0.2F ? "sandstone" : "sand";
        for (int y = top - deep + 1; y < top; y++) c[y] = "water";
        if (deep > 4 && roll < 3) { c[top - deep + 1] = "stone"; if (roll == 0 && deep > 6) c[top - deep + 2] = "stone"; }
        else if (deep > 3 && roll < 14 && patch < 0.6F && patch >= 0.2F) c[top - deep + 1] = "seagrass";
        c[top] = remember(m, 1, id, sx, sz, () -> art.block(Art.Family.FLAT, Pixels.quarter(m.picture(id), sx, sz)));
    }

    /** The piece of rock that Hoenn has most of. */
    private GameMap peak;
    private int peakTile;
    private void findPeak() {
        Map<String, Integer> count = new java.util.TreeMap<>();
        int most = 0;
        for (GameMap m : outdoors) for (int i = 0; i < m.kind.length; i++) {
            if (m.kind[i] != GameMap.Kind.ROCK || Pixels.green(m.picture(m.id[i])) > 40 || Pixels.colours(m.picture(m.id[i])) < 3) continue;
            int n = count.merge(m.tileName(m.id[i]), 1, Integer::sum);
            if (n > most) { most = n; peak = m; peakTile = m.id[i]; }
        }
        if (peak != null) for (int q = 0; q < 8; q++) rock(peak, peakTile, peak.picture(peakTile), q >> 2, q >> 1 & 1, q & 1);
    }

    private String rock(GameMap m, int id, int[] px, int y, int sx, int sz) {
        int low = y & 1;
        return remember(m, 5 - low, id, sx, sz, () -> upright(px, sx, sz, low, Pixels.quarter(px, sx, sz)));
    }

    // ---- caves ----

    private GameMap besideCave(int x, int z) {
        for (int dz = -1; dz <= 1; dz++) for (int dx = -1; dx <= 1; dx++) if (at(x + dx, z + dz) instanceof GameMap m && m.cave()) return m;
        return null;
    }
    /** Where the ceiling of a cave begins above a block. */
    private static int ceiling(GameMap m, int bx, int bz) {
        return Math.min(HEIGHT - 4, GROUND + m.roof((bx >> 1) - m.worldX, (bz >> 1) - m.worldZ) + Math.round(Land.noise(bx, bz, 9) * 3) + (Land.hash(bx, bz) & 1));
    }
    /** Rock all around and overhead, uneven like in a real cave. The walls grow up to the ceiling. */
    private void cave(String[] c, GameMap m, int x, int z, int sx, int sz) {
        int[] px = m.cavePicture();
        int bx = m.worldX * 2 + x * 2 + sx, bz = m.worldZ * 2 + z * 2 + sz, roof = ceiling(m, bx, bz);
        int i = m.index(x, z), top = 0;
        boolean open = i >= 0 && m.airy(x, z);
        if (i < 0 || m.kind[i] == GameMap.Kind.VOID) {
            java.util.Arrays.fill(c, null);
            boolean near = false;
            for (int dz = -1; dz <= 1; dz++) for (int dx = -1; dx <= 1; dx++) near |= m.airy(x + dx, z + dz);
            if (!near) return;
            foundation(c, GROUND + 1);
            top = GROUND;
        } else for (int y = HEIGHT - 1; y > 0 && top == 0; y--) if (c[y] != null) top = y;
        if (open) {
            int floor = GROUND + m.height[i];
            if (sx == 0 && sz == 0 && floor + 2 < roof && c[floor + 2] == null) c[floor + 2] = "light[level=13]";
            // Now and then a stone hangs down.
            int hang = (Land.hash(bz + 5, bx) & 63) == 0 ? 2 : (Land.hash(bz + 5, bx) & 31) == 1 ? 1 : 0;
            for (int y = roof - Math.min(hang, Math.max(0, roof - floor - 5)); y < roof; y++) if (c[y] == null) c[y] = caveRock(m, px, y, sx, sz);
        } else for (int y = GROUND + 1; y < roof; y++) if (c[y] == null && y > top || "barrier".equals(c[y])) c[y] = caveRock(m, px, y, sx, sz);
        // Next to a higher part of the cave, rock closes the step in the ceiling.
        int above = roof;
        for (int q = 0; q < 9; q++) above = Math.max(above, ceiling(m, bx + q % 3 - 1, bz + q / 3 - 1));
        for (int y = roof + 3; y <= Math.min(HEIGHT - 2, above + 2); y++) c[y] = caveRock(m, px, y, sx, sz);
        c[roof] = caveRock(m, px, roof, sx, sz);
        c[roof + 1] = caveRock(m, px, roof + 1, sx, sz);
        c[roof + 2] = caveRock(m, px, roof + 2, sx, sz);
        if (i < 0 && m.isWarpCell(x, z - 1) && m.airy(x, z - 1)) for (int y = 1; y <= 3; y++) c[GROUND + m.height[m.index(x, z - 1)] + y] = "barrier"; // daylight at the way out
    }
    private String caveRock(GameMap m, int[] px, int y, int sx, int sz) {
        int low = y & 1;
        return remember(m, 24 + low, 0, sx, sz, () -> upright(px, sx, sz, low, Pixels.quarter(px, sx, sz)));
    }

    /** A cell with an object on it, or an empty one that the game simply does not let you walk on. */
    private void object(String[] c, GameMap m, int x, int z, int sx, int sz, int top) {
        int i = m.index(x, z);
        if (m.isWetCell(x, z)) {
            sea(c, m, m.water, m.worldX + x, m.worldZ + z, sx, sz, top);
            pieces(c, m, i, sx, sz, top, Art.Family.OBJECT, true);
            return;
        }
        boolean flat = m.thing[i] != null && m.thing[i].form == Thing.Form.FLAT;
        c[top] = flat || m.thing[i] == null && (!m.inside() || Pixels.black(m.picture(m.id[i])) < 40) ? ground(m, m.id[i], sx, sz) : cleared(m, x, z, sx, sz);
        pieces(c, m, i, sx, sz, top, Art.Family.OBJECT, false);
        if (sx == 0 && sz == 0 && c[top + 1] == null && m.isFlower(x, z)) c[top + 1] = art.block(Art.Family.OVER, m.flower(m.id[i]));
        barrier(c, top + 1, top + 2);
    }

    /** Up to four objects can share a cell, each hanging from its own corner of it. */
    private void pieces(String[] c, GameMap m, int i, int sx, int sz, int top, Art.Family family, boolean sunk) {
        List<GameMap.Placed> here = m.pieces.get(i);
        if (here == null) return;
        Map<Integer, Integer> taken = new HashMap<>();
        for (GameMap.Placed p : here) {
            int slot = taken.merge(p.level(), 1, Integer::sum) - 1;
            if (slot != sx * 2 + sz) continue;
            String b = art.block(family, slot == 0 && !sunk ? p.piece() : new Piece(p.piece().elements() + "@" + slot + (sunk ? "d" : ""), p.piece().textures()));
            if (b != null) c[top + 1 + p.level() * 2] = b;
            note(top + 1 + p.level() * 2, p.name(), p.spot(), p.model(), sx, sunk ? 1 : 0, sz);
        }
    }

    /** The edge of a cliff: its front shows the rock, its top belongs to the ground behind it. */
    private void cliffEdge(String[] c, GameMap m, int x, int z, int sx, int sz, int top, int id) {
        int here = m.index(x, z), back = m.index(x, z - 1);
        boolean face = back >= 0 && m.walkable(x, z - 1) && m.height[back] == m.height[here];
        int cover = face ? m.id[back] : -1;
        int[] rock = m.stone(id);
        c[top] = remember(m, 6 + cover * 16, id, sx, sz, () -> upright(rock, sx, sz, 0, Pixels.quarter(face ? m.floor(cover) : rock, sx, sz)));
        for (int y = top - 5; y < top - 1; y++) c[y] = rock(m, id, rock, y, sx, sz);
        c[top - 1] = remember(m, 7, id, sx, sz, () -> upright(rock, sx, sz, 1, Pixels.quarter(rock, sx, 1)));
        barrier(c, top + 1, top + 2);
    }

    /** A piece of a mountain: the land on top of it, and bare rock down to whatever is lower beside it. */
    private void terrace(String[] c, GameMap m, Land land, int x, int z, int sx, int sz, int top) {
        int i = m.index(x, z), low = top;
        Cliff.Look look = m.cliff().look(i);
        for (int k = 0; k < 9; k++) {
            GameMap n = at(m.worldX + x + k % 3 - 1, m.worldZ + z + k / 3 - 1);
            int j = n == null ? -1 : n.index(m.worldX + x + k % 3 - 1 - n.worldX, m.worldZ + z + k / 3 - 1 - n.worldZ);
            low = Math.min(low, j < 0 ? top - 4 : GROUND + n.height[j]);
        }
        boolean front = look != null && look.steep() && look.x() == 0 && look.z() < 0;
        int id = front ? m.id[i] : m.cliff().face(i), cover = m.cliff().cover(i);
        int[] rock = m.stone(id);
        c[top] = remember(m, 6 + cover * 16, id, sx, sz, () -> upright(rock, sx, sz, 0, Pixels.quarter(m.isStone(cover) ? m.stone(cover) : m.floor(cover), sx, sz)));
        for (int y = top - 1; y >= Math.max(FLOOR + 1, low - 1); y--) c[y] = rock(m, id, rock, top - y, sx, sz);
        // With a path on the same level on both sides, a low ridge shows where the cliff is.
        if (look != null && look.steep() && land.ridge(m.worldX + x, m.worldZ + z)) for (int y = 0; y < 2; y++) c[top + y] = rock(m, m.id[i], m.stone(m.id[i]), y, sx, sz);
    }

    /** The back wall of a room: its two rows of tiles stand on top of each other. */
    private void wall(String[] c, GameMap m, int x, int z, int sx, int sz, int top) {
        int first = z - m.wallRow(x, z), climb = m.stairs(x, first + 1);
        if (climb != 0 && z == first) {
            c[top] = ground(m, m.plain(), sx, sz);
            c[top + 4] = lintel(m.wallPicture(x, first), sx);
            steps(c, m, m.id[m.index(x, first + 1)], climb, true, sx, sz, top);
            return;
        }
        // Behind a doorway or a flight of stairs the wall shows what the game draws in the opening.
        boolean whole = m.isWall(x, first + 1), two = whole || m.isWarpCell(x, first + 1);
        int[] low = Pixels.unblack(whole ? m.wallPicture(x, first + 1) : two ? m.picture(m.id[m.index(x, first + 1)]) : m.wallPicture(x, first)), high = Pixels.unblack(m.wallPicture(x, first));
        int[] cap = Pixels.flat(high[8]);
        c[top] = ground(m, m.plain(), sx, sz);
        for (int y = 0; y < (two ? 4 : 2); y++) {
            int[] face = Pixels.quarter(y < 2 && two ? low : high, sx, 1 - (y & 1)), end = Pixels.quarter(m.bareWall(y < 2 && two ? 1 : 0, y < 2 && two ? low : high), sz, 1 - (y & 1));
            c[top + 1 + y] = solid(new Art.Skin(face, end, end, end, cap));
        }
    }

    /** A tile somewhere in the world, whichever map or border it comes from. */
    private record Place(GameMap map, int id, GameMap.Kind kind, int height) {
        int[] cutout() { return tree() ? map.treeCutout(id) : map.cutout(id); }
        int trunk() { return map.treeHint(id)[0]; }
        int lean() { return map.treeHint(id)[1]; }
        boolean tree() { return kind == GameMap.Kind.TREE; }
    }
    private Place place(int x, int z) {
        GameMap m = at(x, z);
        if (m != null) {
            int i = m.index(x - m.worldX, z - m.worldZ);
            return new Place(m, m.id[i], m.kind[i], m.height[i]);
        }
        GameMap n = nearest(x, z);
        int i = border(n, x, z);
        return new Place(n, n.borderId[i], n.borderKind[i], relief(x, z));
    }

    /**
     * A tree is two tiles wide and two tall in the picture. It becomes one model standing on the same 2x2 cells, with
     * the picture on all four sides. This works out which corner of its tree a cell is.
     */
    /** One whole thing that stands somewhere, in cells of the world. */
    record Standing(String kind, int x0, int z0, int x1, int z1) { }
    /** @param only the room it has to be in, or null outside */
    Standing standing(int x, int z, GameMap only) {
        GameMap m = at(x, z);
        if (only != null && m != only || m == null && x >= INTERIORS_X - 5000) return null;
        int i = m == null ? -1 : m.index(x - m.worldX, z - m.worldZ);
        if (i >= 0 && m.house[i] != null) { House h = m.house[i]; return new Standing("house", m.worldX + h.x, m.worldZ + h.z, m.worldX + h.x + h.wide - 1, m.worldZ + h.z + h.deep - 1); }
        if (i >= 0 && m.pieces.get(i) != null) {
            GameMap.Placed p = m.pieces.get(i).get(0);
            int x1 = 0, z1 = 0;
            for (Thing.Spot s : p.model().keySet()) { x1 = Math.max(x1, s.x()); z1 = Math.max(z1, s.z()); }
            boolean rock = m.thing[i] != null && !m.inside() && m.text[i] == null && x1 < 3 && z1 < 3 && (m.thing[i].form == Thing.Form.STAND || m.thing[i].form == Thing.Form.ROUND);
            return new Standing(rock ? "rock" : "thing", x - p.spot().x(), z - p.spot().z(), x - p.spot().x() + x1, z - p.spot().z() + z1);
        }
        Place here = place(x, z);
        if (here.tree() && (m == null || !m.inside())) {
            int umbrella = here.map().umbrella(here.id());
            if (umbrella > 0) return new Standing("tree", umbrella == 2 ? x - 1 : x, z, umbrella == 1 ? x + 1 : x, z);
            Tree t = treeAt(x, z);
            return new Standing("tree", t.leftX, t.crown, t.rightX, t.trunk);
        }
        if (i < 0 || m.inside()) return null;
        if (m.kind[i] == GameMap.Kind.GRASS || m.kind[i] == GameMap.Kind.LONG_GRASS) return new Standing("grass", x, z, x, z);
        return m.isFlower(x - m.worldX, z - m.worldZ) ? new Standing("flower", x, z, x, z) : null;
    }
    /** The four cells that one tree stands on, and which of them this is. */
    record Tree(boolean front, boolean right, int leftX, int rightX, int crown, int trunk) { }
    Tree treeAt(int x, int z) {
        Place here = place(x, z), up = place(x, z - 1), down = place(x, z + 1), right = place(x + 1, z), left = place(x - 1, z);
        int own = here.trunk(), lean = here.lean();
        int above = up.tree() ? up.trunk() : own, below = down.tree() ? down.trunk() : own;
        // Where the picture gives no hint, pairs start at even positions on the map.
        boolean front = own > above || own > below || own == above && own == below && (z - here.map().worldZ & 1) == 1;
        int first = here.map().worldX;
        // Or, better, at the first tree of the row.
        if (lean == 0 && at(x, z) == here.map()) for (int k = x; k >= here.map().worldX && k > x - 40; k--) if (!place(k, z).tree()) { first = k + 1; break; }
        boolean rightSide = lean < 0 || lean == 0 && (x - first & 1) == 1;
        Place beside = rightSide ? left : right;
        int partner = beside.tree() ? rightSide ? x - 1 : x + 1 : x;
        int leftX = rightSide ? partner : x, rightX = rightSide ? x : partner;
        int crown = front && up.tree() ? z - 1 : z, trunk = !front && down.tree() ? z + 1 : z;
        return new Tree(front, rightSide, leftX, rightX, crown, trunk);
    }
    boolean isTree(int x, int z) { return place(x, z).tree(); }

    private void tree(String[] c, GameMap m, int bx, int bz, int sx, int sz, int top) {
        int x = bx, z = bz, soil = m.soil(bx - m.worldX, bz - m.worldZ);
        Place self = place(x, z);
        int umbrella = self.map().umbrella(self.id());
        if (umbrella > 0) {
            Land hill = land(x, z);
            int partner = umbrella == 1 ? x + 1 : umbrella == 2 ? x - 1 : x, up = hill == null ? 0 : Math.min(hill.lift(x, z), hill.lift(partner, z)), high = Math.max(self.height(), place(partner, z).tree() ? place(partner, z).height() : 0);
            if (high - self.height() <= 4) up += high - self.height();
            for (int y = top; y < top + up; y++) c[y] = ground(m, soil, sx, sz);
            c[top + up] = ground(m, soil, sx, sz);
            // Both halves take their colours from the one that shows more leaves.
            int[] look = self.map().picture(self.id()), other = place(partner, z).map().picture(place(partner, z).id());
            if (Pixels.green(other) > Pixels.green(look)) look = other;
            int[] leaves = look;
            if (umbrella < 3) for (int level = 0; level < 2; level++) {
                String b = sx == 0 && sz == 0 ? art.block(Art.Family.OBJECT, Carver.umbrella(umbrella == 2, level, leaves)) : null;
                if (b != null) c[top + up + 1 + level * 2] = b;
            }
            barrier(c, top + up + 1, top + up + 4);
            return;
        }
        Tree t = treeAt(x, z);
        boolean front = t.front, rightSide = t.right;
        int leftX = t.leftX, rightX = t.rightX, crown = t.crown, trunk = t.trunk, otherZ = front ? z - 1 : z + 1, partner = rightSide ? leftX : rightX;
        Place here = place(x, z), beside = place(rightSide ? x - 1 : x + 1, z), behind = place(x, otherZ), across = place(partner, otherZ);
        // Corners at different heights, next to a cliff, share the highest one, unless they are too far apart.
        boolean whole = beside.tree() && behind.tree() && across.tree();
        if (whole) {
            int high = Math.max(Math.max(here.height(), beside.height()), Math.max(behind.height(), across.height())), low = Math.min(Math.min(here.height(), beside.height()), Math.min(behind.height(), across.height()));
            whole = high - low <= 4;
            if (whole && high > here.height()) {
                int up = top + high - here.height();
                for (int y = top; y < up; y++) c[y] = ground(m, soil, sx, sz);
                top = up;
            }
        }
        // Deeper in the forest the ground rises and the trees are taller. A whole tree stands on one level.
        Land land = land(x, z);
        int rise = 0, extra = 0;
        if (land != null) {
            int cx = whole ? leftX : x, cz = whole ? crown : z;
            rise = whole ? Math.min(Math.min(land.lift(leftX, crown), land.lift(rightX, crown)), Math.min(land.lift(leftX, trunk), land.lift(rightX, trunk))) : land.lift(x, z);
            float wild = whole ? Math.min(Math.min(land.wild(leftX, crown), land.wild(rightX, crown)), Math.min(land.wild(leftX, trunk), land.wild(rightX, trunk))) : 0;
            int roll = Land.hash(cx, cz) >>> 4 & 7;
            extra = !whole || wild < 1.9F ? 0 : wild < 3.5F ? roll < 3 ? 1 : 0 : roll < 2 ? 0 : roll < 5 ? 1 : 2;
        }
        if (peak != null && m.index(x - m.worldX, z - m.worldZ) < 0 && land.lift(x, z) > 11 + Land.noise(x, z, 11) * 14) {
            // Above the trees the mountains are bare rock.
            int high = top + land.lift(x, z, sx, sz);
            foundation(c, high - 6);
            for (int y = high - 6; y <= high && y < HEIGHT; y++) c[y] = rock(peak, peakTile, peak.picture(peakTile), y, sx, sz);
            return;
        }
        for (int y = top; y < top + rise; y++) if (c[y] == null) c[y] = "dirt";
        c[top + rise] = ground(m, soil, sx, sz);
        // Half a tree has its own picture to go by, where the other half is no tree.
        Place a = part(leftX, trunk, here), b = part(rightX, trunk, here), d = part(leftX, crown, here), e = part(rightX, crown, here);
        if (sx == 0 && sz == 0 && !art.closed()) for (int k = 0; k < 3; k++) treePart(k, whole, rightSide, front, a, b, d, e);
        if (sx == 0 && sz == 0) for (int k = 0; k < 2 + extra; k++)
            c[top + rise + 1 + k * 2] = treePart(k == 0 ? 0 : k == 1 + extra ? 1 : 2, whole, rightSide, front, a, b, d, e);
        barrier(c, top + rise + 1, top + rise + 4);
    }

    /** No holes: what is empty in one picture comes from another, or takes its most common colour. */
    private static int[] opaque(int[] px, int[] other) {
        int[] out = px.clone();
        Map<Integer, Integer> n = new java.util.TreeMap<>();
        for (int c : other) if (c != 0) n.merge(c, 1, Integer::sum);
        int most = n.isEmpty() ? 0xFF3A6B2A : n.entrySet().stream().max(Map.Entry.comparingByValue()).get().getKey();
        for (int i = 0; i < 256; i++) if (out[i] == 0) out[i] = other[i] != 0 ? other[i] : most;
        return out;
    }
    private static int[] between(int[] up, int[] low) {
        int[] px = new int[256];
        System.arraycopy(up, 128, px, 0, 128);
        System.arraycopy(low, 0, px, 128, 128);
        return Pixels.fill(px);
    }
    private Place part(int x, int z, Place own) { Place p = place(x, z); return p.tree() ? p : own; }
    private record TreePart(int part, boolean whole, boolean right, boolean front, GameMap a, int aId, GameMap b, int bId, GameMap c, int cId, GameMap d, int dId) { }
    private final Map<TreePart, String> treeParts = new java.util.concurrent.ConcurrentHashMap<>();

    private String treePart(int part, boolean whole, boolean right, boolean front, Place lowLeft, Place lowRight, Place topLeft, Place topRight) {
        TreePart key = new TreePart(part, whole, right, front, lowLeft.map(), lowLeft.id(), lowRight.map(), lowRight.id(), topLeft.map(), topLeft.id(), topRight.map(), topRight.id());
        return treeParts.computeIfAbsent(key, k -> {
            boolean high = part == 1;
            int[] l = high ? Pixels.leaves(topLeft.cutout()) : Pixels.fill(lowLeft.cutout());
            int[] r = high ? Pixels.leaves(topRight.cutout()) : Pixels.fill(lowRight.cutout());
            // The middle of a tall tree: the lower half of its crown above the upper half of what is below.
            if (part == 2) { l = between(topLeft.cutout(), lowLeft.cutout()); r = between(topRight.cutout(), lowRight.cutout()); }
            if (part == 0) { l = l.clone(); r = r.clone(); Carver.bark(l, r); }
            int[] facing = front == right ? r : l, side = front == right ? l : r;
            int[] plan = Pixels.leaves((right ? topRight : topLeft).cutout());
            if (front) plan = Pixels.upsideDown(plan);
            if (!whole) {
                int[] own = Pixels.fill(lowLeft.cutout());
                facing = opaque(facing, own);
                side = opaque(side, own);
                plan = opaque(plan, own);
            }
            if (!whole) return solid(new Art.Skin(facing, facing, side, side, plan, high ? Shape.TREE_SINGLE_HIGH : Shape.TREE_SINGLE_LOW));
            int[] profile = Carver.profile(topLeft.cutout(), topRight.cutout(), lowLeft.cutout(), lowRight.cutout());
            Piece piece = Carver.tree(part == 1 ? 8 : part == 2 ? 4 : 0, right, front, profile, facing, side, plan);
            String b = piece == null ? "barrier" : art.block(Art.Family.OBJECT, piece);
            return b == null ? "oak_leaves" : b;
        });
    }

    /** Buildings are models standing on their cells; barriers inside keep everybody out and let the light through. */
    private void house(String[] c, GameMap m, int x, int z, int sx, int sz, int i) {
        House h = m.house[i];
        int top = GROUND + h.floor, tx = x - h.x, tz = z - h.z, high = Math.max(2, h.model.blocks(tx * 2 + sx, tz * 2 + sz));
        foundation(c, top);
        c[top] = ground(m, m.plain(), sx, sz);
        if (sx == 0 && sz == 0) for (int level = 0; level < 24; level++) {
            Piece piece = h.pieces.get(new Thing.Spot(tx, tz, level));
            if (piece == null) continue;
            String b = art.block(Art.Family.BUILDING, piece);
            if (top + 1 + level * 2 < HEIGHT) c[top + 1 + level * 2] = b == null ? "stone" : b;
            note(top + 1 + level * 2, h.model.title, new Thing.Spot(tx, tz, level), h.pieces, 0, 0, 0);
        }
        barrier(c, top + 1, Math.min(HEIGHT - 1, top + high));
    }

    private static boolean lane(int[] px) {
        if (Pixels.green(px) < 250) return false;
        for (int c : px) if (Thing.light(c) < 90) return false;
        return true;
    }
    /** A cave mouth or gate: solid, and walking into it takes you through. */
    private void opening(String[] c, GameMap m, int x, int z, int sx, int sz, int i) {
        int top = GROUND + m.height[i], back = m.index(x, z - 1);
        foundation(c, top);
        if (lane(m.picture(m.id[i]))) {
            // A way on into the wood: nothing but shaded grass between the trees.
            c[top] = ground(m, m.id[i], sx, sz);
            barrier(c, top + 1, top + 4);
            return;
        }
        c[top] = ground(m, m.plain(), sx, sz);
        for (int y = 0; y < 4; y++) {
            int[] px = m.picture(y >= 2 && back >= 0 && !m.walkable(x, z - 1) ? m.id[back] : m.id[i]);
            if (y < 2 || back >= 0 && !m.walkable(x, z - 1)) c[top + 1 + y] = upright(px, sx, sz, 1 - (y & 1), Pixels.quarter(px, sx, sz));
        }
    }

    /** Doors outside are solid: you go in by walking up against them, as in the game. */
    public boolean isTouchDoor(int blockX, int blockZ) { return touchDoor(blockX >> 1, blockZ >> 1); }
    private boolean touchDoor(int x, int z) {
        GameMap m = at(x, z);
        return m != null && !m.inside() && m.isDoor(x - m.worldX, z - m.worldZ) && m.walkable(x - m.worldX, z - m.worldZ + 1);
    }

    /** What the sign, bookshelf or machine at x/z says, or null. */
    public String text(int blockX, int blockZ) {
        int x = blockX >> 1, z = blockZ >> 1;
        GameMap m = at(x, z);
        return m == null ? null : m.text[m.index(x - m.worldX, z - m.worldZ)];
    }

    private GameMap nearest(int x, int z) {
        GameMap best = home;
        long bestD = Long.MAX_VALUE;
        List<GameMap> near = outdoors;
        if (x >= INTERIORS_X - 5000) near = land(x, z) instanceof Land l ? landMaps.get(l) : shaping != null ? shaping : outdoors;
        if (near != outdoors) best = near.get(0);
        for (GameMap m : near) {
            long dx = Math.max(0, Math.max(m.worldX - x, x - (m.worldX + m.width - 1)));
            long dz = Math.max(0, Math.max(m.worldZ - z, z - (m.worldZ + m.depth - 1)));
            long dist = dx * dx + dz * dz;
            if (dist < bestD) { bestD = dist; best = m; }
        }
        return best;
    }

    /** The ordinary Minecraft blocks that can appear, so they can be checked against the real game. */
    public static List<String> blockNames() {
        return List.of("light[level=13]", "sand", "gravel", "seagrass", "barrier", "oak_leaves", "bedrock", "dirt", "sandstone", "water", "smooth_stone", "grass_block", "stone");
    }

    // ---- for the story ----

    /** A cell of a map. */
    public record Cell(GameMap map, int x, int z) { }

    /** Which map and cell a block belongs to, or null between the maps. */
    public Cell cell(int blockX, int blockZ) {
        int x = blockX >> 1, z = blockZ >> 1;
        GameMap m = at(x, z);
        return m == null ? null : new Cell(m, x - m.worldX, z - m.worldZ);
    }
    /** The middle of a cell, which may lie outside its map. */
    public Spot spot(GameMap m, int x, int z) {
        int i = m.index(Math.max(0, Math.min(m.width - 1, x)), Math.max(0, Math.min(m.depth - 1, z)));
        boolean wet = m.isOpenWater(x, z);
        return new Spot((m.worldX + x) * 2 + 1, GROUND + (wet ? 0 : m.kind[i] == GameMap.Kind.LEDGE ? 2 : 1) + m.height[i] + (wet ? 0 : climb(m, x, z)), (m.worldZ + z) * 2 + 1);
    }
    /** How far up a slope you are in the middle of a cell, in blocks. */
    private double climb(GameMap m, int x, int z) {
        int i = m.index(x, z), most = 0;
        if (i < 0 || m.inside() || m.house[i] != null || !m.walkable(x, z) || m.ramp[i] != null || m.kind[i] == GameMap.Kind.LEDGE || m.kind[i] == GameMap.Kind.SHALLOW || m.under[i] >= 0 || m.thing[i] != null) return 0;
        for (int q = 0; q < 4; q++) {
            int sx = q >> 1, sz = q & 1;
            int[] h = Slope.FORMS.get(form(m, x, z, sx, sz));
            for (int k = 0; k < 4; k++) most = Math.max(most, h[(sz == 0 ? 6 + (k >> 1) : k >> 1) * 8 + (sx == 0 ? 6 + (k & 1) : k & 1)]);
        }
        return most / 16.0;
    }
    /** Where a script sends someone: through a numbered door, to a cell, or just somewhere on the map. */
    public Spot entrance(int group, int num, int door, int x, int z) {
        GameMap m = map(group, num);
        if (m == null) return null;
        if (door < m.warps.length && door >= 0 && door != 255) return arrive(m, m.warps[door].x(), m.warps[door].z());
        return m.index(x, z) >= 0 ? spot(m, x, z) : centre(m);
    }

    /** What a cell looks like after a script has put another tile there, for one of its four columns. */
    public String[] replaced(GameMap m, int x, int z, int id, boolean solid, int sx, int sz) {
        String[] c = new String[HEIGHT];
        int i = m.index(x, z);
        if (i >= 0) replaced(c, m, m.height[i], id, solid, sx, sz);
        if (i >= 0 && m.inside() && m.open(x, z)) room(c, m, x, z, sx, sz);
        if (i >= 0 && solid) { for (int y = GROUND + m.height[i] + 1; y <= GROUND + m.height[i] + TALL; y++) if (c[y] == null) c[y] = FULL; }
        else if (i >= 0) edges(c, m, i, m.worldX + x, m.worldZ + z, sx, sz);
        return c;
    }
    private void replaced(String[] c, GameMap m, int height, int id, boolean solid, int sx, int sz) {
        int top = GROUND + height;
        foundation(c, top);
        c[top] = ground(m, id, sx, sz);
        if (!solid) return;
        int[] px = m.picture(id);
        c[top + 1] = remember(m, 4, id, sx, sz, () -> upright(px, sx, sz, 1, Pixels.quarter(px, sx, sz)));
        c[top + 2] = remember(m, 5, id, sx, sz, () -> upright(px, sx, sz, 0, Pixels.quarter(px, sx, sz)));
    }
    public static int groundHeight(GameMap m, int x, int z) { int i = m.index(x, z); return GROUND + (i < 0 ? 0 : m.height[i]); }

    // ---- moving around ----

    public Spot start() {
        return home.warps.length > 0 ? arrive(home, home.warps[0].x(), home.warps[0].z()) : centre(home);
    }

    /** Where to stand after arriving at a cell: in front of a door, or on the cell itself. */
    private Spot arrive(GameMap m, int x, int z) {
        if (m.isDoor(x, z) && m.walkable(x, z + 1)) z++;
        if (m.walkable(x, z)) return stand(m, x, z);
        // A way in that is still closed on this side: next to it, best in front of it.
        int bx = -1, bz = 0, best = 36;
        for (int dz = -5; dz <= 5; dz++) for (int dx = -5; dx <= 5; dx++) {
            int far = (dx * dx + dz * dz) * 2 - (dz > 0 ? 1 : 0);
            if (far < best && m.walkable(x + dx, z + dz) && !m.isWarpCell(x + dx, z + dz)) { best = far; bx = x + dx; bz = z + dz; }
        }
        return bx < 0 ? centre(m) : stand(m, bx, bz);
    }

    private Spot stand(GameMap m, int x, int z) {
        return new Spot((m.worldX + x) * 2 + 1, GROUND + 1 + m.height[m.index(x, z)] + climb(m, x, z), (m.worldZ + z) * 2 + 1);
    }

    private Spot centre(GameMap m) {
        int cx = m.width / 2, cz = m.depth / 2, bx = cx, bz = cz, best = Integer.MAX_VALUE;
        for (int z = 0; z < m.depth; z++) for (int x = 0; x < m.width; x++) {
            int dist = Math.abs(x - cx) + Math.abs(z - cz);
            if (dist < best && m.walkable(x, z) && !m.isWarpCell(x, z)) { best = dist; bx = x; bz = z; }
        }
        return stand(m, bx, bz);
    }

    /** The other versions of a map that scripts can switch to, by the game's own number. */
    private static final int LAYOUTS = 0x481DD4;
    java.util.List<int[]> variant(GameMap m, int number) { return m == null || !book.complete || number <= 0 || number > 441 ? java.util.List.of() : m.variant(book.rom, book.rom.ptr(LAYOUTS + (number - 1) * 4)); }

    public boolean isWarp(int blockX, int blockZ) {
        GameMap m = at(blockX >> 1, blockZ >> 1);
        return m != null && m.isWarpCell((blockX >> 1) - m.worldX, (blockZ >> 1) - m.worldZ) && warpAt(blockX >> 1, blockZ >> 1) != null;
    }

    private GameMap.Warp warpAt(int x, int z) {
        GameMap m = at(x, z);
        if (m == null) return null;
        for (GameMap.Warp w : m.warps) if (w.x() == x - m.worldX && w.z() == z - m.worldZ) return w;
        return null;
    }

    /** Where the door at x/z leads. Null means "back the way you came" (lifts, link rooms and so on). */
    public Spot destination(int blockX, int blockZ) {
        GameMap.Warp w = warpAt(blockX >> 1, blockZ >> 1);
        if (w == null || w.dynamic()) return null;
        GameMap to = map(w.group(), w.map());
        if (to == null) return null;
        if (w.warpId() >= to.warps.length) return centre(to);
        GameMap.Warp t = to.warps[w.warpId()];
        return arrive(to, t.x(), t.z());
    }

    /** Where to put someone who comes back out through the warp at x/z. */
    public Spot comeBack(int blockX, int blockZ) {
        int x = blockX >> 1, z = blockZ >> 1;
        GameMap m = at(x, z);
        return m == null ? start() : arrive(m, x - m.worldX, z - m.worldZ);
    }
}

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
    public final Art art = new Art();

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
        numberPictures();
    }

    /** Visits everything once, always in the same order, so each picture always gets the same block. */
    private void numberPictures() {
        List<GameMap> order = new ArrayList<>(outdoors);
        for (GameMap m : maps) if (!m.outdoors) order.add(m);
        for (GameMap m : order) {
            for (int z = 0; z < m.depth; z++) for (int x = 0; x < m.width; x++) column(m.worldX + x, m.worldZ + z);
            if (m.outdoors) for (int i = 0; i < 4; i++) build(new String[HEIGHT], m, m.worldX, m.worldZ, m.borderKind[i], m.borderId[i], 0, 1);
        }
        art.close();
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
            if (m.house[i] != null) house(c, m, lx, lz, i);
            else if (isTouchDoor(x, z)) opening(c, m, x, z, i);
            else build(c, m, x, z, m.kind[i], m.id[i], m.height[i], m.rise[i]);
        } else if (x < INTERIORS_X - 5000) {
            GameMap n = nearest(x, z);
            int i = border(n, x, z);
            build(c, n, x, z, n.borderKind[i], n.borderId[i], 0, 1);
        } else if (besideMap(x, z)) {
            // Invisible walls, so nobody walks off the edge of a room.
            for (int y = FLOOR; y < GROUND + 24; y++) c[y] = "barrier";
        }
        return c;
    }

    private static int border(GameMap n, int x, int z) { return Math.floorMod(z - n.worldZ, 2) * 2 + Math.floorMod(x - n.worldX, 2); }

    private boolean besideMap(int x, int z) {
        for (int dz = -1; dz <= 1; dz++) for (int dx = -1; dx <= 1; dx++) if (at(x + dx, z + dz) != null) return true;
        return false;
    }

    private static boolean seeThrough(int[] px) {
        for (int c : px) if (c >>> 24 == 0) return true;
        return false;
    }
    private static int solidPixels(int[] px) {
        int n = 0;
        for (int c : px) if (c >>> 24 != 0) n++;
        return n;
    }

    private String ground(GameMap m, int id) {
        String b = art.block(Art.Family.GROUND, m.picture(id));
        return b == null ? m.inside() ? "smooth_stone" : "grass_block" : b;
    }

    /** A cube wearing this tile, or null if there is nothing on the tile but ground. */
    private String cube(GameMap m, int id) {
        int[] px = m.cutout(id);
        if (solidPixels(px) < 8) return null;
        String b = seeThrough(px) ? art.block(Art.Family.OBJECT, px) : ground(m, id);
        return b == null ? "stone" : b;
    }

    /** Buildings are drawn a few pixels narrower than their tiles; widen them so the side walls have no gaps. */
    private String wall(GameMap m, int id) {
        int[] px = m.cutout(id);
        if (!seeThrough(px) || solidPixels(px) <= 128) return cube(m, id);
        int[] full = px.clone();
        for (int y = 0; y < 16; y++) for (int x = 0; x < 16; x++) {
            if (px[y * 16 + x] != 0) continue;
            for (int d = 1; d < 32 && full[y * 16 + x] == 0; d++) {
                // Look along the row first; a completely empty row borrows from the rows around it.
                if (d < 16 && x - d >= 0) full[y * 16 + x] = px[y * 16 + x - d];
                if (d < 16 && full[y * 16 + x] == 0 && x + d < 16) full[y * 16 + x] = px[y * 16 + x + d];
                if (d < 16 || full[y * 16 + x] != 0) continue;
                for (int r = 1; r < 16 && full[y * 16 + x] == 0; r++) for (int i = 0; i < 16; i++) {
                    if (y + r < 16 && px[(y + r) * 16 + i] != 0) full[y * 16 + x] = px[(y + r) * 16 + i];
                    else if (y - r >= 0 && px[(y - r) * 16 + i] != 0) full[y * 16 + x] = px[(y - r) * 16 + i];
                }
            }
        }
        String b = art.block(Art.Family.GROUND, full);
        return b == null ? cube(m, id) : b;
    }

    private static void foundation(String[] c, int top) {
        c[FLOOR] = "bedrock";
        for (int y = FLOOR + 1; y < top; y++) c[y] = "dirt";
    }

    private void build(String[] c, GameMap m, int x, int z, GameMap.Kind kind, int id, int half, int rise) {
        if (kind == GameMap.Kind.VOID) {
            if (!m.outdoors) for (int y = FLOOR; y < GROUND + 24; y++) c[y] = "barrier";
            return;
        }
        int top = GROUND + half / 2;
        foundation(c, top);
        switch (kind) {
            case WATER -> {
                c[GROUND - 3] = "sandstone";
                c[GROUND - 2] = c[GROUND - 1] = "water";
                c[GROUND] = art.block(Art.Family.FLAT, m.picture(id));
            }
            case GRASS, LONG_GRASS -> {
                int[] blades = m.blades(id);
                int n = solidPixels(blades);
                if (n < 8 || n > 230) { c[top] = ground(m, id); return; }
                c[top] = ground(m, m.plain());
                c[top + 1] = art.block(Art.Family.GRASS, blades);
            }
            case LEDGE -> { c[top] = "dirt"; c[top + 1] = ground(m, id); }
            case TREE -> {
                c[top] = ground(m, m.plain());
                c[top + 1] = cube(m, id);
                // Trees are drawn leaning back: the tile behind is really the upper half.
                c[top + 2] = kindAt(x, z - 1) == GameMap.Kind.TREE ? cubeAt(x, z - 1) : c[top + 1];
                if (c[top + 1] == null) c[top + 1] = "barrier";
                if (c[top + 2] == null) c[top + 2] = "barrier";
            }
            case ROCK, SOLID, SIGN -> {
                if (rise == 0) {
                    c[top] = ground(m, id);
                    c[top + 1] = c[top + 2] = "barrier";
                    return;
                }
                int[] px = m.cutout(id);
                int n = solidPixels(px);
                boolean small = n < 200 && kind != GameMap.Kind.ROCK || kind == GameMap.Kind.SIGN && seeThrough(px);
                c[top] = ground(m, n == 256 ? id : m.plain());
                if (n < 8) { c[top] = ground(m, id); c[top + 1] = "barrier"; }
                else if (small) c[top + 1] = art.block(Art.Family.STANDING, px);
                else c[top + 1] = cube(m, id);
                if (rise == 2 && kindAt(x, z - 1) != GameMap.Kind.VOID && at(x, z - 1) == m) c[top + 2] = cubeAt(x, z - 1);
                else if (rise == 2) c[top + 2] = c[top + 1];
                if (c[top + 1] == null) c[top + 1] = "barrier";
                if (c[top + 2] == null) c[top + 2] = "barrier";
            }
            default -> c[top] = ground(m, id);
        }
    }

    private GameMap.Kind kindAt(int x, int z) {
        GameMap m = at(x, z);
        if (m != null) return m.kind[m.index(x - m.worldX, z - m.worldZ)];
        GameMap n = nearest(x, z);
        return n.borderKind[border(n, x, z)];
    }
    private String cubeAt(int x, int z) {
        GameMap m = at(x, z);
        if (m != null) return cube(m, m.id[m.index(x - m.worldX, z - m.worldZ)]);
        GameMap n = nearest(x, z);
        return cube(n, n.borderId[border(n, x, z)]);
    }

    /**
     * Stands the picture of a building up: the bottom rows become the front wall, the rest becomes the roof, and the
     * roof is mirrored to cover the back.
     */
    private void house(String[] c, GameMap m, int x, int z, int i) {
        House h = m.house[i];
        int top = GROUND + h.floor() / 2;
        int south = m.run(x, z, 0, 1), rows = south + m.run(x, z, 0, -1) + 1, front = z + south;
        int wall = Math.min(h.wallRows(), rows), roof = rows - wall;
        foundation(c, top);
        c[top] = ground(m, m.plain());
        for (int y = 0; y < wall; y++) c[top + 1 + y] = wall(m, m.id[m.index(x, front - y)]);
        if (roof > 0) {
            int row = south < roof ? south : Math.max(0, 2 * roof - 1 - south);
            c[top + 1 + wall] = wall(m, m.id[m.index(x, front - wall - row)]);
        }
        for (int y = 1; y <= 2; y++) if (c[top + y] == null) c[top + y] = "barrier";
    }

    /** A cave mouth or gate: solid, and walking into it takes you through. */
    private void opening(String[] c, GameMap m, int x, int z, int i) {
        int top = GROUND + m.height[i] / 2;
        foundation(c, top);
        c[top] = ground(m, m.plain());
        c[top + 1] = ground(m, m.id[i]);
        c[top + 2] = at(x, z - 1) == m ? cubeAt(x, z - 1) : "barrier";
        if (c[top + 2] == null) c[top + 2] = "barrier";
    }

    /** Doors outside are solid: you go in by walking up against them, as in the game. */
    public boolean isTouchDoor(int x, int z) {
        GameMap m = at(x, z);
        return m != null && !m.inside() && m.isDoor(x - m.worldX, z - m.worldZ) && m.walkable(x - m.worldX, z - m.worldZ + 1);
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

    /** The ordinary Minecraft blocks that can appear, so they can be checked against the real game. */
    public static List<String> blockNames() {
        return List.of("barrier", "bedrock", "dirt", "sandstone", "water", "smooth_stone", "grass_block", "stone");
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
        return new Spot(m.worldX + x + 0.5, GROUND + 1 + m.height[m.index(x, z)] / 2, m.worldZ + z + 0.5);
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

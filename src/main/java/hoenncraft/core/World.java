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

    private String ground(GameMap m, int id) {
        return m.groundNames.computeIfAbsent(id, k -> {
            String b = art.block(Art.Family.GROUND, m.picture(k));
            return b == null ? m.inside() ? "smooth_stone" : "grass_block" : b;
        });
    }

    private String solid(Art.Skin skin) {
        String b = art.block(skin.shape() == Shape.CUBE ? Art.Family.GROUND : Art.Family.MODEL, skin);
        return b == null ? "stone" : b;
    }

    /** A cube with this tile in front and on top, and a plain version of it on the other sides. */
    private String cube(GameMap m, int id) {
        int[] px = m.cutout(id);
        if (Pixels.solid(px) < 8) return null;
        if (Pixels.seeThrough(px)) {
            String b = art.block(Art.Family.OBJECT, px);
            return b == null ? "stone" : b;
        }
        int[] plain = Pixels.plain(List.of(px));
        return solid(new Art.Skin(px, plain, plain, plain, px));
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
                int n = Pixels.solid(blades);
                if (n < 8 || n > 230) { c[top] = ground(m, id); return; }
                c[top] = ground(m, m.plain());
                c[top + 1] = art.block(Art.Family.GRASS, blades);
            }
            case LEDGE -> { c[top] = "dirt"; c[top + 1] = ground(m, id); }
            case TREE -> {
                c[top] = ground(m, m.plain());
                if (m.inside()) { c[top + 1] = cube(m, id); if (c[top + 1] == null) c[top + 1] = "barrier"; c[top + 2] = "barrier"; }
                else tree(c, x, z, top);
            }
            case ROCK, SOLID, SIGN -> {
                if (rise == 0) {
                    // The edge of a cliff: its front shows the rock, its top belongs to the ground behind it.
                    int lx = x - m.worldX, lz = z - m.worldZ, back = m.index(lx, lz - 1), here = m.index(lx, lz);
                    int[] rock = m.picture(id);
                    boolean face = back >= 0 && m.walkable(lx, lz - 1) && m.height[back] == m.height[here];
                    c[top] = solid(new Art.Skin(rock, rock, rock, rock, face ? m.picture(m.id[back]) : rock));
                    c[top + 1] = c[top + 2] = "barrier";
                    return;
                }
                int[] px = m.cutout(id);
                int n = Pixels.solid(px);
                boolean small = n < 200 && kind != GameMap.Kind.ROCK || kind == GameMap.Kind.SIGN && Pixels.seeThrough(px);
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

    /** A tile somewhere in the world, whichever map or border it comes from. */
    private record Place(GameMap map, int id, GameMap.Kind kind) {
        int[] cutout() { return map.cutout(id); }
        int trunk() { return map.treeHint(id)[0]; }
        int lean() { return map.treeHint(id)[1]; }
        boolean tree() { return kind == GameMap.Kind.TREE; }
    }
    private Place place(int x, int z) {
        GameMap m = at(x, z);
        if (m != null) {
            int i = m.index(x - m.worldX, z - m.worldZ);
            return new Place(m, m.id[i], m.kind[i]);
        }
        GameMap n = nearest(x, z);
        int i = border(n, x, z);
        return new Place(n, n.borderId[i], n.borderKind[i]);
    }
    private GameMap.Kind kindAt(int x, int z) { return place(x, z).kind(); }
    private String cubeAt(int x, int z) {
        Place p = place(x, z);
        return cube(p.map(), p.id());
    }

    /**
     * A tree is two tiles wide and two tall in the picture. It becomes one model standing on the same 2x2 cells, with
     * the picture on all four sides. This works out which corner of its tree a cell is.
     */
    private void tree(String[] c, int x, int z, int top) {
        Place here = place(x, z), up = place(x, z - 1), down = place(x, z + 1), right = place(x + 1, z), left = place(x - 1, z);
        int own = here.trunk(), lean = here.lean();
        int above = up.tree() ? up.trunk() : own, below = down.tree() ? down.trunk() : own;
        // Where the picture gives no hint, pairs start at even positions on the map.
        boolean front = own > above || own > below || own == above && own == below && (z - here.map().worldZ & 1) == 1;
        boolean rightSide = lean < 0 || lean == 0 && (x - here.map().worldX & 1) == 1;
        Place beside = rightSide ? left : right;
        int partner = beside.tree() ? rightSide ? x - 1 : x + 1 : x;
        int leftX = rightSide ? partner : x, rightX = rightSide ? x : partner;
        int crown = front && up.tree() ? z - 1 : z, trunk = !front && down.tree() ? z + 1 : z;
        int otherZ = front ? z - 1 : z + 1;
        boolean whole = beside.tree() && (front ? up : down).tree() && place(partner, otherZ).tree();
        Shape low = whole ? Shape.tree(false, rightSide, front) : Shape.TREE_SINGLE_LOW;
        Shape high = whole ? Shape.tree(true, rightSide, front) : Shape.TREE_SINGLE_HIGH;
        c[top + 1] = treePart(low, rightSide, front, place(leftX, trunk), place(rightX, trunk), place(x, crown));
        c[top + 2] = treePart(high, rightSide, front, place(leftX, crown), place(rightX, crown), place(x, crown));
    }

    private record TreePart(Shape shape, boolean right, boolean front, GameMap a, int aId, GameMap b, int bId, GameMap top, int topId) { }
    private final Map<TreePart, String> treeParts = new java.util.concurrent.ConcurrentHashMap<>();

    private String treePart(Shape shape, boolean right, boolean front, Place left, Place rightHalf, Place crown) {
        return treeParts.computeIfAbsent(new TreePart(shape, right, front, left.map(), left.id(), rightHalf.map(), rightHalf.id(), crown.map(), crown.id()), k -> {
            boolean trunk = shape.name().contains("LOW");
            int[] l = trunk ? Pixels.fill(left.cutout()) : Pixels.leaves(left.cutout());
            int[] r = trunk ? Pixels.fill(rightHalf.cutout()) : Pixels.leaves(rightHalf.cutout());
            // Walking around the tree, every side has the left half of the picture on your left.
            int[] facing = front == right ? r : l, side = front == right ? l : r;
            int[] top = Pixels.leaves(crown.cutout());
            if (front) top = Pixels.upsideDown(top);
            return solid(new Art.Skin(facing, facing, side, side, top, shape));
        });
    }

    /**
     * Stands the picture of a building up: the bottom rows become the front wall, the rest becomes a pitched roof, and
     * the roof is mirrored to cover the back. The sides and back get the same wall without windows.
     */
    private void house(String[] c, GameMap m, int x, int z, int i) {
        House h = m.house[i];
        int top = GROUND + h.floor() / 2;
        int south = m.run(x, z, 0, 1), north = m.run(x, z, 0, -1), rows = south + north + 1, front = z + south;
        int wall = Math.min(h.wallRows(), rows), roof = rows - wall;
        boolean inner = south > 0 && north > 0 && m.run(x, z, 1, 0) > 0 && m.run(x, z, -1, 0) > 0;
        foundation(c, top);
        c[top] = ground(m, m.plain());
        for (int y = 0; y < wall; y++) {
            int[] plain = m.plainRow(x, front - y);
            int[] face = south == 0 ? Pixels.over(m.cutout(m.id[m.index(x, front - y)]), plain) : plain;
            c[top + 1 + y] = inner ? "smooth_stone" : solid(new Art.Skin(face, plain, plain, plain, plain));
        }
        if (roof > 0) {
            int row = south < roof ? south : Math.max(0, 2 * roof - 1 - south), at = front - wall - row;
            int[] edge = m.plainRow(x, at), tiles = Pixels.over(m.cutout(m.id[m.index(x, at)]), edge);
            if (south >= roof) tiles = Pixels.upsideDown(tiles);
            int climb = Math.min(4, Math.min(south, north)), y = top + 1 + wall;
            for (int k = 0; k < climb / 2; k++) c[y++] = solid(new Art.Skin(edge, edge, edge, edge, tiles));
            if (climb < 4) c[y] = solid(new Art.Skin(tiles, tiles, edge, edge, tiles,
                Shape.roof(south == north ? 2 : south < north ? 0 : 1, (climb & 1) == 1)));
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

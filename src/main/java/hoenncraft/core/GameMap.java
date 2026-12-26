package hoenncraft.core;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/** One map from the game, with every cell already sorted into "what should this be in 3D". */
public final class GameMap {
    public enum Kind { VOID, GROUND, GRASS, LONG_GRASS, WATER, SHALLOW, ICE, SAND, BRIDGE, LEDGE, TREE, ROCK, SOLID, SIGN, HOUSE }

    public record Warp(int x, int z, int warpId, int map, int group) {
        public boolean dynamic() { return map == 127 && group == 127; }
    }
    /** A chunk of an object standing on some cell, and how many tiles up it is. */
    record Placed(int level, Piece piece) {}
    public record Link(int direction, int offset, int group, int map) {}

    public final int group, num, width, depth, type;
    public final Warp[] warps;
    public final Link[] links;
    /** World position of this map's top-left cell; set by {@link World}. */
    public int worldX, worldZ;
    public boolean outdoors;

    final Kind[] kind;
    final int[] id, colour, behaviour;
    /** Ground height above the base level, in blocks. */
    final int[] height;
    /** How many blocks a solid cell rises above its ground. */
    final int[] rise;
    final Kind[] borderKind = new Kind[4];
    final int[] borderId = new int[4];
    private final Tiles tiles;
    private final int primary, secondary;
    /** The most common piece of open ground, used underneath things that stand on it. */
    private int plain;
    private final Set<Integer> groundTiles = new HashSet<>();
    private final Map<Integer, int[]> cutouts = new ConcurrentHashMap<>();
    /** The building each cell belongs to, if any. */
    final House[] house;
    /** The object each cell belongs to, and the model pieces standing on each cell. */
    final Thing[] thing;
    final Map<Integer, List<Placed>> pieces = new HashMap<>();
    /** Where the layout sits in the file: maps with the same number are the same room. */
    final int layout;
    private final Rules rules;
    private final int[] plainWall = {-1, -1};
    final String[] text;
    private final boolean[] blocked;
    private final int[] elevation;

    GameMap(Rom rom, Tiles tiles, Rules rules, int group, int num, int header) {
        this.rules = rules;
        this.group = group;
        this.num = num;
        this.type = rom.u8(header + 0x17);
        layout = rom.ptr(header);
        width = rom.s32(layout);
        depth = rom.s32(layout + 4);
        int border = rom.ptr(layout + 8), grid = rom.ptr(layout + 12);
        this.tiles = tiles;
        primary = rom.ptr(layout + 16);
        secondary = rom.ptr(layout + 20);

        int n = width * depth;
        kind = new Kind[n];
        id = new int[n];
        colour = new int[n];
        behaviour = new int[n];
        height = new int[n];
        rise = new int[n];
        house = new House[n];
        thing = new Thing[n];
        text = new String[n];
        blocked = new boolean[n];
        elevation = new int[n];
        for (int i = 0; i < n; i++) {
            int cell = rom.u16(grid + i * 2), id = this.id[i] = cell & 0x3FF;
            blocked[i] = (cell & 0x0C00) != 0;
            elevation[i] = cell >> 12;
            if (id == 0x3FF) { kind[i] = Kind.VOID; continue; }
            behaviour[i] = tiles.behaviour(primary, secondary, id);
            colour[i] = tiles.colour(primary, secondary, id);
            kind[i] = classify(behaviour[i], colour[i], blocked[i]);
            if (blocked[i] && !inside() && (kind[i] == Kind.TREE || kind[i] == Kind.ROCK || kind[i] == Kind.SOLID)) kind[i] = rules.kind(tileName(id), kind[i]);
        }
        for (int i = 0; i < 4; i++) {
            int id = rom.u16(border + i * 2) & 0x3FF;
            borderId[i] = id;
            borderKind[i] = classify(tiles.behaviour(primary, secondary, id), tiles.colour(primary, secondary, id), true);
        }

        findGround();
        warps = readWarps(rom, rom.ptr(header + 4));
        links = readLinks(rom, rom.ptr(header + 12));
        for (Warp w : warps) {
            int i = index(w.x, w.z);
            // Doors are walls in the game, but here you have to be able to step into them.
            if (i >= 0 && Behaviour.isWarp(behaviour[i])) { blocked[i] = false; kind[i] = Kind.GROUND; }
        }
        readSigns(rom, rom.ptr(header + 4));
        computeHeights();
        if (!inside()) {
            markBuildings();
            for (int i = 0; i < n; i++) {
                if (text[i] != null && (kind[i] == Kind.SOLID || kind[i] == Kind.ROCK || kind[i] == Kind.TREE)) kind[i] = Kind.SIGN;
            }
        }
        computeRise();
        findPlainWall();
    }

    private final Map<Integer, String> tileNames = new ConcurrentHashMap<>();
    String tileName(int metatile) { return tileNames.computeIfAbsent(metatile, t -> Thing.name(picture(t), 16)); }
    /** The same number for the same tile in every map that uses the tileset. */
    int tileKey(int x, int z) { int t = id[index(x, z)]; return (t < 512 ? primary : secondary) * 512 + t % 512; }

    private void findPlainWall() {
        for (int z = 0; z < 2 && z < depth; z++) {
            Map<Integer, Integer> count = new HashMap<>();
            for (int x = 0; x < width; x++) if (isWall(x, z)) count.merge(id[z * width + x], 1, Integer::sum);
            int row = z;
            count.entrySet().stream().max(Map.Entry.<Integer, Integer>comparingByValue().thenComparing(Map.Entry.comparingByKey()))
                .filter(e -> e.getValue() > 1).ifPresent(e -> plainWall[row] = e.getKey());
        }
    }

    /** The wall as it looks behind furniture. */
    int wallId(int x, int z) {
        int i = index(x, z);
        return thing[i] != null && thing[i].form != Thing.Form.WALL && plainWall[z] >= 0 ? plainWall[z] : id[i];
    }

    /** The pixels at a cell that belong to some object, or null when there is only floor, wall, nature or a building. */
    int[] content(int x, int z) {
        int i = index(x, z);
        if (house[i] != null || kind[i] == Kind.VOID || kind[i] == Kind.WATER) return null;
        if (isWall(x, z)) {
            if (plainWall[z] < 0 || id[i] == plainWall[z]) return null;
            int[] px = picture(id[i]).clone(), wall = picture(plainWall[z]);
            for (int p = 0; p < 256; p++) if (px[p] == wall[p]) px[p] = 0;
            return Pixels.solid(px) < 12 ? null : px;
        }
        if (walkable(x, z)) {
            int[] over = overhead(id[i]);
            return Pixels.solid(over) < 4 || !isLoose(x, z + 1) && !isLoose(x, z + 2) ? null : over;
        }
        if (!isLoose(x, z)) return null;
        int[] px = cutout(id[i]);
        return Pixels.solid(px) < 20 ? null : px;
    }

    /** Something that stands on the floor by itself, as opposed to cliffs, trees, walls and buildings. */
    boolean isLoose(int x, int z) {
        int i = index(x, z);
        if (i < 0 || house[i] != null || isWall(x, z) || walkable(x, z)) return false;
        if (kind[i] == Kind.SIGN) return true;
        return inside() ? isMass(i) || kind[i] == Kind.TREE : kind[i] == Kind.SOLID && rise[i] > 0;
    }

    /** The floor that continues underneath an object. */
    int floorUnder(int x, int z) {
        for (int r = 1; r <= 3; r++) for (int[] d : new int[][] {{0, 1}, {-1, 0}, {1, 0}, {0, -1}}) {
            int nx = x + d[0] * r, nz = z + d[1] * r;
            if (walkable(nx, nz) && !isWarpCell(nx, nz) && Pixels.solid(overhead(id[index(nx, nz)])) == 0) return id[index(nx, nz)];
        }
        return plain;
    }

    private static Kind classify(int b, int rgb, boolean blocked) {
        if (Behaviour.isBridge(b)) return blocked ? Kind.SOLID : Kind.BRIDGE;
        if (Behaviour.isWater(b)) return Kind.WATER;
        if (b == Behaviour.SHALLOW_WATER) return Kind.SHALLOW;
        if (Behaviour.isLedge(b)) return Kind.LEDGE;
        if (blocked) return Colours.isGreen(rgb) ? Kind.TREE : Colours.isEarthy(rgb) ? Kind.ROCK : Kind.SOLID;
        return switch (b) {
            case Behaviour.TALL_GRASS, Behaviour.ASH_GRASS -> Kind.GRASS;
            case Behaviour.LONG_GRASS -> Kind.LONG_GRASS;
            case Behaviour.SAND, Behaviour.DEEP_SAND, Behaviour.FOOTPRINTS -> Kind.SAND;
            case Behaviour.ICE, Behaviour.THIN_ICE, Behaviour.CRACKED_ICE -> Kind.ICE;
            default -> Kind.GROUND;
        };
    }

    private Warp[] readWarps(Rom rom, int events) {
        int at = events < 0 ? -1 : rom.ptr(events + 8);
        if (at < 0) return new Warp[0];
        Warp[] out = new Warp[rom.u8(events + 1)];
        for (int i = 0; i < out.length; i++, at += 8)
            out[i] = new Warp(rom.s16(at), rom.s16(at + 2), rom.u8(at + 5), rom.u8(at + 6), rom.u8(at + 7));
        return out;
    }

    private Link[] readLinks(Rom rom, int links) {
        int at = links < 0 ? -1 : rom.ptr(links + 4);
        if (at < 0) return new Link[0];
        Link[] out = new Link[Math.max(0, Math.min(16, rom.s32(links)))];
        for (int i = 0; i < out.length; i++, at += 12)
            out[i] = new Link(rom.u8(at), rom.s32(at + 4), rom.u8(at + 8), rom.u8(at + 9));
        return out;
    }

    int index(int x, int z) { return x >= 0 && z >= 0 && x < width && z < depth ? z * width + x : -1; }

    public boolean inside() { return type == 8 || type == 9; }
    boolean cave() { return type == 4; }

    public boolean walkable(int x, int z) {
        int i = index(x, z);
        return i >= 0 && !blocked[i] && kind[i] != Kind.VOID && kind[i] != Kind.WATER;
    }
    public boolean isWarpCell(int x, int z) {
        int i = index(x, z);
        return i >= 0 && Behaviour.isWarp(behaviour[i]);
    }
    boolean isDoor(int x, int z) {
        int i = index(x, z);
        return i >= 0 && Behaviour.isDoor(behaviour[i]);
    }

    /** Elevation 1 is water and 3 is normal ground; every level above that is two blocks (one tile) higher. */
    private static int level(int elevation) { return elevation <= 3 ? 0 : (elevation - 3) * 2; }

    private void computeHeights() {
        for (int z = 0; z < depth; z++) for (int x = 0; x < width; x++) {
            int i = z * width + x;
            if (kind[i] == Kind.WATER || kind[i] == Kind.SHALLOW || kind[i] == Kind.VOID) continue;
            int e = elevation[i];
            if (!blocked[i] && e != 0 && e != 15) { height[i] = level(e); continue; }
            if (blocked[i]) {
                // Walls and trees stand on the highest ground beside them, so they always block the way.
                int best = 0;
                for (int dz = -1; dz <= 1; dz++) for (int dx = -1; dx <= 1; dx++) {
                    int j = index(x + dx, z + dz);
                    if (j >= 0 && !blocked[j] && elevation[j] != 0 && elevation[j] != 15) best = Math.max(best, level(elevation[j]));
                }
                height[i] = best;
            } else {
                // Stairs and bridges carry no height of their own: use the ground they connect.
                int lo = Integer.MAX_VALUE, hi = -1;
                int[][] dirs = {{1, 0}, {-1, 0}, {0, 1}, {0, -1}};
                for (int[] d : dirs) for (int s = 1; s <= 24; s++) {
                    int j = index(x + d[0] * s, z + d[1] * s);
                    if (j < 0 || blocked[j] || kind[j] == Kind.WATER) break;
                    if (elevation[j] == 0 || elevation[j] == 15) continue;
                    lo = Math.min(lo, level(elevation[j]));
                    hi = Math.max(hi, level(elevation[j]));
                    break;
                }
                height[i] = hi < 0 ? 0 : e == 15 ? hi : (lo + hi) / 2;
            }
        }
        // A doorway sits level with the ground in front of it.
        for (Warp w : warps) {
            int i = index(w.x, w.z), front = index(w.x, w.z + 1);
            if (i >= 0 && front >= 0 && Behaviour.isDoor(behaviour[i]) && !blocked[front]) height[i] = height[front];
        }
    }

    private void readSigns(Rom rom, int events) {
        int at = events < 0 ? -1 : rom.ptr(events + 16);
        if (at < 0) return;
        for (int e = 0; e < rom.u8(events + 3); e++, at += 12) {
            int i = index(rom.u16(at), rom.u16(at + 2));
            if (i >= 0 && rom.u8(at + 5) <= 4) text[i] = Text.fromScript(rom, rom.ptr(at + 8));
        }
    }

    private void findGround() {
        Map<Integer, Integer> count = new HashMap<>();
        for (int i = 0; i < kind.length; i++) if (kind[i] == Kind.GROUND || kind[i] == Kind.SAND) count.merge(id[i], 1, Integer::sum);
        plain = count.entrySet().stream().max(Map.Entry.<Integer, Integer>comparingByValue()
            .thenComparing(Map.Entry.comparingByKey())).map(Map.Entry::getKey).orElse(1);
        // Something seen only once or twice may well be a doormat or a doorway rather than ground.
        count.forEach((tile, n) -> { if (n > 2 || tile == plain) tiles.collectGround(primary, secondary, tile, groundTiles); });
        if (!inside()) for (int c : picture(plain)) plainColours.add(c);
    }

    int plain() { return plain; }
    /** Answers worked out before, so big maps load quickly. */
    final Map<Long, String> names = new ConcurrentHashMap<>();
    private final Map<Integer, int[]> pictures = new ConcurrentHashMap<>(), floors = new ConcurrentHashMap<>(), overheads = new ConcurrentHashMap<>();
    private final Set<Integer> plainColours = new HashSet<>();

    /** What you walk on: the tile without anything that hangs over it. */
    int[] floor(int metatile) {
        return floors.computeIfAbsent(metatile, t -> {
            if (Pixels.solid(overhead(t)) == 0) return picture(t);
            int[] px = tiles.layer(primary, secondary, t, false);
            return Pixels.solid(px) < 200 ? picture(plain) : Pixels.fill(px);
        });
    }
    /** What hangs over the player on this tile: the top of a roof, a tree or a tall plant. */
    int[] overhead(int metatile) { return overheads.computeIfAbsent(metatile, t -> tiles.layer(primary, secondary, t, true)); }
    int[] overheadAt(int x, int z) { return walkable(x, z) ? overhead(id[index(x, z)]) : new int[256]; }

    int[] picture(int metatile) {
        return pictures.computeIfAbsent(metatile, t -> {
            int[] px = tiles.pixels(primary, secondary, t);
            for (int i = 0; i < 256; i++) px[i] |= 0xFF000000;
            return px;
        });
    }

    private final Map<Integer, int[]> treeHints = new ConcurrentHashMap<>();
    /** How much trunk a tree tile shows, and which half of the tree it is. */
    int[] treeHint(int metatile) {
        return treeHints.computeIfAbsent(metatile, t -> new int[] {Pixels.trunk(cutout(t)), Pixels.lean(cutout(t))});
    }

    /** Just the object, without the ground around it. */
    int[] cutout(int metatile) {
        return cutouts.computeIfAbsent(metatile, t -> tiles.pixels(primary, secondary, t, groundTiles, plainColours));
    }

    /** Blades of grass: whatever is not one of the colours of the plain ground. */
    int[] blades(int metatile) {
        Set<Integer> ground = new HashSet<>();
        for (int c : picture(plain)) ground.add(c);
        int[] px = picture(metatile).clone();
        for (int i = 0; i < 256; i++) if (ground.contains(px[i])) px[i] = 0;
        return px;
    }

    /** Everything solid around a house door is that house, even if its roof is rock-coloured. */
    private void markBuildings() {
        for (Warp w : warps) {
            int start = index(w.x, w.z);
            if (start < 0 || !Behaviour.isBuildingDoor(behaviour[start])) continue;
            int above = index(w.x, w.z - 1);
            if (above >= 0 && house[above] != null) { house[start] = house[above]; continue; } // a second door
            List<Integer> cells = flood(w, 6, 6);
            // Too big to be a house: it has run into the cliff behind it.
            if (cells.size() > 60) cells = flood(w, 3, 4);
            int minZ = w.z, minX = w.x, maxX = w.x;
            for (int i : cells) {
                minZ = Math.min(minZ, i / width);
                minX = Math.min(minX, i % width);
                maxX = Math.max(maxX, i % width);
            }
            int rows = w.z - minZ + 1, wide = maxX - minX + 1;
            int[][] parts = new int[wide * rows][];
            for (int i : cells) parts[(i / width - minZ) * wide + i % width - minX] = cutout(id[i]);
            Thing whole = new Thing(wide, rows, parts);
            House built = new House(height[start], Math.max(1, Math.min(rows, rules.wallRows(whole.name, rows >= 6 ? 3 : rows >= 3 ? 2 : 1))), wide, rows, whole.name, whole.px);
            List<int[]> front = new ArrayList<>(), top = new ArrayList<>();
            for (int i : cells) if (i != start) (i / width > w.z - built.wallRows ? front : top).add(cutout(id[i]));
            built.wall = Pixels.material(front);
            built.roof = top.isEmpty() ? built.wall : Pixels.material(top);
            built.roofTile = Pixels.repeat(built.roof);
            for (int x = minX; x <= maxX; x++) built.overhang |= minZ > 0 && Pixels.solid(overheadAt(x, minZ - 1)) >= 24;
            for (int i : cells) {
                house[i] = built;
                height[i] = height[start];
                kind[i] = Kind.HOUSE;
            }
        }
    }

    private List<Integer> flood(Warp w, int reach, int up) {
        boolean[] seen = new boolean[kind.length];
        ArrayDeque<Integer> queue = new ArrayDeque<>();
        List<Integer> cells = new ArrayList<>();
        int start = index(w.x, w.z);
        queue.add(start);
        seen[start] = true;
        while (!queue.isEmpty()) {
            int i = queue.poll(), x = i % width, z = i / width;
            cells.add(i);
            for (int[] d : new int[][] {{1, 0}, {-1, 0}, {0, 1}, {0, -1}}) {
                int nx = x + d[0], nz = z + d[1], j = index(nx, nz);
                if (j < 0 || seen[j] || Math.abs(nx - w.x) > reach || nz > w.z || nz < w.z - up) continue;
                if (!isMass(j)) continue;
                // A letterbox beside the house: it has text and nothing above it.
                if (text[j] != null && !isMass(index(nx, nz - 1))) continue;
                seen[j] = true;
                queue.add(j);
            }
        }
        return cells;
    }

    private boolean isMass(int i) { return i >= 0 && (kind[i] == Kind.ROCK || kind[i] == Kind.SOLID); }

    /** The back wall of a room, drawn upright across its first two rows. */
    boolean isWall(int x, int z) {
        int i = index(x, z);
        return inside() && i >= 0 && isMass(i) && (z == 0 || z == 1 && isMass(index(x, 0)));
    }
    /** How many cells of the same house follow in one direction. */
    int run(int x, int z, int dx, int dz) {
        House h = house[index(x, z)];
        int n = 0;
        for (int j; (j = index(x + dx * (n + 1), z + dz * (n + 1))) >= 0 && house[j] == h; ) n++;
        return n;
    }

    /** Rise 0 means level with higher ground beside it, like the edge of a cliff seen from above. */
    private void computeRise() {
        boolean[] seen = new boolean[kind.length];
        for (int s = 0; s < kind.length; s++) {
            if (kind[s] == Kind.TREE) rise[s] = 2;
            if (kind[s] == Kind.SIGN) rise[s] = 1;
            if (seen[s] || kind[s] != Kind.SOLID && kind[s] != Kind.ROCK) continue;
            ArrayDeque<Integer> queue = new ArrayDeque<>();
            List<Integer> cells = new ArrayList<>();
            queue.add(s);
            seen[s] = true;
            while (!queue.isEmpty()) {
                int i = queue.poll(), x = i % width, z = i / width;
                cells.add(i);
                for (int[] d : new int[][] {{1, 0}, {-1, 0}, {0, 1}, {0, -1}}) {
                    int j = index(x + d[0], z + d[1]);
                    if (j < 0 || seen[j] || kind[j] != Kind.SOLID && kind[j] != Kind.ROCK) continue;
                    seen[j] = true;
                    queue.add(j);
                }
            }
            for (int i : cells) {
                int x = i % width, z = i / width;
                rise[i] = inside() && z <= 1 ? 2 : 1;
                for (int dz = -1; dz <= 1; dz++) for (int dx = -1; dx <= 1; dx++) {
                    int j = index(x + dx, z + dz);
                    if (j >= 0 && walkable(x + dx, z + dz) && height[j] < height[i]) rise[i] = 0;
                }
                if (cells.size() > 5 && Colours.isRocky(colour[i])) kind[i] = Kind.ROCK;
            }
        }
    }
}

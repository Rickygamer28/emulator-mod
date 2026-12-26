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
    }

    /** Second step, once the whole game has been counted: decide what everything is. */
    void sort(Finder finder) {
        if (!inside()) for (int i = 0; i < kind.length; i++) if (blocked[i]) kind[i] = rules.kind(tileName(id[i]), look(i));
        computeHeights();
        if (!inside()) {
            markBuildings(finder);
            for (int i = 0; i < kind.length; i++) {
                if (text[i] != null && (kind[i] == Kind.SOLID || kind[i] == Kind.ROCK || kind[i] == Kind.TREE)) kind[i] = Kind.SIGN;
            }
        }
        computeRise();
        findPlainWall();
    }

    /** What a blocked tile outside is, judging by what is left of it without the ground or water behind it. */
    private Kind look(int i) {
        Kind was = kind[i];
        if (was != Kind.TREE && was != Kind.ROCK && was != Kind.SOLID) return was;
        int[] px = cutout(id[i]);
        int n = Pixels.solid(px), ink = Pixels.ink(px), green = Pixels.green(px);
        if (isWetTile(id[i])) return n < 5 ? Kind.WATER : n < 150 ? Kind.SOLID : Kind.ROCK;
        if (n < 8 || Pixels.blank(picture(id[i]))) return Kind.SOLID;
        if (!underground() && ink < 14 && (green * 20 >= n * 9 || was == Kind.TREE && green * 10 >= n * 3)) return Kind.TREE;
        return ink >= 8 ? Kind.SOLID : Kind.ROCK;
    }
    private boolean underground() { return type == 4 || type == 5; }

    private final Map<Integer, Boolean> wetTiles = new ConcurrentHashMap<>();
    /** A tile of open water with something in it, such as a rock. */
    boolean isWetTile(int metatile) {
        return water >= 0 && wetTiles.computeIfAbsent(metatile, t -> {
            int[] px = picture(t);
            Set<Integer> sea = new HashSet<>();
            for (int c : picture(water)) sea.add(c);
            int n = 0;
            for (int c : px) for (int w : sea) if (Pixels.close(c, w, 12)) { n++; break; }
            return n >= 6;
        });
    }
    boolean isWetCell(int x, int z) {
        int i = index(x, z);
        return i >= 0 && !inside() && blocked[i] && house[i] == null && isWetTile(id[i]) && kind[i] != Kind.ROCK;
    }
    /** The most common piece of water on this map, or -1. */
    int water = -1;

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
        return Pixels.solid(px) < (isWetCell(x, z) ? 5 : 20) || Pixels.blank(picture(id[i])) ? null : px;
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
        Map<Integer, Integer> seas = new HashMap<>();
        for (int i = 0; i < kind.length; i++) if (kind[i] == Kind.WATER) seas.merge(id[i], 1, Integer::sum);
        water = seas.entrySet().stream().max(Map.Entry.<Integer, Integer>comparingByValue()
            .thenComparing(Map.Entry.comparingByKey())).map(Map.Entry::getKey).orElse(-1);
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
        return cutouts.computeIfAbsent(metatile, t -> {
            int[] px = tiles.pixels(primary, secondary, t, groundTiles, plainColours);
            if (!inside() && isWetTile(t)) Pixels.dry(px);
            return px;
        });
    }

    /** Blades of grass: whatever is not one of the colours of the plain ground. */
    int[] blades(int metatile) {
        Set<Integer> ground = new HashSet<>();
        for (int c : picture(plain)) ground.add(c);
        int[] px = picture(metatile).clone();
        for (int i = 0; i < 256; i++) if (ground.contains(px[i])) px[i] = 0;
        return px;
    }

    /** Collects the tiles of each building, starting from its door; big things without a door come after that. */
    private void markBuildings(Finder finder) {
        for (Warp w : warps) {
            int start = index(w.x, w.z);
            if (start < 0 || !Behaviour.isBuildingDoor(behaviour[start])) continue;
            int above = index(w.x, w.z - 1);
            if (above >= 0 && house[above] != null) { house[start] = house[above]; height[start] = height[above]; kind[start] = Kind.HOUSE; continue; } // a second door
            List<Integer> cells = flood(finder, w.x, w.z);
            // The wall right above the door always belongs, even if it has little in common with it.
            if (cells.size() < 3 && above >= 0 && isMass(above)) {
                List<Integer> more = flood(finder, w.x, w.z - 1);
                if (!more.contains(start)) more.add(start);
                cells = more;
            }
            build(finder, cells, w.x, w.z, height[start]);
        }
        if (underground()) return;
        for (int s = kind.length - 1; s >= 0; s--) {
            if (kind[s] != Kind.SOLID || house[s] != null || text[s] != null || isWetCell(s % width, s / width)) continue;
            List<Integer> cells = flood(finder, s % width, s / width);
            int x0 = width, x1 = 0, z0 = depth, z1 = 0;
            for (int i : cells) { x0 = Math.min(x0, i % width); x1 = Math.max(x1, i % width); z0 = Math.min(z0, i / width); z1 = Math.max(z1, i / width); }
            int area = (x1 - x0 + 1) * (z1 - z0 + 1);
            if (x1 - x0 >= 2 && z1 - z0 >= 2 && cells.size() * 10 >= area * 7) build(finder, cells, s % width, z1, height[s]);
        }
    }

    private record Door(int x, int z) { }

    private void build(Finder finder, List<Integer> cells, int doorX, int doorZ, int floor) {
            Door w = new Door(doorX, doorZ);
            int minZ = w.z, minX = w.x, maxX = w.x;
            for (int i : cells) minZ = Math.min(minZ, i / width);
            for (int i : cells) {
                minZ = Math.min(minZ, i / width);
                minX = Math.min(minX, i % width);
                maxX = Math.max(maxX, i % width);
            }
            int bottom = maxZ(cells), wide = maxX - minX + 1, over = 0;
            // The top of a roof is often drawn over the ground behind the building, where you can walk.
            for (; over < 3 && minZ - over > 0; over++) {
                int most = 0;
                for (int x = minX; x <= maxX; x++) most = Math.max(most, Pixels.solid(overheadAt(x, minZ - over - 1)));
                if (most < 24) break;
            }
            int top = minZ - over, rows = bottom - top + 1;
            int[][] parts = new int[wide * rows][];
            for (int i : cells) parts[(i / width - top) * wide + i % width - minX] = cutout(id[i]);
            for (int z = top; z < minZ; z++) for (int x = minX; x <= maxX; x++) if (Pixels.solid(overheadAt(x, z)) > 0) parts[(z - top) * wide + x - minX] = overheadAt(x, z);
            Building model = new Building(wide, rows, parts, over * 16);
            rules.correct(model);
            House built = new House(floor, minX, top, over, model, finder.raise(model, over));
            for (int i : cells) {
                house[i] = built;
                height[i] = floor;
                kind[i] = Kind.HOUSE;
            }
    }

    private int maxZ(List<Integer> cells) { int z = 0; for (int i : cells) z = Math.max(z, i / width); return z; }

    /** All the tiles that hang together with this one. */
    private List<Integer> flood(Finder finder, int startX, int startZ) {
        boolean[] seen = new boolean[kind.length];
        ArrayDeque<Integer> queue = new ArrayDeque<>();
        List<Integer> cells = new ArrayList<>();
        int start = index(startX, startZ);
        queue.add(start);
        seen[start] = true;
        while (!queue.isEmpty()) {
            int i = queue.poll(), x = i % width, z = i / width;
            cells.add(i);
            for (int[] d : new int[][] {{1, 0}, {-1, 0}, {0, 1}, {0, -1}}) {
                int nx = x + d[0], nz = z + d[1], j = index(nx, nz);
                if (j < 0 || seen[j] || Math.abs(nx - startX) > 12 || Math.abs(nz - startZ) > 14 || !isMass(j) || house[j] != null) continue;
                // A letterbox beside the house: it has text and nothing above it.
                if (text[j] != null && !isMass(index(nx, nz - 1))) continue;
                int a = d[0] + d[1] > 0 ? i : j, b = a == i ? j : i;
                if (!finder.together(this, cutout(id[a]), cutout(id[b]), a % width, a / width, d[1] != 0, true)) continue;
                seen[j] = true;
                queue.add(j);
            }
        }
        // Windows and pillars that look different from everything around them, yet have the building on every side.
        for (int pass = 0; pass < 2; pass++) for (int i : cells.toArray(new Integer[0])) {
            int j = i + 1;
            if (i % width == width - 1 || seen[j] || !isMass(j) || house[j] != null || text[j] != null) continue;
            int x = j % width, right = 0;
            for (int k = 1; k <= 3 && x + k < width && right == 0; k++) if (seen[j + k]) right = k;
            if (right > 0 && j >= width && seen[j - width]) { seen[j] = true; cells.add(j); }
        }
        return cells;
    }

    private boolean isMass(int i) { return i >= 0 && (kind[i] == Kind.ROCK || kind[i] == Kind.SOLID); }

    /** The back wall of a room, drawn upright across its first two rows. */
    boolean isWall(int x, int z) {
        int i = index(x, z);
        return inside() && i >= 0 && isMass(i) && (z == 0 || z == 1 && isMass(index(x, 0)));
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
                    if (kind[i] == Kind.ROCK && j >= 0 && walkable(x + dx, z + dz) && height[j] < height[i]) rise[i] = 0;
                }
                // A boulder by itself, rather than a piece of cliff.
                if (kind[i] == Kind.ROCK && cells.size() <= 2 && (isWetTile(id[i]) || Pixels.solid(cutout(id[i])) < 235)) kind[i] = Kind.SOLID;
            }
        }
    }
}

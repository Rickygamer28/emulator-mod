package hoenncraft.core;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.List;

/** One map from the game, with every cell already sorted into "what should this be in 3D". */
public final class GameMap {
    public enum Kind { VOID, GROUND, GRASS, LONG_GRASS, WATER, SHALLOW, ICE, SAND, BRIDGE, LEDGE, TREE, ROCK, SOLID, SIGN, HOUSE }

    public record Warp(int x, int z, int warpId, int map, int group) {
        public boolean dynamic() { return map == 127 && group == 127; }
    }
    public record Link(int direction, int offset, int group, int map) {}

    public final int group, num, width, depth, type;
    public final Warp[] warps;
    public final Link[] links;
    /** World position of this map's top-left cell; set by {@link World}. */
    public int worldX, worldZ;
    public boolean outdoors;

    final Kind[] kind;
    final int[] colour, behaviour;
    /** Ground height above the base level, in half blocks. */
    final int[] height;
    /** How many blocks a solid cell rises above its ground. */
    final int[] rise;
    final Kind[] borderKind = new Kind[4];
    final int[] borderColour = new int[4];
    /** The building each cell belongs to, if any. */
    final House[] house;
    final String[] text;
    private final boolean[] blocked;
    private final int[] elevation;

    GameMap(Rom rom, Tiles tiles, int group, int num, int header) {
        this.group = group;
        this.num = num;
        this.type = rom.u8(header + 0x17);
        int layout = rom.ptr(header);
        width = rom.s32(layout);
        depth = rom.s32(layout + 4);
        int border = rom.ptr(layout + 8), grid = rom.ptr(layout + 12);
        int primary = rom.ptr(layout + 16), secondary = rom.ptr(layout + 20);

        int n = width * depth;
        kind = new Kind[n];
        colour = new int[n];
        behaviour = new int[n];
        height = new int[n];
        rise = new int[n];
        house = new House[n];
        text = new String[n];
        blocked = new boolean[n];
        elevation = new int[n];
        for (int i = 0; i < n; i++) {
            int cell = rom.u16(grid + i * 2), id = cell & 0x3FF;
            blocked[i] = (cell & 0x0C00) != 0;
            elevation[i] = cell >> 12;
            if (id == 0x3FF) { kind[i] = Kind.VOID; continue; }
            behaviour[i] = tiles.behaviour(primary, secondary, id);
            colour[i] = tiles.colour(primary, secondary, id);
            kind[i] = classify(behaviour[i], colour[i], blocked[i]);
        }
        for (int i = 0; i < 4; i++) {
            int id = rom.u16(border + i * 2) & 0x3FF;
            borderColour[i] = tiles.colour(primary, secondary, id);
            borderKind[i] = classify(tiles.behaviour(primary, secondary, id), borderColour[i], true);
        }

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
            markBuildings(tiles, rom, grid, primary, secondary);
            for (int i = 0; i < n; i++) {
                if (text[i] != null && (kind[i] == Kind.SOLID || kind[i] == Kind.ROCK)) kind[i] = Kind.SIGN;
            }
        }
        computeRise();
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

    /** Elevation 1 is water and 3 is normal ground; every level above that is one block higher. */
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

    /** Everything solid around a house door is that house, even if its roof is rock-coloured. */
    private void markBuildings(Tiles tiles, Rom rom, int grid, int primary, int secondary) {
        for (Warp w : warps) {
            int start = index(w.x, w.z);
            if (start < 0 || !Behaviour.isBuildingDoor(behaviour[start])) continue;
            int above = index(w.x, w.z - 1);
            if (above >= 0 && house[above] != null) { house[start] = house[above]; continue; } // a second door
            List<Integer> cells = flood(w, 6, 6);
            // Too big to be a house: it has run into the cliff behind it.
            if (cells.size() > 60) cells = flood(w, 3, 4);

            int minX = w.x, maxX = w.x, minZ = w.z;
            for (int i : cells) {
                minX = Math.min(minX, i % width);
                maxX = Math.max(maxX, i % width);
                minZ = Math.min(minZ, i / width);
            }
            // The picture shows the roof on top and the front wall below it.
            int split = minZ + Math.max(1, (w.z - minZ + 1) * 3 / 5);
            long[][] hues = new long[13][4];
            long[] wall = new long[4];
            for (int i : cells) {
                boolean roof = i / width < split;
                for (int c : tiles.pixels(primary, secondary, rom.u16(grid + i * 2) & 0x3FF)) {
                    int r = c >> 16 & 255, g = c >> 8 & 255, b = c & 255;
                    int max = Math.max(r, Math.max(g, b)), min = Math.min(r, Math.min(g, b));
                    if (max < 60) continue; // outlines
                    if (roof) add(hues[max - min < 45 || Colours.isGreen(c) ? 12 : Colours.hue(c) / 30], r, g, b);
                    else if (max > 130) add(wall, r, g, b);
                }
            }
            long all = 0;
            int best = 12;
            for (int h = 0; h < 13; h++) all += hues[h][3];
            for (int h = 0; h < 12; h++) if (hues[h][3] * 6 > all && (best == 12 || hues[h][3] > hues[best][3])) best = h;
            House built = House.of(w.x, maxX - minX + 1, height[start], mean(wall, 0xE8E8E0), mean(hues[best], 0x808080));
            for (int i : cells) {
                house[i] = built;
                height[i] = height[start];
                if (i != start) kind[i] = Kind.HOUSE;
            }
        }
    }

    private static void add(long[] sum, int r, int g, int b) { sum[0] += r; sum[1] += g; sum[2] += b; sum[3]++; }
    private static int mean(long[] s, int fallback) {
        return s[3] == 0 ? fallback : (int) (s[0] / s[3]) << 16 | (int) (s[1] / s[3]) << 8 | (int) (s[2] / s[3]);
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
                if (kind[j] != Kind.ROCK && kind[j] != Kind.SOLID) continue;
                seen[j] = true;
                queue.add(j);
            }
        }
        return cells;
    }

    /** How many cells of the same house follow in one direction. */
    int run(int x, int z, int dx, int dz) {
        House h = house[index(x, z)];
        int n = 0;
        for (int j; (j = index(x + dx * (n + 1), z + dz * (n + 1))) >= 0 && house[j] == h; ) n++;
        return n;
    }

    private void computeRise() {
        boolean[] seen = new boolean[kind.length];
        for (int s = 0; s < kind.length; s++) {
            if (kind[s] == Kind.TREE) rise[s] = inside() ? 2 : 4;
            if (kind[s] == Kind.ROCK && !inside()) rise[s] = cave() ? 4 : 2;
            boolean solid = kind[s] == Kind.SOLID || kind[s] == Kind.ROCK && inside();
            if (!solid || seen[s]) continue;
            ArrayDeque<Integer> queue = new ArrayDeque<>();
            List<Integer> cells = new ArrayList<>();
            queue.add(s);
            seen[s] = true;
            boolean wall = false;
            while (!queue.isEmpty()) {
                int i = queue.poll(), x = i % width, z = i / width;
                cells.add(i);
                wall |= x == 0 || z <= 1 || x == width - 1;
                for (int[] d : new int[][] {{1, 0}, {-1, 0}, {0, 1}, {0, -1}}) {
                    int j = index(x + d[0], z + d[1]);
                    if (j < 0 || seen[j] || !(kind[j] == Kind.SOLID || inside() && kind[j] == Kind.ROCK)) continue;
                    seen[j] = true;
                    queue.add(j);
                }
            }
            for (int i : cells) {
                int z = i / width, x = i % width;
                if (inside()) rise[i] = wall && (z <= 1 || x == 0 || x == width - 1) ? 4 : 1;
                else if (cave()) rise[i] = 4;
                else {
                    rise[i] = cells.size() <= 2 ? 1 : 2;
                    if (cells.size() > 5 && Colours.isRocky(colour[i])) kind[i] = Kind.ROCK;
                }
            }
        }
    }
}

package hoenncraft.core;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Arrays;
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
    record Placed(int level, Piece piece, String name, Thing.Spot spot, Map<Thing.Spot, Piece> model) {}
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
    /** Stairs outside: the height of each of the four blocks of a cell, by x * 2 + z; null where the ground is level. */
    final int[][] ramp;
    /** Under a bridge: the height of the ground below it and what that looks like; -1 where there is no bridge. */
    final int[] under, underTile;
    int height(int i, int sx, int sz) { return ramp[i] == null ? height[i] : ramp[i][sx * 2 + sz]; }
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
    private final int[][] plainWall = new int[2][];
    final String[] text;
    final boolean[] blocked;
    final int[] elevation;
    public final Events events;
    /** The number of the song that plays here. */
    public final int music;

    GameMap(Rom rom, Tiles tiles, Rules rules, int group, int num, int header) {
        this.rules = rules;
        this.group = group;
        this.num = num;
        // The game counts the rooms of the wrecked ship and of the old power plant as caves.
        int type = rom.u8(header + 0x17);
        boolean built = type == 4 && group == 24 && (num == 53 || num >= 55 && num <= 66);
        // And three islands as rooms, though they lie under the open sky.
        boolean isle = type == 8 && group == 26 && (num >= 56 && num <= 58 || num == 66);
        this.type = built ? 8 : isle ? 3 : type;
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
        ramp = new int[n][];
        under = new int[n];
        underTile = new int[n];
        Arrays.fill(under, -1);
        pier = new boolean[n];
        shadow = new boolean[n];
        lip = new boolean[n];
        stony = new boolean[n];
        rise = new int[n];
        house = new House[n];
        thing = new Thing[n];
        text = new String[n];
        blocked = new boolean[n];
        elevation = new int[n];
        bare = new boolean[n];
        raised = new boolean[n];
        adopted = new boolean[n];
        niche = new boolean[n];
        middle = new boolean[n];
        wallFace = new int[n][];
        canopy = new House[n];
        for (int i = 0; i < n; i++) {
            int cell = rom.u16(grid + i * 2), id = this.id[i] = cell & 0x3FF;
            blocked[i] = (cell & 0x0C00) != 0;
            elevation[i] = cell >> 12;
            if (id == 0x3FF) { kind[i] = Kind.VOID; continue; }
            behaviour[i] = tiles.behaviour(primary, secondary, id);
            colour[i] = tiles.colour(primary, secondary, id);
            kind[i] = classify(behaviour[i], colour[i], blocked[i]);
            if (inside() && blocked[i] && (Pixels.black(picture(id)) >= 250 || built && Pixels.colours(picture(id)) == 1)) kind[i] = Kind.VOID; // outside of the room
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
        events = new Events(rom, header);
        music = rom.u16(header + 0x10);
    }

    /** The way up or down at a cell with moving stairs beside it. */
    final Map<Integer, Integer> moving = new HashMap<>();
    void escalators() {
        if (!inside()) return;
        for (int i = 0; i < kind.length; i++) {
            int x = i % width, z = i / width;
            boolean up = behaviour[i] == Behaviour.ESCALATOR_UP;
            if (!up && behaviour[i] != Behaviour.ESCALATOR_UP + 1 || x != 1 || z < 1 || z + 1 >= depth || !blocked[i - 1]) continue;
            int[][] px = new int[6][];
            for (int k = 0; k < 6; k++) px[k] = picture(id[i - 1 - width + k / 2 * width + k % 2]);
            Map<Thing.Spot, Piece> model = new Escalator(px).build(up);
            for (int k = 0; k < 6; k++) {
                int j = i - 1 - width + k / 2 * width + k % 2;
                thing[j] = null;
                pieces.remove(j);
                raised[j] = false;
                bare[j] = true;
                kind[j] = Kind.GROUND;
            }
            moving.put(i - 1, up ? 1 : -1);
            model.forEach((spot, piece) -> pieces.computeIfAbsent(i(spot, x, z), k -> new ArrayList<>()).add(new Placed(spot.level(), piece, "escalator", spot, model)));
        }
    }
    private int i(Thing.Spot spot, int x, int z) { return (z - 1 + spot.z()) * width + x - 1 + spot.x(); }

    /** Some rooms are drawn as if you look into them, with side walls that run towards you. Here the side walls stand straight. */
    void corners() {
        if (!inside()) return;
        for (int side = 0; side < 2 && depth > 4 && width > 4; side++) {
            int x = side == 0 ? 0 : width - 1, out = side == 0 ? 0 : 15;
            int[] px = picture(id[x]);
            int black = Pixels.black(px);
            if (blocked[x] && blocked[x + width] && kind[x] != Kind.VOID && black >= 12 && black < 230 && slanted(px, out, false)) {
                kind[x] = kind[x + width] = Kind.VOID;
                thing[x] = thing[x + width] = null;
                niche[x] = niche[x + width] = false;
                pieces.remove(x);
                pieces.remove(x + width);
                if (blocked[x + 2 * width] && Pixels.black(picture(id[x + 2 * width])) > 0) kind[x + 2 * width] = Kind.VOID; else bare[x + 2 * width] = true;
            }
            int last = (depth - 1) * width + x;
            px = picture(id[last]);
            black = Pixels.black(px);
            if (blocked[last] && kind[last] != Kind.VOID && black >= 40 && black < 230 && slanted(px, out, true)) kind[last] = Kind.VOID;
        }
    }
    /**
     * The leaves of a tall plant hang over the wall, and there the game does not mark the wall as closed, because nobody
     * gets there anyway. Every cell of the back wall that cannot be reached is wall like the rest of it.
     */
    void behind() {
        if (!inside() || depth < 4) return;
        boolean[] seen = new boolean[kind.length];
        ArrayDeque<Integer> todo = new ArrayDeque<>();
        for (Warp w : warps) if (index(w.x, w.z) >= 0) todo.add(index(w.x, w.z));
        for (Events.Person p : events.people) if (index(p.x(), p.z()) >= 0) todo.add(index(p.x(), p.z()));
        while (!todo.isEmpty()) {
            int i = todo.poll();
            if (seen[i]) continue;
            seen[i] = true;
            for (int k = 0; k < 4; k++) {
                int j = index(i % width + (k == 0 ? 1 : k == 1 ? -1 : 0), i / width + (k == 2 ? 1 : k == 3 ? -1 : 0));
                if (j >= 0 && !seen[j] && !blocked[j]) todo.add(j);
            }
        }
        for (int x = 0; x < width; x++) {
            int i = (wallTop(x) + 1) * width + x;
            if (seen[i] || blocked[i] || kind[i] == Kind.VOID || thing[i] != null && thing[i].form == Thing.Form.WALL || !isWall(x, wallTop(x))) continue;
            blocked[i] = true;
            kind[i] = Kind.SOLID;
            if (plainWall[1] != null) wallFace[i] = plainWall[1];
            rise[i] = Math.max(1, rise[i - width]);
            covered.set(i);
        }
    }
    final java.util.BitSet covered = new java.util.BitSet();

    private static boolean slanted(int[] px, int out, boolean below) {
        int[] rows = new int[16];
        for (int p = 0; p < 256; p++) if (Pixels.isBlack(px[p])) rows[p >> 4]++;
        if (!Pixels.isBlack(px[(below ? 240 : 0) + out])) return false;
        for (int y = 1; y < 16; y++) if (below ? rows[y] < rows[y - 1] : rows[y] > rows[y - 1]) return false;
        return Math.abs(rows[0] - rows[15]) >= 4;
    }

    /** Second step, once the whole game has been counted: decide what everything is. */
    void sort(Finder finder) {
        // Corners of the shore that are nearly all water.
        if (!inside() && water >= 0) for (int i = 0; i < kind.length; i++) if (!blocked[i] && kind[i] == Kind.GROUND && isWetTile(id[i]) && !isWarpCell(i % width, i / width)) {
            int n = 0;
            for (int c : picture(id[i])) if (Pixels.isWet(c)) n++;
            if (n >= 185) kind[i] = Kind.WATER;
        }
        if (!inside()) for (int i = 0; i < kind.length; i++) if (blocked[i]) kind[i] = rules.kind(tileName(id[i]), look(i));
        // Beside a bridge the game shows its shade and its railing on the water, but it is water all the same.
        if (!inside() && water >= 0) for (int i = 0; i < kind.length; i++) if (!blocked[i] && kind[i] == Kind.BRIDGE && elevation[i] == 1) { shadow[i] = true; kind[i] = Kind.WATER; id[i] = water; }
        if (cave()) findPits();
        computeHeights();
        if (!inside()) {
            markBuildings(finder);
            for (int i = 0; i < kind.length; i++) {
                if (text[i] != null && (kind[i] == Kind.SOLID || kind[i] == Kind.ROCK || kind[i] == Kind.TREE)) kind[i] = Kind.SIGN;
            }
        }
        findInnerWalls();
        computeRise();
        findPlainWall();
    }

    /** Holes in the floor of a cave: an area of one dark colour with floor all around it. */
    final java.util.BitSet pit = new java.util.BitSet();
    private void findPits() {
        boolean[] seen = new boolean[kind.length];
        for (int s = 0; s < kind.length; s++) {
            if (seen[s] || !blocked[s] || dark(id[s]) < 256) continue;
            ArrayDeque<Integer> todo = new ArrayDeque<>(List.of(s));
            List<Integer> part = new ArrayList<>();
            seen[s] = true;
            boolean closed = true;
            while (!todo.isEmpty()) {
                int i = todo.poll(), x = i % width, z = i / width;
                part.add(i);
                if (x == 0 || z == 0 || x == width - 1 || z == depth - 1) { closed = false; continue; }
                for (int j : new int[] {i - 1, i + 1, i - width, i + width}) {
                    if (seen[j] || !blocked[j]) continue;
                    if (dark(id[j]) < 130) { closed &= isRound(j); continue; }
                    seen[j] = true;
                    todo.add(j);
                }
            }
            if (!closed || part.size() < 4 || part.size() > 200) continue;
            for (int i : part) { pit.set(i); kind[i] = Kind.GROUND; }
        }
    }
    /** Something that stands on the floor by itself, such as a rock beside the hole. */
    private boolean isRound(int i) {
        int n = 0;
        for (int j : new int[] {i - 1, i + 1, i - width, i + width}) if (j >= 0 && j < kind.length && !blocked[j]) n++;
        return n >= 2;
    }
    /** Pixels of the darkest shade in a tile, if it has one that fills it. */
    private int dark(int tile) {
        Map<Integer, Integer> count = new HashMap<>();
        int most = 0;
        for (int c : picture(tile)) if (Thing.light(c) < 75) most = Math.max(most, count.merge(c, 1, Integer::sum));
        return most;
    }

    /** Open grass, perhaps with the edge of something else on it. */
    boolean isMeadow(int tile) { return meadows.computeIfAbsent(tile, t -> { int[] px = picture(t); return Pixels.meadow(px) >= 180 && Carver.leaves(px) < 40 && Pixels.ink(px) < 6; }); }
    private final java.util.BitSet lawn = new java.util.BitSet();
    private final Map<Integer, Boolean> meadows = new ConcurrentHashMap<>();
    /** What a blocked tile outside is, judging by what is left of it without the ground or water behind it. */
    private Kind look(int i) {
        Kind was = kind[i];
        // The corners of an island count as water in the game.
        if (was == Kind.WATER && !inside() && Pixels.solid(rock(id[i])) >= 40) return Kind.SOLID;
        if (was != Kind.TREE && was != Kind.ROCK && was != Kind.SOLID) return was;
        // Open grass on which the game simply does not let you walk.
        if (was != Kind.SOLID && !underground() && isMeadow(id[i])) { lawn.set(i); return Kind.SOLID; }
        int[] px = cutout(id[i]);
        int n = Pixels.solid(px), ink = Pixels.ink(px), green = Pixels.green(px);
        if (isWetTile(id[i])) n = Pixels.solid(rock(id[i]));
        if (isWetTile(id[i])) return n < 16 ? Kind.WATER : n < 150 ? Kind.SOLID : Kind.ROCK;
        if (n < 8 || Pixels.blank(picture(id[i]))) return Kind.SOLID;
        if (!underground() && ink < 14 && (green * 20 >= n * 9 || was == Kind.TREE && green * 10 >= n * 3)) return Carver.leaves(picture(id[i])) < 40 && Pixels.meadow(picture(id[i])) >= 40 ? ink >= 8 ? Kind.SOLID : Kind.ROCK : Kind.TREE;
        return ink >= 8 ? Kind.SOLID : Kind.ROCK;
    }
    boolean underground() { return type == 4 || type == 5; }

    private final Map<Integer, Boolean> wetTiles = new ConcurrentHashMap<>();
    /** A tile of open water with something in it, such as a rock. */
    boolean isWetTile(int metatile) {
        return water >= 0 && wetTiles.computeIfAbsent(metatile, t -> {
            int[] px = picture(t);
            Set<Integer> sea = new HashSet<>();
            for (int c : picture(water)) sea.add(c);
            // Near the shore the game draws the same water in the shade.
            sea.addAll(shades());
            int n = 0;
            for (int c : px) for (int w : sea) if (Pixels.close(c, w, 12)) { n++; break; }
            return n >= 6;
        });
    }
    /** The same, but only where the water is as light as on the open sea. */
    private boolean isPlainlyWet(int metatile) {
        return water >= 0 && plainlyWet.computeIfAbsent(metatile, t -> {
            Set<Integer> sea = new HashSet<>();
            for (int c : picture(water)) sea.add(c);
            int n = 0;
            for (int c : picture(t)) for (int w : sea) if (Pixels.close(c, w, 12)) { n++; break; }
            return n >= 6;
        });
    }
    private final Map<Integer, Boolean> plainlyWet = new ConcurrentHashMap<>();
    private Set<Integer> shades;
    private Set<Integer> shades() {
        if (shades == null) {
            Map<Integer, Integer> count = new HashMap<>();
            Set<Integer> done = new HashSet<>();
            for (int i = 0; i < kind.length; i++) if (kind[i] == Kind.WATER && !blocked[i] && done.add(id[i])) for (int c : picture(id[i])) if (Pixels.isWet(c)) count.merge(c, 1, Integer::sum);
            Set<Integer> out = new HashSet<>();
            count.forEach((c, n) -> { if (n >= 24) out.add(c); });
            shades = out;
        }
        return shades;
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
            List<int[]> all = new ArrayList<>();
            for (int x = 0; x < width; x++) {
                if (wallTop(x) > 0 || !isWall(x, z)) continue;
                count.merge(id[z * width + x], 1, Integer::sum);
                all.add(picture(id[z * width + x]));
            }
            int row = z;
            count.entrySet().stream().max(Map.Entry.<Integer, Integer>comparingByValue().thenComparing(Map.Entry.comparingByKey()))
                .filter(e -> e.getValue() > 1).ifPresent(e -> plainWall[row] = picture(e.getKey()));
            // Where every piece of the wall has something on it, a bare one is put together out of the most common colours.
            if (all.size() < 3 || plainWall[row] != null && !striped(row)) continue;
            int[] bare = new int[256];
            int sure = 0;
            Set<Integer> known = new HashSet<>();
            if (row > 0 && plainWall[0] != null) for (int c : plainWall[0]) known.add(c);
            for (int y = 0; y < 16; y++) {
                Map<Integer, Integer> colours = new HashMap<>();
                // The colours of the wall higher up count for more than those of whatever stands in front of it.
                for (int[] px : all) for (int x = 0; x < 16; x++) {
                    int c = px[y * 16 + x];
                    colours.merge(c, known.contains(c) && !Pixels.isInk(c) ? 8 : 3, Integer::sum);
                }
                Map.Entry<Integer, Integer> most = colours.entrySet().stream().max(Map.Entry.<Integer, Integer>comparingByValue().thenComparing(Map.Entry.comparingByKey())).get();
                if (most.getValue() >= all.size() * 10) sure++;
                java.util.Arrays.fill(bare, y * 16, y * 16 + 16, most.getKey());
            }
            if (plainWall[row] != null || sure >= 13) plainWall[row] = bare;
        }
    }
    /** Is the most common piece of this row a wall in plain stripes, but with a window or a picture on it? */
    private boolean striped(int row) {
        int[] px = plainWall[row];
        int even = 0;
        for (int y = 0; y < 16; y++) {
            boolean same = true;
            for (int x = 1; x < 16; x++) same &= px[y * 16 + x] == px[y * 16];
            if (same) even++;
        }
        return even >= 6 && even < 16;
    }

    /** The plain wallpaper of a row, for the ends of a wall. */
    int[] bareWall(int row, int[] otherwise) { return plainWall[row] == null ? otherwise : Pixels.unblack(plainWall[row]); }
    /** Part of the room, as opposed to its walls and the black around it. */
    boolean open(int x, int z) {
        int i = index(x, z);
        if (i < 0 || kind[i] == Kind.VOID) return false;
        return niche[i] || !isWall(x, z) && !(blocked[i] && thing[i] == null && Pixels.black(picture(id[i])) >= 60);
    }
    /** How high the room is, in blocks: halls are higher than living rooms. */
    int ceiling() { int n = width * depth; return n < 170 ? 4 : n < 340 ? 5 : 7; }
    /** A cell outside the room where its doormat leads. */
    boolean isExit(int x, int z) {
        if (open(x, z)) return false;
        if (isWarpCell(x, z - 1) && open(x, z - 1)) return true;
        boolean side = isWarpCell(x - 1, z) && open(x - 1, z) && !isExit(x - 1, z + 1) || isWarpCell(x + 1, z) && open(x + 1, z) && !isExit(x + 1, z + 1);
        return side && index(x, z) < 0;
    }
    private final int[][] papers = new int[2][];
    /** The wallpaper of the back wall, upper and lower half; where no wall was found, something in the colours of the floor. */
    int[] wallpaper(int row) {
        if (papers[row] != null) return papers[row];
        int[] own = plainWall[row] == null ? plainWall[1 - row] : plainWall[row];
        if (own != null) return papers[row] = Pixels.unblack(own);
        long r = 0, g = 0, b = 0;
        int n = 0;
        for (int c : picture(plain)) if (!Pixels.isBlack(c)) { r += c >> 16 & 255; g += c >> 8 & 255; b += c & 255; n++; }
        int c = n == 0 ? 0xFFB0B0A8 : 0xFF000000 | (int) (r / n) << 16 | (int) (g / n) << 8 | (int) (b / n);
        int[] px = Pixels.flat(Thing.shade(c, 1.08)).clone();
        if (row == 1) for (int p = 176; p < 256; p++) px[p] = Thing.shade(c, p < 192 ? 0.6 : 0.85);
        return papers[row] = px;
    }
    /** The wall as it looks behind furniture. */
    int[] wallPicture(int x, int z) {
        int i = index(x, z);
        return wallFace[i] != null && (covered.get(i) || thing[i] != null && thing[i].form != Thing.Form.WALL) ? wallFace[i] : picture(id[i]);
    }

    /** The pixels at a cell that belong to some object, or null when there is only floor, wall, nature or a building. */
    private static boolean even(int[] px, int y) {
        for (int x = 0; x < 16; x++) if (px[y * 16 + x] == 0 || px[y * 16 + x] != px[y * 16]) return false;
        return true;
    }
    int[] content(int x, int z) {
        int i = index(x, z);
        if (house[i] != null || kind[i] == Kind.VOID || kind[i] == Kind.WATER) return null;
        if (outdoors && blocked[i] && (flower(id[i]) != null || lawn.get(i) || Pixels.meadow(picture(id[i])) >= 226 || rules.isGround(tileName(id[i])))) return null;
        if (isWall(x, z)) {
            int[] wall = plainWall[wallRow(x, z)];
            if (wall == null || wallTop(x) > 0 && z < 4) return null;
            int[] px = picture(id[i]).clone();
            for (int p = 0; p < 256; p++) if (px[p] == wall[p] || !Pixels.isInk(px[p]) && (p >= 16 && px[p] == wall[p - 16] || p < 240 && px[p] == wall[p + 16])) px[p] = 0;
            return Pixels.solid(px) < 12 ? null : px;
        }
        if (walkable(x, z)) {
            int[] on = onFloor(x, z);
            if (on != null) return on;
            int[] over = overhead(id[i]);
            return Pixels.solid(over) < 4 || !isLoose(x, z + 1) && !isLoose(x, z + 2) ? null : over;
        }
        if (!isLoose(x, z)) return null;
        int[] px = stony[i] || isWetTile(id[i]) && !inside() ? rock(id[i]) : cutout(id[i]);
        if (!inside() && rules.isThing(tileName(id[i]))) px = Pixels.mown(px);
        if (inside() && Pixels.black(px) >= 40) {
            px = px.clone();
            for (int p = 0; p < 256; p++) if (Pixels.isBlack(px[p])) px[p] = 0;
        }
        return Pixels.solid(px) < (isWetCell(x, z) ? 5 : 20) || Pixels.blank(picture(id[i])) ? null : px;
    }

    private List<int[]> backdrops;
    /** How many of them are floor; the rest is wall. */
    private int floorBackdrops;
    private final Map<Integer, int[]> cleaned = new HashMap<>();
    /** Every kind of plain floor and bare wall in this room, shadows included. */
    private List<int[]> backdrops() {
        if (backdrops != null) return backdrops;
        Set<Integer> ids = new java.util.LinkedHashSet<>(), walls = new java.util.LinkedHashSet<>();
        Map<Integer, Integer> floors = new java.util.TreeMap<>();
        for (int z = 0; z < depth; z++) {
            Map<Integer, Integer> row = new java.util.TreeMap<>();
            for (int x = 0; x < width; x++) {
                int i = index(x, z);
                if (walkable(x, z)) { if (!isWarpCell(x, z) && Pixels.solid(overhead(id[i])) == 0 && onFloor(x, z) == null) floors.merge(id[i], 1, Integer::sum); }
                else if (isWall(x, z)) row.merge(id[i], 1, Integer::sum);
            }
            row.forEach((t, n) -> { if (n >= 3 && Pixels.colours(picture(t)) > 1) walls.add(t); });
        }
        floors.forEach((t, n) -> { if (n >= 3 || !outlined(t)) ids.add(t); });
        floorBackdrops = ids.size();
        walls.removeAll(ids);
        ids.addAll(walls);
        backdrops = new ArrayList<>();
        for (int t : ids) backdrops.add(picture(t));
        return backdrops;
    }

    /**
     * Takes away the floor and the wall that show around an object. Where the game drew them together with the object
     * they can only be told apart by comparing with the same piece of floor elsewhere in the room.
     */
    int[] clean(int metatile, int[] from, boolean nearWall) {
        if (!inside()) return from;
        return cleaned.computeIfAbsent(metatile * 2 + (nearWall ? 1 : 0), key -> {
            int t = metatile;
            int[] px = from.clone(), full = picture(t);
            for (int round = 0; round < 3; round++) {
                boolean[] most = null;
                int best = 23;
                List<int[]> all = backdrops();
                for (int[] back : nearWall ? all : all.subList(0, floorBackdrops)) {
                    if (back == full) continue;
                    boolean[] same = Pixels.around(px, full, back);
                    int n = 0;
                    for (int i = 0; i < 256; i++) if (same[i] && px[i] != 0) n++;
                    if (n > best) { best = n; most = same; }
                }
                if (most == null) break;
                for (int i = 0; i < 256; i++) if (most[i]) px[i] = 0;
            }
            return Pixels.solid(px) < 12 ? new int[256] : px;
        });
    }

    /**
     * Floor also shows beside objects in shades that occur nowhere else in the room, such as the shadow next to a bed.
     * So this follows the floor from where you can walk, in the colours that floors have, up to the outline of the object.
     */
    void sweep(int[][] content) {
        if (!inside()) return;
        Set<Integer> floor = new HashSet<>(), wall = new HashSet<>();
        List<Integer> floors = new ArrayList<>(), walls = new ArrayList<>();
        Map<Integer, Integer> kinds = new java.util.TreeMap<>();
        for (int i = 0; i < content.length; i++) {
            if (content[i] != null || kind[i] == Kind.VOID) continue;
            int x = i % width, z = i / width;
            if (walkable(x, z)) {
                floors.add(i);
                if (behaviour[i] == 0 && Pixels.solid(overhead(id[i])) == 0) kinds.merge(id[i], 1, Integer::sum);
            } else if (isWall(x, z)) {
                walls.add(i);
                colours(wall, id[i]);
            }
        }
        // Common pieces of floor first, and then the shaded ones that have most of their colours from these.
        kinds.forEach((tile, n) -> { if (n >= 3 || tile == plain) colours(floor, tile); });
        Set<Integer> shades = new HashSet<>();
        kinds.keySet().forEach(tile -> {
            int known = outlined(tile) ? -999 : 0;
            for (int c : picture(tile)) if (floor.contains(c)) known++;
            if (known >= 40) colours(shades, tile);
        });
        floor.addAll(shades);
        restore(content);
        holes(content);
        sweep(content, floors, floor, depth);
        sweep(content, walls, wall, 3);
        for (int i = 0; i < content.length; i++) {
            if (content[i] == null || isWall(i % width, i / width) || Pixels.ink(content[i]) > 0 || Behaviour.isLow(behaviour[i])) continue;
            int rest = 0, dark = 0;
            for (int c : content[i]) if (c != 0 && Pixels.dark(c)) dark++;
            if (dark >= 12) continue;
            for (int c : content[i]) if (c != 0 && !floor.contains(c) && floor.stream().noneMatch(f -> Pixels.close(c, f, 45))) rest++;
            if (rest <= 6) content[i] = null;
        }
        adopt(content, floor);
        decorations(content);
        // The first line of the floor, just below the skirting board, is no furniture.
        for (int i = width; i < content.length; i++) if (content[i] != null && wallRow(i % width, i / width) == 1) {
            int lines = 0;
            for (int y = 15; y > 12 && even(content[i], y); y--) lines++;
            if (lines > 0 && Pixels.solid(content[i]) - lines * 16 < 4) content[i] = null;
        }
    }

    /**
     * On the back wall there are pictures and windows, and there is furniture standing in front of it. Furniture
     * reaches the floor; everything else stays part of the wall.
     */
    private void decorations(int[][] content) {
        int w = width * 16;
        boolean[] seen = new boolean[width * depth * 256];
        for (int s = 0; s < seen.length; s++) {
            int c = s / w / 16 * width + s % w / 16;
            if (seen[s] || content[c] == null || !isWall(c % width, c / width) || content[c][(s / w & 15) * 16 + (s % w & 15)] == 0) continue;
            List<Integer> part = new ArrayList<>(List.of(s));
            seen[s] = true;
            boolean stands = false, opening = false;
            int lowest = -999, highest = 999, dark = 0;
            for (int k = 0; k < part.size(); k++) {
                int x = part.get(k) % w, y = part.get(k) / w;
                if (!isWall(x >> 4, y >> 4)) { stands |= y >> 4 > wallTop(x >> 4); continue; }
                int own = picture(id[(y >> 4) * width + (x >> 4)])[(y & 15) * 16 + (x & 15)];
                if (Pixels.dark(own)) dark++;
                opening |= Pixels.isBlack(own) || isWarpCell(x >> 4, wallTop(x >> 4) + 1);
                int at = (y & 15) + wallRow(x >> 4, y >> 4) * 16 - 32;
                lowest = Math.max(lowest, at);
                highest = Math.min(highest, at);
                for (int dy = -1; dy <= 1; dy++) for (int dx = -1; dx <= 1; dx++) {
                    int nx = x + dx, ny = y + dy, j = ny * w + nx, i = (ny >> 4) * width + (nx >> 4);
                    if (dx * dy != 0 || nx < 0 || ny < 0 || nx >= w || ny >= depth * 16 || seen[j] || corner(x >> 4, y >> 4) != corner(nx >> 4, ny >> 4) || content[i] == null || content[i][(ny & 15) * 16 + (nx & 15)] == 0) continue;
                    seen[j] = true;
                    part.add(j);
                }
            }
            stands |= s / w / 16 < 3 && lowest >= -4 && lowest - highest >= 10 && part.size() >= 90 && dark * 10 >= part.size();
            stands &= !opening;
            for (int p : part) {
                int i = p / w / 16 * width + p % w / 16, q = (p / w & 15) * 16 + (p % w & 15);
                if (!isWall(i % width, i / width)) continue;
                if (stands) {
                    if (wallFace[i] == null) wallFace[i] = picture(id[i]).clone();
                    wallFace[i][q] = plainWall[wallRow(i % width, i / width)][q];
                } else {
                    content[i][q] = 0;
                }
            }
        }
        for (int i = 0; i < content.length; i++) if (content[i] != null && isWall(i % width, i / width) && Pixels.solid(content[i]) < 6) content[i] = null;
    }
    /** Where the back wall turns to the front, at both ends of the room. Whatever stands beside it is no part of it. */
    private boolean corner(int x, int z) { return (x == 0 || x == width - 1) && Pixels.black(picture(id[z * width + x])) >= 20; }
    private final int[][] wallFace;
    /** What has the colour of the wall but is closed in by an outline belongs to the furniture after all. */
    private void restore(int[][] content) {
        int w = width * 16, h = depth * 16;
        boolean[] seen = new boolean[w * h];
        ArrayDeque<Integer> queue = new ArrayDeque<>();
        for (int at = 0; at < w * h; at++) {
            int x = at % w, y = at / w, i = (y >> 4) * width + (x >> 4);
            if (!isWall(x >> 4, y >> 4) || content[i] != null && (wallRow(x >> 4, y >> 4) != 0 || (y & 15) > 3 || content[i][(y & 15) * 16 + (x & 15)] != 0)) continue;
            seen[at] = true;
            queue.add(at);
        }
        while (!queue.isEmpty()) {
            int at = queue.poll(), x = at % w, y = at / w;
            for (int d = 0; d < 4; d++) {
                int nx = x + (d == 0 ? 1 : d == 1 ? -1 : 0), ny = y + (d == 2 ? 1 : d == 3 ? -1 : 0), j = ny * w + nx;
                if (nx < 0 || ny < 0 || nx >= w || ny >= h || seen[j] || !isWall(nx >> 4, ny >> 4)) continue;
                int[] px = content[(ny >> 4) * width + (nx >> 4)];
                if (px != null && px[(ny & 15) * 16 + (nx & 15)] != 0) continue;
                seen[j] = true;
                queue.add(j);
            }
        }
        for (int at = 0; at < w * h; at++) {
            int i = (at / w >> 4) * width + (at % w >> 4), p = (at / w & 15) * 16 + (at % w & 15);
            if (!seen[at] && content[i] != null && isWall(i % width, i / width) && content[i][p] == 0) content[i][p] = picture(id[i])[p];
        }
    }
    /** The middle of a big table can be a single colour, which says nothing by itself. */
    private void holes(int[][] content) {
        int[][] was = content.clone();
        for (int i = 0; i < content.length; i++) {
            int x = i % width, z = i / width;
            if (was[i] != null || !isLoose(x, z) || Pixels.black(picture(id[i])) >= 40) continue;
            int sides = 0;
            for (int[] d : new int[][] {{1, 0}, {-1, 0}, {0, 1}, {0, -1}}) for (int k = 1; k < 8; k++) {
                int j = index(x + d[0] * k, z + d[1] * k);
                if (j < 0 || was[j] == null && id[j] != id[i]) break;
                if (was[j] != null) { sides++; break; }
            }
            if (sides == 4) { content[i] = picture(id[i]).clone(); middle[i] = true; }
        }
    }
    private void colours(Set<Integer> into, int tile) { for (int c : picture(tile)) if (!Pixels.isInk(c)) into.add(c); }

    /**
     * Beds and tables can stick out a little into cells that you can walk on. Without those pixels they would have
     * no sides, so the cells join in when what is drawn there carries on from the object beside it.
     */
    private void adopt(int[][] content, Set<Integer> floor) {
        for (boolean more = true; more; ) {
            more = false;
            for (int i = 0; i < content.length; i++) {
                int x = i % width, z = i / width;
                if (content[i] != null || kind[i] == Kind.VOID || !walkable(x, z) || isWarpCell(x, z) || Pixels.solid(overhead(id[i])) > 0 || !outlined(id[i])) continue;
                int[] px = clean(id[i], picture(id[i]), false).clone();
                for (int p = 0; p < 256; p++) if (floor.contains(px[p])) px[p] = 0;
                Pixels.crumbs(px);
                enclosed(px, picture(id[i]));
                int n = Pixels.solid(px);
                if (n < 12 || n > 230) continue;
                int[] touch = new int[4], drawn = new int[4];
                for (int k = 0; k < 16; k++) {
                    int[] mine = {k * 16, k * 16 + 15, k, 240 + k}, theirs = {k * 16 + 15, k * 16, 240 + k, k};
                    for (int d = 0; d < 4; d++) {
                        if (px[mine[d]] == 0) continue;
                        drawn[d]++;
                        int j = index(x + (d == 0 ? -1 : d == 1 ? 1 : 0), z + (d == 2 ? -1 : d == 3 ? 1 : 0));
                        if (j >= 0 && content[j] != null && content[j][theirs[d]] != 0 && Pixels.close(content[j][theirs[d]], px[mine[d]], 40)) touch[d]++;
                    }
                }
                boolean joins = false, open = false;
                for (int d = 0; d < 4; d++) { joins |= touch[d] >= 4 && touch[d] * 10 >= drawn[d] * 4; }
                // The legs and drawers of a desk, below the dark line where its top ends.
                int over = index(x, z - 1);
                int lowest = 0;
                for (int p = 0; p < 256; p++) if (px[p] != 0) lowest = p >> 4;
                if (!joins && lowest < 9 && over >= 0 && blocked[over] && content[over] != null && Finder.seam(content[over], px, true) == 1) { joins = true; touch[2] = 16; }
                // Whatever runs on into plain floor is a pattern on that floor.
                for (int d = 0; d < 4; d++) {
                    int j = index(x + (d == 0 ? -1 : d == 1 ? 1 : 0), z + (d == 2 ? -1 : d == 3 ? 1 : 0));
                    open |= drawn[d] >= 3 && touch[d] == 0 && (j < 0 || content[j] == null && walkable(j % width, j / width) && !outlined(id[j]));
                }
                if (!joins || open) continue;
                content[i] = px;
                adopted[i] = true;
                more = true;
            }
        }
    }
    /** What an outline closes in belongs to the object, even in a colour of the floor. */
    private static void enclosed(int[] px, int[] full) {
        boolean[] out = new boolean[256];
        ArrayDeque<Integer> queue = new ArrayDeque<>();
        for (int k = 0; k < 16; k++) for (int q : new int[] {k, 240 + k, k * 16, k * 16 + 15}) if (px[q] == 0 && !out[q]) { out[q] = true; queue.add(q); }
        while (!queue.isEmpty()) {
            int q = queue.poll();
            for (int d : new int[] {1, -1, 16, -16}) {
                int j = q + d;
                if (j < 0 || j > 255 || Math.abs(d) == 1 && j / 16 != q / 16 || out[j] || px[j] != 0) continue;
                out[j] = true;
                queue.add(j);
            }
        }
        for (int p = 0; p < 256; p++) if (!out[p] && px[p] == 0) px[p] = full[p];
    }
    /** Cells at the foot of a wall where furniture stands in a recess, so that it can be as deep as it should be. */
    final boolean[] niche;
    /** One bare strip between two pieces of furniture belongs to the recess. */
    void fillNiches() {
        for (int i = 1; i + 1 < niche.length; i++) if (!niche[i] && i % width > 0 && i % width < width - 1 && niche[i - 1] && niche[i + 1] && wallRow(i % width, i / width) == 1 && blocked[i]) niche[i] = true;
    }
    /** Cells you can walk on that hold the edge of an object beside them. */
    final boolean[] adopted;
    /** Cells in the middle of a big, single-coloured top. */
    final boolean[] middle;

    private void sweep(int[][] content, List<Integer> from, Set<Integer> floor, int rows) {
        int w = width * 16, h = Math.min(depth, rows) * 16;
        boolean[] swept = new boolean[width * depth * 256];
        ArrayDeque<Integer> queue = new ArrayDeque<>();
        for (int i : from) {
            int[] px = picture(id[i]);
            for (int p = 0; p < 256; p++) if ((p < 16 || p > 239 || (p & 15) == 0 || (p & 15) == 15) && floor.contains(px[p])) queue.add((i / width * 16 + (p >> 4)) * w + i % width * 16 + (p & 15));
        }
        while (!queue.isEmpty()) {
            int at = queue.poll(), x = at % w, y = at / w;
            for (int d = 0; d < 4; d++) {
                int nx = x + (d == 0 ? 1 : d == 1 ? -1 : 0), ny = y + (d == 2 ? 1 : d == 3 ? -1 : 0), j = ny * w + nx;
                if (nx < 0 || ny < 0 || nx >= w || ny >= h || swept[j]) continue;
                int i = (ny >> 4) * width + (nx >> 4);
                if (content[i] == null || isWall(nx >> 4, ny >> 4) || !floor.contains(picture(id[i])[(ny & 15) * 16 + (nx & 15)])) continue;
                swept[j] = true;
                queue.add(j);
            }
        }
        for (int i = 0; i < content.length; i++) {
            // The top of a counter often has the very colour of the floor.
            if (content[i] == null || Behaviour.isLow(behaviour[i])) continue;
            int gone = 0, ink = 0, other = 0;
            int[] px = content[i].clone();
            for (int p = 0; p < 256; p++) {
                int x = p & 15, y = p >> 4, at = (i / width * 16 + y) * w + i % width * 16 + x;
                if (!swept[at]) continue;
                if (px[p] != 0) gone++;
                for (int d = 0; d < 4; d++) {
                    int nx = x + (d == 0 ? 1 : d == 1 ? -1 : 0), ny = y + (d == 2 ? 1 : d == 3 ? -1 : 0);
                    if (nx < 0 || ny < 0 || nx > 15 || ny > 15 || swept[at + (nx - x) + (ny - y) * w] || content[i][ny * 16 + nx] == 0) continue;
                    if (Pixels.dark(content[i][ny * 16 + nx])) ink++; else other++;
                }
                px[p] = 0;
            }
            if (gone == 0 || other * 3 > ink && other > 6) continue;
            Pixels.lines(px);
            Pixels.crumbs(px);
            // Only outlines left: that was the object itself, in the same colour as the floor.
            int left = Pixels.solid(px), dark = 0;
            for (int c : px) if (c != 0 && Pixels.dark(c)) dark++;
            if (blocked[i] && left >= 12 && gone > left && dark * 10 >= left * 8) continue;
            // Nor does floor come between two halves of the same pillar.
            if (left < 12 && blocked[i] && i >= width && i + width < content.length && content[i - width] != null && content[i + width] != null && blocked[i - width] && blocked[i + width]) continue;
            content[i] = left < 12 ? null : px;
        }
    }

    /** Cells you can walk on where something nevertheless stands up from the floor. */
    final boolean[] raised;
    private final Map<Integer, int[]> onFloor = new HashMap<>();

    boolean stoodOn(int x, int z) { return walkable(x, z) && onFloor(x, z) != null; }
    /** Does this cell only show the lower edge of what stands behind it? */
    boolean isFoot(int x, int z) {
        int[] px = onFloor(x, z);
        if (px == null) return false;
        int touch = 0, low = 0;
        for (int i = 0; i < 16; i++) { if (px[i] != 0) touch++; for (int y = 13; y < 16; y++) if (px[y * 16 + i] != 0) low++; }
        return touch >= 2 && low <= 4;
    }
    /** Beds: you can walk onto the pillow, but it belongs to the bed all the same. */
    private boolean[] bed;
    boolean isBed(int x, int z) {
        if (bed == null) {
            boolean[] all = new boolean[kind.length];
            if (inside()) for (int i = 0; i < all.length; i++) if (behaviour[i] == Behaviour.BED && !blocked[i])
                for (int dz = -1; dz <= 1; dz++) for (int dx = -1; dx <= 1; dx++) {
                    int j = index(i % width + dx, i / width + dz);
                    if (j >= 0 && !isWall(j % width, j / width) && !isWarpCell(j % width, j / width) && Pixels.solid(besidesFloor(id[j], false)) >= 10) all[j] = true;
                }
            bed = all;
        }
        int i = index(x, z);
        return i >= 0 && bed[i];
    }
    /** How many of the 36 pixels in the middle are drawn. */
    private static int middle(int[] px) { int n = 0; for (int y = 6; y < 12; y++) for (int x = 5; x < 11; x++) if (px[y * 16 + x] != 0) n++; return n; }
    /** Does the picture just carry on from the furniture behind this cell? */
    private boolean goesOn(int x, int z) {
        int above = index(x, z - 1), n = 0;
        if (above < 0 || !blocked[above]) return false;
        int[] up = picture(id[above]), own = picture(id[index(x, z)]), floor = picture(plain);
        for (int k = 0; k < 16; k++) {
            int c = own[k];
            if (Pixels.isInk(c) || Pixels.isInk(up[240 + k]) || !Pixels.close(c, up[240 + k], 30)) continue;
            boolean known = false;
            for (int f : floor) known |= f == c;
            if (!known) n++;
        }
        return n >= 6;
    }
    /** A chair in the open: it does not reach the next cell, and it is not a pattern that the floor repeats. */
    boolean isSeat(int x, int z) {
        int i = index(x, z);
        if (i < 0 || !inside() || !walkable(x, z) || isWarpCell(x, z) || isBed(x, z) || Pixels.solid(overhead(id[i])) > 0 || goesOn(x, z)) return false;
        return seats.computeIfAbsent(id[i], t -> {
            int[] px = besidesFloor(t, true);
            int n = Pixels.solid(px), ink = Pixels.ink(px), uses = 0, x0 = 16, x1 = -1, y0 = 16, y1 = -1;
            for (int j : id) if (j == t) uses++;
            int[] side = new int[4];
            for (int k = 0; k < 16; k++) { if (px[k] != 0) side[0]++; if (px[240 + k] != 0) side[1]++; if (px[k * 16] != 0) side[2]++; if (px[k * 16 + 15] != 0) side[3]++; }
            for (int k = 0; k < 256; k++) if (px[k] != 0) { x0 = Math.min(x0, k & 15); x1 = Math.max(x1, k & 15); y0 = Math.min(y0, k >> 4); y1 = Math.max(y1, k >> 4); }
            return n >= 70 && n <= 215 && ink >= 14 && ink * 10 <= n * 7 && uses <= 14 && side[0] <= 7 && side[1] <= 12 && side[2] <= 9 && side[3] <= 9 && x1 - x0 >= 9 && y1 - y0 >= 10 && middle(px) >= 33;
        });
    }
    private final Map<Integer, Boolean> seats = new HashMap<>();
    /** A whole tile without the floor that shows around the edges. @param any also a rug that only lies here */
    private int[] besidesFloor(int tile, boolean any) {
        int[] px = picture(tile).clone();
        Set<Integer> floor = new HashSet<>();
        for (int c : picture(plain)) if (!Pixels.isInk(c)) floor.add(c);
        if (any) {
            Map<Integer, Integer> edge = new HashMap<>();
            for (int k = 0; k < 16; k++) for (int q : new int[] {k, 240 + k, k * 16, k * 16 + 15}) edge.merge(px[q], 1, Integer::sum);
            edge.forEach((c, n) -> { if (n >= 9 && !Pixels.isInk(c)) floor.add(c); });
        }
        ArrayDeque<Integer> queue = new ArrayDeque<>();
        for (int k = 0; k < 16; k++) for (int q : new int[] {k, 240 + k, k * 16, k * 16 + 15}) if (floor.contains(px[q])) { px[q] = 0; queue.add(q); }
        while (!queue.isEmpty()) {
            int q = queue.poll(), x = q & 15, y = q >> 4;
            for (int[] d : new int[][] {{1, 0}, {-1, 0}, {0, 1}, {0, -1}}) {
                int a = x + d[0], b = y + d[1];
                if (a >= 0 && b >= 0 && a < 16 && b < 16 && px[b * 16 + a] != 0 && floor.contains(px[b * 16 + a])) { px[b * 16 + a] = 0; queue.add(b * 16 + a); }
            }
        }
        Pixels.crumbs(px);
        return px;
    }

    /** Is a tile the same as a common piece of floor, only in other shades? */
    private boolean isShade(int tile) {
        return shaded.computeIfAbsent(tile, t -> {
            if (usual == null) {
                Map<Integer, Integer> count = new java.util.TreeMap<>();
                for (int i = 0; i < id.length; i++) if (!blocked[i] && kind[i] == Kind.GROUND && behaviour[i] == 0 && Pixels.solid(overhead(id[i])) == 0) count.merge(id[i], 1, Integer::sum);
                usual = count.entrySet().stream().filter(e -> e.getValue() >= 4).map(Map.Entry::getKey).toList();
            }
            int[] px = picture(t);
            if (Pixels.colours(px) < 2) return false;
            for (int f : usual) {
                int[] floor = picture(f);
                if (f == t || Pixels.colours(floor) < 2) continue;
                Map<Long, Integer> pairs = new HashMap<>();
                for (int p = 0; p < 256; p++) pairs.merge((long) floor[p] << 32 | px[p] & 0xFFFFFFFFL, 1, Integer::sum);
                Map<Integer, Integer> best = new HashMap<>();
                pairs.forEach((k, n) -> best.merge((int) (k >> 32), n, Math::max));
                if (best.values().stream().mapToInt(n -> n).sum() >= 236) return true;
            }
            return false;
        });
    }
    private final Map<Integer, Boolean> shaded = new HashMap<>();
    private List<Integer> usual;

    /** What stands on a cell that you can walk on: the foot of a desk against the wall, a chair or a cushion. */
    int[] onFloor(int x, int z) {
        int i = index(x, z);
        if (i >= 0 && walkable(x, z) && isBed(x, z)) return besidesFloor(id[i], false);
        if (!inside() || i < 0 || !walkable(x, z) || isWarpCell(x, z) || Pixels.solid(overhead(id[i])) > 0) return null;
        if (isShade(id[i])) return null;
        if (isSeat(x, z)) return besidesFloor(id[i], true);
        int[] px = onFloor.computeIfAbsent(id[i], t -> {
            int[] p = cutout(t);
            int n = Pixels.solid(p), ink = Pixels.ink(p);
            return n < 10 || ink < 5 || ink > 170 || n > 250 ? new int[0] : p;
        });
        if (px.length == 0) return null;
        int behind = index(x, z - 1), touch = 0, low = 0;
        for (int k = 0; k < 16; k++) { if (px[k] != 0) touch++; for (int y = 13; y < 16; y++) if (px[y * 16 + k] != 0) low++; }
        if (behind >= 0 && blocked[behind] && touch >= 2 && low <= 4) return px;
        // By itself: outlined, and not running on into the next cell.
        int[] side = new int[4]; // left and right are 2 and 3
        for (int k = 0; k < 16; k++) { if (px[k] != 0) side[0]++; if (px[240 + k] != 0) side[1]++; if (px[k * 16] != 0) side[2]++; if (px[k * 16 + 15] != 0) side[3]++; }
        return Pixels.ink(px) >= 14 && Pixels.solid(px) >= 40 && side[2] <= 13 && side[3] <= 13 ? px : null;
    }

    private final Map<Integer, int[]> floorOf = new HashMap<>();
    /** What the open floor looks like along one row of a room, or null where there is none. */
    int[] floorOf(int z) {
        return floorOf.computeIfAbsent(z, r -> {
            Map<Integer, Integer> count = new java.util.TreeMap<>();
            for (int x = 0; x < width; x++) if (walkable(x, r) && !isWarpCell(x, r) && Pixels.solid(overhead(id[index(x, r)])) == 0) count.merge(id[index(x, r)], 1, Integer::sum);
            int best = -1;
            for (Map.Entry<Integer, Integer> e : count.entrySet()) if (best < 0 || e.getValue() > count.get(best)) best = e.getKey();
            return best < 0 || count.get(best) < 2 ? new int[0] : picture(best);
        }).length == 0 ? null : floorOf.get(z);
    }

    private final Map<Integer, Piece> flowers = new ConcurrentHashMap<>();
    /** The flowers on a piece of open ground that you can walk through: petals over leaves, by themselves in the grass. */
    boolean isFlower(int x, int z) {
        int i = index(x, z);
        return i >= 0 && outdoors && (blocked[i] ? kind[i] == Kind.SOLID : kind[i] == Kind.GROUND) && behaviour[i] == 0 && thing[i] == null && ramp[i] == null && flower(id[i]) != null;
    }
    Piece flower(int tile) {
        Piece p = flowers.computeIfAbsent(tile, t -> {
            int[] px = picture(t);
            int petals = 0, leaves = 0, edge = 0;
            for (int k = 0; k < 256; k++) {
                if (px[k] == 0) continue;
                if (Carver.isPetal(px[k])) petals++; else if (Carver.isLeaf(px[k])) leaves++;
                if ((Carver.isPetal(px[k]) || Carver.isLeaf(px[k])) && ((k & 15) == 0 || (k & 15) == 15 || k < 16 || k >= 240)) edge++;
            }
            return petals < 30 || petals > 100 || leaves < 55 || Pixels.meadow(px) < 80 || edge > 20 ? NONE : Carver.flower(px);
        });
        return p == NONE ? null : p;
    }
    private static final Piece NONE = new Piece("", List.of());

    /** Something that stands on the floor by itself, as opposed to cliffs, trees, walls and buildings. */
    boolean isLoose(int x, int z) {
        int i = index(x, z);
        if (i < 0 || house[i] != null || isWall(x, z) || walkable(x, z)) return false;
        if (kind[i] == Kind.SIGN) return true;
        return inside() ? isMass(i) || kind[i] == Kind.TREE : kind[i] == Kind.SOLID && rise[i] > 0;
    }

    /** The object pixels found on each cell. */
    int[][] shown;
    /** The floor as it looks with the object taken away: its own shadows stay, and the rest is filled in from beside it. */
    int[] floorPicture(int x, int z) {
        int i = index(x, z);
        if (isSeat(x, z)) {
            // The rug under a chair is the rug around it.
            int[] seat = besidesFloor(id[i], true), rug = picture(id[i]).clone();
            for (int p = 0; p < 256; p++) if (seat[p] != 0) rug[p] = 0;
            return Pixels.fill(rug);
        }
        int[] fill = floor(floorUnder(x, z)), over = overhead(id[i]);
        if (shown == null || shown[i] == null) return fill;
        int[] own = picture(id[i]), out = fill.clone();
        int kept = 0;
        for (int p = 0; p < 256; p++) if (shown[i][p] == 0 && over[p] == 0 && !Pixels.isBlack(own[p])) { out[p] = own[p]; kept++; }
        return kept < 20 ? fill : out;
    }

    /** The floor that continues underneath an object. */
    int floorUnder(int x, int z) {
        for (int r = 1; r <= 3; r++) for (int[] d : new int[][] {{-1, 0}, {1, 0}, {0, 1}, {0, -1}}) {
            int nx = x + d[0] * r, nz = z + d[1] * r;
            if (walkable(nx, nz) && !(inside() && (bare[index(nx, nz)] || shown != null && shown[index(nx, nz)] != null && Pixels.solid(shown[index(nx, nz)]) > 30)) && !adopted[index(nx, nz)] && !isWarpCell(nx, nz) && !stoodOn(nx, nz) && Pixels.solid(overhead(id[index(nx, nz)])) == 0) return id[index(nx, nz)];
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

    public int index(int x, int z) { return x >= 0 && z >= 0 && x < width && z < depth ? z * width + x : -1; }

    public boolean inside() { return type == 8 || type == 9; }
    boolean cave() { return type == 4; }
    /** Woods, mountain tops and islands that are maps of their own. */
    boolean openAir() { return !outdoors && !inside() && !underground() && type >= 1 && type <= 6; }
    /** Cells of a cave with air above them. */
    boolean airy(int x, int z) {
        int i = index(x, z);
        return i >= 0 && kind[i] != Kind.VOID && (!blocked[i] || kind[i] == Kind.WATER || kind[i] == Kind.LEDGE || thing[i] != null || text[i] != null);
    }
    /** The height of a cave's ceiling above the ground, in blocks: over the highest floor nearby, and lower at the sides. */
    int roof(int x, int z) {
        int at = x < -4 || z < -4 || x >= width + 4 || z >= depth + 4 ? -1 : (z + 4) * (width + 8) + x + 4;
        if (roofs == null) roofs = new byte[(width + 8) * (depth + 8)];
        if (at >= 0 && roofs[at] != 0) return roofs[at];
        int most = 0, open = 0;
        for (int dz = -3; dz <= 3; dz++) for (int dx = -3; dx <= 3; dx++) if (airy(x + dx, z + dz)) { most = Math.max(most, height[index(x + dx, z + dz)]); open++; }
        int r = most + 6 + Math.min(4, open / 9);
        if (at >= 0) roofs[at] = (byte) r;
        return r;
    }
    private byte[] roofs;
    private int[] cavePicture;
    /** The rock of this cave: its most common piece of wall. */
    int[] cavePicture() {
        if (cavePicture != null) return cavePicture;
        Map<Integer, Integer> count = new java.util.TreeMap<>();
        for (int i = 0; i < id.length; i++) if (blocked[i] && kind[i] != Kind.VOID && kind[i] != Kind.WATER && thing[i] == null && Pixels.black(picture(id[i])) < 40 && Pixels.colours(picture(id[i])) > 2) count.merge(id[i], 1, Integer::sum);
        int[] px = count.isEmpty() ? picture(plain).clone() : picture(count.entrySet().stream().max(Map.Entry.comparingByValue()).get().getKey());
        if (count.isEmpty()) for (int p = 0; p < 256; p++) px[p] = Thing.shade(px[p], 0.6);
        return cavePicture = px;
    }

    public boolean walkable(int x, int z) {
        int i = index(x, z);
        return i >= 0 && !blocked[i] && kind[i] != Kind.VOID && kind[i] != Kind.WATER;
    }
    /** The game's own number for what a tile does, or -1 outside the map. */
    public int behaviour(int x, int z) { int i = index(x, z); return i < 0 ? -1 : behaviour[i]; }
    /** The number of the tile that the game itself has here, plus 0x400 when it blocks the way. */
    public int tile(int x, int z) { int i = index(x, z); return i < 0 ? 0 : id[i] | (blocked[i] ? 0x400 : 0); }
    public boolean underwater() { return type == 5; }
    /** Deep enough to dive, or, down below, open enough to come up. */
    public boolean divable(int x, int z) {
        int b = behaviour(x, z);
        return underwater() ? walkable(x, z) && b != 25 && b != 42 : isOpenWater(x, z) && (b == 17 || b == 18 || b == 20);
    }
    /** What a tile does that is not on this map yet. */
    public boolean isWarpTile(int tile) { return Behaviour.isWarp(tiles.behaviour(primary, secondary, tile & 0x3FF)); }
    /** The cells that are different in another version of this map: x, z, tile, and 1 when it blocks the way. */
    java.util.List<int[]> variant(Rom rom, int other) {
        java.util.List<int[]> out = new java.util.ArrayList<>();
        if (other < 0 || rom.s32(other) != width || rom.s32(other + 4) != depth || rom.ptr(other + 16) != primary || rom.ptr(other + 20) != secondary) return out;
        int grid = rom.ptr(other + 12);
        for (int i = 0; grid > 0 && i < id.length; i++) {
            int cell = rom.u16(grid + i * 2), tile = cell & 0x3FF;
            boolean wall = (cell & 0x0C00) != 0;
            // Water needs more than another tile, so what is land here stays land.
            if (tile == 0x3FF || tile == id[i] && wall == blocked[i] || !wall && Behaviour.isWater(tiles.behaviour(primary, secondary, tile))) continue;
            out.add(new int[] {i % width, i / width, tile, wall ? 1 : 0});
        }
        return out;
    }
    /** The map below or above this one, or null. */
    public Link under() { for (Link l : links) if (l.direction() == (underwater() ? 6 : 5)) return l; return null; }
    public boolean isOpenWater(int x, int z) { int i = index(x, z); return i >= 0 && !blocked[i] && (Behaviour.isWater(behaviour[i]) || shadow[i]); }
    /** Grass, sand and caves where wild Pokemon of the land live. */
    public boolean wildLand(int x, int z) {
        int b = behaviour(x, z);
        return !underwater() && walkable(x, z) && (b == 2 || b == 3 || b == 6 || b == 8 || b == 9 || b == 11 || b == 36);
    }
    /** Open water, and seaweed at the bottom of the sea. */
    public boolean wildSea(int x, int z) {
        int b = behaviour(x, z);
        return underwater() ? walkable(x, z) && (b == 34 || b == 42) : isOpenWater(x, z);
    }
    /** Where a Pokemon of the water can go. */
    public boolean swims(int x, int z) { return underwater() ? walkable(x, z) : isOpenWater(x, z); }
    public int key() { return group << 8 | num; }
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

    /** Wherever you may walk from one cell to the next, the ground rises by one block at most: the lower side gets a step. */
    private void level() {
        java.util.ArrayDeque<Integer> todo = new java.util.ArrayDeque<>();
        for (int i = 0; i < height.length; i++) if (stepped(i)) todo.add(i);
        for (int guard = 0; !todo.isEmpty() && guard < 400000; guard++) {
            int i = todo.poll(), x = i % width, z = i / width;
            for (int k = 0; k < 4; k++) {
                int dx = k == 0 ? 1 : k == 1 ? -1 : 0, dz = k == 2 ? 1 : k == 3 ? -1 : 0, j = index(x + dx, z + dz);
                if (j < 0 || !stepped(j) || !(elevation[i] == elevation[j] || elevation[i] == 0 || elevation[j] == 0 || elevation[i] == 15 || elevation[j] == 15)) continue;
                for (int q = 0; q < 2; q++) {
                    int a = dx != 0 ? height(i, dx > 0 ? 1 : 0, q) : height(i, q, dz > 0 ? 1 : 0);
                    int bx = dx != 0 ? dx > 0 ? 0 : 1 : q, bz = dx != 0 ? q : dz > 0 ? 0 : 1, b = height(j, bx, bz);
                    if (a - b < 2 || under[i] >= 0 && Math.abs(under[i] - b) < 2) continue;
                    if (under[j] >= 0) { height[j]++; todo.add(j); todo.add(i); continue; }
                    if (ramp[j] == null) ramp[j] = new int[] {height[j], height[j], height[j], height[j]};
                    ramp[j][bx * 2 + bz] = a - 1;
                    // The two halves of the cell itself may not be too far apart either.
                    for (int n = 0; n < 4; n++) for (int m = 0; m < 4; m++) if (((n ^ m) == 1 || (n ^ m) == 2) && ramp[j][n] < ramp[j][m] - 1) ramp[j][n] = ramp[j][m] - 1;
                    height[j] = Math.max(Math.max(ramp[j][0], ramp[j][1]), Math.max(ramp[j][2], ramp[j][3]));
                    todo.add(j);
                }
            }
        }
    }
    /** Planks out over the water: a deck on posts instead of a block of earth. */
    final boolean[] pier;
    /** Water in the shade of a bridge. */
    private final boolean[] shadow;
    private void piers() {
        boolean[] seen = new boolean[height.length];
        for (int start = 0; start < height.length; start++) {
            if (seen[start] || !planks(start)) continue;
            java.util.List<Integer> all = new java.util.ArrayList<>(List.of(start));
            seen[start] = true;
            int water = 0, edge = 0, sea = -1;
            for (int at = 0; at < all.size(); at++) {
                int i = all.get(at), x = i % width, z = i / width;
                for (int k = 0; k < 4; k++) {
                    int j = index(x + (k == 0 ? 1 : k == 1 ? -1 : 0), z + (k == 2 ? 1 : k == 3 ? -1 : 0));
                    if (j >= 0 && planks(j) && height[j] == height[start]) { if (!seen[j]) { seen[j] = true; all.add(j); } continue; }
                    edge++;
                    if (j >= 0 && kind[j] == Kind.WATER) { water++; sea = j; } else if (j >= 0 && isWetCell(j % width, j / width)) water++;
                }
            }
            if (sea < 0 || water * 2 < edge || all.size() > 80) continue;
            for (int i : all) { pier[i] = true; under[i] = height[sea]; underTile[i] = open(sea); }
        }
    }
    private boolean planks(int i) {
        if (blocked[i] || kind[i] != Kind.GROUND && kind[i] != Kind.BRIDGE || height[i] < 2 || under[i] >= 0 || ramp[i] != null || thing[i] != null) return false;
        int[] px = picture(id[i]);
        return Pixels.green(px) < 40 && isWarpCell(i % width, i / width) == false;
    }
    /** The most common water around, without the shade of the pier. */
    private int open(int cell) {
        Map<Integer, Integer> count = new java.util.HashMap<>();
        for (int i = 0; i < kind.length; i++) if (kind[i] == Kind.WATER) count.merge(id[i], 1, Integer::sum);
        return count.entrySet().stream().max(Map.Entry.<Integer, Integer>comparingByValue().thenComparing(Map.Entry.comparingByKey())).map(Map.Entry::getKey).orElse(id[cell]);
    }
    /** Is there water under this bridge? */
    boolean overWater(int i) { return water >= 0 && underTile[i] >= 0 && (underTile[i] == water || Behaviour.isWater(tiles.behaviour(primary, secondary, underTile[i]))); }
    /** Is there a post in this corner? At every other tile along the sides, where there is water. */
    boolean post(int i, int sx, int sz) {
        int x = i % width, z = i / width;
        if ((x + z & 1) != 0) return false;
        if (sx == 0 && sz == 1) return wet(x, z + 1) || wet(x - 1, z);
        return sx == 1 && (wet(x + 1, z) || sz == 0 && wet(x, z - 1)) && (sz == 0 || !wet(x, z + 1));
    }
    private boolean wet(int x, int z) { int i = index(x, z); return i >= 0 && kind[i] == Kind.WATER; }

    private boolean stepped(int i) { return !blocked[i] && kind[i] != Kind.WATER && kind[i] != Kind.SHALLOW && kind[i] != Kind.VOID && kind[i] != Kind.LEDGE; }

    /** A bridge is one deck from end to end, at the height of the highest ground it leads to. */
    private void decks() {
        boolean[] seen = new boolean[height.length];
        for (int start = 0; start < height.length; start++) {
            if (seen[start] || !deck(start)) continue;
            java.util.List<Integer> all = new java.util.ArrayList<>(List.of(start));
            seen[start] = true;
            int top = 0;
            for (int at = 0; at < all.size(); at++) {
                int i = all.get(at);
                top = Math.max(top, height[i]);
                for (int k = 0; k < 4; k++) {
                    int j = index(i % width + (k == 0 ? 1 : k == 1 ? -1 : 0), i / width + (k == 2 ? 1 : k == 3 ? -1 : 0));
                    if (j >= 0 && !seen[j] && deck(j)) { seen[j] = true; all.add(j); }
                }
            }
            java.util.ArrayDeque<Integer> low = new java.util.ArrayDeque<>();
            for (int i : all) {
                if (under[i] < 0 && top - height[i] >= 2) { under[i] = height[i]; underTile[i] = below(i); }
                height[i] = top;
                if (under[i] >= 0) low.add(i);
            }
            // Boats go under all of it, not only where the game happens to show the water.
            while (!low.isEmpty()) {
                int i = low.poll();
                for (int k = 0; k < 4; k++) {
                    int j = index(i % width + (k == 0 ? 1 : k == 1 ? -1 : 0), i / width + (k == 2 ? 1 : k == 3 ? -1 : 0));
                    if (j < 0 || !deck(j) || under[j] >= 0 || behaviour[j] < 112 || behaviour[j] > 115) continue;
                    under[j] = under[i];
                    underTile[j] = underTile[i];
                    low.add(j);
                }
            }
        }
    }
    private boolean deck(int i) { return !blocked[i] && elevation[i] == 15 && kind[i] == Kind.BRIDGE; }
    /** What lies under a bridge: the nearest open cell that is not part of it. */
    private int below(int i) {
        for (int far = 1; far < 25; far++) for (int k = 0; k < 4; k++) {
            int j = index(i % width + (k == 0 ? far : k == 1 ? -far : 0), i / width + (k == 2 ? far : k == 3 ? -far : 0));
            if (j >= 0 && !blocked[j] && elevation[j] != 15 && height[j] <= height[i]) return id[j];
        }
        return id[i];
    }
    private void computeHeights() {
        java.util.List<int[]> steep = new java.util.ArrayList<>();
        if (inside()) return; // rooms have one floor; the numbers there only say what passes under what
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
                int[] far = new int[4], found = {-1, -1, -1, -1}; // west, east, north, south
                int lo = Integer.MAX_VALUE, hi = -1, lowest = -1;
                for (int d = 0; d < 4; d++) for (int s = 1; s <= 24; s++) {
                    int j = index(x + (d == 0 ? -s : d == 1 ? s : 0), z + (d == 2 ? -s : d == 3 ? s : 0));
                    if (j < 0 || blocked[j] || kind[j] == Kind.WATER) break;
                    if (elevation[j] == 0 || elevation[j] == 15) continue;
                    found[d] = level(elevation[j]);
                    far[d] = s;
                    if (found[d] < lo) { lo = found[d]; lowest = j; }
                    hi = Math.max(hi, found[d]);
                    break;
                }
                height[i] = hi < 0 ? 0 : e == 15 ? hi : (lo + hi) / 2;
                if (hi < 0 || lo == hi) continue;
                // You walk both over and under a bridge.
                if (e == 15) { if (hi - lo >= 2) { under[i] = lo; underTile[i] = id[lowest]; } continue; }
                int from = found[2] >= 0 && found[3] >= 0 && found[2] != found[3] ? 2 : found[0] >= 0 && found[1] >= 0 && found[0] != found[1] ? 0 : -1;
                if (from < 0) continue;
                // Every block of the stairs is a step of its own.
                int cells = far[from] + far[from + 1] - 1, start = (far[from] - 1) * 2, start0 = found[from], change = found[from + 1] - start0;
                int first = start0 + Math.round(change * (start + 1F) / (cells * 2 + 1)), second = start0 + Math.round(change * (start + 2F) / (cells * 2 + 1));
                ramp[i] = from == 2 ? new int[] {first, second, first, second} : new int[] {first, first, second, second};
                height[i] = Math.max(first, second);
                // Short and steep: the first steps are already on the ground at the bottom.
                int more = Math.abs(change) - 1 - cells * 2;
                if (more > 0) steep.add(new int[] {i, from, more, far[change > 0 ? from : from + 1], change, start, start0});
            }
        }
        decks();
        for (int[] s : steep) {
            boolean down = s[1] == 2; // north to south, or west to east
            int i = s[0], one = down ? width : 1, side = s[4] > 0 ? -1 : 1;
            int low = Math.min(s[6], s[6] + s[4]), foot = i + side * one * s[3];
            // Count the steps from the bottom.
            int steps = s[2];
            for (int n = 0; n < steps; n++) {
                int cell = foot + side * one * (n / 2), half = side < 0 ? 1 - n % 2 : n % 2;
                if (cell < 0 || cell >= height.length || blocked[cell] || elevation[cell] == 0 || elevation[cell] == 15 || level(elevation[cell]) != low) break;
                if (ramp[cell] == null) ramp[cell] = new int[] {low, low, low, low};
                for (int q = 0; q < 2; q++) ramp[cell][down ? q * 2 + half : half * 2 + q] = Math.max(low, low + steps - n);
                height[cell] = Math.max(height[cell], low + steps - n);
            }
            int total = Math.abs(s[4]), cells = (total - 1 - steps) / 2, at = s[5];
            for (int half = 0; half < 2; half++) {
                int fromLow = s[4] > 0 ? at + half : cells * 2 - 1 - at - half;
                for (int q = 0; q < 2; q++) ramp[i][down ? q * 2 + half : half * 2 + q] = low + steps + 1 + fromLow;
            }
            height[i] = Math.max(ramp[i][0], ramp[i][3]);
        }
        level();
        piers();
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
        count.forEach((tile, n) -> { if ((n > 2 && !(inside() && outlined(tile)) || tile == plain)) tiles.collectGround(primary, secondary, tile, groundTiles); });
        if (!inside()) for (int c : picture(plain)) plainColours.add(c);
    }

    /** A floor tile with something drawn on it, rather than just floor. */
    private boolean outlined(int tile) { int ink = Pixels.ink(picture(tile)); return ink >= 6 && ink <= 150; }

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
    /** For trees like an umbrella: 1 for the left half, 2 for the right half, 3 for leaves alone; 0 for all other trees. */
    int umbrella(int metatile) {
        return umbrellas.computeIfAbsent(metatile, t -> {
            if (!rules.isUmbrella(tileName(t))) return 0;
            int[] px = picture(t);
            int left = Carver.wood(px, 0, 5), right = Carver.wood(px, 11, 16);
            return Math.max(left, right) < 8 ? 3 : right >= left ? 1 : 2;
        });
    }
    private final Map<Integer, Integer> umbrellas = new ConcurrentHashMap<>();
    int[] treeHint(int metatile) {
        return treeHints.computeIfAbsent(metatile, t -> new int[] {Pixels.trunk(cutout(t)), Pixels.lean(cutout(t))});
    }

    /** Just the object, without the ground around it. */
    int[] cutout(int metatile) {
        return cutouts.computeIfAbsent(metatile, t -> {
            int[] px = tiles.pixels(primary, secondary, t, groundTiles, plainColours);
            if (!inside() && isPlainlyWet(t)) Pixels.dry(px);
            return px;
        });
    }
    private final Map<Integer, int[]> lit = new ConcurrentHashMap<>();
    /** Trees at the edge of a wood stand in one plain shade, which is part of the ground. */
    int[] treeCutout(int metatile) {
        return lit.computeIfAbsent(metatile, t -> {
            int[] px = cutout(t);
            int shade = px[240];
            if (shade == 0 || shade != px[255] || treeHint(t)[0] == 0) return px;
            px = px.clone();
            ArrayDeque<Integer> todo = new ArrayDeque<>(List.of(240, 255));
            while (!todo.isEmpty()) {
                int p = todo.poll();
                if (p < 96 || p > 255 || px[p] != shade) continue;
                px[p] = 0;
                if ((p & 15) > 0) todo.add(p - 1);
                if ((p & 15) < 15) todo.add(p + 1);
                todo.add(p - 16);
                todo.add(p + 16);
            }
            return px;
        });
    }
    private final Map<Integer, int[]> rocks = new ConcurrentHashMap<>();
    private Set<Integer> beach;
    /** The sand of the beach that a rock in the water lies against. */
    private void beach(int[] px) {
        if (beach == null) {
            Set<Integer> all = new HashSet<>();
            for (int i = 0; i < kind.length; i++) if (kind[i] == Kind.WATER && !blocked[i]) for (int k = 0; k < 4; k++) {
                int j = index(i % width + new int[] {1, -1, 0, 0}[k], i / width + new int[] {0, 0, 1, -1}[k]);
                if (j >= 0 && !blocked[j] && kind[j] != Kind.WATER) for (int c : picture(id[j])) if (Pixels.isSand(c)) all.add(c);
            }
            beach = all;
        }
        for (int i = 0; i < 256; i++) if (beach.contains(px[i])) px[i] = 0;
    }
    /** Just the rock, without any water, shore or sand around it. Not the same as above, because objects are known by the name of that. */
    int[] rock(int metatile) {
        return rocks.computeIfAbsent(metatile, t -> {
            int[] px = tiles.pixels(primary, secondary, t, groundTiles, plainColours).clone();
            if (inside()) return px;
            if (isWetTile(t)) { Pixels.dry(px); Pixels.unshore(px); beach(px); Pixels.rinse(px); } else if (!underground()) Pixels.dust(px);
            return px;
        });
    }

    /** The colours of the map's plainest tall grass; anything else in such a tile is the edge of a tree beside it. */
    private Set<Integer> grassColours() {
        if (grassColours == null) {
            Map<Integer, Integer> count = new HashMap<>();
            for (int i = 0; i < kind.length; i++) if (kind[i] == Kind.GRASS || kind[i] == Kind.LONG_GRASS) count.merge(id[i], 1, Integer::sum);
            Set<Integer> all = new HashSet<>();
            int most = count.values().stream().max(Integer::compare).orElse(0);
            for (Map.Entry<Integer, Integer> e : count.entrySet()) if (e.getValue() * 4 >= most) for (int c : picture(e.getKey())) all.add(c);
            grassColours = all;
        }
        return grassColours;
    }
    private Set<Integer> grassColours;

    /** Blades of grass: whatever is not one of the colours of the plain ground. */
    int[] blades(int metatile) {
        Set<Integer> ground = new HashSet<>();
        for (int c : picture(plain)) ground.add(c);
        int[] px = picture(metatile).clone();
        Set<Integer> own = grassColours();
        for (int i = 0; i < 256; i++) if (ground.contains(px[i]) || !own.isEmpty() && !own.contains(px[i])) px[i] = 0;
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
            // The walls around the door always belong, even if they have little in common with it.
            if (cells.size() < 6) {
                Set<Integer> all = new java.util.LinkedHashSet<>(cells);
                for (int[] d : new int[][] {{0, -1}, {-1, 0}, {1, 0}}) {
                    int j = index(w.x + d[0], w.z + d[1]);
                    if (j >= 0 && !all.contains(j) && isMass(j) && house[j] == null && Pixels.ink(cutout(id[j])) > 0) all.addAll(flood(finder, w.x + d[0], w.z + d[1]));
                }
                cells = new ArrayList<>(all);
                fill(cells);
            }
            stack(finder, cells);
            dropEdges(cells, start);
            dropPosts(cells);
            if (cells.size() < 3) continue; // a door in bare rock is a cave, not a house
            build(finder, cells, w.x, w.z, height[start]);
        }
        if (underground()) return;
        for (int s = 0; s < kind.length; s++) {
            int[] hall = blocked[s] && house[s] == null ? rules.hall(tileName(id[s])) : null;
            if (hall == null) continue;
            List<Integer> cells = new ArrayList<>();
            for (int z = 0; z < hall[3]; z++) for (int x = 0; x < hall[2]; x++) {
                int j = index(s % width + hall[0] + x, s / width + hall[1] + z);
                if (j >= 0 && house[j] == null && kind[j] != Kind.TREE && (blocked[j] || Pixels.ink(picture(id[j])) >= 16)) cells.add(j);
            }
            if (cells.size() >= 6) build(finder, cells, s % width, maxZ(cells), height[s]);
        }
        for (int s = kind.length - 1; s >= 0; s--) {
            if (kind[s] != Kind.SOLID || house[s] != null || text[s] != null || isWetCell(s % width, s / width)) continue;
            List<Integer> cells = flood(finder, s % width, s / width);
            int x0 = width, x1 = 0, z0 = depth, z1 = 0;
            for (int i : cells) { x0 = Math.min(x0, i % width); x1 = Math.max(x1, i % width); z0 = Math.min(z0, i / width); z1 = Math.max(z1, i / width); }
            int area = (x1 - x0 + 1) * (z1 - z0 + 1), inked = 0;
            for (int i : cells) if (Pixels.ink(cutout(id[i])) >= 8) inked++;
            if (inked * 10 < cells.size() * 4) continue;
            long solid = 0;
            for (int i : cells) solid += Pixels.solid(cutout(id[i]));
            if (solid < area * 256L * 0.8 || rules.isLow(this, cells)) continue; // boats, fountains and flower beds are objects
            if (x1 - x0 >= 2 && z1 - z0 >= 2 && cells.size() * 10 >= area * 7) build(finder, cells, s % width, z1, height[s]);
        }
    }

    /** A fence that ends at the back of a building is no part of it: a single row of tiles that sticks out far to the north. */
    private void dropPosts(List<Integer> cells) {
        for (int i : cells) if (rules.isKnown(tileName(id[i])) || rules.isKnown(Thing.name(cutout(id[i]), 16))) return;
        int top = Integer.MAX_VALUE;
        for (int i : cells) top = Math.min(top, i / width);
        int rows = 0;
        for (int z = top; ; z++) {
            int n = 0;
            for (int i : cells) if (i / width == z) n++;
            if (n != 1) break;
            rows++;
        }
        if (rows < 3) return;
        // The rest of the fence runs along the back of the roof, in colours of its own.
        Set<Integer> fence = new HashSet<>(), roof = new HashSet<>();
        for (int i : cells) if (i / width == top + rows || i / width == top + rows + 1) for (int c : cutout(id[i])) if (c != 0 && !Pixels.isInk(c)) (i / width == top + rows ? fence : roof).add(c);
        int all = fence.size();
        fence.retainAll(roof);
        int cut = top + rows + (fence.size() * 3 < all ? 1 : 0);
        if (rows >= 3) cells.removeIf(i -> i / width < cut);
    }

    /** Pieces of roof whose pattern looks like ground: right above the building, with more of the building on both sides. */
    private void bridge(List<Integer> cells, List<Integer> wall) {
        if (underground()) return;
        int[] b = bounds(cells);
        for (int z = b[3] - 1; z >= b[1]; z--) for (int l = b[0]; l < b[2]; l++) {
            if (!cells.contains(index(l, z)) || cells.contains(index(l + 1, z))) continue;
            int r = l + 1;
            boolean roof = true;
            for (; r <= b[2] && !cells.contains(index(r, z)); r++) {
                int j = index(r, z);
                roof &= blocked[j] && text[j] == null && house[j] == null && kind[j] != Kind.TREE && !isWetTile(id[j]) && Pixels.meadow(picture(id[j])) < 40 && cells.contains(index(r, z + 1));
            }
            if (!roof || r > b[2]) continue;
            for (int x = l + 1; x < r; x++) { cells.add(index(x, z)); wall.add(index(x, z)); }
        }
    }
    /** Holes in the middle of a building, where part of its picture looks like ground, are filled with that picture. */
    private void patch(int[][] parts, boolean[] open, int wide, int rows, int minX, int top) {
        int w = wide * 16, h = rows * 16;
        boolean[] outside = new boolean[w * h];
        ArrayDeque<Integer> todo = new ArrayDeque<>();
        for (int p = 0; p < w * h; p++) {
            int x = p % w, y = p / w, k = (y >> 4) * wide + (x >> 4);
            if (x == 0 || y == 0 || x == w - 1 || y == h - 1 || open[k]) todo.add(p);
        }
        while (!todo.isEmpty()) {
            int p = todo.poll(), x = p % w, y = p / w;
            int[] part = parts[(y >> 4) * wide + (x >> 4)];
            if (outside[p] || part != null && part[(y & 15) * 16 + (x & 15)] != 0) continue;
            outside[p] = true;
            if (x > 0) todo.add(p - 1);
            if (x < w - 1) todo.add(p + 1);
            if (y > 0) todo.add(p - w);
            if (y < h - 1) todo.add(p + w);
        }
        for (int p = 0; p < w * h; p++) {
            int x = p % w, y = p / w, k = (y >> 4) * wide + (x >> 4), at = (y & 15) * 16 + (x & 15);
            if (outside[p] || parts[k] != null && parts[k][at] != 0) continue;
            int i = index(minX + (x >> 4), top + (y >> 4));
            if (i < 0) continue;
            if (parts[k] == null) parts[k] = new int[256];
            parts[k][at] = picture(id[i])[at];
        }
    }

    private record Door(int x, int z) { }

    private void build(Finder finder, List<Integer> found, int doorX, int doorZ, int floor) {
            // A second door belongs to the building too, with the bit of wall above it.
            List<Integer> cells = new ArrayList<>(found), wall = new ArrayList<>();
            for (int i : found) for (int d = -1; d <= 1; d += 2) {
                int j = i + d;
                if (j < 0 || j >= kind.length || j / width != i / width || cells.contains(j) || !Behaviour.isBuildingDoor(behaviour[j]) || !found.contains(j + d)) continue;
                cells.add(j);
                for (int up = j - width; up >= 0 && !cells.contains(up) && cells.contains(up - 1) && cells.contains(up + 1); up -= width) { cells.add(up); blocked[up] = true; wall.add(up); }
            }
            bridge(cells, wall);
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
            Set<Integer> behind = new HashSet<>();
            for (int i : cells) for (int d : new int[] {-1, 1, -width}) {
                int j = i + d;
                if (j >= 0 && j < kind.length && !cells.contains(j) && (kind[j] == Kind.TREE || isMass(j)) && Pixels.ink(cutout(id[j])) == 0) for (int c : picture(id[j])) behind.add(c);
            }
            List<int[]> hanging = new ArrayList<>();
            for (; over < 3 && minZ - over > 0; over++) {
                int most = 0, z = minZ - over - 1;
                int[] row = new int[wide];
                for (int x = minX; x <= maxX; x++) {
                    int below = index(x, z + 1);
                    row[x - minX] = 0;
                    if (over == 0 && !cells.contains(below) || over > 0 && hanging.get(over - 1)[x - minX] == 0) continue;
                    int[] part = Pixels.solid(overheadAt(x, z)) > 0 ? overheadAt(x, z) : cutout(id[index(x, z)]);
                    int solid = Pixels.solid(part);
                    if (solid < 3 || text[index(x, z)] != null || house[index(x, z)] != null) continue;
                    if (part != overheadAt(x, z) && Finder.shared(part, cutout(id[below])) < 0.5) continue;
                    row[x - minX] = part == overheadAt(x, z) ? 1 : 2;
                    most = Math.max(most, solid);
                }
                if (most < 24) break;
                // Between two pieces of roof there is roof, even where its pattern looks like ground.
                for (int l = 0; l < wide; l++) if (row[l] != 0) {
                    int r = l + 1;
                    while (r < wide && row[r] == 0) r++;
                    boolean roof = r < wide && r > l + 1;
                    for (int x = l + 1; x < r && roof; x++) {
                        int j = index(minX + x, z), under = index(minX + x, z + 1);
                        roof = text[j] == null && house[j] == null && kind[j] != Kind.TREE && !isWetTile(id[j]) && Pixels.meadow(picture(id[j])) < 170 && (over == 0 ? cells.contains(under) : hanging.get(over - 1)[x] != 0);
                    }
                    if (roof) for (int x = l + 1; x < r; x++) row[x] = 3;
                }
                hanging.add(row);
            }
            int top = minZ - over, rows = bottom - top + 1;
            int[][] parts = new int[wide * rows][];
            for (int i : cells) parts[(i / width - top) * wide + i % width - minX] = (wall.contains(i) ? picture(id[i]) : cutout(id[i])).clone();
            for (int z = top; z < minZ; z++) for (int x = minX; x <= maxX; x++) {
                int how = hanging.get(minZ - 1 - z)[x - minX];
                if (how == 0) continue;
                parts[(z - top) * wide + x - minX] = (how == 1 ? overheadAt(x, z) : how == 3 ? picture(id[index(x, z)]) : cutout(id[index(x, z)])).clone();
                if (how == 3) {
                    // Above the edge of the roof there is ground in the picture again.
                    int l = x - minX, r = l, from = 16;
                    int[] row = hanging.get(minZ - 1 - z);
                    while (row[l] == 3) l--;
                    while (row[r] == 3) r++;
                    for (int side = 0; side < 2; side++) {
                        int c = index(minX + (side == 0 ? l : r), z);
                        int[] post = row[side == 0 ? l : r] == 1 ? overheadAt(c % width, z) : cutout(id[c]);
                        for (int p = 0; p < 256; p++) if (post[p] != 0) { from = Math.min(from, p >> 4); break; }
                    }
                    java.util.Arrays.fill(parts[(z - top) * wide + x - minX], 0, from * 16, 0);
                }
                if (how >= 2) bare[index(x, z)] = true;
            }
            Building.trim(parts, wide, behind);
            // Entrances you can walk into: the building carries on above them.
            boolean[] open = new boolean[wide * rows];
            for (int z = minZ + 1; z <= bottom; z++) for (int x = minX; x <= maxX; x++) {
                if (cells.contains(index(x, z)) || !walkable(x, z)) continue;
                int l = 1, r = 1;
                while (l <= 4 && x - l >= minX && !cells.contains(index(x - l, z))) l++;
                while (r <= 4 && x + r <= maxX && !cells.contains(index(x + r, z))) r++;
                boolean up = cells.contains(index(x, z - 1)) || open[(z - 1 - top) * wide + x - minX];
                open[(z - top) * wide + x - minX] = up && l + r <= 4 && cells.contains(index(x - l, z)) && cells.contains(index(x + r, z));
            }
            patch(parts, open, wide, rows, minX, top);
            Building model = new Building(wide, rows, parts, over * 16);
            model.open(open);
            rules.correct(model);
            House built = new House(floor, minX, top, over, model, finder.raise(model, over));
            for (int i : cells) {
                // Under the edge of a roof you can still walk.
                if (!blocked[i] && !Behaviour.isWarp(behaviour[i]) && !isWarpCell(i % width, i / width) && rules.hall(tileName(id[i])) == null && Pixels.solid(overhead(id[i])) > 0 && !Behaviour.isBuildingDoor(behaviour[i])) { canopy[i] = built; bare[i] = true; continue; }
                house[i] = built;
                height[i] = floor;
                kind[i] = Kind.HOUSE;
            }
            for (int i = 0; i < open.length; i++) if (open[i]) canopy[index(minX + i % wide, top + i / wide)] = built;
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
                // Signs and letterboxes stand by themselves; a shop's lettering has wall on both sides.
                boolean lettering = text[j] != null && lettering(nx, nz);
                if (text[j] != null && !lettering && !isDoor(nx, nz) && (!isMass(index(nx - 1, nz)) || !isMass(index(nx + 1, nz)))) continue;
                int a = d[0] + d[1] > 0 ? i : j, b = a == i ? j : i;
                if (!lettering && !finder.together(this, cutout(id[a]), cutout(id[b]), a % width, a / width, d[1] != 0, true)) continue;
                seen[j] = true;
                queue.add(j);
            }
        }
        fill(cells);
        if (!underground()) trimCliffs(cells, start);
        fill(cells);
        return cells;
    }

    /** The name on a shop: a sign in line with the wall, right below another full tile. Signposts have open ground on both sides. */
    private boolean lettering(int x, int z) {
        if (!isMass(index(x, z - 1)) || Pixels.solid(cutout(id[index(x, z - 1)])) < 200) return false;
        for (int d : new int[] {-1, 1}) for (int n = 1; n <= 3; n++) {
            int j = index(x + d * n, z);
            if (j < 0 || !isMass(j) && !isDoor(x + d * n, z) || !isMass(index(x + d * n, z - 1))) break;
            if (text[j] == null) return Pixels.solid(cutout(id[j])) >= 120 || isDoor(x + d * n, z);
        }
        return false;
    }

    /** A roof that has nothing in common with the wall below it, yet is exactly as wide and lies right on top. */
    private void stack(Finder finder, List<Integer> cells) {
        if (cells.size() < 4 || underground()) return;
        int[] b = bounds(cells);
        int above = index((b[0] + b[2]) / 2, b[1] - 1);
        if (above < 0 || b[2] - b[0] < 2 || !isMass(above) || house[above] != null || text[above] != null) return;
        List<Integer> more = flood(finder, above % width, above / width);
        int[] c = bounds(more);
        if (more.isEmpty() || Math.abs(c[0] - b[0]) > 1 || Math.abs(c[2] - b[2]) > 1 || c[3] != b[1] - 1) return;
        for (int i : more) if (!cells.contains(i)) cells.add(i);
    }
    /** Left, top, right and bottom. */
    private int[] bounds(List<Integer> cells) {
        int[] b = {width, depth, -1, -1};
        for (int i : cells) { b[0] = Math.min(b[0], i % width); b[1] = Math.min(b[1], i / width); b[2] = Math.max(b[2], i % width); b[3] = Math.max(b[3], i / width); }
        return b;
    }
    /** Garden walls and railings that touch the side of a building are not part of it. */
    private void dropEdges(List<Integer> cells, int start) {
        for (boolean more = true; more && cells.size() > 6; ) {
            more = false;
            int[] b = bounds(cells);
            for (int x : new int[] {b[0], b[2]}) {
                int solid = 0;
                boolean door = false;
                for (int i : cells) if (i % width == x) { solid += Pixels.solid(cutout(id[i])); door |= i == start; }
                if (door || solid >= (b[3] - b[1] + 1) * 256 * 0.45) continue;
                cells.removeIf(i -> i % width == x);
                more = true;
                break;
            }
        }
    }

    /** Cliffs have no dark outline, so only what lies between outlined parts and on top of them is building. */
    private void trimCliffs(List<Integer> cells, int start) {
        Set<Integer> all = new HashSet<>(cells);
        Set<Integer> inked = new HashSet<>();
        for (int i : cells) if (i == start || Pixels.ink(cutout(id[i])) > 0) inked.add(i);
        if (inked.size() < 3) return;
        List<Integer> kept = new ArrayList<>();
        for (int i : cells) if (inked.contains(i) || meets(all, inked, i, -1) && meets(all, inked, i, 1) && meets(all, inked, i, width)) kept.add(i);
        // What is still connected to where we began.
        Set<Integer> left = new HashSet<>(kept);
        ArrayDeque<Integer> queue = new ArrayDeque<>();
        queue.add(start);
        left.remove(start);
        cells.clear();
        while (!queue.isEmpty()) {
            int i = queue.poll();
            cells.add(i);
            for (int d : new int[] {1, -1, width, -width}) if ((Math.abs(d) != 1 || (i + d) / width == i / width) && left.remove(i + d)) queue.add(i + d);
        }
    }
    private boolean meets(Set<Integer> all, Set<Integer> inked, int i, int step) {
        for (int j = i + step; j >= 0 && j < kind.length && all.contains(j) && (step == width || j / width == i / width); j += step) if (inked.contains(j)) return true;
        return false;
    }

    /** Windows, vents and pieces of roof that look different from everything around them, yet clearly belong. */
    private void fill(List<Integer> cells) {
        Set<Integer> all = new HashSet<>(cells);
        for (boolean more = true; more; ) {
            more = false;
            for (int i : cells.toArray(new Integer[0])) for (int d : new int[] {1, -1, -width}) {
                int j = i + d;
                if (j < 0 || j >= kind.length || all.contains(j) || Math.abs(d) == 1 && j / width != i / width || !isMass(j) && kind[j] != Kind.TREE || house[j] != null || text[j] != null) continue;
                boolean left = side(all, j, -1), right = side(all, j, 1), up = all.contains(j - width), down = all.contains(j + width);
                boolean alike = down && Finder.shared(cutout(id[j]), cutout(id[j + width])) >= 0.6;
                // A greenish roof is easily taken for leaves, but trees never sit inside of a building.
                if (kind[j] == Kind.TREE && !(alike && (left || right)) && !(left && right && up && down)) continue;
                if (!(left && right && (up || down)) && !(alike && (left || right))) continue;
                if (Pixels.ink(cutout(id[j])) == 0 && !(left && right && down)) continue;
                all.add(j);
                cells.add(j);
                more = true;
            }
        }
    }
    private boolean side(Set<Integer> all, int j, int step) {
        for (int k = 1; k <= 8; k++) { int i = j + step * k; if (i < 0 || i >= kind.length || i / width != j / width) return false; if (all.contains(i)) return true; }
        return false;
    }

    /** Cells that only show the top of a building; the ground there is plain. */
    final boolean[] bare;
    /** The building above an entrance. */
    final House[] canopy;

    private boolean isMass(int i) { return i >= 0 && (kind[i] == Kind.ROCK || kind[i] == Kind.SOLID); }

    /** The back wall of a room, drawn upright across its first two rows. */
    boolean isWall(int x, int z) {
        int i = index(x, z);
        return i >= 0 && wallRow(x, z) >= 0;
    }
    /** Which way the stairs at a cell go: 1 up, -1 down, 0 when there are none. */
    int stairs(int x, int z) {
        int i = index(x, z);
        if (i < 0 || !inside() || behaviour[i] != Behaviour.CAVE_DOOR || !isWall(x, z - 1) || wallRow(x, z - 1) != 0) return 0;
        return Stairs.direction(picture(id[i]));
    }

    /** The opening in the wall where stairs go on. */
    boolean stairwell(int x, int z) { return isWall(x, z) && wallRow(x, z) == 0 && stairs(x, z + 1) != 0; }

    /** 0 for the upper row of a wall, 1 for the lower one, -1 where there is no wall. */
    int wallRow(int x, int z) {
        int i = index(x, z);
        if (!inside() || i < 0 || !isMass(i)) return -1;
        int row = z - wallTop(x);
        if (row == 0 || row == 1 && isMass(index(x, z - 1))) return row;
        return inner == null ? -1 : inner[i];
    }
    /** Walls in the middle of a room, made of the same pieces as the back wall. */
    private int[] inner;
    private void findInnerWalls() {
        if (!inside() || depth < 5) return;
        int[] common = {-1, -1};
        for (int r = 0; r < 2; r++) {
            Map<Integer, Integer> count = new java.util.TreeMap<>();
            for (int x = 0; x < width; x++) if (wallRow(x, wallTop(x) + r) == r) count.merge(id[(wallTop(x) + r) * width + x], 1, Integer::sum);
            for (Map.Entry<Integer, Integer> e : count.entrySet()) if (e.getValue() > 1 && (common[r] < 0 || e.getValue() > count.get(common[r]))) common[r] = e.getKey();
        }
        if (common[0] < 0 || common[1] < 0 || common[0] == common[1] || Pixels.blank(picture(common[1]))) return;
        int[] found = new int[width * depth];
        java.util.Arrays.fill(found, -1);
        boolean any = false;
        for (int z = 3; z + 1 < depth; z++) for (int x = 0; x < width; x++) {
            int i = z * width + x;
            if (id[i] != common[0] || id[i + width] != common[1] || !isMass(i) || !isMass(i + width)) continue;
            for (int d = -1; d <= 1; d += 2) for (int k = x; k >= 0 && k < width; k += d) {
                int j = z * width + k;
                if (!isMass(j) || !isMass(j + width) || k != x && like(id[j], common[0]) + like(id[j + width], common[1]) < 150) break;
                found[j] = 0;
                found[j + width] = 1;
                any = true;
            }
        }
        if (any) inner = found;
    }
    /** A piece of wall with a counter in front of it, perhaps with one row of floor in between. */
    boolean behindCounter(int x, int z) {
        if (!isWall(x, z) || isWall(x, z + 1)) return false;
        for (int k = 1; k <= 2; k++) for (int d = -4; d <= 4; d++) {
            int i = index(x + d, z + k);
            if (i < 0 || !Behaviour.isLow(behaviour[i]) || walkable(x + d - 1, z + k) && walkable(x + d + 1, z + k)) continue;
            boolean joined = true;
            for (int e = Math.min(0, d); e <= Math.max(0, d); e++) joined &= !walkable(x + e, z + k) && content(x + e, z + k) != null;
            if (joined) return true;
        }
        return false;
    }
    private int like(int tile, int other) {
        int[] a = picture(tile), b = picture(other);
        int n = 0;
        for (int p = 0; p < 256; p++) if (a[p] == b[p]) n++;
        return n;
    }
    private int[] wallTops;
    /** The row where the back wall begins: some rooms have a part that lies one row further to the front. */
    int wallTop(int x) {
        if (wallTops == null) {
            int[] tops = new int[width];
            for (int i = 0; inside() && depth > 3 && i < width; i++)
                if ((kind[i] == Kind.VOID || isMass(i)) && Pixels.black(picture(id[i])) >= 150 && isMass(i + width) && Pixels.black(picture(id[i + width])) < 40) tops[i] = 1;
            wallTops = tops;
        }
        return wallTops[x];
    }
    /** A corner where a ledge moves up or down a row: the land above ends there, just as it does at the ledge. */
    final boolean[] lip;
    private boolean isLip(int i) {
        if (inside() || underground() || kind[i] != Kind.SOLID && kind[i] != Kind.ROCK || isWetTile(id[i]) || rules.isThing(tileName(id[i]))) return false;
        Set<Integer> stone = new HashSet<>();
        for (int k = 0; k < 9; k++) { int j = index(i % width + k % 3 - 1, i / width + k / 3 - 1); if (j >= 0 && kind[j] == Kind.LEDGE && (k & 1) == 1) for (int c : picture(id[j])) stone.add(c); }
        if (stone.isEmpty()) return false;
        int n = 0;
        for (int c : picture(id[i])) if (stone.contains(c)) n++;
        return n >= 200;
    }
    /** A small rock in the water is a thing by itself; a bigger one is an island, and one that reaches the land is its coast. */
    final boolean[] stony;
    private void sortRocks() {
        boolean[] seen = new boolean[kind.length];
        for (int s = 0; s < kind.length; s++) {
            if (seen[s] || !isWetRock(s)) continue;
            ArrayDeque<Integer> queue = new ArrayDeque<>();
            List<Integer> cells = new ArrayList<>();
            queue.add(s);
            seen[s] = true;
            int x0 = width, x1 = 0, z0 = depth, z1 = 0, n = 0, ink = 0, green = 0, grey = 0;
            boolean coast = false, bridge = false;
            while (!queue.isEmpty()) {
                int i = queue.poll(), x = i % width, z = i / width;
                cells.add(i);
                x0 = Math.min(x0, x); x1 = Math.max(x1, x); z0 = Math.min(z0, z); z1 = Math.max(z1, z);
                int[] px = rock(id[i]);
                n += Pixels.solid(px); ink += Pixels.ink(px); green += Pixels.green(px);
                for (int c : px) if (c != 0 && (c & 255) >= (c >> 16 & 255) - 8 && (c >> 8 & 255) <= (c >> 16 & 255) + 36) grey++;
                for (int[] d : new int[][] {{1, 0}, {-1, 0}, {0, 1}, {0, -1}}) {
                    int j = index(x + d[0], z + d[1]);
                    if (j < 0) continue;
                    if (isWetRock(j)) { if (!seen[j] && touches(i, j, d[0], d[1])) { seen[j] = true; queue.add(j); } }
                    else if (kind[j] == Kind.BRIDGE) bridge |= edge(px, d[0], d[1]) >= 6;
                    else if ((isWetTile(id[i]) ? kind[j] != Kind.WATER && !isWetTile(id[j]) : kind[j] == Kind.ROCK) && edge(px, d[0], d[1]) >= (isWetTile(id[i]) ? 8 : 3)) coast = true;
                }
            }
            boolean small = !coast && x1 - x0 <= 1 && z1 - z0 <= 1, stone = !bridge && (ink * 8 <= n || small && grey * 10 >= n * 8) && green * 3 <= n;
            Kind is = stone && (coast || x1 - x0 > 1 || z1 - z0 > 1) ? Kind.ROCK : Kind.SOLID;
            // What stands in the water stands on its surface, not on the bridge beside it.
            for (int i : cells) { kind[i] = is; stony[i] = stone; if (is == Kind.SOLID && isWetTile(id[i])) height[i] = 0; }
        }
    }
    /** The top of a rock that nobody can get to is part of the rock. */
    private void fillTops() {
        boolean[] seen = new boolean[kind.length], busy = new boolean[kind.length];
        for (Warp w : warps) if (index(w.x, w.z) >= 0) busy[index(w.x, w.z)] = true;
        for (Events.Person p : events.people) if (index(p.x(), p.z()) >= 0) busy[index(p.x(), p.z())] = true;
        for (Events.Trigger t : events.triggers) if (index(t.x(), t.z()) >= 0) busy[index(t.x(), t.z())] = true;
        for (Events.Sign t : events.signs) if (index(t.x(), t.z()) >= 0) busy[index(t.x(), t.z())] = true;
        for (int s = 0; s < kind.length; s++) {
            if (seen[s] || blocked[s] || kind[s] != Kind.GROUND) continue;
            ArrayDeque<Integer> queue = new ArrayDeque<>();
            List<Integer> cells = new ArrayList<>();
            queue.add(s);
            seen[s] = true;
            boolean closed = true;
            while (!queue.isEmpty()) {
                int i = queue.poll(), x = i % width, z = i / width;
                cells.add(i);
                closed &= !busy[i] && x > 0 && z > 0 && x < width - 1 && z < depth - 1;
                for (int[] d : new int[][] {{1, 0}, {-1, 0}, {0, 1}, {0, -1}}) {
                    int j = index(x + d[0], z + d[1]);
                    if (j < 0) continue;
                    if (blocked[j]) { closed &= kind[j] == Kind.ROCK; continue; }
                    closed &= kind[j] == Kind.GROUND;
                    if (!seen[j]) { seen[j] = true; queue.add(j); }
                }
            }
            // Grass between the rocks stays grass.
            int grass = 0;
            for (int i : cells) if (isMeadow(id[i])) grass++;
            if (closed && cells.size() <= 40 && grass * 2 < cells.size()) for (int i : cells) if (flower(id[i]) == null && !isMeadow(id[i])) { kind[i] = Kind.ROCK; blocked[i] = true; }
        }
    }
    private Set<Integer> meadow;
    /** The greens of the plainest ground on this map. */
    private Set<Integer> meadow() {
        if (meadow == null) {
            Set<Integer> all = new HashSet<>();
            for (int c : picture(plain)) if (Colours.isGreen(c)) all.add(c);
            meadow = all;
        }
        return meadow;
    }
    private final Map<Integer, int[]> stones = new ConcurrentHashMap<>();
    /** A piece of rock, with the stone carried on where the picture shows water beside it. */
    private final Map<Integer, Boolean> hot = new ConcurrentHashMap<>();
    /** A piece of a lake of lava. */
    boolean isLava(int i) {
        return i >= 0 && blocked[i] && house[i] == null && hot.computeIfAbsent(id[i], t -> {
            int n = 0;
            for (int c : picture(t)) if ((c >> 16 & 255) > 170 && (c >> 8 & 255) < 90 && (c & 255) < 60) n++;
            return n >= 160;
        });
    }
    private Set<Integer> stoneTiles;
    /** Is this tile used for rock on this map, rather than for ground to walk on? */
    synchronized boolean isStone(int metatile) {
        if (stoneTiles == null) { Set<Integer> all = new HashSet<>(); for (int i = 0; i < kind.length; i++) if (kind[i] == Kind.ROCK) all.add(id[i]); stoneTiles = all; }
        return stoneTiles.contains(metatile);
    }
    private final Map<Integer, Integer> soils = new ConcurrentHashMap<>();
    /** What lies under a tree or a thing: up on a mountain that is rock, and everywhere else the plainest ground. */
    int soil(int x, int z) {
        int i = index(x, z);
        if (i < 0 || inside() || underground()) return plain();
        return soils.computeIfAbsent(i, q -> {
            Map<Integer, Integer> stone = new java.util.TreeMap<>();
            int rock = 0, other = 0;
            for (int dz = -2; dz <= 2; dz++) for (int dx = -2; dx <= 2; dx++) {
                int j = index(x + dx, z + dz);
                if (j < 0 || thing[j] != null) continue;
                Cliff.Look l = cliff().look(j);
                if (l != null) { rock++; if (!l.steep()) stone.merge(id[j], l.lip() ? 1 : 4, Integer::sum); }
                else if (walkable(x + dx, z + dz)) { if (Pixels.striped(picture(id[j]))) continue; if (Pixels.meadow(picture(id[j])) < 60) { rock++; stone.merge(id[j], 3, Integer::sum); } else other++; }
            }
            return rock < 4 || rock <= other * 2 || stone.isEmpty() ? plain() : stone.entrySet().stream().max(Map.Entry.comparingByValue()).get().getKey();
        });
    }
    private Cliff cliff;
    synchronized Cliff cliff() { return cliff == null ? cliff = new Cliff(this) : cliff; }
    int[] stone(int metatile) {
        if (inside() || underground()) return picture(metatile);
        return stones.computeIfAbsent(metatile, t -> {
            int[] px = isWetTile(t) ? rock(t).clone() : picture(t).clone();
            Pixels.dust(px);
            Pixels.rinse(px);
            // Grass in the corners belongs to the ground beside the rock.
            int grass = 0;
            for (int c : px) if (c != 0 && meadow().contains(c)) grass++;
            if (grass > 0 && Pixels.solid(px) - grass >= 100) for (int i = 0; i < 256; i++) if (meadow().contains(px[i])) px[i] = 0;
            if (Pixels.solid(px) < 16) return picture(t);
            for (boolean more = true; more; ) {
                more = false;
                int[] was = px.clone();
                for (int i = 0; i < 256; i++) {
                    if (was[i] != 0) continue;
                    int x = i & 15, y = i >> 4;
                    // From two pixels in, so that the stone keeps its grain instead of turning into stripes.
                    for (int k = 0; k < 4 && px[i] == 0; k++) {
                        int dx = k == 0 ? 1 : k == 1 ? -1 : 0, dy = k == 2 ? 1 : k == 3 ? -1 : 0, a = x + dx, b = y + dy;
                        if (a < 0 || b < 0 || a > 15 || b > 15 || was[b * 16 + a] == 0) continue;
                        int in = 1 + ((x * 7 + y * 11) & 3), c = Math.max(0, Math.min(15, a + dx * in)), d = Math.max(0, Math.min(15, b + dy * in));
                        px[i] = was[d * 16 + c] != 0 ? was[d * 16 + c] : was[b * 16 + a];
                        more = true;
                    }
                }
            }
            return px;
        });
    }
    private boolean isWetRock(int i) {
        if (!inside() && blocked[i] && kind[i] == Kind.SOLID && (rules.isThing(tileName(id[i])) || rules.isGround(tileName(id[i])) || flower(id[i]) != null)) return false;
        return blocked[i] && house[i] == null && (kind[i] == Kind.ROCK || kind[i] == Kind.SOLID) && (isWetTile(id[i]) || isDusty(id[i]));
    }
    private final Map<Integer, Boolean> dusty = new HashMap<>();
    /** A piece of rock on sand. */
    private boolean isDusty(int metatile) {
        return !inside() && !underground() && dusty.computeIfAbsent(metatile, t -> { int[] px = picture(t).clone(); Pixels.dust(px); int n = Pixels.solid(px); return n < 256 && n > 0; });
    }
    /** Something in the water that is no rock: a boat, or the posts of a bridge. */
    boolean isAfloat(int x, int z) { return isWetCell(x, z) && !stony[index(x, z)]; }
    /** A rock that stands by itself, in the water or on sand. */
    boolean isLoneRock(int x, int z) { int i = index(x, z); return i >= 0 && stony[i] && kind[i] == Kind.SOLID; }
    private static int edge(int[] px, int dx, int dz) {
        int n = 0;
        for (int k = 0; k < 16; k++) if (px[dx != 0 ? k * 16 + (dx > 0 ? 15 : 0) : (dz > 0 ? 240 : 0) + k] != 0) n++;
        return n;
    }
    /** Rocks in the water only hang together where they are really drawn as one. */
    private boolean touches(int i, int j, int dx, int dz) {
        if (inside() || !isWetTile(id[i]) && !isWetTile(id[j]) && !isDusty(id[i]) && !isDusty(id[j])) return true;
        int[] a = rock(id[i]), b = rock(id[j]);
        int n = 0;
        for (int k = 0; k < 16; k++) {
            int p = dx != 0 ? k * 16 + (dx > 0 ? 15 : 0) : (dz > 0 ? 240 : 0) + k, q = dx != 0 ? k * 16 + (dx > 0 ? 0 : 15) : (dz > 0 ? 0 : 240) + k;
            if (a[p] != 0 && b[q] != 0) n++;
        }
        return n >= 3;
    }
    /** Rise 0 means level with higher ground beside it, like the edge of a cliff seen from above. */
    private void computeRise() {
        boolean[] seen = new boolean[kind.length];
        if (!inside()) sortRocks();
        if (!inside() && !underground()) fillTops();
        for (int s = 0; s < kind.length; s++) if (isLip(s)) { lip[s] = seen[s] = true; kind[s] = Kind.ROCK; rise[s] = 0; }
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
                    if (j < 0 || seen[j] || kind[j] != Kind.SOLID && kind[j] != Kind.ROCK || !touches(i, j, d[0], d[1])) continue;
                    seen[j] = true;
                    queue.add(j);
                }
            }
            for (int i : cells) {
                int x = i % width, z = i / width;
                rise[i] = isWall(x, z) ? 2 : 1;
                for (int dz = -1; dz <= 1; dz++) for (int dx = -1; dx <= 1; dx++) {
                    int j = index(x + dx, z + dz);
                    if (kind[i] == Kind.ROCK && j >= 0 && walkable(x + dx, z + dz) && height[j] < height[i]) rise[i] = 0;
                }
                // A boulder by itself, rather than a piece of cliff.
                if (kind[i] == Kind.ROCK && cells.size() <= 2 && !isWetTile(id[i]) && Pixels.solid(cutout(id[i])) < 235) kind[i] = Kind.SOLID;
            }
        }
    }
}

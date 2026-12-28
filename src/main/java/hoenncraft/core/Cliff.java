package hoenncraft.core;

import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;

/**
 * Reads mountains from their pictures. The game draws every terrace as one row of cliff: light stone on top, dark stone
 * below it, and a bright line where the land drops away behind. From that follows which side of a piece is the higher one.
 */
final class Cliff {
    /** What a tile says about the land around it: the side its higher ground is on, and whether it drops behind. */
    record Look(int x, int z, boolean steep, boolean lip) { }
    static final Look TOP = new Look(0, 0, false, false);

    private final GameMap map;
    private final Map<Integer, Look> looks = new HashMap<>();
    /** By colour of stone: how bright its flat ground is. */
    private final Map<Integer, Integer> bright = new HashMap<>();

    Cliff(GameMap map) {
        this.map = map;
        Map<Integer, Integer> most = new HashMap<>();
        for (int i = 0; i < map.kind.length; i++) if (stone(i)) most.merge(map.id[i], 1, Integer::sum);
        Map<Integer, Set<Integer>> colours = new HashMap<>();
        Map<Integer, Integer> top = new HashMap<>();
        for (int t : most.keySet()) {
            Map<Integer, Integer> n = new HashMap<>();
            for (int c : map.picture(t)) if (earthy(c)) n.merge(c, 1, Integer::sum);
            Set<Integer> own = new HashSet<>();
            int best = 0, light = 0;
            for (Map.Entry<Integer, Integer> e : n.entrySet()) if (e.getValue() >= 3) { own.add(e.getKey()); if (e.getValue() > best) { best = e.getValue(); light = Thing.light(e.getKey()); } }
            colours.put(t, own);
            top.put(t, light);
        }
        int brightest = 0;
        for (int l : top.values()) brightest = Math.max(brightest, l);
        Set<Integer> faces = new HashSet<>();
        for (int t : most.keySet()) {
            int n = 0, warm = 0;
            for (int c : map.picture(t)) if (earthy(c)) { n++; if (Thing.light(c) < 0.78 * brightest && (c >> 16 & 255) >= (c & 255) + 12) warm++; }
            if (n >= 200 && warm >= 170) faces.add(t);
        }
        // The dark side of a mountain shares some colours with the light one.
        for (int t : most.keySet()) {
            int light = top.get(t);
            boolean rocky = false;
            for (int o : most.keySet()) {
                int same = 0;
                for (int c : colours.get(t)) if (colours.get(o).contains(c)) same++;
                if (same >= 2 && top.get(o) > light) light = top.get(o);
                rocky |= same >= 2 && faces.contains(o);
            }
            // A white kerb or a fence is not a mountain: that takes a piece of plain dark cliff in the same colours.
            if (rocky) bright.put(t, light);
        }
    }
    int bright(int tile) { return bright.getOrDefault(tile, 0); }
    /** Something long, like the cable of a cable car, hides no mountain. */
    private boolean stone(int i) {
        return (map.kind[i] == GameMap.Kind.ROCK || map.kind[i] == GameMap.Kind.SOLID) && map.blocked[i] && map.house[i] == null && !map.lip[i] && (map.thing[i] == null || spans(map.thing[i]));
    }
    static boolean spans(Thing t) { return t.wide * t.deep > 12; }
    /** Not grass, not water and no ink. */
    static boolean earthy(int c) {
        int r = c >> 16 & 255, g = c >> 8 & 255, b = c & 255;
        // Lava lies level.
        if (r > 170 && g < 90) return false;
        return c != 0 && r >= b - 6 && g <= r + 8 && !Pixels.isInk(c);
    }

    /** Null for whatever is no part of a mountain. */
    Look look(int i) {
        if (!stone(i)) return null;
        if (!looks.containsKey(map.id[i])) {
            int t = map.id[i];
            looks.put(t, bright.containsKey(t) ? read(map.picture(t), bright.get(t)) : null);
        }
        return looks.get(map.id[i]);
    }
    static Look read(int[] px, int bright) {
        double lx = 0, lz = 0, dx = 0, dz = 0;
        int light = 0, dark = 0, shine = 0;
        int[] shade = new int[4], other = new int[4];
        for (int i = 0; i < 256; i++) {
            int q = i / 128 * 2 + i % 16 / 8;
            if (!earthy(px[i])) { other[q]++; continue; }
            int l = Thing.light(px[i]);
            if (l < bright * 0.78) { dark++; shade[q]++; dx += i % 16; dz += i / 16; } else { light++; lx += i % 16; lz += i / 16; }
            if (i < 80 && l > bright + 8) shine++;
        }
        if (light + dark < 60) return null;
        // The two corners at the back: the land drops to the north and to one side.
        if (shade[2] >= 34 && shade[3] >= 24 && shade[3] <= 38 && shade[1] <= 16 && shade[0] <= 26) return new Look(-1, 1, true, false);
        if (other[0] >= 36 && other[3] < 8 || other[0] + other[1] < 8 && shade[2] >= 20 && shade[2] <= 30 && shade[3] >= 10 && shade[3] <= 18 && shade[0] <= 14 && shade[1] <= 20) return new Look(1, 1, true, false);
        double ax = dark == 0 || light == 0 ? 0 : lx / light - dx / dark, az = dark == 0 || light == 0 ? 0 : lz / light - dz / dark;
        if (dark >= 34 && dark < 56 && Math.abs(ax) >= 5) return new Look((int) Math.signum(ax), 0, true, false);
        if (dark < 56) return shine >= 5 ? new Look(0, 0, false, true) : TOP;
        // All dark: the front of a terrace, or its rounded corner.
        if (light < 24) return new Look(0, -1, true, false);
        int x = Math.abs(ax) >= 1.6 ? (int) Math.signum(ax) : 0, z = Math.abs(az) >= 2.6 ? (int) Math.signum(az) : 0;
        if (x == 0 && z == 0) z = -1;
        return new Look(x, z, true, false);
    }

    private final Map<Integer, Integer> faces = new HashMap<>();
    /** The tile that shows the bare front of this kind of rock. */
    int face(int i) {
        return faces.computeIfAbsent(bright.getOrDefault(map.id[i], 0), b -> {
            Map<Integer, Integer> n = new java.util.TreeMap<>();
            for (int j = 0; j < map.kind.length; j++) {
                Look l = bright.getOrDefault(map.id[j], -1).equals(b) ? look(j) : null;
                if (l == null || !l.steep() || l.x() != 0 || l.z() != -1) continue;
                int own = 0;
                for (int c : map.picture(map.id[j])) if (earthy(c)) own++;
                if (own == 256) n.merge(map.id[j], 1, Integer::sum);
            }
            return n.isEmpty() ? map.id[i] : n.entrySet().stream().max(Map.Entry.comparingByValue()).get().getKey();
        });
    }
    /** The tile that lies on top of a piece of cliff: whatever the land above it is made of. */
    int cover(int i) {
        int own = first(i);
        Look l = look(i);
        if (l == null || !l.steep() || bare(own)) return own;
        // A single green patch in the middle of bare rock is a mistake: it takes what lies on the ledges around it.
        java.util.Map<Integer, Integer> stone = new java.util.TreeMap<>();
        int green = 0, bare = 0;
        for (int k = 0; k < 9; k++) {
            int j = map.index(i % map.width + k % 3 - 1, i / map.width + k / 3 - 1);
            if (k == 4 || j < 0) continue;
            Look o = look(j);
            if (o == null && !map.walkable(j % map.width, j / map.width)) continue;
            int c = o == null ? map.id[j] : first(j);
            if (Pixels.striped(map.picture(c))) continue;
            if (!bare(c)) green++; else { bare++; if (o != null) stone.merge(c, 1, Integer::sum); }
        }
        return bare <= green || stone.isEmpty() ? own : stone.entrySet().stream().max(java.util.Map.Entry.comparingByValue()).get().getKey();
    }
    private boolean bare(int tile) {
        int n = 0;
        for (int c : map.picture(tile)) if (earthy(c)) n++;
        return n >= 200;
    }
    private int first(int i) {
        Look l = look(i);
        if (l == null || !l.steep()) return map.id[i];
        int x = i % map.width, z = i / map.width;
        for (int k = 1; k <= 4; k++) for (int part = 0; part < 3; part++) {
            int a = x + (part == 2 ? 0 : l.x() * k), b = z + (part == 1 ? 0 : l.z() * k), j = map.index(a, b);
            if (j < 0 || j == i) continue;
            Look o = look(j);
            if (o != null && !o.steep() || map.walkable(a, b) && !map.isWarpCell(a, b) && map.kind[j] != GameMap.Kind.WATER && !Pixels.striped(map.picture(map.id[j]))) return map.id[j];
        }
        for (int k = 1; k < 6; k++) for (int q = 0; q < 4; q++) {
            int j = map.index(x + (q == 0 ? k : q == 1 ? -k : 0), z + (q == 2 ? -k : q == 3 ? k : 0));
            if (j >= 0 && look(j) != null && !look(j).steep()) return map.id[j];
        }
        return map.id[i];
    }
}

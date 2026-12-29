package hoenncraft.core;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Corrections made by looking at the numbered pictures. Each line is a name and what it should be:
 * flat, wall, stand, thin, round, box 10 (front 10 pixels high), arch, canopy 20 (an umbrella this high), tree, umbrella, rock, solid, ground.
 * For buildings: house 24 flat|sloping (front wall 24 pixels high; up to 6 it counts tiles), front (no roof to be
 * seen), flat, round, dome, steps 10 6 24 104 (a pyramid: depth and height
 * of a step, middle, half its width), low (not a building),
 * hall 0 -1 6 5 (all of it is one building: where it begins from this tile, width and depth),
 * part left top right bottom hidden box 10 free (indoors: these pixels, counted from the corner of this tile, are a thing of
 * their own, and this many rows at its foot are hidden by what stands in front of it; free if it stands a little away from the wall, whole if it reaches into cells that count as floor,
 * back if it runs all the way to the wall),
 * floor left top right bottom (an upper floor), mark front|top|slope left top right bottom (part of the picture).
 */
public final class Rules {
    private final Map<String, String[]> rules = new HashMap<>();
    private final Map<String, List<String[]>> buildings = new java.util.LinkedHashMap<>();

    public Rules(List<String> extra) {
        try (InputStream in = Rules.class.getResourceAsStream("/hoenncraft/shapes.txt")) {
            if (in != null) new BufferedReader(new InputStreamReader(in, StandardCharsets.UTF_8)).lines().forEach(this::add);
        } catch (IOException e) {
            throw new java.io.UncheckedIOException(e);
        }
        extra.forEach(this::add);
    }

    private void add(String line) {
        String[] words = line.replaceAll("#.*", "").trim().split("\\s+");
        if (words.length < 2) return;
        words[0] = words[0].toUpperCase(java.util.Locale.ROOT);
        if (words[0].startsWith("@") || List.of("house", "front", "mark", "floor", "dome", "steps").contains(words[1])) buildings.computeIfAbsent(words[0], k -> new java.util.ArrayList<>()).add(words);
        else rules.put(words[0], words);
    }
    private static int number(String[] rule, int otherwise) {
        try { return rule.length > 2 ? Integer.parseInt(rule[2]) : otherwise; } catch (NumberFormatException e) { return otherwise; }
    }

    /** A rock in the middle of a picture of the sea: the waves around it stay water. */
    private static void reef(Thing t) {
        int x0 = t.w / 4, x1 = t.w - x0, z0 = t.h / 4, z1 = t.h - z0;
        boolean[] sea = new boolean[t.w * t.h];
        java.util.ArrayDeque<Integer> todo = new java.util.ArrayDeque<>();
        for (int i = 0; i < sea.length; i++) {
            int x = i % t.w, y = i / t.w;
            if (x < x0 || x >= x1 || y < z0 || y >= z1) { sea[i] = true; todo.add(i); }
        }
        while (!todo.isEmpty()) {
            int i = todo.poll();
            for (int j : new int[] {i % t.w > 0 ? i - 1 : i, i % t.w < t.w - 1 ? i + 1 : i, Math.max(i - t.w, i % t.w), i + t.w < sea.length ? i + t.w : i})
                if (!sea[j] && (Pixels.isWet(t.px[j]) || Thing.light(t.px[j]) > 225)) { sea[j] = true; todo.add(j); }
        }
        for (int k = 0; k < t.tiles.length; k++) if (t.tiles[k] != null) t.tiles[k] = t.tiles[k].clone();
        for (int i = 0; i < sea.length; i++) if (sea[i]) {
            t.px[i] = 0;
            int[] tile = t.tiles[i / t.w / 16 * t.wide + i % t.w / 16];
            if (tile != null) tile[(i / t.w & 15) * 16 + (i % t.w & 15)] = 0;
        }
    }

    void apply(Thing t) {
        String[] r = rules.get(t.name);
        // Walls come in many lengths and corners, and are recognised by one tile at their foot, as are boats.
        for (int x = 0; r == null && t.deep > 1 && x < t.wide; x++) {
            int[] foot = t.raw[(t.deep - 1) * t.wide + x];
            List<String[]> known = foot == null ? null : buildings.get("@" + Thing.name(foot, 16));
            if (known != null && List.of("box", "stand", "thin").contains(known.get(0)[1])) r = known.get(0);
        }
        if (r != null) form(t, r);
    }
    private static void form(Thing t, String[] r) {
        switch (r[1]) {
            case "flat" -> t.form = Thing.Form.FLAT;
            case "wall" -> t.form = Thing.Form.WALL;
            case "round" -> t.form = Thing.Form.ROUND;
            case "reef" -> { t.form = Thing.Form.ROUND; reef(t); }
            case "thin" -> t.form = Thing.Form.THIN;
            case "stand" -> t.form = Thing.Form.STAND;
            case "arch" -> { t.form = Thing.Form.BOX; t.arch = true; t.measure(0, true, false); }
            case "canopy" -> { t.form = Thing.Form.BOX; t.canopy = true; t.front = Math.max(4, Math.min(t.h - 4, number(r, 20))); }
            case "box" -> { t.form = Thing.Form.BOX; t.front = Math.max(1, Math.min(t.h - 1, number(r, t.front))); }
            default -> { }
        }
    }
    /**
     * Rules for buildings go by the name of the whole picture, or by @ and the name of one tile in it. The second kind
     * also works where a building is partly hidden, and its positions count from the corner of that tile.
     */
    void correct(Building b) {
        for (Map.Entry<String, List<String[]>> e : buildings.entrySet()) {
            boolean tile = e.getKey().startsWith("@");
            int[] at = tile ? b.find(e.getKey().substring(1)) : e.getKey().equals(b.title) || e.getKey().equals(b.name) ? new int[2] : null;
            if (at != null) for (String[] r : e.getValue()) try {
                shape(b, r, at[0], at[1]);
            } catch (NumberFormatException | ArrayIndexOutOfBoundsException wrong) {
                // A typing mistake in the player's own file is simply left out.
            }
        }
    }
    private static void shape(Building b, String[] r, int x, int y) {
        switch (r[1]) {
            case "round" -> b.rounded = true;
            case "dome" -> b.rounded = b.dome = true;
            case "flat" -> { b.rounded = false; b.correct(b.wallHeight(), true); b.floors.clear(); }
            case "front" -> { b.rounded = false; b.correct(0, true); }
            case "steps" -> b.steps(Integer.parseInt(r[2]), Integer.parseInt(r[3]), x + Integer.parseInt(r[4]), Integer.parseInt(r[5]));
            case "house" -> {
                int high = Integer.parseInt(r[2]);
                b.rounded = false;
                b.correct(high <= 6 ? high * 16 : high, r.length > 3 ? r[3].equals("flat") : b.flat);
            }
            case "floor" -> b.addFloor(x + Integer.parseInt(r[2]), x + Integer.parseInt(r[4]), y + Integer.parseInt(r[3]), y + Integer.parseInt(r[5]));
            case "mark" -> b.mark(List.of("front", "top", "slope").indexOf(r[2]) + 1, x + Integer.parseInt(r[3]), y + Integer.parseInt(r[4]), x + Integer.parseInt(r[5]), y + Integer.parseInt(r[6]));
            default -> { }
        }
    }
    /** A building that is hard to find by itself: where its top left corner lies from this tile, and how wide and deep it is. */
    int[] hall(String tile) {
        List<String[]> r = buildings.get("@" + tile);
        if (r != null) for (String[] rule : r) if (rule[1].equals("hall") && rule.length >= 6) try {
            return new int[] {Integer.parseInt(rule[2]), Integer.parseInt(rule[3]), Integer.parseInt(rule[4]), Integer.parseInt(rule[5])};
        } catch (NumberFormatException wrong) { return null; }
        return null;
    }
    record Part(int left, int top, int right, int bottom, int hidden, String[] shape) {
        boolean whole() { return List.of(shape).contains("whole"); }
        boolean back() { return List.of(shape).contains("back"); }
        void apply(Thing t) {
            form(t, shape);
            t.free = List.of(shape).contains("free");
            t.reach = back() ? 400 : 24;
        }
    }
    private final Map<String, List<Part>> parts = new HashMap<>();
    List<Part> parts(String tile) {
        return parts.computeIfAbsent(tile, k -> {
            List<Part> all = new java.util.ArrayList<>();
            for (String[] r : buildings.getOrDefault("@" + k, List.of())) if (r[1].equals("part") && r.length >= 8) try {
                all.add(new Part(Integer.parseInt(r[2]), Integer.parseInt(r[3]), Integer.parseInt(r[4]), Integer.parseInt(r[5]), Integer.parseInt(r[6]), java.util.Arrays.copyOfRange(r, 6, r.length)));
            } catch (NumberFormatException wrong) {
                // A typing mistake in the player's own file is simply left out.
            }
            return all;
        });
    }
    /** Is there a rule for a building with this tile? */
    boolean isKnown(String tile) { return buildings.containsKey("@" + tile); }
    /** Flower beds and fountains are big enough to be taken for buildings. */
    boolean isLow(GameMap m, List<Integer> cells) {
        for (int i : cells) {
            List<String[]> r = buildings.get("@" + Thing.name(m.cutout(m.id[i]), 16));
            if (r != null && r.get(0)[1].equals("low")) return true;
        }
        return false;
    }
    /** Is this tile known to be a thing of its own? */
    boolean isThing(String tile) { String[] r = rules.get(tile); return r != null && r[1].equals("solid"); }
    boolean isUmbrella(String tile) { String[] r = rules.get(tile); return r != null && r[1].equals("umbrella"); }
    /** Just ground, although nobody walks there? */
    boolean isGround(String tile) { String[] r = rules.get(tile); return r != null && r[1].equals("ground"); }
    GameMap.Kind kind(String tile, GameMap.Kind guess) {
        String[] r = rules.get(tile);
        if (r == null) return guess;
        return switch (r[1]) {
            case "tree", "umbrella" -> GameMap.Kind.TREE;
            case "rock" -> GameMap.Kind.ROCK;
            case "solid", "ground" -> GameMap.Kind.SOLID;
            default -> guess;
        };
    }
}

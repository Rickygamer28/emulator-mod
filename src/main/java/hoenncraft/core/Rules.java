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
 * flat, wall, stand, round, box 10 (front 10 pixels high), arch, tree, rock, solid. For buildings: house 24 (front wall 24
 * pixels high; up to 6 it counts tiles), then flat or sloping for the roof, then left right top bottom of an upper
 * floor in the picture; front (no roof to be seen); round.
 */
public final class Rules {
    private final Map<String, String[]> rules = new HashMap<>();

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
        if (words.length >= 2) rules.put(words[0].toUpperCase(java.util.Locale.ROOT), words);
    }
    private static int number(String[] rule, int otherwise) {
        try { return rule.length > 2 ? Integer.parseInt(rule[2]) : otherwise; } catch (NumberFormatException e) { return otherwise; }
    }

    void apply(Thing t) {
        String[] r = rules.get(t.name);
        if (r == null) return;
        switch (r[1]) {
            case "flat" -> t.form = Thing.Form.FLAT;
            case "wall" -> t.form = Thing.Form.WALL;
            case "round" -> t.form = Thing.Form.ROUND;
            case "stand" -> t.form = Thing.Form.STAND;
            case "arch" -> { t.form = Thing.Form.BOX; t.arch = true; t.measure(0, true, false); }
            case "box" -> { t.form = Thing.Form.BOX; t.front = Math.max(1, Math.min(t.h - 1, number(r, t.front))); }
            default -> { }
        }
    }
    void correct(Building b) {
        String[] r = rules.get(b.title);
        if (r == null) return;
        switch (r[1]) {
            case "round" -> b.rounded = true;
            case "front" -> { b.rounded = false; b.correct(0, true); }
            case "house" -> {
                int high = number(r, b.wallHeight());
                b.rounded = false;
                b.correct(high <= 6 ? high * 16 : high, r.length > 3 ? r[3].equals("flat") : b.flat);
                if (r.length > 7) try {
                    b.addFloor(Integer.parseInt(r[4]), Integer.parseInt(r[5]), Integer.parseInt(r[6]), Integer.parseInt(r[7]));
                } catch (NumberFormatException e) {
                    // A typing mistake in the player's own file just means no extra floor.
                }
            }
            default -> { }
        }
    }
    GameMap.Kind kind(String tile, GameMap.Kind guess) {
        String[] r = rules.get(tile);
        if (r == null) return guess;
        return switch (r[1]) {
            case "tree" -> GameMap.Kind.TREE;
            case "rock" -> GameMap.Kind.ROCK;
            case "solid" -> GameMap.Kind.SOLID;
            default -> guess;
        };
    }
}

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
 * flat, wall, stand, round, box 10 (front 10 pixels high), house 2 (two rows of front wall), tree, rock, solid.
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
            case "box" -> { t.form = Thing.Form.BOX; t.front = Math.max(1, Math.min(t.h - 1, number(r, t.front))); }
            default -> { }
        }
    }
    int wallRows(String house, int guess) {
        String[] r = rules.get(house);
        return r != null && r[1].equals("house") ? number(r, guess) : guess;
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

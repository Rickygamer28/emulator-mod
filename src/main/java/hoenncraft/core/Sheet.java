package hoenncraft.core;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/** Draws numbered overview pictures of everything that was found, so that wrong guesses can be spotted and corrected. */
public final class Sheet {
    private static final int WIDTH = 1500, HEIGHT = 1500, ZOOM = 3;
    record Entry(int[] px, int w, int h, String title, String note, int line) { }

    static void write(Path folder, String name, List<Entry> entries) throws IOException {
        int[] page = blank();
        int x = 8, y = 8, tallest = 0, number = 1;
        for (Entry e : entries) {
            int w = Math.max(e.w * ZOOM, 6 * 12) + 14, h = e.h * ZOOM + 34;
            if (w > WIDTH - 16 || h > HEIGHT - 16) continue;
            if (x + w > WIDTH) { x = 8; y += tallest; tallest = 0; }
            if (y + h > HEIGHT) { save(folder, name, number++, page); page = blank(); x = 8; y = 8; tallest = 0; }
            text(page, x, y, e.title, 0xFF000000);
            for (int b = 0; b < e.h * ZOOM; b++) for (int a = 0; a < e.w * ZOOM; a++) {
                int c = e.px[b / ZOOM * e.w + a / ZOOM];
                page[(y + 13 + b) * WIDTH + x + a] = c == 0 ? ((a / 6 + b / 6) & 1) == 0 ? 0xFFFFD0F0 : 0xFFFFE8F8 : c | 0xFF000000;
            }
            if (e.line >= 0) for (int a = 0; a < e.w * ZOOM; a++) page[(y + 13 + Math.min(e.h - 1, e.line) * ZOOM) * WIDTH + x + a] = 0xFFFF0000;
            text(page, x, y + 16 + e.h * ZOOM, e.note, 0xFF0040C0);
            x += w;
            tallest = Math.max(tallest, h);
        }
        if (!entries.isEmpty()) save(folder, name, number, page);
    }

    private static int[] blank() { int[] p = new int[WIDTH * HEIGHT]; Arrays.fill(p, 0xFFFFFFFF); return p; }
    private static void save(Path folder, String name, int number, int[] page) throws IOException {
        Files.write(folder.resolve(name + "-" + number + ".png"), Art.png(page, WIDTH, HEIGHT));
    }

    // 3x5 letters, one row per octal digit
    private static final String LETTERS = "0123456789ABCDEFGHIJKLMNOPQRSTUVWXYZ";
    private static final int[] SHAPES = {075557, 026227, 071747, 071717, 055711, 074717, 074757, 071122, 075757, 075717,
        025755, 065656, 034443, 065556, 074647, 074644, 034553, 055755, 072227, 011152, 055655, 044447, 057755, 065555,
        025552, 065644, 025563, 065655, 034216, 072222, 055557, 055552, 055775, 055255, 055222, 071247};
    private static void text(int[] page, int x, int y, String s, int colour) {
        for (char ch : s.toUpperCase(java.util.Locale.ROOT).toCharArray()) {
            int i = LETTERS.indexOf(ch);
            if (i >= 0) for (int r = 0; r < 5; r++) for (int c = 0; c < 3; c++) {
                if ((SHAPES[i] >> (4 - r) * 3 >> 2 - c & 1) == 0) continue;
                for (int b = 0; b < 2; b++) for (int a = 0; a < 2; a++) {
                    int at = (y + r * 2 + b) * WIDTH + x + c * 2 + a;
                    if (at < page.length && x + c * 2 + a < WIDTH) page[at] = colour;
                }
            }
            x += 8;
        }
    }

    /** Writes all the overview pictures of a world. */
    public static void all(World world, Path folder) throws IOException {
        Files.createDirectories(folder);
        // Clear out the pages an older version drew here, and nothing else.
        try (java.util.stream.Stream<Path> old = Files.list(folder)) {
            for (Path p : old.filter(f -> f.getFileName().toString().matches("(objects|buildings|tiles|people)-\\d+\\.png")).toList()) Files.delete(p);
        }
        List<Thing> things = new ArrayList<>(world.finder.things.values());
        things.sort((a, b) -> b.uses != a.uses ? b.uses - a.uses : a.name.compareTo(b.name));
        List<Entry> entries = new ArrayList<>();
        for (Thing t : things)
            entries.add(new Entry(t.px, t.w, t.h, t.name, t.form.name().substring(0, 3) + " " + t.front + " X" + t.uses, t.form == Thing.Form.BOX ? bottom(t.px, t.w) - t.front : -1));
        write(folder, "objects", entries);
        entries.clear();
        for (House h : world.houses.values()) entries.add(new Entry(h.model.px, h.model.w, h.model.h, h.model.title, "WALL " + h.model.wallHeight(), h.model.eave < 0 ? -1 : h.model.eave + 1));
        write(folder, "buildings", entries);
        entries.clear();
        world.blockedTiles.forEach((name, tile) -> entries.add(new Entry(tile.picture(), 16, 16, name, tile.kind().name(), -1)));
        write(folder, "tiles", entries);
        entries.clear();
        for (int id = 0; id < 239; id++) {
            Figure f = world.book.complete ? Figure.of(world.book, id) : null;
            if (f != null) entries.add(new Entry(f.sides(), f.wide * 3, f.high, "P" + id, f.thing ? "THING" : f.parts.isEmpty() ? "SHAPE" : "BODY", -1));
        }
        write(folder, "people", entries);
    }
    /** Every object and building as a Blockbench project, to start a better model from. */
    public static void projects(World world, Path folder) throws IOException {
        Files.createDirectories(folder);
        for (String name : world.finder.projects.keySet()) save(folder, name, Custom.project(name, world.finder.projects.get(name)));
        for (House h : world.houses.values()) save(folder, h.model.title, Custom.project(h.model.title, h.pieces));
    }
    private static void save(Path folder, String name, String project) throws IOException {
        Path file = folder.resolve(name + ".bbmodel");
        if (!Files.exists(file) || Files.size(file) != project.length()) Files.writeString(file, project);
    }

    /**
     * Flat pictures of the maps as the game shows them, for comparing with what was built: the map, only the parts
     * drawn over the player, and one pixel per tile with its number, behaviour, height and whether it is blocked.
     */
    public static void maps(World world, Path folder) throws IOException {
        Files.createDirectories(folder);
        java.util.Set<Integer> layouts = new java.util.HashSet<>();
        for (GameMap m : world.maps) {
            if (!layouts.add(m.layout) || m.width * m.depth > 20000) continue;
            int w = m.width * 16;
            int[] flat = new int[w * m.depth * 16], over = new int[flat.length], cells = new int[m.width * m.depth];
            for (int i = 0; i < cells.length; i++) {
                int[] a = m.picture(m.id[i]), b = m.overhead(m.id[i]);
                for (int p = 0; p < 256; p++) {
                    int at = (i / m.width * 16 + (p >> 4)) * w + i % m.width * 16 + (p & 15);
                    flat[at] = a[p];
                    over[at] = b[p];
                }
                cells[i] = 0xFF000000 | (m.id[i] >> 8 | (m.blocked[i] ? 4 : 0) | m.elevation[i] << 4) << 16 | (m.id[i] & 255) << 8 | m.behaviour[i];
            }
            String name = m.group + "-" + m.num + "-" + m.type;
            Files.write(folder.resolve(name + ".png"), Art.png(flat, w, m.depth * 16));
            Files.write(folder.resolve(name + "-over.png"), Art.png(over, w, m.depth * 16));
            Files.write(folder.resolve(name + "-cells.png"), Art.png(cells, m.width, m.depth));
        }
    }
    private static int bottom(int[] px, int w) { for (int i = px.length - 1; i >= 0; i--) if (px[i] != 0) return i / w + 1; return 0; }
}

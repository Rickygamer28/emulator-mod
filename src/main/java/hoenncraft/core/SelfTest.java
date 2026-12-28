package hoenncraft.core;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.BitSet;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;

/**
 * Goes through the whole story on the player's own computer and writes down what does not work. The report consists of
 * numbers only (maps, places, commands), so it holds none of the game's texts or pictures and can be sent to anyone.
 */
public final class SelfTest {
    private final World world;
    private final Book book;
    private final Rom rom;
    private final StringBuilder report = new StringBuilder();
    private final Map<String, Integer> counts = new LinkedHashMap<>();
    private final Map<String, Set<String>> examples = new HashMap<>();
    /** Pokemon and items that some script or trainer uses, for the part that needs Cobblemon. */
    public final Set<Integer> species = new TreeSet<>(), items = new TreeSet<>();
    private final long time;
    private long end;

    private SelfTest(World world, long millis) { this.world = world; book = world.book; rom = book.rom; time = millis; }

    /** @param millis how long the longest part, playing through the story, may take */
    public static SelfTest run(World world, String version, long millis) {
        SelfTest t = new SelfTest(world, millis);
        long start = System.currentTimeMillis();
        t.line("HoennCraft " + version + " self-test. Numbers only: none of the game's texts or pictures are in here.");
        t.line("game " + world.book.rom.gameCode() + ", story " + (world.book.complete ? "yes" : "no") + ", maps " + world.maps.size() + ", " + world.summary());
        if (world.book.complete) {
            t.part("scripts", t::commands);
            t.part("each script by itself", t::alone);
            t.part("people", t::people);
            t.part("trainers", t::trainers);
            t.part("walking", t::walking);
            t.part("looks", t::looks);
            t.part("playing", t::play); // the part that matters most, so it has its own time
            t.part("every map by itself", t::everywhere);
        } else {
            t.part("walking", t::walking);
            t.part("looks", t::looks);
        }
        t.line("took " + (System.currentTimeMillis() - start) / 1000 + " s");
        return t;
    }
    public String text() { return report.toString(); }

    private void line(String s) { report.append(s).append('\n'); }
    private void part(String name, Runnable what) {
        counts.clear();
        examples.clear();
        line("");
        line("== " + name + " ==");
        try { what.run(); } catch (RuntimeException | StackOverflowError e) { line("STOPPED: " + trouble(e)); }
        counts.forEach((k, n) -> line(k + ": " + n + "  e.g. " + String.join("  ", examples.get(k))));
        if (counts.isEmpty()) line("nothing wrong");
    }
    private boolean mute;
    private void issue(String kind, String where) {
        if (mute) return;
        Set<String> e = examples.computeIfAbsent(kind, k -> new LinkedHashSet<>());
        if (e.contains(where)) return;
        counts.merge(kind, 1, Integer::sum);
        if (e.size() < 60) e.add(where);
    }
    private static String trouble(Throwable e) {
        StringBuilder s = new StringBuilder(e.getClass().getSimpleName());
        for (int i = 0; i < Math.min(3, e.getStackTrace().length); i++) s.append(' ').append(e.getStackTrace()[i].getFileName()).append(':').append(e.getStackTrace()[i].getLineNumber());
        return s.toString();
    }
    private static String at(GameMap m) { return m.group + "." + m.num; }
    private static String at(GameMap m, int x, int z) { return at(m) + "@" + x + "," + z; }

    // ---- every script there is ----

    private record Entry(int script, int person, GameMap map, String what) { }

    private List<Entry> entries() {
        List<Entry> out = new ArrayList<>();
        for (GameMap m : world.maps) {
            for (int when = 1; when < 8; when++) {
                int s = m.events.scripts[when];
                if (s < 0) continue;
                if (when == 2 || when == 4) for (int o = s; rom.u16(o) != 0 && o < s + 400; o += 8) out.add(new Entry(rom.ptr(o + 4), 0, m, at(m) + " map" + when));
                else out.add(new Entry(s, 0, m, at(m) + " map" + when));
            }
            for (Events.Person p : m.events.people) if (p.script() > 0 && p.figure() != 60) out.add(new Entry(p.script(), p.id(), m, at(m) + " p" + p.id()));
            for (Events.Trigger t : m.events.triggers) out.add(new Entry(t.script(), 0, m, at(m, t.x(), t.z())));
            for (Events.Sign s : m.events.signs) if (s.script() > 0) out.add(new Entry(s.script(), 0, m, at(m, s.x(), s.z()) + " sign"));
        }
        GameMap home = world.map(0, 9);
        out.add(new Entry(book.newGameScript(), 0, home, "new game"));
        for (int b = 0; b < 256; b++) if (book.furnitureScript(b) > 0) out.add(new Entry(book.furnitureScript(b), 0, home, "furniture" + b));
        return out;
    }

    /** Commands that only make noise, weather or other trimmings, and are left out on purpose. */
    private static final BitSet TRIMMINGS = new BitSet();
    static {
        for (int c : new int[] {0x00, 0x01, 0x0E, 0x23, 0x24, 0x2C, 0x2D, 0x30, 0x32, 0x33, 0x34, 0x35, 0x36, 0x37, 0x38, 0x64, 0x72, 0x73, 0x74, 0x75, 0x76, 0x81, 0x93, 0x94, 0x95, 0x99, 0x9A, 0x9D, 0x9E, 0xA3, 0xA4, 0xA5, 0xA8, 0xA9,
            0xAA, 0xAB, 0xAC, 0xAD, 0xAE, 0xAF, 0xB0, 0xC0, 0xC1, 0xC2, 0xC3, 0xC4, 0xC5, 0xC6, 0xC7, 0xC8, 0xC9, 0xCA, 0xCB, 0xCD, 0x5F, 0x77, 0x87, 0x88, 0x89, 0x8B, 0x8C, 0x8D, 0x8E, 0xE1, 0xD0, 0xD2, 0xD3, 0xD4, 0xD5, 0xD6}) TRIMMINGS.set(c);
    }

    /** Reads every script without running it. */
    private void commands() {
        Map<Integer, Set<String>> odd = new TreeMap<>(), calls = new TreeMap<>(), layouts = new TreeMap<>();
        Set<Integer> seen = new HashSet<>();
        int total = 0;
        Quiet stage = new Quiet();
        for (Entry e : entries()) {
            ArrayDeque<Integer> todo = new ArrayDeque<>(List.of(e.script));
            while (!todo.isEmpty()) {
                int o = todo.poll();
                while (o > 0 && rom.inside(o) && seen.add(o)) {
                    int op = rom.u8(o), size = 1;
                    total++;
                    if (op >= Script.SHAPE.length) { issue("unknown command", Integer.toHexString(op) + " in " + e.what); break; }
                    for (char c : Script.SHAPE[op].toCharArray()) size += c == 'b' ? 1 : c == 'h' ? 2 : 4;
                    if (op == 0x04 || op == 0x05) todo.add(rom.ptr(o + 1));
                    if (op == 0x06 || op == 0x07) todo.add(rom.ptr(o + 2));
                    if (op == 0x5C) {
                        int type = rom.u8(o + 1), texts = Script.texts(type);
                        if (type == 1 || type == 2 || type == 6 || type == 8) todo.add(rom.ptr(o + 6 + texts * 4 - 4));
                        if (type > 8) issue("special trainer battle", type + " in " + e.what);
                        size += texts * 4;
                    }
                    if (op == 0xA7) { int l = rom.u16(o + 1); layouts.computeIfAbsent(l, k -> new LinkedHashSet<>()).add(at(e.map) + "=" + world.variant(e.map, l).size()); }
                    else if (op == 0x25 || op == 0x26) {
                        int id = rom.u16(o + (op == 0x25 ? 1 : 3));
                        if (!stage.knowsSpecial(id)) calls.computeIfAbsent(id, k -> new LinkedHashSet<>()).add(e.what);
                    } else if (!TRIMMINGS.get(op) && !stage.knowsCommand(op, o)) odd.computeIfAbsent(op, k -> new LinkedHashSet<>()).add(e.what);
                    if (op == 0x79 && rom.u16(o + 1) < 0x4000) species.add(rom.u16(o + 1));
                    if (op == 0xB6) species.add(rom.u16(o + 1));
                    if ((op == 0x44 || op == 0x1A) && rom.u16(o + (op == 0x44 ? 1 : 3)) < Book.ITEM_COUNT && (op == 0x44 || rom.u16(o + 1) == 0x8000)) items.add(rom.u16(o + (op == 0x44 ? 1 : 3)));
                    if (op == 0x86) for (int g = rom.ptr(o + 1), n = 0; g > 0 && n < 40 && rom.u16(g) != 0; g += 2, n++) items.add(rom.u16(g));
                    if (op == 0x02 || op == 0x03 || op == 0x05 || op == 0x08) break;
                    o += size;
                }
            }
        }
        line(total + " commands read");
        odd.forEach((op, where) -> line("command " + Integer.toHexString(op) + " does nothing: " + some(where)));
        // Contests, the Battle Frontier, link play, television and trimmings: known, and not needed for the story.
        line("specials that do nothing: " + calls.keySet());
        layouts.forEach((id, where) -> line("other layout " + id + ": " + some(where)));
    }
    private static String some(Set<String> all) { List<String> l = new ArrayList<>(all); return l.size() + "  " + String.join("  ", l.subList(0, Math.min(8, l.size()))); }

    /** Runs every script on its own in a few different situations, to find those that crash or never end. */
    private void alone() {
        List<Entry> all = entries();
        for (int round = 1; round < 3; round++) {
            Story s = new Story();
            Quiet first = new Quiet();
            first.story = s;
            first.map = world.map(0, 9);
            new Script(world, s, first, book.newGameScript(), 0).runNow();
            if (round > 0) { s.flag(Story.HAS_POKEMON, true); s.flag(Story.HAS_DEX, true); }
            if (round == 2) { for (int b = 0; b < 8; b++) s.flag(Story.BADGES + b, true); s.flag(Story.SYSTEM + 4, true); for (int hm = Book.FIRST_HM; hm <= Book.LAST_HM; hm++) s.bag.put(hm, 1); s.money = 500000; }
            String before = s.save();
            for (Entry e : all) {
                if (e.script <= 0) { issue("no script", e.what); continue; }
                Quiet stage = new Quiet();
                stage.story = Story.load(before);
                stage.map = e.map;
                stage.story.place = e.map.key();
                stage.party = round == 0 ? 0 : 3;
                stage.fill();
                stage.where = e.what;
                run(stage, e.script, e.person, round % 2);
            }
        }
    }

    /** @param answer what to say to every question */
    /** What a conversation that changed nothing had looked at, and what it saw there. While all of that stays the same, it would change nothing again. */
    private record Dull(int[] seen, int[] values, boolean asked) { }
    private final Map<Object, Dull> dull = new HashMap<>();
    private static int value(Quiet p, int id) {
        if (id >= 0x30000) return p.story.money;
        if (id >= 0x20000) return p.story.bag.getOrDefault(id - 0x20000, 0);
        return id >= 0x10000 ? p.story.flags.get(id - 0x10000) ? 1 : 0 : p.story.vars.getOrDefault(id, 0);
    }
    /** Talks to somebody or reads a sign. @return true when that changed anything */
    private boolean talk(Quiet p, Object who, int script, int person, int answer) {
        List<Object> key = List.of(p.map.key(), who, answer, p.facing, p.party, p.laid.hashCode());
        Dull old = dull.get(key);
        if (old != null) {
            boolean same = true;
            for (int i = 0; i < old.seen.length && same; i++) same = value(p, old.seen[i]) == old.values[i];
            if (same) { p.asked = old.asked; return false; }
        }
        String before = p.essence();
        int at = p.positions();
        Set<Integer> looked = new TreeSet<>(List.of(0x30000));
        p.asked = false;
        p.looked = looked;
        p.story.watch = looked::add;
        try { run(p, script, person, answer); } finally { p.story.watch = null; p.looked = null; }
        talks++;
        if (p.gone != null || !p.essence().equals(before)) return true;
        if (at == p.positions()) {
            int[] seen = looked.stream().mapToInt(i -> i).toArray();
            dull.put(key, new Dull(seen, java.util.Arrays.stream(seen).map(i -> value(p, i)).toArray(), p.asked));
        }
        return false;
    }
    private int talks, visits;
    private boolean run(Quiet stage, int script, int person, int answer) {
        Door start = new Door(stage.map, stage.x, stage.z, false);
        stage.stirred = true;
        try {
            Script s = new Script(world, stage.story, stage, script, person);
            int asked = 0;
            for (int n = 0; n < 4000 && !s.ended(); n++) {
                s.tick();
                if (!s.waitsForAnswer()) continue;
                if (stage.battle) { stage.battle = false; s.resume(1); continue; }
                stage.asked = true;
                asked++;
                // First always the same answer, and when that leads in circles every answer in turn.
                int pick = asked < 12 ? answer : asked % Math.max(2, stage.answers + 1) - 1;
                s.resume(stage.answers > 0 ? Math.min(pick, stage.answers - 1) : Math.max(0, pick));
                if (asked > 200) break;
            }
            if (stage.crossed && stage.gone == null) stage.gone = stage.map.index(stage.x, stage.z) >= 0 ? new Door(stage.map, stage.x, stage.z, false) : start;
            stage.crossed = false;
            if (s.ended()) return true;
            issue("never ends", stage.where + " at " + Integer.toHexString(s.place()) + (asked > 200 ? " asking" : ""));
        } catch (RuntimeException | StackOverflowError e) {
            issue("crash " + trouble(e), stage.where);
        }
        return false;
    }

    // ---- people and trainers ----

    private void people() {
        int n = 0;
        Set<Integer> figures = new TreeSet<>();
        for (GameMap m : world.maps) for (Events.Person p : m.events.people) {
            n++;
            if (p.figure() < 240) figures.add(p.figure());
            if (m.index(p.x(), p.z()) < 0) { if (p.x() < -8 || p.z() < -8 || p.x() > m.width + 8 || p.z() > m.depth + 8) issue("far outside the map", at(m, p.x(), p.z()) + " f" + p.figure()); continue; }
            if (m.walkable(p.x(), p.z()) || m.isOpenWater(p.x(), p.z())) continue;
            boolean counter = false;
            for (int[] d : WAYS) counter |= m.behaviour(p.x() + d[0], p.z() + d[1]) == 128;
            if (!counter && p.figure() != 60) issue(p.figure() == 59 ? "ball inside something" : "person inside something", at(m, p.x(), p.z()) + " f" + p.figure());
        }
        int bodies = 0, shapes = 0;
        for (int id : figures) {
            Figure f = null;
            try { f = Figure.of(book, id); } catch (RuntimeException e) { issue("figure crash " + trouble(e), "f" + id); continue; }
            if (f == null) issue("figure missing", "f" + id);
            else if (!f.parts.isEmpty()) bodies++;
            else { shapes++; if (!f.thing) issue("not a body", "f" + id + " " + f.wide + "x" + f.high); }
        }
        line(n + " people, " + figures.size() + " figures: " + bodies + " bodies, " + shapes + " shapes");
    }

    private void trainers() {
        int n = 0;
        for (int id = 1; id < Book.TRAINER_COUNT; id++) {
            Book.Trainer t = book.trainer(id);
            if (t == null || t.team().isEmpty()) { issue("empty team", "" + id); continue; }
            n++;
            for (Book.Fighter f : t.team()) { species.add(f.species()); if (f.item() > 0) items.add(f.item()); if (book.dex(f.species()) <= 0 || book.dex(f.species()) > 386) issue("odd Pokemon", id + ":" + f.species()); }
        }
        for (GameMap m : world.maps) {
            Book.Habitat h = book.habitat(m.group, m.num);
            if (h != null) for (List<Book.Wild> l : List.of(h.land(), h.water(), h.rocks())) l.forEach(w -> species.add(w.species()));
        }
        line(n + " trainers");
    }

    // ---- walking ----

    private static final int[][] WAYS = {{0, 1}, {0, -1}, {-1, 0}, {1, 0}};

    private void walking() {
        // Places where the game only lets you come out: holes in the floor above, or doors that a script opens.
        int arrivals = 0;
        for (GameMap m : world.maps) {
            for (int z = 0; z < m.depth; z++) for (int x = 0; x < m.width; x++) {
                if (!m.walkable(x, z)) continue;
                int i = m.index(x, z);
                for (int[] d : new int[][] {{1, 0}, {0, 1}}) {
                    int j = m.index(x + d[0], z + d[1]);
                    if (j < 0 || !m.walkable(x + d[0], z + d[1])) continue;
                    boolean joined = m.elevation[i] == m.elevation[j] || m.elevation[i] == 0 || m.elevation[j] == 0 || m.elevation[i] == 15 || m.elevation[j] == 15;
                    int worst = 0;
                    for (int q = 0; q < 2; q++) {
                        int a = d[0] == 1 ? m.height(i, 1, q) : m.height(i, q, 1), b = d[0] == 1 ? m.height(j, 0, q) : m.height(j, q, 0), step = Math.abs(a - b);
                        if (m.under[i] >= 0) step = Math.min(step, Math.abs(m.under[i] - b));
                        if (m.under[j] >= 0) step = Math.min(step, Math.abs(m.under[j] - a));
                        worst = Math.max(worst, step);
                    }
                    if (joined && worst > 1) issue("step too high", at(m, x, z) + (d[0] == 1 ? "e" : "s") + worst + " " + m.elevation[i] + "/" + m.elevation[j]);
                }
                if (m.isWarpCell(x, z) || Behaviour.isLedge(m.behaviour[i])) continue;
                if (m.under[i] >= 0) continue;
                for (int q = 0; q < 4; q++) {
                    int top = World.GROUND + m.height(i, q >> 1, q & 1);
                    String[] c = world.column((m.worldX + x) * 2 + (q >> 1), (m.worldZ + z) * 2 + (q & 1));
                    if (c[top] == null && !m.isOpenWater(x, z)) issue("hole in the floor", at(m, x, z));
                    for (int y = top + 1; y <= top + 2; y++) if (c[y] != null && !soft(c[y])) { issue("something in the way", at(m, x, z) + " " + c[y].replaceAll("\\[.*|hoenncraft:", "")); break; }
                }
            }
            for (int w = 0; w < m.warps.length; w++) {
                GameMap.Warp warp = m.warps[w];
                if (warp.dynamic()) continue;
                GameMap to = world.map(warp.group(), warp.map());
                if (to == null) issue("door to nowhere", at(m, warp.x(), warp.z()));
                else if (m.index(warp.x(), warp.z()) >= 0 && !m.isWarpCell(warp.x(), warp.z()) && m.walkable(warp.x(), warp.z())) arrivals++;
            }
        }
        line("doors where you can only arrive, as in the game: " + arrivals);
    }
    private static boolean soft(String block) { return block.startsWith("hoenncraft:edge") && !block.contains("way=15") || block.startsWith("light") || block.startsWith("hoenncraft:slope") || block.startsWith("hoenncraft:over") || block.startsWith("hoenncraft:grass") || block.startsWith("hoenncraft:flat") || block.equals("water"); }

    /** Every room, cave, town and route, block by block. */
    private void looks() {
        Inspector eye = new Inspector(world, this::issue);
        int fine = 0;
        StringBuilder wrong = new StringBuilder();
        for (GameMap m : world.maps) try {
            if (eye.look(m)) fine++; else wrong.append(' ').append(at(m));
        } catch (RuntimeException e) { issue("crash " + trouble(e), at(m)); }
        line("maps looked at " + world.maps.size() + ", nothing to see on " + fine + ", something on:" + wrong);
        if (world.troubles() > 0) line("places that could not be built: " + world.troubles());
    }

    /**
     * Walks around on every map there is, whether the story has got there or not, with all badges and all the things
     * that open a way, and lists whom and what nobody can get to.
     */
    private void everywhere() {
        end = System.currentTimeMillis() + time / 2;
        mute = true;
        int maps = 0, cells = 0, reached = 0;
        List<String[]> found = new ArrayList<>();
        List<Object[]> apart = new ArrayList<>();
        try {
            for (GameMap m : world.maps) {
                if (System.currentTimeMillis() > end) break;
                maps++;
                BitSet been = new BitSet();
                Set<Integer> met = new HashSet<>();
                List<Door> starts = new ArrayList<>();
                for (GameMap.Warp w : m.warps) if (m.index(w.x(), w.z()) >= 0) starts.add(new Door(m, w.x(), w.z(), true));
                if (m.links.length > 0) for (int i = 0; i < m.kind.length; i++) if ((i % m.width == 0 || i % m.width == m.width - 1 || i < m.width || i >= m.kind.length - m.width) && World.passable(m, i)) starts.add(new Door(m, i % m.width, i / m.width, false));
                for (Door d : starts) if (!been.get(m.index(d.x, d.z))) free(m, m.index(d.x, d.z), been);
                int first = -1, away = 0;
                for (int i = 0; i < m.kind.length; i++) if (World.passable(m, i)) { cells++; if (been.get(i)) reached++; else { away++; if (first < 0) first = i; } }
                if (away > 0) apart.add(new Object[] {away, at(m, first % m.width, first / m.width) + " " + away});
                for (Events.Person p : m.events.people) if (p.script() > 0 && p.figure() != 60 && m.index(p.x(), p.z()) >= 0 && !beside(m, been, p.x(), p.z(), p.rangeX() + p.rangeZ() + 1)) found.add(new String[] {p.figure() == 59 ? "ball nobody can get to" : "person nobody can get to", at(m, p.x(), p.z()) + " p" + p.id() + " f" + p.figure()});
                for (Events.Sign g : m.events.signs) if (g.script() > 0 && m.index(g.x(), g.z()) >= 0 && !beside(m, been, g.x(), g.z(), 1)) found.add(new String[] {"sign nobody can get to", at(m, g.x(), g.z())});
                for (GameMap.Warp w : m.warps) if (m.index(w.x(), w.z()) >= 0 && m.isWarpCell(w.x(), w.z()) && !been.get(m.index(w.x(), w.z()))) found.add(new String[] {"door nobody can get to", at(m, w.x(), w.z())});
            }
        } finally { mute = false; }
        for (String[] f : found) issue(f[0], f[1]);
        line("maps " + maps + ", places to walk " + cells + ", within reach " + reached);
        apart.sort((a, b) -> (int) b[0] - (int) a[0]);
        line("closed off, biggest first: " + String.join("  ", apart.stream().limit(60).map(o -> (String) o[1]).toList()));
    }
    /** Everything around a place, over water and through what can be cut, pushed or smashed. */
    private static void free(GameMap m, int start, BitSet been) {
        ArrayDeque<Integer> todo = new ArrayDeque<>(List.of(start));
        while (!todo.isEmpty()) {
            int i = todo.poll();
            if (been.get(i)) continue;
            been.set(i);
            for (int k = 0; k < 4; k++) {
                int j = m.index(i % m.width + WAYS[k][0], i / m.width + WAYS[k][1]);
                if (j < 0 || been.get(j)) continue;
                if (m.isWarpCell(i % m.width, i / m.width) && World.passable(m, j) || m.isWarpCell(j % m.width, j / m.width) || World.crosses(m, i, m, j, k)) todo.add(j);
            }
        }
    }
    private static boolean beside(GameMap m, BitSet been, int x, int z, int far) {
        for (int dz = -far; dz <= far; dz++) for (int dx = -far; dx <= far; dx++) { int j = m.index(x + dx, z + dz); if (Math.abs(dx) + Math.abs(dz) <= far && j >= 0 && been.get(j)) return true; }
        // Across a counter.
        for (int[] d : WAYS) { int j = m.index(x + d[0] * 2, z + d[1] * 2); if (m.behaviour(x + d[0], z + d[1]) == 128 && j >= 0 && been.get(j)) return true; }
        return false;
    }

    // ---- playing the story ----

    private record Door(GameMap map, int x, int z, boolean through) { }

    /**
     * Plays by trying everything again and again: walk everywhere, talk to everybody, step on everything, win every
     * battle. That is not how a person plays, but whatever a person can reach, this finds, and where it gets stuck a
     * person would too.
     */
    private void play() {
        end = System.currentTimeMillis() + time;
        Quiet p = new Quiet();
        Story s = p.story = new Story();
        s.started = true;
        p.map = world.map(0, 9);
        new Script(world, s, p, book.newGameScript(), 0).runNow();
        GameMap truck = world.map(25, 40);
        if (truck != null && !truck.events.triggers.isEmpty()) new Script(world, s, p, truck.events.triggers.get(0).script(), 0).runNow();
        Set<Door> known = new LinkedHashSet<>();
        World.Cell from = s.door[0] >= 0 ? cell(world.entrance(s.door[0], s.door[1], s.door[2], s.door[3], s.door[4])) : null;
        if (from == null) from = cell(world.start());
        known.add(new Door(from.map(), from.x(), from.z(), true));
        Set<Object> facts = new HashSet<>();
        Map<Integer, BitSet> ever = new TreeMap<>();
        Map<String, String> blocked = new TreeMap<>();
        int idle = 0, round = 0, badges = 0;
        long began = System.currentTimeMillis();
        StringBuilder clocks = new StringBuilder();
        Map<String, Long> spent = new HashMap<>();
        for (; round < 400 && idle < 4 && System.currentTimeMillis() < end; round++) {
            int before = facts.size();
            blocked.clear();
            sent.clear();
            Set<Door> at = new HashSet<>();
            Map<Integer, BitSet> now = new HashMap<>();
            for (ArrayDeque<Door> todo = new ArrayDeque<>(known); !todo.isEmpty() && System.currentTimeMillis() < end; ) {
                Door d = todo.poll();
                BitSet been = now.computeIfAbsent(d.map.key(), k -> new BitSet());
                if (d.map.index(d.x, d.z) < 0 || !at.remove(d) && been.get(d.map.index(d.x, d.z))) continue;
                List<Door> out = new ArrayList<>();
                rush = null;
                long clock = System.nanoTime();
                visit(p, d, been, out, blocked, round);
                spent.merge(at(d.map), System.nanoTime() - clock, Long::sum);
                for (Door o : out) { if (known.add(o)) facts.add(o); todo.add(o); }
                // Whoever is sent somewhere by a script goes there right away; the rest of this place comes after that.
                if (rush != null) for (Door o : new Door[] {d, rush}) { at.add(o); todo.addFirst(o); }
                note(s, facts);
                ever.computeIfAbsent(d.map.key(), k -> new BitSet()).or(been);
            }
            clocks.append(' ').append((System.currentTimeMillis() - began) / 1000).append('s');
            for (var e : now.entrySet()) facts.add(e.getKey() + "#" + ever.getOrDefault(e.getKey(), e.getValue()).cardinality());
            if (s.badges() != badges || round == 0) { badges = s.badges(); line("round " + round + ": badges " + badgeList(s) + ", maps " + ever.size()); }
            idle = facts.size() == before ? idle + 1 : 0;
        }
        line("rounds " + round + (System.currentTimeMillis() >= end ? " (time was up)" : "") + ", badges " + badgeList(s) + ", champion " + (s.flag(Story.SYSTEM + 4) ? "yes" : "no") + ", maps seen " + ever.size() + " of " + world.maps.size());
        StringBuilder slow = new StringBuilder();
        spent.entrySet().stream().sorted((a, b) -> Long.compare(b.getValue(), a.getValue())).limit(12).forEach(e -> slow.append(' ').append(e.getKey()).append('=').append(e.getValue() / 100_000_000 / 10.0));
        line("clock at the end of each round:" + clocks + ", visits " + visits + ", talks " + talks + ", longest:" + slow);
        StringBuilder never = new StringBuilder();
        for (GameMap m : world.maps) if (!ever.containsKey(m.key())) never.append(' ').append(at(m));
        line("never seen:" + never);
        line("in the way at the end:");
        blocked.forEach((k, v) -> line("  " + k + " " + v));
        StringBuilder vars = new StringBuilder(), flags = new StringBuilder();
        s.vars.forEach((k, v) -> { if (k >= 0x4010 && k < 0x5000) vars.append(' ').append(Integer.toHexString(k)).append('=').append(v); });
        for (int f = s.flags.nextSetBit(0x20), last = -2, open = -1; ; f = s.flags.nextSetBit(f + 1)) {
            if (f == last + 1) { last = f; continue; }
            if (open >= 0) flags.append(' ').append(Integer.toHexString(open)).append(last > open ? "-" + Integer.toHexString(last) : "");
            if (f < 0) break;
            open = last = f;
        }
        line("vars" + vars);
        line("flags" + flags);
        line("bag " + s.bag.keySet() + " money " + s.money);
    }
    private static String badgeList(Story s) { StringBuilder b = new StringBuilder(); for (int i = 0; i < 8; i++) b.append(s.flag(Story.BADGES + i) ? (char) ('1' + i) : '-'); return b.toString(); }
    private World.Cell cell(World.Spot s) { return s == null ? null : world.cell((int) Math.floor(s.x()), (int) Math.floor(s.z())); }
    private static void note(Story s, Set<Object> facts) {
        s.flags.stream().forEach(f -> { if (f >= 0x20) facts.add(f); });
        s.vars.forEach((k, v) -> { if (k >= 0x4010 && k < 0x5000) facts.add((long) k << 20 | v); });
        for (int item : s.bag.keySet()) facts.add(-item);
    }

    private void enter(Quiet p, Door d) {
        Story s = p.story;
        s.place = d.map.key();
        s.forget();
        s.flag(Story.STRENGTH, false);
        p.map = d.map;
        p.x = d.x;
        p.z = d.z;
        p.laid.clear();
        p.moved.clear();
        p.folk.clear();
        p.stirred = true;
        p.gone = null;
        p.where = at(d.map) + " entering";
        for (int when : d.through ? new int[] {3, 1, 4, 5} : new int[] {3, 1, 5}) {
            int script = when == 4 ? d.map.events.due(4, s) : d.map.events.scripts[when];
            if (script > 0) try { new Script(world, s, p, script, 0).runNow(); } catch (RuntimeException e) { issue("crash " + trouble(e), p.where + " " + when); }
        }
        p.fill();
    }
    /** Scenes that start by themselves. @return false when the player is somewhere else now */
    private boolean scenes(Quiet p, List<Door> out) {
        for (int n = 0; ; n++) {
            if (left(p, out)) return false;
            int due = p.map.events.due(2, p.story);
            if (due <= 0) return true;
            String before = p.story.save();
            p.where = at(p.map) + " scene";
            boolean ended = run(p, due, 0, 0);
            if (left(p, out)) return false;
            if (!ended || n > 20 || p.story.save().equals(before)) { issue("a scene plays forever", at(p.map) + " at " + Integer.toHexString(due)); return true; }
        }
    }
    private Door rush;
    private final Set<Object> sent = new HashSet<>();
    /** Is this the first time today that this place sends the player there? */
    private boolean hurry(Door from, List<Door> out) {
        Door to = out.get(out.size() - 1);
        if (!sent.add(List.of(from, to))) return false;
        rush = to;
        return true;
    }
    private static boolean left(Quiet p, List<Door> out) {
        if (p.gone == null) return false;
        out.add(p.gone);
        return true;
    }

    /** One visit to a map: everything that can be reached from one door. */
    private void visit(Quiet p, Door d, BitSet been, List<Door> out, Map<String, String> blocked, int round) {
        Set<Object> tried = new HashSet<>();
        GameMap m = d.map;
        Map<Integer, List<Events.Sign>> signs = new HashMap<>();
        Map<Integer, List<Events.Trigger>> triggers = new HashMap<>();
        for (Events.Sign s : m.events.signs) if (s.script() > 0) signs.computeIfAbsent(m.index(s.x(), s.z()), i -> new ArrayList<>()).add(s);
        for (Events.Trigger t : m.events.triggers) triggers.computeIfAbsent(m.index(t.x(), t.z()), i -> new ArrayList<>()).add(t);
        byte[] ways = open.computeIfAbsent(m, SelfTest::ways);
        visits++;
        enter(p, d);
        for (int again = 0; again < 60 && System.currentTimeMillis() < end; again++) {
            if (!scenes(p, out)) {
                // Sent away. Whatever else is here may still be reached by coming back.
                if (hurry(d, out) || again >= 8 || out.size() > 200) return;
                enter(p, d);
                if (m.events.due(2, p.story) > 0) return;
            }
            boolean back = false;
            BitSet seen = new BitSet();
            ArrayDeque<Integer> queue = new ArrayDeque<>();
            for (int start : new int[] {m.index(d.x, d.z), m.index(p.x, p.z)}) if (start >= 0 && !seen.get(start)) { seen.set(start); queue.add(start); }
            walk:
            while (!queue.isEmpty()) {
                int i = queue.poll(), x = i % m.width, z = i / m.width;
                been.set(i);
                p.x = x;
                p.z = z;
                if (p.doorAt(i)) {
                    for (GameMap.Warp w : m.warps) if (w.x() == x && w.z() == z) {
                        World.Cell to = w.dynamic() ? p.story.door[0] < 0 ? null : cell(world.entrance(p.story.door[0], p.story.door[1], p.story.door[2], p.story.door[3], p.story.door[4]))
                            : cell(world.destination((m.worldX + x) * 2, (m.worldZ + z) * 2));
                        if (to != null) out.add(new Door(to.map(), to.x(), to.z(), true));
                    }
                    if (i != m.index(d.x, d.z)) continue;
                }
                if (m.divable(x, z) && p.canDive()) {
                    GameMap.Link to = m.under();
                    GameMap below = to == null ? null : world.map(to.group(), to.map());
                    if (below != null) out.add(new Door(below, x, z, true));
                    else if (p.story.dive != null) { World.Cell c = cell(world.entrance(p.story.dive[0], p.story.dive[1], p.story.dive[2], p.story.dive[3], p.story.dive[4])); if (c != null) out.add(new Door(c.map(), c.x(), c.z(), true)); }
                }
                if (p.story.footsteps == 7 && m.behaviour(x, z) == 210 && p.story.hole != null) {
                    GameMap below = world.map(p.story.hole[0], p.story.hole[1]);
                    if (below != null) out.add(new Door(below, x, z, true));
                }
                if (p.story.footsteps == 4 && m.behaviour(x, z) == 38 && !p.laid.containsKey(i)) {
                    p.story.var(0x4022, p.story.var(0x4022) + 1);
                    p.laid.put(i, 0x20E);
                    if (m.events.due(2, p.story) > 0) { if (!scenes(p, out)) return; back = true; break; }
                }
                for (int k = 0; k < 4; k++) {
                    p.facing = k;
                    int nx = x + WAYS[k][0], nz = z + WAYS[k][1], j = m.index(nx, nz);
                    if (j < 0) {
                        World.Cell next = world.cell((m.worldX + nx) * 2, (m.worldZ + nz) * 2);
                        if (next != null && next.map().outdoors == m.outdoors && p.passes(next.map(), next.x(), next.z(), false) && World.crosses(m, i, next.map(), next.map().index(next.x(), next.z()), k)) out.add(new Door(next.map(), next.x(), next.z(), false));
                        continue;
                    }
                    // Whoever is there, or behind the counter.
                    int far = p.behaviour(nx, nz) == 128 ? m.index(nx + WAYS[k][0], nz + WAYS[k][1]) : j;
                    Events.Person who = p.standing(far);
                    if (who != null) {
                        for (int k3 = 0; k3 < 3; k3++) {
                            // Another answer comes first in every round, or a boat would always sail to the same place.
                            int answer = (k3 + round) % 3;
                            Object key = "p" + who.id() + " " + answer;
                            if (!tried.add(key)) continue;
                            p.asked = false;
                            p.where = at(m) + " p" + who.id();
                            boolean news = who.script() > 0 && who.figure() != 60 && talk(p, who.id(), who.script(), who.id(), answer);
                            if (p.gone != null) { left(p, out); if (hurry(d, out)) return; enter(p, d); back = true; break walk; }
                            if (news) { tried.removeIf(o -> o instanceof String); tried.add(key); back = true; break walk; }
                            if (!p.asked) break;
                        }
                        p.x = x;
                        p.z = z;
                    }
                    for (Events.Sign s : signs.getOrDefault(j, List.of())) if (s.kind() == 0 || s.kind() == new int[] {2, 1, 4, 3}[k]) for (int answer = 0; answer < 2; answer++) {
                        Object key = "s" + nx + "," + nz + " " + answer;
                        if (!tried.add(key)) continue;
                        p.asked = false;
                        p.where = at(m, nx, nz) + " sign";
                        boolean news = talk(p, "s" + nx + "," + nz + "," + s.kind(), s.script(), 0, answer);
                        if (p.gone != null) { left(p, out); if (hurry(d, out)) return; enter(p, d); back = true; break walk; }
                        if (news) { tried.removeIf(o -> o instanceof String); tried.add(key); back = true; break walk; }
                        if (!p.asked) break;
                    }
                    if (seen.get(j)) continue;
                    if (p.standing(j) != null) { if (p.standing(j).figure() != 87 || !p.story.flag(Story.STRENGTH)) { if (round > 0) blocked.put(at(m, nx, nz), "person " + p.standing(j).id() + " f" + p.standing(j).figure()); continue; } }
                    int land = j;
                    int ledge = m.behaviour(nx, nz);
                    if (ledge >= 56 && ledge <= 63) {
                        // Down a ledge, but not back up.
                        boolean fits = switch (ledge) { case 56, 60, 62 -> k == 3; case 57, 61, 63 -> k == 2; case 58 -> k == 1; default -> k == 0; };
                        if (!fits) continue;
                        land = m.index(nx + WAYS[k][0], nz + WAYS[k][1]);
                        if (land < 0) { World.Cell next = world.cell((m.worldX + nx + WAYS[k][0]) * 2, (m.worldZ + nz + WAYS[k][1]) * 2); if (next != null) out.add(new Door(next.map(), next.x(), next.z(), false)); continue; }
                        if (seen.get(land) || !p.passes(m, land % m.width, land / m.width, true)) continue;
                    } else {
                        if (!p.passes(m, nx, nz, true)) { if (m.isOpenWater(nx, nz) && round > 0) blocked.putIfAbsent(at(m) + " water", "needs Surf"); continue; }
                        if (!p.laid.containsKey(j) && !p.laid.containsKey(i) && (ways[i] >> k & 1) == 0) continue;
                    }
                    Events.Trigger set = null;
                    for (Events.Trigger t : triggers.getOrDefault(land, List.of())) {
                        if (t.var() == 0) { p.x = t.x(); p.z = t.z(); try { new Script(world, p.story, p, t.script(), 0).runNow(); } catch (RuntimeException e) { issue("crash " + trouble(e), at(m, t.x(), t.z())); } }
                        else if (p.story.var(t.var()) == t.value()) { set = t; break; }
                    }
                    if (set != null) {
                        // A floor switch does something else every time the room has changed.
                        Object key = again > 40 ? List.of(land, set.var(), set.value()) : List.of(land, set.var(), set.value(), p.laid.hashCode());
                        if (!tried.add(key)) { if (round > 0) blocked.put(at(m, set.x(), set.z()), "trigger " + Integer.toHexString(set.var()) + "=" + set.value()); continue; }
                        p.x = set.x();
                        p.z = set.z();
                        p.where = at(m, set.x(), set.z());
                        String before = p.essence();
                        run(p, set.script(), 0, 0);
                        if (p.gone != null) { left(p, out); if (hurry(d, out)) return; enter(p, d); back = true; break walk; }
                        boolean stays = p.x == set.x() && p.z == set.z();
                        if (!p.essence().equals(before)) { back = true; break walk; }
                        if (!stays) { p.x = x; p.z = z; continue; }
                    }
                    seen.set(land);
                    queue.add(land);
                }
            }
            if (!back) return;
            if (p.map != m) return;
        }
    }

    private final Map<GameMap, byte[]> open = new HashMap<>();
    /** For every cell the ways that lead out of it, as long as nothing moves. */
    private static byte[] ways(GameMap m) {
        byte[] out = new byte[m.kind.length];
        for (int i = 0; i < out.length; i++) for (int k = 0; k < 4; k++) {
            int j = m.index(i % m.width + WAYS[k][0], i / m.width + WAYS[k][1]);
            if (j >= 0 && climb(m, i, j) <= 1 && World.crosses(m, i, m, j, k)) out[i] |= 1 << k;
        }
        return out;
    }
    /** How far up it is from one cell to the next, taking the better way where a bridge crosses. */
    private static int climb(GameMap m, int i, int j) {
        int a = m.ramp[i] == null ? m.height[i] : m.ramp[i][0], up = 99;
        int lowI = m.under[i] >= 0 ? m.under[i] : a, topI = m.ramp[i] == null ? m.height[i] : java.util.Arrays.stream(m.ramp[i]).max().orElse(0);
        int lowJ = m.under[j] >= 0 ? m.under[j] : m.ramp[j] == null ? m.height[j] : java.util.Arrays.stream(m.ramp[j]).min().orElse(0);
        for (int from : new int[] {lowI, topI}) for (int to : new int[] {lowJ, m.height[j]}) up = Math.min(up, to - from);
        return up;
    }

    // ---- a stage without a world ----

    /** Keeps track of where everybody would be, and lets every wish come true. */
    private final class Quiet implements Stage {
        Story story = new Story();
        GameMap map;
        int x, z, facing, party, answers;
        boolean asked, battle;
        String where = "";
        Door gone;
        /** Cell numbers to tiles, plus 0x400 when blocked. */
        final Map<Integer, Integer> laid = new HashMap<>();
        final Map<Integer, int[]> folk = new HashMap<>(), moved = new HashMap<>();
        private boolean skipped;

        boolean knowsCommand(int op, int at) {
            // These end up in the same place as commands nobody knows.
            try {
                skipped = false;
                mute = true;
                map = world.map(0, 9);
                new Script(world, new Story(), this, at, 0).one();
                return !skipped;
            } catch (RuntimeException e) { return true; } finally { mute = false; }
        }
        boolean knowsSpecial(int id) {
            skipped = false;
            map = world.map(0, 9);
            Story s = new Story();
            Script script = new Script(world, s, this, book.newGameScript(), 0);
            mute = true;
            try { new Specials(script, book, s, this).run(id); } catch (RuntimeException e) { return true; } finally { mute = false; }
            return !skipped;
        }
        @Override public void skipped(String kind, int number) { skipped = true; }

        void fill() { stirred = true; for (Events.Person p : map.events.people) if (!story.flag(p.flag()) && !folk.containsKey(p.id())) folk.put(p.id(), moved.getOrDefault(p.id(), new int[] {p.x(), p.z()}).clone()); }
        Events.Person standing(int cell) {
            if (cell < 0) return null;
            if (!busy.get(cell) && !stirred) return null;
            if (stirred) { stirred = false; busy.clear(); for (int[] at : folk.values()) { int i = map.index(at[0], at[1]); if (i >= 0) busy.set(i); } if (!busy.get(cell)) return null; }
            for (Events.Person p : map.events.people) { int[] at = folk.get(p.id()); if (at != null && map.index(at[0], at[1]) == cell && !(p.figure() == 60 && story.trees.getOrDefault(p.sight(), 0) == 0)) return p; }
            return null;
        }
        /** The cells with somebody on them; to be counted again after anybody may have moved. */
        private final BitSet busy = new BitSet();
        boolean stirred = true;
        Set<Integer> looked;
        int positions() { int h = 0; for (var e : folk.entrySet()) h += (e.getKey() * 31 + e.getValue()[0]) * 1009 + e.getValue()[1] * 7919; return h; }
        /** Everything a change of which could open up something new. */
        String essence() {
            StringBuilder b = new StringBuilder().append(story.flags.hashCode()).append(' ');
            story.vars.forEach((k, v) -> { if (k < 0x8000) b.append(k).append('=').append(v).append(','); });
            folk.keySet().stream().sorted().forEach(b::append);
            return b.append(story.bag.keySet()).append(laid.hashCode()).toString();
        }
        int behaviour(int a, int b) { return map.behaviour(a, b); }
        boolean doorAt(int i) { Integer now = laid.get(i); return now == null ? map.isWarpCell(i % map.width, i / map.width) : map.isWarpTile(now); }
        boolean canDive() { return story.flag(Story.BADGES + 6) && story.bag.containsKey(Book.LAST_HM); }
        boolean passes(GameMap m, int a, int b, boolean here) {
            int i = m.index(a, b);
            if (i < 0) return false;
            Integer now = here ? laid.get(i) : null;
            if (now != null) return now < 0x400;
            if (m.isOpenWater(a, b)) return story.flag(Story.BADGES + 4) && story.bag.containsKey(Book.FIRST_HM + 2);
            return m.walkable(a, b) || m.isWarpCell(a, b);
        }

        @Override public String playerName() { return "A"; }
        @Override public void say(String text) { }
        @Override public boolean read() { return true; }
        @Override public void closeText() { }
        @Override public void ask(String text, List<String> all, boolean canCancel) { answers = all.size(); battle = false; }
        @Override public void askName(String title) { answers = 0; battle = false; }
        @Override public void freeze(boolean on) { }
        @Override public void fade(boolean dark) { }
        @Override public void sound(int id, boolean fanfare) { }
        @Override public void cry(int species) { }
        private boolean elsewhere;
        @Override public void on(int key) { elsewhere = key >= 0 && key != map.key(); }
        @Override public void move(int person, int steps) {
            if (elsewhere && person != PLAYER) return;
            int[] at = person == PLAYER ? new int[] {x, z} : folk.get(person);
            if (at == null) { if (end > 0) issue("moves somebody who is not there", where + " #" + person); return; }
            if (steps < 0) { issue("moves without steps", where); return; }
            Events events = map.events;
            for (int n = 0; n < 1000; n++) {
                int s = events.step(steps + n);
                if (s >= 254) break;
                int d = -1, far = 1;
                if (s >= 4 && s < 8) d = s - 4; else if (s >= 8 && s < 12) d = s - 8; else if (s >= 12 && s < 16) { d = s - 12; far = 2; }
                else if (s >= 21 && s < 25) d = s - 21; else if (s >= 41 && s < 57) d = (s - 41) % 4; else if (s >= 0x3A && s < 0x3E) d = s - 0x3A; else if (s >= 0x42 && s < 0x46) d = s - 0x42;
                else if (s >= 0x8C && s < 0x94) { int k = (s - 0x8C) % 4; at[0] += k % 2 == 0 ? -1 : 1; at[1] += k < 2 ? -1 : 1; }
                else if (s == 57 || s > 0x63) issue("unknown step", Integer.toHexString(s) + " in " + where);
                if (d >= 0) { at[0] += WAYS[d][0] * far; at[1] += WAYS[d][1] * far; }
                // Boat trips move you from map to map without any door.
                if (person == PLAYER && map.index(at[0], at[1]) < 0) across(at);
            }
            if (person == PLAYER) { x = at[0]; z = at[1]; }
        }
        private void across(int[] at) {
            World.Cell next = SelfTest.this.world.beyond(map, at[0], at[1]);
            if (next == null || next.map() == map) return;
            map = next.map();
            at[0] = next.x();
            at[1] = next.z();
            story.place = map.key();
            story.forget();
            laid.clear();
            moved.clear();
            folk.clear();
            for (int when : new int[] {3, 1, 5}) if (map.events.scripts[when] > 0) try { new Script(SelfTest.this.world, story, this, map.events.scripts[when], 0).runNow(); } catch (RuntimeException e) { issue("crash " + trouble(e), at(map) + " crossing"); }
            fill();
            crossed = true;
        }
        boolean crossed;
        @Override public boolean moving(int person) { return false; }
        @Override public void face(int person, int direction) { }
        @Override public void facePlayer(int person) { }
        @Override public void show(int person, boolean visible) { }
        @Override public void add(int person) { if (elsewhere) return; for (Events.Person p : map.events.people) if (p.id() == person) folk.putIfAbsent(person, moved.getOrDefault(person, new int[] {p.x(), p.z()}).clone()); }
        @Override public void remove(int person) { if (!elsewhere) folk.remove(person); }
        @Override public void place(int person, int a, int b, boolean forGood) {
            if (person == PLAYER) { x = a; z = b; return; }
            if (forGood) moved.put(person, new int[] {a, b});
            if (folk.containsKey(person)) folk.put(person, new int[] {a, b});
        }
        @Override public void habit(int person, int movement) { }
        @Override public int flagOf(int person) { if (elsewhere) return 0; for (Events.Person p : map.events.people) if (p.id() == person) return p.flag(); return 0; }
        @Override public int playerX() { return x; }
        @Override public int playerZ() { return z; }
        @Override public int playerFacing() { return facing; }
        @Override public void warp(int group, int num, int door, int a, int b) {
            World.Cell to = cell(world.entrance(group, num, door, a, b));
            if (to == null) { issue("sent to nowhere", group + "." + num + " by " + where); return; }
            gone = new Door(to.map(), to.x(), to.z(), true);
        }
        @Override public void tile(int a, int b, int id, boolean solid) { int i = map.index(a, b); if (i < 0) issue("tile outside the map", where); else laid.put(i, id | (solid ? 0x400 : 0)); }
        @Override public int tileAt(int a, int b) { int i = map.index(a, b); return i < 0 ? 0 : laid.getOrDefault(i, map.tile(a, b)) & 0x3FF; }
        @Override public boolean give(int item, int count) { if (item <= 0 || item >= Book.ITEM_COUNT) { issue("gives an odd item", item + " " + where); return false; } items.add(item); story.bag.merge(item, count, (p, q) -> Math.min(99, p + q)); return true; }
        @Override public boolean take(int item, int count) {
            if (looked != null) looked.add(0x20000 | item);
            if (story.bag.getOrDefault(item, 0) < count) return false;
            story.bag.merge(item, -count, (p, q) -> p + q <= 0 ? null : p + q);
            return true;
        }
        @Override public boolean has(int item, int count) { if (looked != null) looked.add(0x20000 | item); return story.bag.getOrDefault(item, 0) >= Math.max(1, count); }
        @Override public void shop(List<Integer> goods) { answers = 0; battle = false; if (goods.isEmpty()) issue("empty shop", where); }
        @Override public int partySize() { return party; }
        @Override public int ableToFight() { return party; }
        @Override public void heal() { }
        @Override public int givePokemon(int s, int level, int item, boolean egg) { if (book.dex(s) <= 0) issue("gives an odd Pokemon", s + " " + where); else species.add(s); party = Math.max(3, Math.min(5, party + 1)); return 0; }
        @Override public int slotWithMove(int move) { for (int hm = Book.FIRST_HM; hm <= Book.LAST_HM; hm++) if (story.bag.containsKey(hm) && book.taughtBy(hm) == move) return 0; return 6; }
        @Override public int speciesAt(int slot) { return book.starter(0); }
        @Override public String nameAt(int slot) { return "B"; }
        @Override public void storage() { }
        @Override public void choosePokemon() { answers = Math.max(1, party); battle = false; }
        @Override public void trade(int slot, Book.Trade trade) { }
        @Override public void nickname(int slot, String name) { }
        @Override public void fight(Book.Trainer trainer) { battle = true; if (trainer == null || trainer.team().isEmpty()) issue("battle without a team", where); }
        @Override public void fightWild(int s, int level, int item) { battle = true; if (book.dex(s) <= 0) issue("odd wild Pokemon", s + " " + where); else species.add(s); }
        @Override public void whiteOut() { }
        @Override public long day() { return 3; }
        @Override public void log(String text) { if (text.startsWith("unknown command")) issue("unknown command", where); }
    }
}

package hoenncraft.core;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Looks at every map in the game together to find out which tiles belong to the same object. Two tiles that are always
 * found side by side are one object; two that are often seen apart are not; for the rest, the pictures decide.
 */
final class Finder {
    private final Map<Long, Integer> seen = new HashMap<>();
    private final Map<Long, Integer> pairs = new HashMap<>();
    private final Rules rules;
    /** Every different object in the game, by name. */
    final Map<String, Thing> things = new LinkedHashMap<>();
    /** Objects that could not be modelled and were left flat. */
    final List<String> failed = new ArrayList<>();
    private final Map<String, Map<Thing.Spot, Piece>> models = new HashMap<>();
    /** By name: what an object is made of. */
    final Map<String, Map<Thing.Spot, Piece>> projects = new java.util.TreeMap<>();

    private final Map<String, Map<Thing.Spot, Piece>> buildings = new HashMap<>();
    /** The model of a building, made once for all the places where it stands. */
    Map<Thing.Spot, Piece> raise(Building b, int over) {
        return buildings.computeIfAbsent(b.name + over + ' ' + b.eave + b.flat + b.openings(), k -> {
            try {
                return b.raise();
            } catch (RuntimeException e) {
                failed.add(b.name + " (" + e + ")");
                return Map.of();
            }
        });
    }

    Finder(List<GameMap> maps, Rules rules) {
        this.rules = rules;
        // Towns share many rooms, and one room copied sixteen times is still only one example.
        Set<Integer> layouts = new HashSet<>();
        for (GameMap m : maps) if (layouts.add(m.layout)) count(m);
        for (GameMap m : maps) m.sort(this);
        for (GameMap m : maps) { find(m); m.fillNiches(); m.corners(); m.escalators(); m.behind(); }
    }

    private static long pair(int a, int b, boolean down) { return ((long) a * 0x9E3779B1L ^ (long) b * 0x85EBCA6BL << 7) << 1 | (down ? 1 : 0); }

    private void count(GameMap m) {
        for (int z = 0; z < m.depth; z++) for (int x = 0; x < m.width; x++) {
            int a = m.tileKey(x, z);
            if (x + 1 < m.width) { add(a, 0); add(m.tileKey(x + 1, z), 1); pairs.merge(pair(a, m.tileKey(x + 1, z), false), 1, Integer::sum); }
            if (z + 1 < m.depth) { add(a, 2); add(m.tileKey(x, z + 1), 3); pairs.merge(pair(a, m.tileKey(x, z + 1), true), 1, Integer::sum); }
        }
    }
    private void add(int tile, int side) { seen.merge((long) tile << 2 | side, 1, Integer::sum); }

    /**
     * Do two neighbouring tiles belong to the same thing?
     * @param building parts of a building may also meet along a horizontal outline, such as the edge of its roof
     */
    /**
     * What the pixels on both sides of a cell border say about furniture: 1 one thing, 0 two things, -1 not clear.
     * Everything indoors has a dark outline, so a surface that carries on is one thing, and a line across ends it.
     */
    static int seam(int[] a, int[] b, boolean down) {
        int on = 0, inkA = 0, inkB = 0, drawnA = 0, drawnB = 0, a0 = 16, a1 = -1, b0 = 16, b1 = -1;
        for (int i = 0; i < 16; i++) {
            int p = down ? a[240 + i] : a[i * 16 + 15], q = down ? b[i] : b[i * 16];
            if (p != 0) { drawnA++; a0 = Math.min(a0, i); a1 = i; if (Pixels.isInk(p)) inkA++; }
            if (q != 0) { drawnB++; b0 = Math.min(b0, i); b1 = i; if (Pixels.isInk(q)) inkB++; }
            if (p != 0 && q != 0 && !Pixels.isInk(p) && !Pixels.isInk(q) && Pixels.close(p, q, 48)) on++;
        }
        if (drawnA < 2 || drawnB < 2) return -1;
        if (on >= 4) return 1;
        if (!down) return inkA >= drawnA * 0.8 && inkA >= 5 || inkB >= drawnB * 0.8 && inkB >= 5 ? 0 : -1;
        // Both edges carry on downwards, so it is as wide below as above.
        boolean same = Math.abs(a0 - b0) <= 1 && Math.abs(a1 - b1) <= 1, closedA = inkA >= drawnA * 0.8, closedB = inkB >= drawnB * 0.8;
        if (!closedA && !closedB && same) return 1;
        // One dark line lies between a top and its front, or between two shelves; two of them are two outlines.
        if (closedA && !closedB && drawnA >= 6) return same && Pixels.isInk(b[b0]) && Pixels.isInk(b[b1]) ? 1 : same ? -1 : 0;
        if (closedB && !closedA && same && drawnB >= 6) return 1;
        return closedA && !same && drawnA >= 6 ? 0 : -1;
    }

    boolean together(GameMap m, int[] a, int[] b, int ax, int az, boolean down, boolean building) {
        // Rocks in the water: whatever touches is one rock.
        if (!building && !m.inside() && (m.isLoneRock(ax, az) && m.isLoneRock(down ? ax : ax + 1, down ? az + 1 : az) || m.isAfloat(ax, az) && m.isAfloat(down ? ax : ax + 1, down ? az + 1 : az))) {
            int n = 0;
            for (int i = 0; i < 16; i++) if ((down ? a[240 + i] : a[i * 16 + 15]) != 0 && (down ? b[i] : b[i * 16]) != 0) n++;
            return n >= 3;
        }
        int both = 0, same = 0, line = 0;
        for (int i = 0; i < 16; i++) {
            int p = down ? a[240 + i] : a[i * 16 + 15], q = down ? b[i] : b[i * 16];
            if (p == 0 || q == 0) continue;
            both++;
            int dr = Math.abs((p >> 16 & 255) - (q >> 16 & 255)), dg = Math.abs((p >> 8 & 255) - (q >> 8 & 255)), db = Math.abs((p & 255) - (q & 255));
            boolean outline = (p >> 16 & 255) < 110 && (p >> 8 & 255) < 110 && (p & 255) < 130;
            if (dr + dg + db < 60) { if (outline) line++; else same++; }
        }
        if (both < 2) return false;
        // The part you can walk behind always belongs to what stands below it.
        if (down && !building && m.walkable(ax, az) && !m.walkable(ax, az + 1) && !m.stoodOn(ax, az)) return true;
        // What stands on the wall behind a counter is not part of the counter.
        if (down && !building && m.behindCounter(ax, az)) return false;
        if (m.inside() && !building) {
            int seam = seam(a, b, down);
            if (seam >= 0) return seam == 1;
        }
        // The foot of a desk or a shelf on the floor in front of it.
        if (down && !building && !m.walkable(ax, az) && m.stoodOn(ax, az + 1) && m.isFoot(ax, az + 1)) return true;
        // A chair in front of a desk is a thing of its own.
        if (down && !building && !m.walkable(ax, az) && m.stoodOn(ax, az + 1) && m.behaviour[m.index(ax, az)] != Behaviour.TELEVISION && !m.adopted[m.index(ax, az + 1)]) return false;
        int ka = m.tileKey(ax, az), kb = down ? m.tileKey(ax, az + 1) : m.tileKey(ax + 1, az);
        int n = pairs.getOrDefault(pair(ka, kb, down), 0), na = seen.getOrDefault((long) ka << 2 | (down ? 2 : 0), 1), nb = seen.getOrDefault((long) kb << 2 | (down ? 3 : 1), 1);
        double pa = (double) n / Math.max(1, na), pb = (double) n / Math.max(1, nb);
        if (n >= 3 && pa >= 0.9 && pb >= 0.9) return true;
        if (!building && n == 2 && pa == 1 && pb == 1 && both >= 12 && same + line >= both * 0.6) return true;
        // One narrow thing with its own outline on both sides that simply carries on.
        if (!building && down && line >= 2 && same >= 8 && edge(a, 240) < 12 && ink(a[240]) && ink(a[255]) && ink(b[0]) && ink(b[15])) return true;
        if (ka != kb && na >= 4 && nb >= 4 && pa < 0.35 && pb < 0.35) return false;
        // A bed or a desk in front of an inner wall: the wall ends in a dark line and carries on to the side.
        if (!building && down && m.inside() && edge(a, 240) >= 14 && ax + 1 < m.width && ax > 0
            && (m.tileKey(ax + 1, az) == ka || m.tileKey(ax - 1, az) == ka)) return false;
        if (building && down && line >= 9 && Math.min(pa, pb) >= 0.3) return true;
        // The dark line under a roof can also lie exactly between two tiles, and then only one side shows it.
        if (building && down && both >= 12 && Math.min(pa, pb) >= 0.3 && (edge(a, 240) >= 10 || edge(b, 0) >= 10)) return true;
        if (building && line < both * 0.6 && both >= 6 && alike(a, b)) return true;
        return same >= Math.max(3, both * 0.4);
    }

    private static boolean ink(int c) { return c != 0 && Pixels.isInk(c); }
    private static int edge(int[] px, int from) {
        int n = 0;
        for (int i = from; i < from + 16; i++) {
            int c = px[i];
            if (c != 0 && ((c >> 16 & 255) * 3 + (c >> 8 & 255) * 6 + (c & 255)) / 10 < 100) n++;
        }
        return n;
    }

    /** Mostly the same colours in both, as in two tiles of one roof. */
    private static boolean alike(int[] a, int[] b) { return shared(a, b) >= 0.7 && shared(b, a) >= 0.7; }
    static double shared(int[] a, int[] b) {
        Set<Integer> colours = new HashSet<>();
        for (int c : b) if (c != 0) colours.add(c);
        int n = 0, in = 0;
        for (int c : a) if (c != 0) { n++; if (colours.contains(c)) in++; }
        return n == 0 ? 0 : (double) in / n;
    }

    private void find(GameMap m) {
        int[][] raw = new int[m.width * m.depth][], content = new int[raw.length][];
        for (int i = 0; i < content.length; i++) {
            raw[i] = m.content(i % m.width, i / m.width);
            content[i] = raw[i] == null || Behaviour.isLow(m.behaviour[i]) || m.isWall(i % m.width, i / m.width) || m.walkable(i % m.width, i / m.width) && !m.stoodOn(i % m.width, i / m.width) ? raw[i] : m.clean(m.id[i], raw[i], i / m.width < 3);
            if (content[i] != null && Pixels.solid(content[i]) == 0) content[i] = null;
        }
        m.sweep(content);
        if (m.inside()) m.shown = content;
        feet = new int[content.length][];
        if (m.inside()) for (int i = m.width; i < content.length; i++) if (content[i] != null && content[i - m.width] != null) { part(content, i); if (feet[i] == null && m.walkable(i % m.width, i / m.width) && !m.walkable(i % m.width, i / m.width - 1)) pushed(content, i); }
        if (m.inside()) { m.shown = content.clone(); parts(m, content); }
        boolean[] done = new boolean[content.length];
        for (int s = 0; s < content.length; s++) {
            if (content[s] == null || done[s]) continue;
            List<Integer> cells = new ArrayList<>();
            ArrayDeque<Integer> queue = new ArrayDeque<>();
            queue.add(s);
            done[s] = true;
            while (!queue.isEmpty()) {
                int i = queue.poll(), x = i % m.width, z = i / m.width;
                cells.add(i);
                if (x + 1 < m.width) link(m, content, done, queue, i, i + 1, i, false);
                if (x > 0) link(m, content, done, queue, i - 1, i, i, false);
                if (z + 1 < m.depth) link(m, content, done, queue, i, i + m.width, i, true);
                if (z > 0) link(m, content, done, queue, i - m.width, i, i, true);
            }
            place(m, content, raw, cells);
        }
    }

    /** Things that the game draws into each other, such as the machine behind the counter and the counter itself, taken apart by a rule. */
    private void parts(GameMap m, int[][] content) {
        for (int s = 0; s < content.length; s++) for (Rules.Part part : rules.parts(m.tileName(m.id[s]))) {
            int x0 = s % m.width * 16 + part.left(), z0 = s / m.width * 16 + part.top(), x1 = x0 + part.right() - part.left(), z1 = z0 + part.bottom() - part.top();
            if (x0 < 0 || z0 < 0 || x1 > m.width * 16 || z1 + part.hidden() > m.depth * 16) continue;
            int[][] own = new int[content.length][];
            for (int z = z0; z < z1; z++) for (int x = x0; x < x1; x++) {
                int i = (z >> 4) * m.width + (x >> 4), p = (z & 15) * 16 + (x & 15);
                boolean onWall = m.isWall(i % m.width, i / m.width);
                if (content[i] == null && (onWall ? part.back() : part.whole())) {
                    // The foot of something, in a cell where the game lets you walk.
                    if (own[i] == null) { own[i] = new int[256]; if (!onWall) m.adopted[i] = true; }
                    own[i][p] = m.picture(m.id[i])[p];
                    continue;
                }
                if (content[i] == null || content[i][p] == 0) continue;
                if (own[i] == null) { own[i] = new int[256]; content[i] = content[i].clone(); }
                own[i][p] = content[i][p];
                content[i][p] = 0;
            }
            for (int i = 0; i < own.length; i++) if (own[i] != null && m.shown[i] == null) m.shown[i] = own[i].clone();
            // The lower end is hidden behind something else; it carries on down to the floor.
            for (int x = x0; x < x1; x++) {
                int z = z1 - 1, c = 0;
                while (z >= z0 && c == 0) { int[] px = own[(z >> 4) * m.width + (x >> 4)]; c = px == null ? 0 : px[(z & 15) * 16 + (x & 15)]; z--; }
                for (z++; z < z1 + part.hidden() && c != 0 && part.hidden() > 0; z++) {
                    int i = (z >> 4) * m.width + (x >> 4);
                    if (own[i] == null) own[i] = new int[256];
                    own[i][(z & 15) * 16 + (x & 15)] = c;
                }
            }
            List<Integer> cells = new ArrayList<>();
            for (int i = 0; i < own.length; i++) {
                if (own[i] != null) cells.add(i);
                if (own[i] != null && content[i] != null && Pixels.solid(content[i]) == 0) content[i] = null;
            }
            if (cells.isEmpty()) continue;
            this.part = part;
            place(m, own, own, cells);
            this.part = null;
        }
    }
    private Rules.Part part;

    /** The upper halves of cells where one thing ends and the next begins. */
    private int[][] feet;
    private void part(int[][] content, int i) {
        int[] px = content[i];
        int top = 0, gap = -1;
        for (int y = 0; y < 14 && gap < 0; y++) {
            int n = 0;
            for (int x = 0; x < 16; x++) if (px[y * 16 + x] != 0) n++;
            if (n >= 4) top++; else if (n == 0 && top > 0 && top == y) gap = y; else if (n == 0) return;
        }
        if (gap < 2) return;
        int below = 0;
        for (int p = gap * 16; p < 256; p++) if (px[p] != 0) below++;
        if (below < 24) return;
        feet[i] = px.clone();
        content[i] = px.clone();
        for (int p = 0; p < 256; p++) if (p < gap * 16) content[i][p] = 0; else feet[i][p] = 0;
    }

    /** A chair pushed under a desk: below the legs begins an outline of its own. */
    private void pushed(int[][] content, int i) {
        int[] px = content[i];
        for (int y = 2; y < 8; y++) for (int x = 0; x < 9; x++) {
            int run = 0, open = 0;
            while (x + run < 16 && ink(px[y * 16 + x + run])) run++;
            if (run < 7 || run > 14) { x += run; continue; }
            for (int k = x + 1; k < x + run - 1; k++) if (px[(y - 1) * 16 + k] == 0 || !ink(px[(y - 1) * 16 + k])) open++;
            int below = 0;
            for (int p = y * 16; p < 256; p++) if (px[p] != 0 && (p & 15) >= x && (p & 15) <= x + run + 1) below++;
            if (open < run - 3 || below < 60) return;
            int[] foot = px.clone(), own = px.clone();
            for (int p = 0; p < 256; p++) if (p >= y * 16 && (p & 15) >= x && (p & 15) <= x + run + 1) foot[p] = 0; else own[p] = 0;
            content[i] = own;
            feet[i] = foot;
            return;
        }
    }

    private void link(GameMap m, int[][] content, boolean[] done, ArrayDeque<Integer> queue, int a, int b, int from, boolean down) {
        int other = a == from ? b : a;
        boolean bedA = m.isBed(a % m.width, a / m.width), bedB = m.isBed(b % m.width, b / m.width);
        if (bedA != bedB) return;
        // A chair is a thing of its own, unless it is really the lower half of what stands behind it.
        boolean chair = m.isSeat(a % m.width, a / m.width) || m.isSeat(b % m.width, b / m.width);
        if (chair && (!down || content[a] == null || content[b] == null || seam(content[a], content[b], true) != 1 || !m.isSeat(b % m.width, b / m.width) || m.walkable(a % m.width, a / m.width))) return;
        if (content[other] == null || done[other] || !bedA && !together(m, content[a], content[b], a % m.width, a / m.width, down, false)) return;
        done[other] = true;
        queue.add(other);
    }

    /**
     * Floorboards often show in another shade beside furniture, which then still sticks to it. Whatever looks exactly
     * like the floor further along the same row goes, starting from the outside.
     */
    private static void unfloor(GameMap m, int[][] tiles, int wide, int row, int z) {
        int[] floor = m.floorOf(z);
        if (floor == null) return;
        int w = wide * 16;
        int[] px = new int[w * 16];
        for (int x = 0; x < wide; x++) if (tiles[row * wide + x] != null) for (int y = 0; y < 16; y++) System.arraycopy(tiles[row * wide + x], y * 16, px, y * w + x * 16, 16);
        boolean[] gone = new boolean[px.length];
        ArrayDeque<Integer> todo = new ArrayDeque<>();
        for (int y = 0; y < 16; y++) for (int x : new int[] {0, w - 1}) todo.add(y * w + x);
        for (int x = 0; x < w; x++) { todo.add(x); todo.add(15 * w + x); }
        for (int i = 0; i < px.length; i++) if (px[i] == 0) todo.add(i);
        while (!todo.isEmpty()) {
            int i = todo.poll(), x = i % w, y = i / w;
            if (gone[i] || px[i] != 0 && px[i] != floor[y * 16 + (x & 15)]) continue;
            gone[i] = true;
            if (x > 0) todo.add(i - 1);
            if (x < w - 1) todo.add(i + 1);
            if (y > 0) todo.add(i - w);
            if (y < 15) todo.add(i + w);
        }
        // A dark line between the boards has the colour of outlines. It only goes where the boards beside it go.
        int count = 0;
        for (int i = 0; i < px.length; i++) if (gone[i] && px[i] != 0 && !Pixels.isInk(px[i])) count++;
        if (count < 6) return;
        for (int i = 0; i < px.length; i++) {
            if (!gone[i] || px[i] == 0) continue;
            int up = i - w, low = i + w;
            boolean line = Pixels.isInk(px[i]);
            if (line && !(up < 0 || clear(px, gone, up)) || line && low < px.length && !clear(px, gone, low)) continue;
            int x = i % w;
            int[] t = tiles[row * wide + (x >> 4)];
            if (t == null) continue;
            tiles[row * wide + (x >> 4)] = t = t.clone();
            t[i / w * 16 + (x & 15)] = 0;
        }
    }
    private static boolean clear(int[] px, boolean[] gone, int i) { return px[i] == 0 || gone[i] && !Pixels.isInk(px[i]); }

    private void place(GameMap m, int[][] content, int[][] raw, List<Integer> cells) {
        int x0 = 9999, z0 = 9999, x1 = 0, z1 = 0;
        boolean onlyWall = true, onlyAbove = true, tall = false, low = false, sign = false, set = false, wet = true, afloat = true;
        for (int i : cells) {
            int x = i % m.width, z = i / m.width, b = m.behaviour[i];
            x0 = Math.min(x0, x); z0 = Math.min(z0, z); x1 = Math.max(x1, x); z1 = Math.max(z1, z);
            onlyWall &= m.isWall(x, z);
            wet &= m.isLoneRock(x, z);
            afloat &= m.isAfloat(x, z);
            onlyAbove &= m.walkable(x, z);
            tall |= Behaviour.isTall(b);
            low |= Behaviour.isLow(b) || m.middle[i];
            set |= b == Behaviour.TELEVISION;
            sign |= !m.inside() && m.text[i] != null;
        }
        if (onlyWall && z0 >= 3) return;
        if (onlyAbove) {
            // Chairs and cushions: small, and complete by themselves. Rugs and patterns on the floor are bigger.
            for (int i : cells) if (!m.stoodOn(i % m.width, i / m.width)) return;
            if (cells.size() > 2 || x1 > x0) return;
        }
        boolean foot = false;
        for (int i : cells) foot |= i / m.width == z1 && i + m.width < feet.length && feet[i + m.width] != null;
        int wide = x1 - x0 + 1, deep = z1 - z0 + (foot ? 2 : 1);
        int[][] tiles = new int[wide * deep][], whole = new int[tiles.length][];
        for (int i : cells) {
            tiles[(i / m.width - z0) * wide + i % m.width - x0] = content[i];
            whole[(i / m.width - z0) * wide + i % m.width - x0] = raw[i] == null ? content[i] : m.isWetCell(i % m.width, i / m.width) && !m.stony[i] ? m.cutout(m.id[i]) : raw[i];
            if (foot && i / m.width == z1) whole[(deep - 1) * wide + i % m.width - x0] = tiles[(deep - 1) * wide + i % m.width - x0] = feet[i + m.width];
        }
        if (m.inside()) for (int z = Math.max(z0, 1); z <= z0 + deep - 1; z++) if (!m.isWall(x0, z) && !m.isWall(x1, z)) unfloor(m, tiles, wide, z - z0, z);
        if (m.inside() && onlyAbove) {
            // Nothing but floor in another shade.
            int left = 0;
            for (int[] t : tiles) if (t != null) left += Pixels.solid(t) - Pixels.ink(t);
            if (left < 24) return;
        }
        int wall = 0;
        while (m.isWall(x0, z0 + wall) || m.isWall(x1, z0 + wall)) wall++;
        Thing t = new Thing(wide, deep, tiles, whole);
        t.indoors = m.inside();
        String key = t.name + "/" + wall;
        Thing known = things.get(t.name);
        if (known != null) known.uses++; else { things.put(t.name, t); t.uses = 1; }
        Map<Thing.Spot, Piece> model = models.get(key);
        if (model == null) {
            try {
                t.measure(wall * 16, tall || t.isUpright(), low);
                if (wall == 0 && !tall) {
                    // With some floor left around it an object can look lower, but never higher than it is.
                    Thing before = new Thing(wide, deep, whole);
                    before.measure(0, before.isUpright(), low);
                    t.front = Math.min(t.front, before.front);
                }
                if (onlyAbove) t.front = Math.min(t.front, 7);
                if (sign && cells.size() <= 2) t.form = Thing.Form.THIN;
                else if (afloat && wide > 1 && deep > 1 || t.isBigTree() || !set && t.isBoulder(m.inside(), wet) || !tall && !set && wall == 0 && t.isSlim() && t.columnsSlim()) t.form = Thing.Form.STAND;
                else if (!tall && !low && !set && wall == 0 && t.isRound()) t.form = Thing.Form.ROUND;
                int standing = !low && (m.inside() || m.underground()) ? t.innerWall() : 0;
                if (set) { t.single = true; t.front = Math.max(t.front, t.last() - t.first() - 9); }
                if (standing > 0) { t.form = Thing.Form.BOX; t.front = standing; }
                if (m.inside() && cells.size() == 1 && !onlyWall && t.form == Thing.Form.BOX && t.isRailing()) t.form = Thing.Form.THIN;
                if (m.inside() && cells.size() == 1 && !onlyWall && (t.form == Thing.Form.BOX || t.form == Thing.Form.ROUND)) {
                    // Chairs that you cannot walk onto are still chairs.
                    t.bare();
                    if (t.isChair()) t.form = Thing.Form.SEAT;
                }
                if (onlyAbove && cells.size() == 1 && (t.chair() != 0 || m.isSeat(x0, z0))) t.form = Thing.Form.SEAT;
                t.boat = afloat && wide > 1 && deep > 1;
                t.mound = wet && !t.boat && t.isBoulder(false, true);
                if (part != null) part.apply(t); else rules.apply(t);
                model = t.pieces();
            } catch (RuntimeException e) {
                // One odd object must never keep the whole game from loading.
                t.form = Thing.Form.FLAT;
                model = Map.of();
                failed.add(t.name + ": " + e);
            }
            if (known != null) { known.form = t.form; known.front = t.front; }
            models.put(key, model);
            if (!model.isEmpty()) projects.putIfAbsent(t.name, model);
        }
        if (wall > 0 && t.form != Thing.Form.FLAT) for (int i : cells) if (m.wallRow(i % m.width, i / m.width) == 1) m.niche[i] = true;
        for (int i : cells) { m.thing[i] = known != null ? known : t; if (m.walkable(i % m.width, i / m.width) && (m.adopted[i] || m.stoodOn(i % m.width, i / m.width))) m.raised[i] = true; }
        int ox = x0, oz = z0;
        Map<Thing.Spot, Piece> complete = model;
        model.forEach((spot, piece) -> {
            int i = m.index(ox + spot.x(), oz + spot.z());
            if (i >= 0) m.pieces.computeIfAbsent(i, k -> new ArrayList<>()).add(new GameMap.Placed(spot.level(), piece, t.name, spot, complete));
        });
    }
}

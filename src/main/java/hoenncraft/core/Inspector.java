package hoenncraft.core;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.BitSet;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Looks at every map, inside and out, block by block, for what somebody walking there would notice: holes in the
 * walls, things that float or were left flat, invisible walls in the wrong place, doors that end in a wall. It only
 * tells where something is and never what it shows.
 */
final class Inspector {
    interface Notes { void issue(String kind, String where); }

    private final World world;
    private final Notes notes;
    private GameMap m;
    Inspector(World world, Notes notes) { this.world = world; this.notes = notes; }

    private boolean found;
    private void issue(String kind, String where) { found = true; notes.issue(kind, where); }
    private String at(int x, int z) { return m.group + "." + m.num + "@" + x + "," + z; }
    private String at(int i) { return at(i % m.width, i / m.width); }

    /** @return true when nothing was found on this map */
    boolean look(GameMap map) {
        m = map;
        found = false;
        load();
        if (m.inside() || m.cave()) holes();
        dark();
        stands();
        walls();
        reach();
        things();
        scenery();
        houses();
        black();
        doors();
        people();
        if (world.book.habitat(m.group, m.num) instanceof Book.Habitat h) habitat(h);
        return !found;
    }

    // ---- the blocks of the map and a little around it ----

    private static final int EDGE = 4;
    private String[][] columns;
    private int wide, deep;
    private void load() {
        wide = m.width * 2 + EDGE * 2;
        deep = m.depth * 2 + EDGE * 2;
        columns = new String[wide * deep][];
        for (int z = 0; z < deep; z++) for (int x = 0; x < wide; x++) columns[z * wide + x] = world.column(m.worldX * 2 + x - EDGE, m.worldZ * 2 + z - EDGE);
    }
    /** The column at a block of the map, counted from its corner. */
    private String[] column(int x, int z) { return x < -EDGE || z < -EDGE || x >= wide - EDGE || z >= deep - EDGE ? null : columns[(z + EDGE) * wide + x + EDGE]; }
    private static boolean closed(String b) { return b != null && b.startsWith("hoenncraft:edge[way=15"); }
    private static boolean wet(String b) { return b != null && (b.equals("water") || b.equals("seagrass") || b.contains("waterlogged=true")); }
    /** Can you see through this block? Parts of objects count as see-through, since they rarely fill their block. */
    private static boolean clear(String b) {
        return b == null || b.startsWith("light") || b.startsWith("hoenncraft:edge") || b.startsWith("hoenncraft:over") || b.startsWith("hoenncraft:object") || b.startsWith("hoenncraft:ledge")
            || b.startsWith("hoenncraft:slope") || b.startsWith("hoenncraft:flat") || b.startsWith("hoenncraft:grass") || b.startsWith("hoenncraft:building") || wet(b);
    }
    /** Can somebody be inside this block, coming from or going to side k? Any side with k below 0. */
    private static boolean free(String[] c, int y, int k) {
        String b = c[y];
        if (b == null) return true;
        if ((b.startsWith("hoenncraft:flat") || b.startsWith("hoenncraft:over")) && y + 1 < c.length && (closed(c[y + 1]) || c[y + 1] != null && c[y + 1].startsWith("hoenncraft:object"))) return false;
        if (b.startsWith("hoenncraft:edge")) {
            int way = Integer.parseInt(b.substring(b.indexOf("way=") + 4).replaceAll("\\D.*", ""));
            return way != 15 && (k < 0 || (way >> k & 1) == 0);
        }
        return b.startsWith("light") || b.startsWith("hoenncraft:slope") || b.startsWith("hoenncraft:over") || b.startsWith("hoenncraft:grass") || b.startsWith("hoenncraft:flat") || b.startsWith("hoenncraft:ledge") || wet(b);
    }

    // ---- rooms and caves are closed ----

    /** Follows the air from where you can stand. Wherever it gets out of the room, you see the sky or nothing at all. */
    private void holes() {
        int low = World.FLOOR + 1, high = World.HEIGHT - 1;
        BitSet seen = new BitSet();
        ArrayDeque<Integer> todo = new ArrayDeque<>();
        for (int i = 0; i < m.kind.length; i++) if (World.passable(m, i)) {
            int y = World.GROUND + m.height[i] + 2, p = ((i / m.width * 2 + EDGE) * wide + i % m.width * 2 + EDGE) * World.HEIGHT + y;
            if (clear(columns[p / World.HEIGHT][y]) && !seen.get(p)) { seen.set(p); todo.add(p); }
        }
        // Where the way out shows daylight on purpose.
        boolean[] daylight = new boolean[wide * deep];
        for (int z = 0; z < deep; z++) for (int x = 0; x < wide; x++) {
            int cx = Math.floorDiv(x - EDGE, 2), cz = Math.floorDiv(z - EDGE, 2);
            boolean way = m.inside() ? m.isExit(cx, cz) : m.index(cx, cz) < 0 && m.isWarpCell(cx, cz - 1);
            if (way) daylight[z * wide + x] = true;
        }
        Set<String> told = new HashSet<>();
        while (!todo.isEmpty()) {
            int p = todo.poll(), y = p % World.HEIGHT, at = p / World.HEIGHT, x = at % wide, z = at / wide;
            if (daylight[at]) continue;
            int cx = Math.floorDiv(x - EDGE, 2), cz = Math.floorDiv(z - EDGE, 2);
            if (x == 0 || z == 0 || x == wide - 1 || z == deep - 1 || y <= low || y >= high || empty(columns[at])) {
                if (told.size() < 3 && told.add(cx + "," + cz)) issue("hole in a wall or ceiling", at(cx, cz));
                continue;
            }
            for (int k = 0; k < 6; k++) {
                int nx = x + (k == 0 ? 1 : k == 1 ? -1 : 0), nz = z + (k == 2 ? 1 : k == 3 ? -1 : 0), ny = y + (k == 4 ? 1 : k == 5 ? -1 : 0), q = (nz * wide + nx) * World.HEIGHT + ny;
                if (seen.get(q) || !clear(columns[nz * wide + nx][ny])) continue;
                seen.set(q);
                todo.add(q);
            }
        }
    }
    private static boolean empty(String[] c) { for (int y = World.GROUND - 2; y < World.GROUND + 20; y++) if (!clear(c[y])) return false; return true; }

    /** Rooms and caves are lit by hidden lights. */
    private void dark() {
        if (!m.inside() && !m.cave()) return;
        for (int i = 0; i < m.kind.length; i++) {
            if (!World.passable(m, i) || m.blocked[i]) continue;
            boolean lit = false;
            int x = i % m.width * 2, z = i / m.width * 2;
            for (int dz = -8; dz <= 8 && !lit; dz += 2) for (int dx = -8; dx <= 8 && !lit; dx += 2) {
                String[] c = column(x + dx, z + dz);
                if (c != null) for (int y = World.GROUND; y < World.GROUND + 36 && !lit; y++) lit = c[y] != null && c[y].startsWith("light");
            }
            if (!lit) issue("dark place", at(i));
        }
    }

    // ---- standing and walking ----

    /** There has to be ground under every cell where you can walk, right where people are put. */
    private void stands() {
        for (int i = 0; i < m.kind.length; i++) {
            int x = i % m.width, z = i / m.width;
            if (!m.walkable(x, z) || m.kind[i] == GameMap.Kind.WATER || m.kind[i] == GameMap.Kind.LEDGE || m.isWarpCell(x, z)) continue;
            double y = world.spot(m, x, z).y(), best = 9;
            for (int q = 0; q < 4; q++) {
                String[] c = column(x * 2 + (q & 1), z * 2 + (q >> 1));
                int top = Math.min(World.HEIGHT - 1, (int) Math.ceil(y) + 1);
                while (top > 0 && free(c, top, -1)) top--;
                double off = top + 1 - y;
                if (Math.abs(off) < Math.abs(best)) best = off;
                String floor = c[World.GROUND + m.height(i, q & 1, q >> 1)];
                if (floor != null && (floor.equals("smooth_stone") || floor.equals("grass_block") || floor.equals("stone"))) issue("ground without a picture", at(i));
            }
            if (Math.abs(best) > 1.1) issue(best > 0 ? "standing inside the ground" : "standing in the air", at(i) + " " + Math.round(best));
        }
    }

    private static final int[][] WAYS = {{0, 1}, {0, -1}, {-1, 0}, {1, 0}};
    /** Every step you can take must be one that the game allows, and the other way round. */
    private void walls() {
        for (int i = 0; i < m.kind.length; i++) {
            if (!World.passable(m, i)) continue;
            int x = i % m.width, z = i / m.width;
            boolean ledge = m.kind[i] == GameMap.Kind.LEDGE, sea = m.isOpenWater(x, z);
            for (int k = 0; k < 4; k++) {
                World.Cell o = world.cell((m.worldX + x + WAYS[k][0]) * 2, (m.worldZ + z + WAYS[k][1]) * 2);
                GameMap n = o == null ? null : o.map();
                int j = n == null ? -1 : n.index(o.x(), o.z());
                boolean pass = j >= 0 && World.passable(n, j), door = Behaviour.isWarp(m.behaviour[i]) || j >= 0 && Behaviour.isWarp(n.behaviour[j]);
                boolean may = pass && (door || World.crosses(m, i, n, j, k)), back = pass && World.crosses(n, j, m, i, k ^ 1), all = true, any = false;
                int up = 99;
                for (int t = 0; t < 2; t++) {
                    int bx = x * 2 + (k == 3 ? 1 : k == 2 ? 0 : t), bz = z * 2 + (k == 0 ? 1 : k == 1 ? 0 : t);
                    String[] c = column(bx, bz), d = column(bx + WAYS[k][0], bz + WAYS[k][1]);
                    int top = World.GROUND + m.height(i, bx & 1, bz & 1) + (ledge ? 1 : 0);
                    boolean gap = false;
                    for (int y = top + 1; y <= top + 3; y++) gap |= free(c, y, k) && free(c, y + 1, k) && free(d, y, k ^ 1) && free(d, y + 1, k ^ 1);
                    if (sea && !pass) for (int y = World.FLOOR + 1; y <= top; y++) gap |= free(c, y, k) && free(d, y, k ^ 1);
                    any |= gap;
                    all &= gap;
                    if (pass) up = Math.min(up, n.height(j, k == 3 ? 0 : k == 2 ? 1 : t, k == 0 ? 0 : k == 1 ? 1 : t) + (n.kind[j] == GameMap.Kind.LEDGE ? 1 : 0) - top + World.GROUND);
                }
                String line = at(i) + "snwe".charAt(k);
                if (any && !pass) issue(j < 0 ? "way off the map" : "way into something closed", line);
                else if (any && !may && !back) issue("way over a line the game does not let you cross", line);
                else if (may && !any && !door && up <= 1 && m.under[i] < 0 && n.under[j] < 0) issue("invisible wall where the way is open", line);
            }
        }
    }
    /** What can be reached in the game must be within reach here too, without climbing. */
    private void reach() {
        BitSet[] been = {new BitSet(), new BitSet()};
        for (int real = 0; real < 2; real++) {
            ArrayDeque<Integer> todo = new ArrayDeque<>();
            for (GameMap.Warp w : m.warps) if (m.index(w.x(), w.z()) >= 0) todo.add(m.index(w.x(), w.z()));
            if (m.links.length > 0) for (int i = 0; i < m.kind.length; i++) if (i % m.width == 0 || i % m.width == m.width - 1 || i < m.width || i >= m.kind.length - m.width) todo.add(i);
            todo.removeIf(i -> !World.passable(m, i));
            while (!todo.isEmpty()) {
                int i = todo.poll();
                if (been[real].get(i)) continue;
                been[real].set(i);
                for (int k = 0; k < 4; k++) {
                    int j = m.index(i % m.width + WAYS[k][0], i / m.width + WAYS[k][1]);
                    if (j < 0 || been[real].get(j) || !World.passable(m, j)) continue;
                    boolean door = Behaviour.isWarp(m.behaviour[i]) || Behaviour.isWarp(m.behaviour[j]), jump = m.kind[i] == GameMap.Kind.LEDGE || m.kind[j] == GameMap.Kind.LEDGE;
                    if (!door && !World.crosses(m, i, m, j, k)) continue;
                    if (real == 1 && !door && !jump && climb(i, j, k) > 1) continue;
                    todo.add(j);
                }
            }
        }
        been[0].andNot(been[1]);
        if (!been[0].isEmpty()) issue("cannot be reached", at(been[0].nextSetBit(0)) + " " + been[0].cardinality() + " cells");
    }
    /** How many blocks it goes up from one cell to the next, on the deck of a bridge or under it. */
    private int climb(int i, int j, int k) {
        int best = 99;
        for (int t = 0; t < 2; t++) {
            int a = m.height(i, k == 3 ? 1 : k == 2 ? 0 : t, k == 0 ? 1 : k == 1 ? 0 : t), b = m.height(j, k == 3 ? 0 : k == 2 ? 1 : t, k == 0 ? 0 : k == 1 ? 1 : t);
            best = Math.min(best, b - a);
            if (m.under[i] >= 0) best = Math.min(best, Math.abs((m.under[j] >= 0 ? m.under[j] : b) - m.under[i]));
            if (m.under[j] >= 0) best = Math.min(best, Math.abs(m.under[j] - a));
        }
        return best;
    }

    // ---- what stands around ----

    private static final Pattern BOX = Pattern.compile("\"from\":\\[(-?\\d+),(-?\\d+),(-?\\d+)\\],\"to\":\\[(-?\\d+),(-?\\d+),(-?\\d+)\\]");
    /** For every kind of object, what is wrong with its model, or "". */
    private final Map<String, String> models = new HashMap<>();

    private void things() {
        Set<Thing> done = new HashSet<>();
        Map<String, Integer> first = new HashMap<>();
        for (int i = 0; i < m.kind.length; i++) if (m.thing[i] != null) first.putIfAbsent(m.thing[i].name, i);
        Set<String> made = new HashSet<>();
        m.pieces.values().forEach(l -> l.forEach(p -> { if (made.add(p.name())) { String wrong = models.computeIfAbsent(p.name(), n -> shape(p.model())); if (!wrong.isEmpty()) issue(wrong, at(first.getOrDefault(p.name(), 0)) + " " + p.name()); } }));
        for (int i = 0; i < m.kind.length; i++) {
            Thing t = m.thing[i];
            if (t == null || !done.add(t)) continue;
            if (!made.contains(t.name) && t.form != Thing.Form.FLAT && t.form != Thing.Form.WALL) issue("object without a model", at(i) + " " + t.name);
            if (t.form == Thing.Form.FLAT && m.blocked[i] && Pixels.solid(t.px) > 120 && Pixels.ink(t.px) > 40 && !m.isWall(i % m.width, i / m.width)) issue("object lying flat", at(i) + " " + t.name);
            if (m.inside() && t.form != Thing.Form.FLAT && t.form != Thing.Form.WALL) {
                int same = floor(t, i), n = Pixels.solid(t.px);
                if (same > 24 && same * 4 > n) issue("object with floor stuck to it", at(i) + " " + t.name + " " + same * 100 / n + "%");
            }
        }
    }
    /** How much of an object looks exactly like the floor beside it, apart from dark lines. */
    private int floor(Thing t, int i) {
        int x0 = i % m.width, z0 = i / m.width, n = 0;
        while (x0 > 0 && m.thing[i - i % m.width + x0 - 1] == t) x0--;
        for (int row = 0; row < t.deep; row++) {
            if (m.isWall(x0, z0 + row)) continue;
            int[] floor = m.floorOf(z0 + row);
            if (floor == null) continue;
            for (int y = 0; y < 16; y++) for (int x = 0; x < t.w; x++) {
                int c = t.px[(row * 16 + y) * t.w + x];
                if (c != 0 && c == floor[y * 16 + (x & 15)] && !Pixels.isInk(c)) n++;
            }
        }
        return n;
    }
    private static String shape(Map<Thing.Spot, Piece> model) {
        int low = 999, high = -999, west = 999, east = -999, north = 999, south = -999, boxes = 0;
        for (Map.Entry<Thing.Spot, Piece> e : model.entrySet()) {
            Matcher b = BOX.matcher(e.getValue().elements());
            while (b.find()) {
                boxes++;
                int y = e.getKey().level() * 32, x = e.getKey().x() * 32, z = e.getKey().z() * 32;
                low = Math.min(low, y + Integer.parseInt(b.group(2))); high = Math.max(high, y + Integer.parseInt(b.group(5)));
                west = Math.min(west, x + Integer.parseInt(b.group(1))); east = Math.max(east, x + Integer.parseInt(b.group(4)));
                north = Math.min(north, z + Integer.parseInt(b.group(3))); south = Math.max(south, z + Integer.parseInt(b.group(6)));
            }
        }
        if (boxes == 0) return "object without a model";
        if (low > 3) return "object floating above the ground";
        // Not a sheet of paper, unless it lies on the floor or stands like a sign.
        if (high - low > 24 && Math.min(east - west, south - north) < 2) return "object as thin as paper";
        return "";
    }

    /** Trees, rocks and water. */
    private void scenery() {
        if (m.inside() || m.cave()) return;
        for (int i = 0; i < m.kind.length; i++) {
            int x = i % m.width, z = i / m.width;
            int[] px = m.picture(m.id[i]);
            if (m.kind[i] == GameMap.Kind.TREE && m.umbrella(m.id[i]) == 0) {
                if (Carver.leaves(px) < 40 && Pixels.green(px) - Pixels.meadow(px) < 100) issue("tree that is something else", at(i) + " " + m.tileName(m.id[i]));
                World.Tree t = world.treeAt(m.worldX + x, m.worldZ + z);
                if (m.treeHint(m.id[i])[1] != 0 && (t.leftX() == t.rightX()) && Math.abs(m.treeHint(m.id[i])[1]) > 40) issue("half a tree", at(i) + " " + m.tileName(m.id[i]));
            }
            // Cubes with the picture of a thing on every side.
            if (m.kind[i] == GameMap.Kind.ROCK && m.rise[i] > 0 && !m.isWetTile(m.id[i])) {
                int grass = Pixels.meadow(px), edge = 0;
                boolean seen = false;
                for (int[] d : WAYS) { int j = m.index(x + d[0], z + d[1]); seen |= j >= 0 && World.passable(m, j); }
                if (!seen) continue;
                for (int k = 0; k < 16; k++) for (int p : new int[] {k, 240 + k, k * 16, k * 16 + 15}) { int c = px[p], r = c >> 16 & 255, g = c >> 8 & 255, b = c & 255; if (g > b && b > r + 6) edge++; }
                if (grass > 50 && edge > 44 || grass >= 226) issue("cube with something else on it", at(i) + " " + m.tileName(m.id[i]));
            }
            if (m.kind[i] == GameMap.Kind.WATER || m.isWetCell(x, z)) for (int k = 0; k < 4; k += 3) {
                int j = m.index(x + WAYS[k][0], z + WAYS[k][1]);
                if (j < 0 || m.kind[j] != GameMap.Kind.WATER && !m.isWetCell(j % m.width, j / m.width) || m.height[i] == m.height[j]) continue;
                if (m.behaviour[i] != 19 && m.behaviour[j] != 19) issue("water at two heights", at(i));
            }
            if (m.isDoor(x, z) && m.house[i] == null && m.walkable(x, z + 1) && Behaviour.isBuildingDoor(m.behaviour[i])) issue("door without a building", at(i));
        }
    }

    private void houses() {
        Set<House> done = new HashSet<>();
        for (int i = 0; i < m.kind.length; i++) {
            House h = m.house[i];
            if (h == null) continue;
            if (done.add(h)) {
                if (h.pieces.isEmpty()) issue("building without a model", at(i) + " " + h.model.title);
                else if (!models.computeIfAbsent("house " + h.model.title, n -> shape(h.pieces)).isEmpty()) issue("building with a strange shape", at(i) + " " + h.model.title);
            }
            int front = i + m.width;
            if (front < m.kind.length && m.isWarpCell(i % m.width, i / m.width) && m.walkable(i % m.width, i / m.width) && m.house[front] == null && h.floor != m.height[front]) issue("building not level with its door", at(i));
        }
    }

    /** Trees and buildings with black where the game's picture has none. */
    private void black() {
        for (int i = 0; i < m.kind.length; i++) {
            if (m.house[i] == null && m.kind[i] != GameMap.Kind.TREE) continue;
            if (Pixels.black(m.picture(m.id[i])) > 12) continue;
            String[] c = column(i % m.width * 2, i / m.width * 2);
            int most = 0;
            for (String b : c) {
                if (b == null || !b.startsWith("hoenncraft:building_") && !b.startsWith("hoenncraft:object_")) continue;
                int open = b.indexOf('['), line = b.lastIndexOf('_', open), n = Integer.parseInt(b.substring(line + 1, open)) * Art.PER_BLOCK + Integer.parseInt(b.substring(b.indexOf('=') + 1, b.length() - 1));
                List<Piece> all = world.art.pieces(b.startsWith("hoenncraft:building_") ? Art.Family.BUILDING : Art.Family.OBJECT);
                if (n < all.size()) for (int[] t : all.get(n).textures()) most = Math.max(most, Pixels.black(t));
            }
            if (most > 60) issue(m.house[i] != null ? "black patch on a building" : "black patch on a tree", at(i));
        }
    }

    private void doors() {
        for (GameMap.Warp w : m.warps) {
            int i = m.index(w.x(), w.z());
            if (i < 0) continue;
            boolean works = m.isWarpCell(w.x(), w.z());
            if (works) {
                boolean near = false;
                for (int[] d : WAYS) { int j = m.index(w.x() + d[0], w.z() + d[1]); near |= j < 0 || World.passable(m, j); }
                if (!near) issue("door that nobody can get to", at(i));
            }
            if (w.dynamic()) continue;
            World.Spot to = world.destination((m.worldX + w.x()) * 2, (m.worldZ + w.z()) * 2);
            if (to == null) continue;
            World.Cell c = world.cell((int) Math.floor(to.x()), (int) Math.floor(to.z()));
            if (c == null || !World.passable(c.map(), c.map().index(c.x(), c.z())) && !c.map().isWarpCell(c.x(), c.z())) { issue("door that ends outside a map", at(i)); continue; }
            GameMap there = world.map(w.group(), w.map());
            // A way in that is closed until later in the story lets you out beside it.
            int far = there != null && w.warpId() < there.warps.length && !there.walkable(there.warps[w.warpId()].x(), there.warps[w.warpId()].z()) ? 4 : 1;
            if (works && there != null && w.warpId() < there.warps.length && (Math.abs(there.warps[w.warpId()].x() - c.x()) > far || Math.abs(there.warps[w.warpId()].z() - c.z()) > far)) issue("door that ends far from the other door", at(i));
            for (int q = 0; q < 4; q++) {
                String[] b = world.column((int) Math.floor(to.x()) - (q & 1), (int) Math.floor(to.z()) - (q >> 1));
                int y = (int) Math.floor(to.y() + 0.01);
                if (!free(b, y + 1, -1) || !free(b, y, -1) && Math.abs(to.y() - y) < 0.5) { issue("door that ends inside a wall", at(i)); break; }
            }
        }
    }

    /** Somebody stands where a wall, a tree or a piece of furniture hides them. */
    private void people() {
        for (Events.Person p : m.events.people) {
            int i = m.index(p.x(), p.z());
            // Berry plants and the small trees you cut have a place of their own; figures from 240 on are only set by the story.
            if (i < 0 || p.figure() == 60 || p.figure() >= 240 || World.passable(m, i)) continue;
            int filled = 0;
            double y = world.spot(m, p.x(), p.z()).y();
            for (int q = 0; q < 4; q++) {
                String[] c = column(p.x() * 2 + (q & 1), p.z() * 2 + (q >> 1));
                for (int up = 0; up < 2; up++) { String b = c[(int) y + up]; if (b != null && !closed(b) && (!clear(b) || b.startsWith("hoenncraft:object") || b.startsWith("hoenncraft:building"))) filled++; }
            }
            if (m.house[i] != null || filled >= 4) issue(p.figure() == 59 ? "ball hidden in something" : "person hidden in something", at(i) + " f" + p.figure());
        }
    }

    private void habitat(Book.Habitat h) {
        int land = 0, sea = 0;
        for (int i = 0; i < m.kind.length; i++) {
            if (m.wildSea(i % m.width, i / m.width)) sea++;
            else if (m.wildLand(i % m.width, i / m.width)) land++;
        }
        if (!h.land().isEmpty() && land == 0) issue("wild Pokemon without a place to live", m.group + "." + m.num + " land");
        if (!h.water().isEmpty() && sea == 0) issue("wild Pokemon without a place to live", m.group + "." + m.num + " water");
    }
}

package hoenncraft.core;

import java.util.BitSet;
import java.util.Map;
import java.util.TreeMap;

/** How far one player is in the adventure: the game's own switches and numbers, money, badges and bag. */
public final class Story {
    public static final int RESULT = 0x800D, FACING = 0x800C, LAST_TALKED = 0x800F, ITEM = 0x800E;
    public static final int TRAINERS = 0x500, SYSTEM = 0x860;
    public static final int HAS_POKEMON = SYSTEM, HAS_DEX = SYSTEM + 1, BADGES = SYSTEM + 7, STRENGTH = SYSTEM + 0x29, RUNNING_SHOES = SYSTEM + 0x60;

    public final BitSet flags = new BitSet();
    public final Map<Integer, Integer> vars = new TreeMap<>();
    /** Things without a counterpart in Minecraft: key items, TMs and the like. */
    public final Map<Integer, Integer> bag = new TreeMap<>();
    /** When the berries of each tree were picked, in game days, and which berry it carries. */
    public final Map<Integer, Integer> picked = new TreeMap<>(), trees = new TreeMap<>();
    public int money = 3000, coins, heal = 1;
    public boolean girl, started;
    /** Where doors without a fixed destination lead: group, map, warp, x, z. */
    public int[] door = {-1, -1, -1, -1, -1};
    /** The same for diving and for falling through the floor. Every map sets these again when you enter it. */
    public int[] dive, hole;
    /** What happens with every step on this map: 4 is ice that cracks, 7 a floor that does. */
    public int footsteps;
    /** The map the player is on, as group << 8 | number, or -1. */
    public int place = -1;

    /** Where a scene left people standing on the map the player is on: x, z and the way they look. Kept for when the player leaves the game there. */
    public final Map<Integer, Integer> standing = new TreeMap<>();
    public int standingOn = -1;

    /** Told about everything a script looks at: numbers as they are, switches with 0x10000 added. */
    java.util.function.IntConsumer watch;
    public boolean flag(int f) { if (watch != null) watch.accept(0x10000 | f & 0x7FFF); return f > 0 && flags.get(f & 0x7FFF); }
    public void flag(int f, boolean on) { if (f > 0) flags.set(f & 0x7FFF, on); }
    public int var(int v) { if (watch != null && v < 0x8000) watch.accept(v); return vars.getOrDefault(v, 0); }
    public void var(int v, int value) { if ((value & 0xFFFF) == 0) vars.remove(v); else vars.put(v, value & 0xFFFF); }
    public boolean beaten(int trainer) { return flag(TRAINERS + trainer); }
    public int badges() { int n = 0; for (int i = 0; i < 8; i++) if (flag(BADGES + i)) n++; return n; }

    /** Short notes that only count while you stay on one map. */
    public void forget() {
        dive = hole = null;
        footsteps = 0;
        flags.clear(0, 0x20);
        for (int v = 0x4000; v < 0x4010; v++) vars.remove(v);
    }

    // ---- saving, as plain text ----

    public String save() {
        StringBuilder s = new StringBuilder("1;").append(money).append(';').append(coins).append(';').append(heal).append(';').append(girl ? 1 : 0).append(';').append(started ? 1 : 0).append(';').append(place).append(';');
        for (int d : door) s.append(d).append(',');
        s.append(';');
        flags.stream().forEach(f -> s.append(Integer.toHexString(f)).append(','));
        for (Map<Integer, Integer> m : java.util.List.of(vars, bag, picked, trees)) {
            s.append(';');
            m.forEach((k, v) -> s.append(Integer.toHexString(k)).append('=').append(Integer.toHexString(v)).append(','));
        }
        s.append(';').append(standingOn).append(';');
        standing.forEach((k, v) -> s.append(Integer.toHexString(k)).append('=').append(Integer.toHexString(v)).append(','));
        return s.toString();
    }

    public static Story load(String text) {
        Story s = new Story();
        String[] p = text.split(";", -1);
        if (p.length < 13) return s;
        s.money = Integer.parseInt(p[1]);
        s.coins = Integer.parseInt(p[2]);
        s.heal = Integer.parseInt(p[3]);
        s.girl = p[4].equals("1");
        s.started = p[5].equals("1");
        s.place = Integer.parseInt(p[6]);
        String[] d = p[7].split(",");
        for (int i = 0; i < 5 && i < d.length; i++) s.door[i] = Integer.parseInt(d[i]);
        for (String f : p[8].split(",")) if (!f.isEmpty()) s.flags.set(Integer.parseInt(f, 16));
        int at = 9;
        for (Map<Integer, Integer> m : java.util.List.of(s.vars, s.bag, s.picked, s.trees))
            for (String e : p[at++].split(",")) if (!e.isEmpty()) m.put(Integer.parseInt(e.substring(0, e.indexOf('=')), 16), Integer.parseInt(e.substring(e.indexOf('=') + 1), 16));
        if (p.length > at + 1) {
            s.standingOn = Integer.parseInt(p[at++]);
            for (String e : p[at].split(",")) if (!e.isEmpty()) s.standing.put(Integer.parseInt(e.substring(0, e.indexOf('=')), 16), Integer.parseInt(e.substring(e.indexOf('=') + 1), 16));
        }
        return s;
    }
}

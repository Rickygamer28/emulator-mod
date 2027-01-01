package hoenncraft.core;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

/** A saved game that the player made in Pokemon Emerald itself. It is only ever read, never written. */
public final class SaveFile {
    private static final int SECTOR = 0x1000, DATA = 3968, SECTORS = 14, MARK = 0x08012025;
    private static final int BLOCK2 = 0xF2C, BLOCK1 = 0x3D88, STORAGE = 0x83D0;
    private static final int PARTY = 0x234, MONEY = 0x490, COINS = 0x494, PC_ITEMS = 0x498, BAG = 0x560, BAG_END = 0x848, FLAGS = 0x1270, VARS = 0x139C, TREES = 0x169C;
    public static final int BOX = 30;

    /** @param gender the number the game compares with how common females are: below that, it is one */
    public record Mon(int species, int level, int experience, int item, String nickname, int friendship, int nature, int gender, boolean shiny, boolean egg, int ball, List<Integer> moves, int[] ivs, int[] evs) { }
    public record Stack(int item, int count) { }

    public final String name;
    public final boolean girl;
    public final int hours, minutes, money, coins, group, map, x, z;
    public final List<Mon> party = new ArrayList<>();
    /** Pokemon in the PC, by box * 30 + place. */
    public final Map<Integer, Mon> boxes = new TreeMap<>();
    public final List<Stack> bag = new ArrayList<>(), stored = new ArrayList<>();
    private final Rom one;

    public static SaveFile open(Path file) throws IOException {
        long size = Files.size(file);
        if (size < SECTORS * SECTOR || size > 0x80000) throw new IOException("This is not a Game Boy Advance save.");
        return new SaveFile(Files.readAllBytes(file));
    }

    public SaveFile(byte[] file) throws IOException {
        Rom f = new Rom(file);
        // The game keeps its last two saves and continues with the newer one that is whole.
        byte[][] best = null;
        long newest = -1;
        String problem = "There is no saved game in this file.";
        for (int slot = 0; slot < 2; slot++) {
            byte[][] parts = new byte[SECTORS][];
            long count = -1;
            for (int s = 0; s < SECTORS; s++) {
                int o = (slot * SECTORS + s) * SECTOR, id = f.u16(o + 0xFF4);
                if (o + SECTOR > file.length || f.s32(o + 0xFF8) != MARK || id >= SECTORS) continue;
                parts[id] = java.util.Arrays.copyOfRange(file, o, o + SECTOR);
                count = Math.max(count, f.s32(o + 0xFFC) & 0xFFFFFFFFL);
            }
            if (count < 0) continue;
            if (parts[0] != null) {
                int code = new Rom(parts[0]).s32(0xAC);
                if (code == 0 || code == 1) { problem = code == 0 ? "This save is from Ruby or Sapphire, not Emerald." : "This save is from FireRed or LeafGreen, not Emerald."; continue; }
            }
            if (!whole(parts)) { problem = "This save is damaged."; continue; }
            // The counter starts again from nothing after its highest number.
            if (best == null || (count > newest) != (Math.abs(count - newest) > 0x7FFFFFFFL)) { best = parts; newest = count; }
        }
        if (best == null) throw new IOException(problem);
        Rom two = join(best, 0, 1, BLOCK2), boxed = join(best, 5, 9, STORAGE);
        one = join(best, 1, 4, BLOCK1);
        int key = two.s32(0xAC);
        name = Text.decode(two, 0, 7, n -> "").strip();
        girl = two.u8(8) == 1;
        hours = two.u16(0x0E);
        minutes = two.u8(0x10);
        x = one.s16(0);
        z = one.s16(2);
        group = one.u8(4);
        map = one.u8(5);
        money = Math.max(0, Math.min(999999, one.s32(MONEY) ^ key));
        coins = Math.min(9999, (one.u16(COINS) ^ key) & 0xFFFF);
        for (int i = 0; i < Math.min(6, one.u8(PARTY)); i++) {
            Mon m = mon(one, PARTY + 4 + i * 100, true);
            if (m != null) party.add(m);
        }
        for (int i = 0; i < 14 * BOX; i++) {
            Mon m = mon(boxed, 4 + i * 80, false);
            if (m != null) boxes.put(i, m);
        }
        for (int o = BAG; o < BAG_END; o += 4) stack(bag, one.u16(o), (one.u16(o + 2) ^ key) & 0xFFFF);
        for (int o = PC_ITEMS; o < BAG; o += 4) stack(stored, one.u16(o), one.u16(o + 2));
    }

    private static int length(int id) { return id == 0 ? BLOCK2 : id < 5 ? Math.min(DATA, BLOCK1 - (id - 1) * DATA) : Math.min(DATA, STORAGE - (id - 5) * DATA); }
    private static boolean whole(byte[][] parts) {
        for (int id = 0; id < SECTORS; id++) {
            if (parts[id] == null) return false;
            Rom r = new Rom(parts[id]);
            int sum = 0;
            for (int o = 0; o < length(id); o += 4) sum += r.s32(o);
            if (((sum >>> 16) + sum & 0xFFFF) != r.u16(0xFF6)) return false;
        }
        return true;
    }
    private static Rom join(byte[][] parts, int first, int many, int size) {
        byte[] out = new byte[size];
        for (int i = 0; i < many; i++) System.arraycopy(parts[first + i], 0, out, i * DATA, length(first + i));
        return new Rom(out);
    }
    private static void stack(List<Stack> to, int item, int count) { if (item > 0 && item < Book.ITEM_COUNT && count > 0 && count < 1000) to.add(new Stack(item, count)); }

    /** Which of the four parts comes where depends on the Pokemon: growth, attacks, effort and the rest. */
    private static final String[] ORDER = {"GAEM", "GAME", "GEAM", "GEMA", "GMAE", "GMEA", "AGEM", "AGME", "AEGM", "AEMG", "AMGE", "AMEG", "EGAM", "EGMA", "EAGM", "EAMG", "EMGA", "EMAG", "MGAE", "MGEA", "MAGE", "MAEG", "MEGA", "MEAG"};

    private static Mon mon(Rom r, int o, boolean team) {
        int id = r.s32(o), owner = r.s32(o + 4), key = id ^ owner, sum = 0;
        byte[] open = new byte[48];
        for (int i = 0; i < 48; i += 4) {
            int v = r.s32(o + 32 + i) ^ key;
            for (int b = 0; b < 4; b++) open[i + b] = (byte) (v >>> b * 8);
            sum += (v & 0xFFFF) + (v >>> 16);
        }
        // Bit 1 says that there is a Pokemon here, bit 0 that it is a broken one.
        if ((r.u8(o + 19) & 3) != 2 || (sum & 0xFFFF) != r.u16(o + 28)) return null;
        Rom s = new Rom(open);
        String order = ORDER[Integer.remainderUnsigned(id, 24)];
        int g = order.indexOf('G') * 12, a = order.indexOf('A') * 12, e = order.indexOf('E') * 12, m = order.indexOf('M') * 12, species = s.u16(g);
        if (species <= 0 || species >= Book.SPECIES) return null;
        List<Integer> moves = new ArrayList<>();
        for (int i = 0; i < 4; i++) { int move = s.u16(a + i * 2); if (move > 0 && move < Book.MOVES) moves.add(move); }
        // Both lists in the order HP, attack, defence, speed, special attack, special defence.
        int[] ivs = new int[6], evs = new int[6];
        int bits = s.s32(m + 4);
        for (int i = 0; i < 6; i++) { ivs[i] = bits >>> i * 5 & 31; evs[i] = s.u8(e + i); }
        boolean shiny = ((id >>> 16 ^ id ^ owner >>> 16 ^ owner) & 0xFFFF) < 8;
        return new Mon(species, team ? Math.max(1, Math.min(100, r.u8(o + 84))) : 0, Math.max(0, s.s32(g + 4)), s.u16(g + 2), Text.decode(r, o + 8, 10, n -> "").strip(), s.u8(g + 9),
            Integer.remainderUnsigned(id, 25), id & 255, shiny, (bits >>> 30 & 1) != 0, s.u16(m + 2) >> 11 & 15, moves, ivs, evs);
    }

    public int badges() { int n = 0; for (int i = 0; i < 8; i++) if (flag(Story.BADGES + i)) n++; return n; }
    private boolean flag(int f) { return (one.u8(FLAGS + f / 8) >> f % 8 & 1) != 0; }

    /** The same point in the adventure, in the form in which this mod keeps it. Items and Pokemon are handed out separately. */
    public Story story(Book book) {
        Story s = new Story();
        s.started = true;
        s.girl = girl;
        s.money = money;
        s.coins = coins;
        for (int f = 1; f < 300 * 8; f++) if (flag(f)) s.flag(f, true);
        for (int v = 0; v < 256; v++) s.var(0x4000 + v, one.u16(VARS + v * 2));
        for (int t = 1; t < 128; t++) { int berry = one.u8(TREES + t * 8); if (berry > 0 && berry <= 43) s.trees.put(t, berry); }
        // Where doors without a fixed destination lead, such as those of a lift.
        if (one.u8(0x14) != 255) s.door = new int[] {one.u8(0x14), one.u8(0x15), one.u8(0x16), one.s16(0x18), one.s16(0x1A)};
        for (int h = 1; h <= 22; h++) { Book.HealPlace p = book.healPlace(h); if (p.group() == one.u8(0x1C) && p.map() == one.u8(0x1D)) { s.heal = h; break; } }
        return s;
    }
}

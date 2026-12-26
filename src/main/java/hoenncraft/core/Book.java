package hoenncraft.core;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** Everything in the game file besides the maps: Pokemon, trainers, items, names and the shared scripts. */
public final class Book {
    // Where the English version keeps its lists. They are checked before use.
    private static final int STD_SCRIPTS = 0x1DC2A0, NEW_GAME = 0x2715DE, CLASS_NAMES = 0x30FCD4, TRAINERS = 0x310030, SPECIES_NAMES = 0x3185C8,
        MOVE_NAMES = 0x31977C, PRIZES = 0x31AEB8, DEX_NUMBERS = 0x31DC82, TRADES = 0x338ED0, FACINGS = 0x5055CD, FIGURES = 0x505620, FIGURE_PALETTES = 0x50BBC8,
        WILD = 0x552D48, ITEMS = 0x5839A0, BERRIES = 0x58A670, CHOICES = 0x58B760, STD_STRINGS = 0x58BAF0, HEAL_PLACES = 0x59F53C, STARTERS = 0x5B1DF8, TM_MOVES = 0x616040;
    static final int SPECIES = 412, MOVES = 355, ITEM_COUNT = 377, TRAINER_COUNT = 855;
    public static final int FIRST_BERRY = 133, FIRST_TM = 289, FIRST_HM = 339, LAST_HM = 346;

    public record Wild(int species, int low, int high, int chance) { }
    /** What lives on a map: in the grass or cave, on the water, under breakable rocks, and for the three rods. */
    public record Habitat(int landRate, List<Wild> land, int waterRate, List<Wild> water, List<Wild> rocks, List<List<Wild>> rods) { }
    public record Fighter(int species, int level, int iv, int item, List<Integer> moves) { }
    public record Trainer(int id, String kind, String name, boolean pair, int prize, int skill, List<Fighter> team) {
        public String title() { return (kind + " " + name).strip(); }
    }
    public record Item(int id, String name, int price, int pocket, String about) { }
    public record Trade(String nickname, int gives, int wants, int item, String owner) { }
    public record HealPlace(int group, int map, int x, int z) { }

    final Rom rom;
    /** False when this is not the version whose lists we know; then there are maps but no story. */
    public final boolean complete;
    private final Map<Integer, Habitat> wild = new HashMap<>();

    public Book(Rom rom) {
        this.rom = rom;
        complete = rom.gameCode().equals("BPEE") && rom.ptr(STD_SCRIPTS) > 0 && rom.ptr(STD_SCRIPTS + 8) > 0 && rom.ptr(FIGURES) > 0
            && rom.ptr(ITEMS + 0x14) > 0 && rom.ptr(CHOICES) > 0 && rom.u8(SPECIES_NAMES + 11) != 0;
        if (complete) readWild();
    }

    private void readWild() {
        for (int o = WILD, n = 0; n < 300; o += 20, n++) {
            int group = rom.u8(o), map = rom.u8(o + 1);
            if (group == 255) break;
            int land = rom.ptr(o + 4), water = rom.ptr(o + 8), rocks = rom.ptr(o + 12), fish = rom.ptr(o + 16);
            Habitat h = new Habitat(rate(land), list(land, 0, 20, 20, 10, 10, 10, 10, 5, 5, 4, 4, 1, 1), rate(water), list(water, 0, 60, 30, 5, 4, 1), list(rocks, 0, 60, 30, 5, 4, 1),
                List.of(list(fish, 0, 70, 30), list(fish, 2, 60, 20, 20), list(fish, 5, 40, 40, 15, 4, 1)));
            wild.putIfAbsent(group << 8 | map, h); // the altering cave is listed several times
        }
    }
    private int rate(int info) { return info < 0 ? 0 : rom.u8(info); }
    private List<Wild> list(int info, int skip, int... chances) {
        int at = info < 0 ? -1 : rom.ptr(info + 4);
        List<Wild> out = new ArrayList<>();
        if (at >= 0) for (int i = 0; i < chances.length; i++) {
            int o = at + (skip + i) * 4, species = rom.u16(o + 2);
            if (species > 0 && species < SPECIES) out.add(new Wild(species, rom.u8(o), Math.max(rom.u8(o), rom.u8(o + 1)), chances[i]));
        }
        return out;
    }

    public Habitat habitat(int group, int map) { return wild.get(group << 8 | map); }
    public int habitats() { return wild.size(); }

    public Trainer trainer(int id) {
        if (id <= 0 || id >= TRAINER_COUNT) return null;
        int o = TRAINERS + id * 40, flags = rom.u8(o), kind = rom.u8(o + 1), size = Math.min(6, rom.u8(o + 0x20)), team = rom.ptr(o + 0x24);
        boolean moves = (flags & 1) != 0, items = (flags & 2) != 0;
        List<Fighter> fighters = new ArrayList<>();
        for (int i = 0; i < size && team >= 0; i++) {
            int m = team + i * (moves ? 16 : 8);
            List<Integer> known = new ArrayList<>();
            for (int k = 0; moves && k < 4; k++) { int move = rom.u16(m + (items ? 8 : 6) + k * 2); if (move > 0 && move < MOVES) known.add(move); }
            int species = rom.u16(m + 4);
            if (species > 0 && species < SPECIES) fighters.add(new Fighter(species, Math.max(1, Math.min(100, rom.u8(m + 2))), Math.min(31, rom.u16(m) * 31 / 255), items ? rom.u16(m + 6) : 0, known));
        }
        int last = fighters.isEmpty() ? 5 : fighters.get(fighters.size() - 1).level();
        int ai = Integer.bitCount(rom.s32(o + 0x1C));
        return new Trainer(id, text(CLASS_NAMES + kind * 13, 13), text(o + 4, 12), rom.u8(o + 0x18) != 0, prize(kind) * last * 4, Math.min(5, 1 + ai), fighters);
    }
    private int prize(int kind) {
        for (int o = PRIZES; o < PRIZES + 0xE0; o += 4) if (rom.u8(o) == kind) return rom.u8(o + 1);
        return 5;
    }

    public Item item(int id) {
        if (id <= 0 || id >= ITEM_COUNT) return new Item(0, "?", 0, 0, "");
        int o = ITEMS + id * 44;
        return new Item(id, text(o, 14), rom.u16(o + 16), rom.u8(o + 0x1A), Text.plain(rom, rom.ptr(o + 0x14)));
    }
    /** The move a TM or HM teaches, or 0. */
    public int taughtBy(int item) { return item >= FIRST_TM && item <= LAST_HM ? rom.u16(TM_MOVES + (item - FIRST_TM) * 2) : 0; }

    public String species(int id) { return id > 0 && id < SPECIES ? text(SPECIES_NAMES + id * 11, 11) : "?"; }
    public String move(int id) { return id > 0 && id < MOVES ? text(MOVE_NAMES + id * 13, 13) : "?"; }
    /** The number in the national Pokedex, which other games agree on. */
    public int dex(int species) { return species > 0 && species < SPECIES ? rom.u16(DEX_NUMBERS + (species - 1) * 2) : 0; }
    public int speciesOf(int dex) { for (int s = 1; s < SPECIES; s++) if (dex(s) == dex && dex > 0) return s; return 0; }
    public int starter(int n) { return rom.u16(STARTERS + Math.floorMod(n, 3) * 2); }

    public Trade trade(int n) {
        int o = TRADES + Math.floorMod(n, 4) * 60;
        return new Trade(text(o, 11), rom.u16(o + 0x0C), rom.u16(o + 0x38), rom.u16(o + 0x28), text(o + 0x2B, 11));
    }
    public HealPlace healPlace(int id) {
        int o = HEAL_PLACES + (Math.max(1, Math.min(22, id)) - 1) * 8;
        return new HealPlace(rom.u8(o), rom.u8(o + 1), rom.s16(o + 2), rom.s16(o + 4));
    }
    public String berry(int id) { return id > 0 && id <= 43 ? text(BERRIES + (id - 1) * 28, 7) : "?"; }

    /** The answers of one of the game's menus. */
    List<String> choices(int menu, java.util.function.IntFunction<String> words) {
        List<String> out = new ArrayList<>();
        int o = CHOICES + menu * 8, at = menu < 0 || menu > 113 ? -1 : rom.ptr(o);
        for (int i = 0; at >= 0 && i < Math.min(16, rom.u8(o + 4)); i++) out.add(Text.decode(rom, rom.ptr(at + i * 8), 60, words).replaceAll("\\s+", " ").strip());
        return out;
    }
    String phrase(int n) { return n < 0 || n >= 30 ? "" : Text.plain(rom, rom.ptr(STD_STRINGS + n * 4)); }
    /** What happens when you look at a piece of furniture that is the same everywhere, or -1. */
    public int furnitureScript(int behaviour) {
        int at = switch (behaviour) {
            case 133 -> 0x27208F; case 142 -> 0x292DE5; case 224 -> 0x2725CE; case 225 -> 0x2725D7; case 226 -> 0x2725E0;
            case 227 -> 0x2725E9; case 228 -> 0x2725F2; case 229 -> 0x2725FB; case 230 -> 0x272604; case 139 -> 0x1E615D;
            default -> -1;
        };
        return at < 0 || rom.u8(at) == 0 ? -1 : at;
    }
    int sharedScript(int n) { return n < 0 || n > 10 ? -1 : rom.ptr(STD_SCRIPTS + n * 4); }
    public int newGameScript() { return NEW_GAME; }
    /** 0 down, 1 up, 2 left, 3 right: the way someone looks at first. */
    public int facing(int movement) { return movement < 0 || movement > 80 ? 0 : Math.max(0, Math.min(3, rom.u8(FACINGS + movement) - 1)); }
    public int figure(int id) { return id < 0 || id > 238 ? -1 : rom.ptr(FIGURES + id * 4); }
    int palette(int tag) {
        for (int o = FIGURE_PALETTES; o < FIGURE_PALETTES + 0x120; o += 8) if (rom.u16(o + 4) == tag) return rom.ptr(o);
        return -1;
    }
    private String text(int o, int longest) { return Text.decode(rom, o, longest, n -> "").strip(); }
}

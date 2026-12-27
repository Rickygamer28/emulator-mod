package hoenncraft.core;

import java.util.ArrayList;
import java.util.List;

/** The things the game does in its own machine code when a script asks for them by number. */
final class Specials {
    private final Script script;
    private final Book book;
    private final Story story;
    private final Stage stage;
    /** How the last battle ended: 1 won, 2 lost, 4 ran away, 7 caught. */
    int outcome = 1;

    Specials(Script script, Book book, Story story, Stage stage) { this.script = script; this.book = book; this.story = story; this.stage = stage; }

    private int var(int v) { return story.var(v); }
    private void result(int v) { story.var(Story.RESULT, v); }

    int run(int id) {
        switch (id) {
            case 0 -> stage.heal();
            case 20 -> { return var(Story.LAST_TALKED); }
            // ---- berries: the tree is the one that was spoken to ----
            case 52, 427 -> { for (int b = 0; b < 43; b++) if (stage.has(Book.FIRST_BERRY + b, 1)) return 1; return 0; }
            case 54 -> { return 0; }
            case 57 -> { return 0; }
            case 60, 61, 64 -> { return id == 64 ? stage.ableToFight() >= 2 ? 0 : 1 : 0; }
            case 63 -> stage.storage();
            case 69, 74 -> { return id == 74 ? 0 : 255; }
            case 68 -> { return 255; }
            case 76 -> result(0);
            case 77 -> script.word(0, story.girl ? "MOM" : "MOM");
            case 97 -> script.sleep(10);
            case 127 -> script.word(0, stage.nameAt(var(0x8004)));
            case 128, 338 -> { return 0; }
            case 129 -> script.word(0, "BIG FISH");
            case 134, 135 -> { return stage.partySize(); }
            case 136 -> { return Math.max(0, stage.ableToFight() - 1); }
            case 522 -> { return stage.ableToFight(); }
            case 40, 41, 251 -> { } // which Pokemon come along is up to the player
            case 42 -> result(1);
            case 142 -> barriers(true);
            case 143 -> { for (int i = 0; i < 4; i++) stage.tile(SWITCHES[i][0], SWITCHES[i][1], i == var(0x8004) ? 0x206 : 0x205, false); }
            case 147 -> { for (int[] s : SWITCHES) stage.tile(s[0], s[1], 0x206, false); barriers(false); }
            case 239 -> { if (var(0x8004) == 8) script.twoBattles(734, 514); else result(1); }
            case 300 -> { return tunnel(); }
            case 144 -> { }
            case 146 -> { story.var(0x8004, stage.playerX()); story.var(0x8005, stage.playerZ()); }
            case 148 -> script.sleep(10);
            case 150 -> { return Math.floorMod(stage.playerName().hashCode(), 10); }
            case 151 -> script.word(0, story.girl ? "girl" : "guy");
            case 152 -> script.word(0, story.girl ? "son" : "daughter");
            case 153 -> story.flag(var(0x8004), true);
            case 155 -> { stage.warp(19, var(0x8004) != 0 ? 0 : 1, 255, 6, 4); script.stop(); }
            case 157 -> { story.flag(Story.SYSTEM + 0x35, true); script.say("The clock is set!"); }
            case 158 -> script.say("The clock ticks away...");
            case 159 -> starter();
            case 160 -> script.say("WALLY caught a RALTS!");
            case 161, 486 -> {
                stage.askName("A nickname for " + stage.nameAt(var(0x8004)));
                script.await(r -> { });
            }
            case 162 -> { stage.choosePokemon(); script.await(r -> story.var(0x8004, r < 0 ? 255 : r)); }
            case 169, 170, 171, 172, 173 -> { }
            case 174 -> rockSmash();
            case 183 -> { return outcome; }
            case 185 -> { return 0; }
            case 200 -> { return story.money >= var(0x8005) ? 1 : 0; }
            case 201 -> story.money = Math.max(0, story.money - var(0x8005));
            case 202 -> { }
            case 203 -> { stage.whiteOut(); script.stop(); }
            case 206 -> story.flag(Story.SYSTEM + 0x2D, true);
            case 207 -> story.flag(Story.SYSTEM + 0x2D, false);
            case 208 -> story.flag(Story.SYSTEM + 0x2C, true);
            case 209 -> story.flag(Story.SYSTEM + 0x2C, false);
            case 212 -> { return 0; }
            case 214, 215 -> { story.var(0x8005, 0); story.var(0x8006, 0); return 0; }
            case 216 -> script.say("Your POKéDEX is coming along nicely. Keep it up!");
            case 222 -> { stage.choosePokemon(); script.await(r -> story.var(0x8004, r < 0 ? 255 : r)); }
            case 226 -> { return 4; }
            case 227 -> result(0);
            case 233 -> { return 150; }
            case 252, 253 -> { stage.storage(); }
            case 254 -> script.say("It's a map of the HOENN region.");
            case 255 -> {
                Book.Trade t = book.trade(var(0x8008));
                script.word(0, book.species(t.wants()));
                script.word(1, book.species(t.gives()));
                return t.wants();
            }
            case 256 -> { }
            case 257 -> stage.trade(var(0x8005), book.trade(var(0x8008)));
            case 258 -> { return stage.speciesAt(var(0x8005)); }
            case 259 -> { return (int) (stage.day() / 7); }
            case 260, 261 -> { story.var(0x8004, 0); story.var(0x8005, 0); }
            case 265 -> script.menu(List.of("POKéMON storage", "Log off"), true);
            case 268, 269, 270, 271, 272 -> { return 0; }
            case 273 -> { }
            case 275 -> { champion(); }
            case 276 -> script.sleep(20);
            case 282 -> { return 0; }
            case 285, 307, 317, 411, 483, 484, 485, 502 -> { if (id != 502) script.sleep(20); }
            case 289 -> { return stage.playerFacing() + 1; }
            case 297 -> stage.facePlayer(script.talkingTo());
            case 301 -> { return 0; }
            case 302 -> { }
            case 304 -> { return 1; }
            case 306 -> { return 1; }
            case 313 -> { }
            case 314, 315, 325 -> script.legendaryBattle();
            case 318 -> { return story.flag(500 + 5) ? 1 : 0; }
            case 321 -> { }
            case 329 -> { return stage.speciesAt(var(0x8004)); }
            case 330 -> { return 0; }
            case 336 -> { return 0; }
            case 337 -> { return 0; }
            case 343 -> { }
            case 347 -> { return 1; }
            case 408 -> { return 0; }
            case 414 -> script.word(0, book.move(book.taughtBy(var(0x8004))));
            case 425 -> { return 0; }
            case 433, 487 -> { return 0; }
            case 470, 508 -> { script.sleep(40); }
            case 471 -> script.sleep(5);
            // The scientist waits until you pick the PokeNav in the menu. Here that has already happened.
            case 472 -> result(3);
            case 473 -> { return 0; }
            case 488 -> { return 0; }
            case 489, 496 -> { }
            case 493 -> { return 1; }
            case 497 -> { return 0; }
            case 498 -> { return 0; }
            case 499 -> story.flag(Story.SYSTEM + 0x36, true);
            case 500 -> script.menu(ferries(), true);
            case 501 -> { return var(Story.RESULT); }
            case 519 -> { }
            case 521 -> { return 0; }
            default -> stage.skipped("special", id);
        }
        return 0;
    }

    /** The floor switches of the electric gym, and its beams: tiles when on, then when off. */
    private static final int[][] SWITCHES = {{0, 15}, {4, 12}, {3, 9}, {8, 9}},
        FLAT = {{0x220, 0x230}, {0x221, 0x231}, {0x222, 0x232}, {0x223, 0x233}}, HIGH = {{0x228, 0x238}, {0x229, 0x239}, {0x22A, 0x23A}, {0x22B, 0x23B}};
    private void barriers(boolean swap) {
        int[][] now = new int[17][9];
        for (int z = 5; z < 17; z++) for (int x = 0; x < 9; x++) {
            int id = now[z][x] = stage.tileAt(x, z);
            for (int[] f : FLAT) if (id == f[0]) stage.tile(x, z, f[1], false); else if (id == f[1] && swap) stage.tile(x, z, f[0], false);
            for (int[] h : HIGH) if (id == h[0]) stage.tile(x, z, h[1], false); else if (id == h[1] && swap) stage.tile(x, z, h[0], true);
            switch (id) {
                case 0x240 -> stage.tile(x, z, now[z][x] = 0x242, true);
                case 0x241 -> stage.tile(x, z, now[z][x] = 0x243, true);
                case 0x248, 0x249 -> stage.tile(x, z, 0x21A, false);
                case 0x242 -> { if (swap) stage.tile(x, z, now[z][x] = 0x240, true); }
                case 0x243 -> { if (swap) stage.tile(x, z, now[z][x] = 0x241, true); }
                case 0x21A -> { if (swap) stage.tile(x, z, now[z - 1][x] == 0x240 ? 0x248 : 0x249, true); }
                case 0x250 -> stage.tile(x, z, 0x251, false);
                case 0x251 -> { if (swap) stage.tile(x, z, 0x250, true); }
                default -> { }
            }
        }
    }
    /** Has one of the boulders between the two halves of the tunnel been smashed? */
    private int tunnel() {
        if (story.flag(0xC7) || story.place != (24 << 8 | 4)) return 0;
        int state = story.flag(0x3A3) ? 4 : story.flag(0x3A4) ? 5 : 0;
        if (state > 0) story.var(0x409A, state);
        return state > 0 ? 1 : 0;
    }

    private List<String> ferries() { return new ArrayList<>(List.of("SLATEPORT", "BATTLE FRONTIER", "Exit")); }

    /** Professor Birch's bag: three Pokemon, and then straight into a battle with the one that chases him. */
    private void starter() {
        List<String> names = new ArrayList<>();
        int[] species = new int[3];
        for (int i = 0; i < 3; i++) names.add(book.species(species[i] = book.starter(i)));
        stage.askStarter("There are three Pokémon in the bag. Which one do you choose?", names, species);
        script.await(r -> {
            int pick = Math.max(0, Math.min(2, r));
            story.var(0x4023, pick);
            stage.givePokemon(book.starter(pick), 5, 0, false);
            script.wildBattle(288, 2, 0);
        });
    }

    private void rockSmash() {
        Book.Habitat here = story.place < 0 ? null : book.habitat(story.place >> 8, story.place & 255);
        if (here == null || here.rocks().isEmpty() || Math.random() > 0.3) { result(0); return; }
        Book.Wild w = pick(here.rocks());
        result(1);
        script.wildBattle(w.species(), w.low() + (int) (Math.random() * (w.high() - w.low() + 1)), 0);
    }
    static Book.Wild pick(List<Book.Wild> all) {
        int n = (int) (Math.random() * all.stream().mapToInt(Book.Wild::chance).sum());
        for (Book.Wild w : all) if ((n -= w.chance()) < 0) return w;
        return all.get(0);
    }

    private void champion() {
        story.flag(Story.SYSTEM + 4, true);
        stage.heal();
        script.say("Congratulations, " + stage.playerName() + "!\nYou are the new CHAMPION of HOENN!");
    }

}

package hoenncraft.core;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;

/** Runs one of the game's own scripts: talking to someone, picking something up, or a whole scene of the story. */
public final class Script {
    /** What follows each command: b, h and w are one, two and four bytes. */
    static final String[] SHAPE = ("0:|1:|2:|3:|4:w|5:w|6:bw|7:bw|8:b|9:b|a:bb|b:bb|c:|d:|e:b|f:bw|10:bb|11:bw|12:bw|13:bw|14:bb|15:ww|16:hh|17:hh|18:hh|19:hh|1a:hh|1b:bb|1c:bb|1d:bw|1e:wb|1f:wb|20:ww|21:hh|22:hh"
        + "|23:w|24:w|25:h|26:hh|27:|28:h|29:h|2a:h|2b:h|2c:hh|2d:|2e:|2f:h|30:|31:h|32:|33:hb|34:h|35:|36:h|37:b|38:b|39:bbbhh|3a:bbbhh|3b:bbbhh|3c:bb|3d:bbbhh|3e:bbbhh|3f:bbbhh|40:bbbhh|41:bbbhh|42:hh|43:|44:hh|45:hh|46:hh"
        + "|47:hh|48:h|49:hh|4a:hh|4b:h|4c:h|4d:h|4e:h|4f:hw|50:hwbb|51:h|52:hbb|53:h|54:hbb|55:h|56:hbb|57:hhh|58:hbb|59:hbb|5a:|5b:hb|5c:bhh|5d:|5e:|5f:|60:h|61:h|62:h|63:hhh|64:h|65:hb|66:|67:w|68:|69:|6a:|6b:|6c:|6d:"
        + "|6e:bb|6f:bbbb|70:bbbbb|71:bbbbb|72:|73:bbbb|74:bbbb|75:hbb|76:|77:b|78:w|79:hbhwwb|7a:h|7b:bbh|7c:h|7d:bh|7e:b|7f:bh|80:bh|81:bh|82:bh|83:bh|84:bh|85:bw|86:w|87:w|88:w|89:h|8a:bbb|8b:|8c:|8d:|8e:|8f:h|90:wb|91:wb"
        + "|92:wb|93:bbb|94:bb|95:bbb|96:h|97:b|98:bb|99:h|9a:b|9b:w|9c:h|9d:bh|9e:h|9f:h|a0:|a1:hh|a2:hhhh|a3:|a4:h|a5:|a6:b|a7:h|a8:hbbb|a9:hbb|aa:bbhhbb|ab:bb|ac:hh|ad:hh|ae:|af:hh|b0:hh|b1:bhhh|b2:|b3:h|b4:h|b5:h|b6:hbh"
        + "|b7:|b8:w|b9:w|ba:w|bb:bw|bc:bw|bd:w|be:w|bf:bw|c0:bb|c1:bb|c2:bb|c3:b|c4:bbbhh|c5:|c6:bh|c7:b|c8:w|c9:|ca:|cb:|cc:bw|cd:h|ce:h|cf:|d0:h|d1:bbbhh|d2:hb|d3:h|d4:|d5:h|d6:|d7:bbbhh|d8:|d9:|da:|db:w|dc:b|dd:bh|de:bh"
        + "|df:w|e0:bbbhh|e1:bh|e2:bhh").split("\\|");
    static { for (int i = 0; i < SHAPE.length; i++) SHAPE[i] = SHAPE[i].substring(SHAPE[i].indexOf(':') + 1); }

    private enum Wait { NOTHING, ANSWER, TEXT, STEPS, TIME }

    private final World world;
    private final Rom rom;
    private final Book book;
    private final Story story;
    private final Stage stage;
    private final Specials specials;
    private final String[] words = {"", "", ""};
    private final int[] local = new int[4];
    private final Deque<Integer> back = new ArrayDeque<>();
    private int at, compared, ticks, person, lastMoved, lastMap = -1;
    private Wait wait = Wait.NOTHING;
    private java.util.function.IntConsumer then;
    private boolean ended, shown;
    private int[] wildFoe;
    /** The person this script is about, or 0. */
    int talkingTo() { return person; }

    /** @param person who was spoken to, or 0 */
    public Script(World world, Story story, Stage stage, int start, int person) {
        this.world = world;
        this.book = world.book;
        this.rom = book.rom;
        this.story = story;
        this.stage = stage;
        this.at = start;
        this.person = person;
        this.specials = new Specials(this, book, story, stage);
        if (person > 0) story.var(Story.LAST_TALKED, person);
        story.var(Story.FACING, stage.playerFacing() + 1);
    }

    public boolean ended() { return ended; }

    /** Runs until the script has to wait. Call every tick. */
    public void tick() {
        for (int n = 0; n < 4000 && !ended; n++) {
            switch (wait) {
                case ANSWER -> { return; }
                case TEXT -> {
                    if (!stage.read()) return;
                    Runnable now = after;
                    after = null;
                    wait = Wait.NOTHING;
                    if (now != null) { now.run(); continue; }
                }
                case STEPS -> {
                    stage.on(lastMap);
                    boolean busy = stage.moving(lastMoved);
                    stage.on(-1);
                    if (busy) return;
                }
                case TIME -> { if (--ticks > 0) return; }
                default -> { }
            }
            wait = Wait.NOTHING;
            step();
        }
    }
    /** Runs a script that is not allowed to wait, such as the one that prepares a map. */
    public void runNow() {
        for (int n = 0; n < 20000 && !ended; n++) { wait = Wait.NOTHING; step(); }
        ended = true;
    }

    /** The answer the script was waiting for. */
    public void resume(int answer) {
        if (wait != Wait.ANSWER) return;
        wait = Wait.NOTHING;
        java.util.function.IntConsumer now = then;
        then = null;
        if (now != null) now.accept(answer);
    }
    public boolean waitsForAnswer() { return wait == Wait.ANSWER; }
    void await(java.util.function.IntConsumer then) { this.then = then; wait = Wait.ANSWER; }
    void sleep(int ticks) { this.ticks = ticks; wait = Wait.TIME; }
    void word(int slot, String text) { if (slot >= 0 && slot < 3) words[slot] = text; }
    void stop() { ended = true; }

    private int value(int v) { return v < 0x4000 ? v : v == Story.LAST_TALKED && person > 0 && story.var(v) == 0 ? person : story.var(v); }
    private void set(int v, int value) { story.var(v, value); }
    private void result(int value) { set(Story.RESULT, value); }
    private void compare(int a, int b) { compared = Integer.compare(a, b) + 1; }
    private boolean holds(int condition) {
        return switch (condition) { case 0 -> compared == 0; case 1 -> compared == 1; case 2 -> compared == 2; case 3 -> compared <= 1; case 4 -> compared >= 1; default -> compared != 1; };
    }
    String fill(int slot) {
        return switch (slot) {
            case 1 -> stage.playerName();
            case 2, 3, 4 -> words[slot - 2];
            case 5 -> "";
            case 6 -> story.girl ? "BRENDAN" : "MAY";
            case 7 -> "EMERALD";
            case 8 -> "AQUA"; case 9 -> "MAGMA"; case 10 -> "ARCHIE"; case 11 -> "MAXIE"; case 12 -> "KYOGRE"; case 13 -> "GROUDON";
            default -> "";
        };
    }
    String text(int pointer) { return pointer < 0 ? "" : Text.decode(rom, pointer, 1500, this::fill); }
    private static int offset(int pointer) { return pointer - 0x08000000; }
    private int target(int pointer) { int o = offset(pointer); return o > 0 && rom.inside(o) ? o : -1; }
    private void jump(int to) { if (to < 0) ended = true; else at = to; }

    /** Where the script is in the file, for the self-test. */
    int place() { return at; }
    /** For the self-test: just the first command. */
    void one() { step(); }
    private void step() {
        int from = at, op = rom.u8(at);
        if (op >= SHAPE.length || !rom.inside(at)) { stage.log("unknown command " + op + " at " + Integer.toHexString(at)); ended = true; return; }
        String shape = SHAPE[op];
        int[] a = new int[shape.length()];
        at++;
        for (int i = 0; i < a.length; i++) switch (shape.charAt(i)) {
            case 'b' -> a[i] = rom.u8(at++);
            case 'h' -> { a[i] = rom.u16(at); at += 2; }
            default -> { a[i] = rom.s32(at); at += 4; }
        }
        switch (op) {
            case 0x02, 0x0D -> ended = true;
            case 0x03, 0x0C -> { if (back.isEmpty()) ended = true; else at = back.pop(); }
            case 0x04 -> { back.push(at); jump(target(a[0])); }
            case 0x05 -> jump(target(a[0]));
            case 0x06 -> { if (holds(a[0])) jump(target(a[1])); }
            case 0x07 -> { if (holds(a[0])) { back.push(at); jump(target(a[1])); } }
            case 0x08 -> jump(book.sharedScript(a[0]));
            case 0x09 -> { back.push(at); jump(book.sharedScript(a[0])); }
            case 0x0A -> { if (holds(a[0])) jump(book.sharedScript(a[1])); }
            case 0x0B -> { if (holds(a[0])) { back.push(at); jump(book.sharedScript(a[1])); } }
            case 0x0F, 0x10 -> local[a[0] & 3] = a[1];
            case 0x14 -> local[a[0] & 3] = local[a[1] & 3];
            case 0x16 -> set(a[0], a[1]);
            case 0x17 -> set(a[0], story.var(a[0]) + a[1]);
            case 0x18 -> set(a[0], story.var(a[0]) - value(a[1]));
            case 0x19 -> set(a[0], a[1] < 0x4000 ? Math.max(1, a[1]) : story.var(a[1])); // below 0x4000 is no variable: the game reads something that is not zero there
            case 0x1A -> set(a[0], value(a[1]));
            case 0x1B -> compare(local[a[0] & 3], local[a[1] & 3]);
            case 0x1C -> compare(local[a[0] & 3], a[1]);
            case 0x21 -> compare(value(a[0]), a[1]);
            case 0x22 -> compare(value(a[0]), value(a[1]));
            case 0x25 -> specials.run(a[0]);
            case 0x26 -> set(a[0], specials.run(a[1]));
            case 0x27 -> { } // whatever takes time has already been waited for
            case 0x28 -> sleep(Math.max(1, a[0] / 3));
            case 0x29 -> story.flag(a[0], true);
            case 0x2A -> story.flag(a[0], false);
            case 0x2B -> compared = story.flag(a[0]) ? 1 : 0;
            case 0x2E -> { set(0x8000, 12); set(0x8001, 0); set(0x8002, 0); }
            case 0x2F -> stage.sound(a[0], false);
            case 0x31 -> stage.sound(a[0], true);
            case 0x39, 0x3A, 0x3B, 0x3D, 0xD1, 0xD7, 0xE0 -> { stage.warp(a[0], a[1], a[2], coordinate(a[3]), coordinate(a[4])); ended = true; }
            case 0x3C -> {
                boolean known = a[0] != 255 || a[1] != 255;
                if (!known && story.hole != null) stage.warp(story.hole[0], story.hole[1], story.hole[2], story.hole[2] == 255 && story.hole[3] < 0 ? stage.playerX() : story.hole[3], story.hole[2] == 255 && story.hole[4] < 0 ? stage.playerZ() : story.hole[4]);
                else if (known) stage.warp(a[0], a[1], 255, stage.playerX(), stage.playerZ());
                ended = true;
            }
            case 0x3E, 0x3F -> story.door = new int[] {a[0], a[1], a[2], coordinate(a[3]), coordinate(a[4])};
            case 0x40 -> story.dive = new int[] {a[0], a[1], a[2], coordinate(a[3]), coordinate(a[4])};
            case 0x41 -> story.hole = new int[] {a[0], a[1], a[2], coordinate(a[3]), coordinate(a[4])};
            case 0xA6 -> story.footsteps = a[0];
            case 0xA7 -> { if (story.place >= 0) for (int[] c : world.variant(world.map(story.place >> 8, story.place & 255), value(a[0]))) stage.tile(c[0], c[1], c[2], c[3] == 1); }
            case 0x42 -> { set(a[0], stage.playerX()); set(a[1], stage.playerZ()); }
            case 0x43 -> result(stage.partySize());
            case 0x44 -> result(stage.give(value(a[0]), value(a[1])) ? 1 : 0);
            case 0x45 -> result(stage.take(value(a[0]), value(a[1])) ? 1 : 0);
            case 0x46, 0x49, 0x4B, 0x4E -> { if (op == 0x49) stage.give(value(a[0]), value(a[1])); result(1); }
            case 0x47 -> result(stage.has(value(a[0]), value(a[1])) ? 1 : 0);
            case 0x48 -> result(book.item(value(a[0])).pocket());
            case 0x4A, 0x4C, 0x4D -> result(0);
            case 0x4F, 0x50 -> { lastMoved = value(a[0]); lastMap = op == 0x50 ? a[2] << 8 | a[3] : -1; stage.on(lastMap); stage.move(lastMoved, target(a[1])); stage.on(-1); }
            case 0x51, 0x52 -> { int who = value(a[0]); if (who != 0) { lastMoved = who; lastMap = op == 0x52 ? a[1] << 8 | a[2] : -1; } wait = Wait.STEPS; }
            case 0x53, 0x54 -> { if (op == 0x54) stage.on(a[1] << 8 | a[2]); int who = value(a[0]); story.flag(stage.flagOf(who), true); stage.remove(who); stage.on(-1); }
            case 0x55, 0x56 -> { if (op == 0x56) stage.on(a[1] << 8 | a[2]); stage.add(value(a[0])); stage.on(-1); }
            case 0x57 -> stage.place(value(a[0]), value(a[1]), value(a[2]), false);
            case 0x63 -> stage.place(value(a[0]), value(a[1]), value(a[2]), true);
            case 0x58, 0x59 -> { stage.on(a[1] << 8 | a[2]); stage.show(value(a[0]), op == 0x58); stage.on(-1); }
            case 0x5A -> { if (person > 0) stage.facePlayer(person); }
            case 0x5B -> stage.face(value(a[0]), Math.max(0, a[1] - 1) & 3);
            case 0x5C -> trainer(a);
            case 0x60 -> compared = story.beaten(value(a[0])) ? 1 : 0;
            case 0x61 -> story.flag(Story.TRAINERS + value(a[0]), true);
            case 0x62 -> story.flag(Story.TRAINERS + value(a[0]), false);
            case 0x65 -> stage.habit(value(a[0]), a[1]);
            case 0x66, 0x6D -> { if (shown) wait = Wait.TEXT; }
            case 0x67, 0xDB, 0x9B, 0xBD -> say(text(a[0] == 0 ? target(local[0]) : target(a[0])));
            case 0xDF -> { say(text(target(a[0]))); wait = Wait.TEXT; }
            case 0x78 -> say(braille(target(a[0])));
            case 0x68, 0xDA -> { shown = false; stage.closeText(); }
            case 0x69, 0x6A, 0xD9 -> stage.freeze(true);
            case 0x6B, 0x6C -> { shown = false; stage.closeText(); stage.freeze(false); }
            case 0x6E -> { stage.ask(null, List.of("Yes", "No"), true); await(r -> result(r == 0 ? 1 : 0)); }
            case 0x6F, 0x70, 0x71 -> menu(book.choices(a[2], this::fill), a[a.length - 1] == 0);
            case 0x79 -> result(stage.givePokemon(value(a[0]), a[1], value(a[2]), false));
            case 0x7A -> result(stage.givePokemon(value(a[0]), 5, 0, true));
            case 0x7C -> { int slot = stage.slotWithMove(a[0]); result(slot); if (slot < 6) set(0x8004, stage.speciesAt(slot)); }
            case 0x7D -> word(a[0], book.species(value(a[1])));
            case 0x7E -> word(a[0], book.species(stage.speciesAt(0)));
            case 0x7F -> word(a[0], stage.nameAt(value(a[1])));
            case 0x80, 0xE2 -> word(a[0], book.item(value(a[1])).name());
            case 0x82 -> word(a[0], book.move(value(a[1])));
            case 0x83 -> word(a[0], "" + value(a[1]));
            case 0x84 -> word(a[0], book.phrase(value(a[1])));
            case 0x85, 0xBF -> word(a[0], text(target(a[1])));
            case 0xDD, 0xDE -> { Book.Trainer t = book.trainer(value(a[1])); word(a[0], t == null ? "" : op == 0xDD ? t.kind() : t.name()); }
            case 0x86 -> {
                List<Integer> goods = new ArrayList<>();
                for (int o = target(a[0]); o > 0 && rom.u16(o) != 0 && goods.size() < 40; o += 2) goods.add(rom.u16(o));
                stage.shop(goods);
                await(r -> { });
            }
            case 0x8A -> { story.trees.put(a[0], a[1]); story.picked.remove(a[0]); }
            case 0x8F -> result((int) (Math.random() * Math.max(1, value(a[0]))));
            case 0x90 -> { if (a[1] == 0) story.money = Math.min(9999999, story.money + a[0]); }
            case 0x91 -> { if (a[1] == 0) story.money = Math.max(0, story.money - a[0]); }
            case 0x92 -> result(a[1] != 0 || story.money >= a[0] ? 1 : 0);
            case 0x97, 0x98, 0xDC -> { stage.fade((a[0] & 1) == 1); sleep(8); }
            case 0x9C -> { if (a[0] == 9) stage.sound(0, false); }
            case 0x9F -> story.heal = value(a[0]);
            case 0xA0 -> result(story.girl ? 1 : 0);
            case 0xA1 -> stage.cry(value(a[0]));
            case 0xA2 -> stage.tile(value(a[0]), value(a[1]), value(a[2]) & 0x3FF, value(a[3]) != 0);
            case 0xB3 -> set(a[0], story.coins);
            case 0xB4 -> { story.coins = Math.min(9999, story.coins + value(a[0])); result(0); }
            case 0xB5 -> { boolean enough = story.coins >= value(a[0]); if (enough) story.coins -= value(a[0]); result(enough ? 0 : 1); }
            case 0xB6 -> wildFoe = new int[] {a[0], a[1], a[2]};
            case 0xB7 -> { if (wildFoe != null) wildBattle(wildFoe[0], wildFoe[1], wildFoe[2]); }
            case 0xCF, 0xCE, 0x96 -> result(0);
            default -> stage.skipped("command", op); // music, weather, lights, contests and other things that have no place here
        }
        if (at == from) ended = true;
    }
    private int coordinate(int v) { return (short) (v >= 0x4000 && v <= 0x8015 ? story.var(v) : v); }

    void say(String text) {
        if (text.isBlank()) return;
        shown = true;
        stage.say(text);
    }
    void menu(List<String> answers, boolean canCancel) {
        if (answers.isEmpty()) { result(127); return; }
        stage.ask(null, answers, canCancel);
        await(r -> result(r < 0 ? 127 : r));
    }
    private String braille(int o) { return "The wall is covered in raised dots."; }

    /** The Pokemon that the script set up just before. */
    void legendaryBattle() { if (wildFoe != null) wildBattle(wildFoe[0], wildFoe[1], wildFoe[2]); }
    void wildBattle(int species, int level, int item) {
        wildFoe = null;
        stage.fightWild(species, level, item);
        await(r -> { specials.outcome = r; result(r); if (r == 2) { stage.whiteOut(); ended = true; } });
    }

    /** Two trainers right after each other, with a rest in between: a fight that others would share with you. */
    void twoBattles(int first, int second) {
        stage.heal();
        stage.fight(book.trainer(first));
        await(r -> {
            if (r != 1) { lost(r); return; }
            stage.heal();
            stage.fight(book.trainer(second));
            await(q -> { if (q != 1) lost(q); else { specials.outcome = 1; result(1); } });
        });
    }
    private void lost(int how) { stage.whiteOut(); ended = true; }

    // ---- trainers ----

    static int texts(int type) { return switch (type) { case 1, 2, 4, 7 -> 3; case 3 -> 1; case 6, 8 -> 4; default -> 2; }; }

    /** The command that starts nearly every trainer's script, followed by what they say. */
    private void trainer(int[] a) {
        int type = a[0], id = value(a[1]), first = at;
        at += texts(type) * 4;
        Book.Trainer t = book.trainer(id);
        if (type >= 9 || t == null) { ended = true; return; }
        boolean goesOn = type == 1 || type == 2 || type == 6 || type == 8, pair = type == 4 || type == 6 || type == 7 || type == 8;
        // Already beaten: the script simply carries on after this command.
        if (story.beaten(id)) return;
        String intro = type == 3 ? "" : text(rom.ptr(first)), lost = text(rom.ptr(first + (type == 3 ? 0 : 4)));
        int next = goesOn ? rom.ptr(first + (pair ? 12 : 8)) : -1;
        stage.freeze(true);
        if (person > 0) stage.facePlayer(person);
        if (stage.ableToFight() < (pair ? 2 : 1)) {
            say(pair && stage.partySize() > 0 ? text(rom.ptr(first + 8)) : "You need a Pokémon that can fight first!");
            finish();
            return;
        }
        if (!intro.isEmpty()) say(intro);
        after = () -> {
            stage.closeText();
            stage.fight(t);
            await(r -> {
                if (r == 1) {
                    story.flag(Story.TRAINERS + id, true);
                    story.money = Math.min(9999999, story.money + t.prize());
                    say(lost.isEmpty() ? "You won!" : lost);
                    stage.log("won against " + t.title());
                    after = () -> { say("You got $" + t.prize() + " for winning!"); if (next >= 0) { at = next; wait = Wait.TEXT; } else finish(); };
                    pending();
                } else if (r == 2) { stage.whiteOut(); ended = true; }
                else { stage.freeze(false); ended = true; }
            });
        };
        pending();
    }
    /** Something to do as soon as the text has been read. */
    private Runnable after;
    private void pending() { wait = Wait.TEXT; }
    private void finish() {
        after = () -> { stage.closeText(); stage.freeze(false); ended = true; };
        pending();
    }
}

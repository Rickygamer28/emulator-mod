package hoenncraft.core;

import java.util.List;

/**
 * Where a script plays: the part that knows about the world, the player and their Pokemon. Whatever takes time returns
 * true, and the script then waits until {@link Script#resume} is called.
 */
public interface Stage {
    int PLAYER = 255;

    String playerName();
    /** Shows a text; form feeds separate the boxes. */
    void say(String text);
    /** Has the player read everything that was said? */
    boolean read();
    void closeText();
    void ask(String text, List<String> answers, boolean canCancel);
    /** The same for choosing one of three Pokemon, which deserves a picture. */
    default void askStarter(String text, List<String> names, int[] species) { ask(text, names, false); }
    /** The text entered or the answer chosen last. */
    void askName(String title);

    void freeze(boolean on);
    void fade(boolean dark);
    void sound(int id, boolean fanfare);
    void cry(int species);

    /** The next orders are for somebody on this map, which need not be the one the player is on; -1 ends that. */
    default void on(int map) { }
    /** Lets someone walk, following the game's own list of steps. */
    void move(int person, int steps);
    boolean moving(int person);
    void face(int person, int direction);
    void facePlayer(int person);
    void show(int person, boolean visible);
    void add(int person);
    void remove(int person);
    void place(int person, int x, int z, boolean forGood);
    void habit(int person, int movement);
    int flagOf(int person);
    int playerX();
    int playerZ();
    int playerFacing();

    void warp(int group, int map, int door, int x, int z);
    void tile(int x, int z, int id, boolean solid);
    /** The number of the tile at a cell right now, after everything scripts have done to it. */
    int tileAt(int x, int z);

    boolean give(int item, int count);
    boolean take(int item, int count);
    boolean has(int item, int count);
    void shop(List<Integer> items);

    int partySize();
    int ableToFight();
    void heal();
    /** @return 0 it joined the party, 1 it went to the PC, 2 there was no room */
    int givePokemon(int species, int level, int item, boolean egg);
    int slotWithMove(int move);
    int speciesAt(int slot);
    String nameAt(int slot);
    void storage();
    void choosePokemon();
    void trade(int slot, Book.Trade trade);
    void nickname(int slot, String name);

    /** Ends with resume(1) when won, 2 when lost, 4 when someone ran, 7 when it was caught. */
    void fight(Book.Trainer trainer);
    void fightWild(int species, int level, int item);
    void whiteOut();
    long day();
    void log(String text);
    /** A script asked for something this mod does not do. Only the self-test wants to know. */
    default void skipped(String kind, int number) { }
}

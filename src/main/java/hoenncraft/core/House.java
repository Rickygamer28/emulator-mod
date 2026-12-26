package hoenncraft.core;

/**
 * One building. The bottom rows of its picture are the front wall and the rest is the roof; the two materials cover
 * the sides and the back.
 */
final class House {
    final int floor, wallRows, wide, deep;
    final String name;
    final int[] picture;
    int[] wall, roof;
    /** The roof material as a whole tile, and whether the roof carries on over ground you can walk on. */
    int[] roofTile;
    boolean overhang;

    House(int floor, int wallRows, int wide, int deep, String name, int[] picture) {
        this.floor = floor;
        this.wallRows = wallRows;
        this.wide = wide;
        this.deep = deep;
        this.name = name;
        this.picture = picture;
    }
}

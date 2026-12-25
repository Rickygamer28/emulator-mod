package hoenncraft.core;

/**
 * One building. The bottom rows of its picture are the front wall and the rest is the roof; the two materials cover
 * the sides and the back.
 */
final class House {
    final int floor, wallRows;
    int[] wall, roof;

    House(int floor, int wallRows) {
        this.floor = floor;
        this.wallRows = wallRows;
    }
}

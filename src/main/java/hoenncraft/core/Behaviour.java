package hoenncraft.core;

/** The game's own labels for what a tile does. */
final class Behaviour {
    static final int TALL_GRASS = 2, LONG_GRASS = 3, DEEP_SAND = 6, SHALLOW_WATER = 23,
        ICE = 32, SAND = 33, ASH_GRASS = 36, FOOTPRINTS = 37, THIN_ICE = 38, CRACKED_ICE = 39,
        TELEVISION = 134, BED = 192, CAVE_DOOR = 96, HOUSE_DOOR = 105, WATER_DOOR = 108, GYM_DOOR = 141, LEDGE_SOUTH = 59, ESCALATOR_UP = 106;

    /** Bookshelves, shop shelves, computers and wall maps: nearly all front. */
    static boolean isTall(int b) { return b == 131 || b == 133 || b >= 224 && b <= 226 || b == 229; }
    /** Shop and reception counters. */
    static boolean isLow(int b) { return b == 128; }
    static boolean isWater(int b) { return b >= 16 && b <= 21 || b == 24 || b == 26 || b >= 80 && b <= 83; }
    static boolean isLedge(int b) { return b >= 56 && b <= 63; }
    /** Which way a ledge goes down; ways are 0 south, 1 north, 2 west and 3 east. */
    static boolean down(int b, int way) {
        return switch (way) { case 0 -> b == 59 || b == 62 || b == 63; case 1 -> b == 58 || b == 60 || b == 61; case 2 -> b == 57 || b == 61 || b == 63; default -> b == 56 || b == 60 || b == 62; };
    }
    /** Tiles with a closed side: 48 to 55 like a low fence, and beds, which you only get into from the side. */
    static boolean shut(int b, int way) {
        return switch (way) {
            case 0 -> b == 51 || b == 54 || b == 55 || b == BED;
            case 1 -> b == 50 || b == 52 || b == 53 || b == BED;
            case 2 -> b == 49 || b == 53 || b == 55 || b == BED + 1;
            default -> b == 48 || b == 52 || b == 54 || b == BED + 1;
        };
    }
    static boolean isBridge(int b) { return b >= 112 && b <= 120 || b >= 122 && b <= 125 || b == 127; }
    static boolean isBuildingDoor(int b) { return b == HOUSE_DOOR || b == GYM_DOOR; }
    static boolean isDoor(int b) { return isBuildingDoor(b) || b == CAVE_DOOR || b == WATER_DOOR; }
    /** Doors, ladders, exit mats, escalators and warp pads. */
    static boolean isWarp(int b) {
        return b == 13 || b == 14 || b == 27 || b == 28 || b == 41 || b >= 96 && b <= 101 || b >= 103 && b <= 110 || b == GYM_DOOR;
    }
}

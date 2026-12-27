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
    static boolean isBridge(int b) { return b >= 112 && b <= 120 || b >= 122 && b <= 125 || b == 127; }
    static boolean isBuildingDoor(int b) { return b == HOUSE_DOOR || b == GYM_DOOR; }
    static boolean isDoor(int b) { return isBuildingDoor(b) || b == CAVE_DOOR || b == WATER_DOOR; }
    /** Doors, ladders, exit mats, escalators and warp pads. */
    static boolean isWarp(int b) {
        return b == 13 || b == 14 || b == 27 || b == 28 || b == 41 || b >= 96 && b <= 101 || b >= 103 && b <= 110 || b == GYM_DOOR;
    }
}

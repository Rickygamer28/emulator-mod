package hoenncraft.core;

/** Rough colour checks, used to tell trees and cliffs from everything else. */
final class Colours {
    static boolean isGreen(int c) {
        int r = c >> 16 & 255, g = c >> 8 & 255, b = c & 255;
        return g * 10 > r * 11 && g * 10 > b * 11;
    }
    /** Browns, tans and greys: cliffs and boulders rather than something painted. */
    static boolean isEarthy(int c) {
        int r = c >> 16 & 255, g = c >> 8 & 255, b = c & 255;
        int max = Math.max(r, Math.max(g, b)), min = Math.min(r, Math.min(g, b));
        if (max > 225 && max - min < 40) return false;
        return max - min < 22 || r >= g && g >= b && g * 100 > r * 62;
    }
    /** Dull bluish greys too: on the coast these are rocks, not something painted. */
    static boolean isRocky(int c) {
        int r = c >> 16 & 255, g = c >> 8 & 255, b = c & 255;
        int max = Math.max(r, Math.max(g, b)), min = Math.min(r, Math.min(g, b));
        return isEarthy(c) || max < 210 && max - min < 60;
    }
}

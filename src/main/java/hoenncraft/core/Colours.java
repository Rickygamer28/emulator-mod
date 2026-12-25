package hoenncraft.core;

/** Picks the Minecraft block that looks most like a colour. */
final class Colours {
    private static final Object[] OUTDOOR = {
        0xDBCFA3, "sand", 0xBE6621, "red_sand", 0x8E6B50, "packed_mud", 0x866043, "coarse_dirt", 0x945A3C, "dirt_path",
        0x7D7D7D, "stone", 0x9F9F9F, "smooth_stone", 0xCFD5D6, "white_concrete", 0x84807E, "gravel", 0xE0DBAB, "smooth_sandstone",
        0x246AA8, "light_blue_concrete", 0x37393D, "gray_concrete", 0x98613F, "terracotta" };
    private static final Object[] ROCK = {
        0x7D7D7D, "stone", 0x8E6B50, "packed_mud", 0xD8CB9B, "sandstone", 0x98613F, "terracotta", 0xB5613F, "red_sandstone",
        0x505050, "deepslate", 0x888888, "andesite", 0xBCBCBC, "diorite", 0x95674F, "granite" };
    private static final Object[] BUILT = {
        0xDFE3E4, "white_concrete", 0xE06100, "orange_concrete", 0xA9309F, "magenta_concrete", 0x2389C6, "light_blue_concrete",
        0xF0AF15, "yellow_concrete", 0x5EA818, "lime_concrete", 0xD5658E, "pink_concrete", 0x36393D, "gray_concrete",
        0x7D7D73, "light_gray_concrete", 0x157788, "cyan_concrete", 0x641F9C, "purple_concrete", 0x2C2E8F, "blue_concrete",
        0x603B1F, "brown_concrete", 0x495B24, "green_concrete", 0x8E2020, "red_concrete", 0x080A0F, "black_concrete",
        0xA2824E, "oak_planks", 0xC0AF79, "birch_planks", 0x735431, "spruce_planks", 0xA85A32, "acacia_planks",
        0xD1B1A1, "white_terracotta", 0x98613F, "terracotta", 0xA25325, "orange_terracotta", 0x8F3D2E, "red_terracotta",
        0xBA8523, "yellow_terracotta", 0x716C89, "light_blue_terracotta", 0xEBE5DE, "quartz_block", 0x9F9F9F, "smooth_stone",
        0x3AAFD9, "light_blue_wool", 0xF8C527, "yellow_wool", 0xED8DAC, "pink_wool", 0x70B919, "lime_wool",
        0xE2B2AE, "cherry_planks", 0x639C97, "prismarine" };

    private static final Object[] WALL = {
        0xE8E8E0, "smooth_quartz", 0xD1B1A1, "white_terracotta", 0xC0AF79, "birch_planks", 0xE0DBAB, "smooth_sandstone",
        0x9F9F9F, "smooth_stone", 0xA2824E, "oak_planks", 0x7A7A7A, "stone_bricks", 0x8E6B50, "packed_mud" };

    static String wall(int c) { return nearest(WALL, c); }

    /** 0 to 359, going red, yellow, green, blue. */
    static int hue(int c) {
        int r = c >> 16 & 255, g = c >> 8 & 255, b = c & 255;
        int max = Math.max(r, Math.max(g, b)), d = max - Math.min(r, Math.min(g, b));
        if (d == 0) return 0;
        int h = max == r ? 60 * (g - b) / d : max == g ? 120 + 60 * (b - r) / d : 240 + 60 * (r - g) / d;
        return Math.floorMod(h, 360);
    }

    /** Dull bluish greys too: on the coast these are rocks, not something painted. */
    static boolean isRocky(int c) {
        int r = c >> 16 & 255, g = c >> 8 & 255, b = c & 255;
        int max = Math.max(r, Math.max(g, b)), min = Math.min(r, Math.min(g, b));
        return isEarthy(c) || max < 210 && max - min < 60;
    }

    /** Every block these lists can produce. */
    static java.util.List<String> all() {
        java.util.List<String> names = new java.util.ArrayList<>();
        for (Object[] list : new Object[][] {OUTDOOR, ROCK, BUILT, WALL}) for (int i = 1; i < list.length; i += 2) names.add((String) list[i]);
        return names;
    }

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
    static String ground(int c) { return isGreen(c) ? "grass_block" : nearest(OUTDOOR, c); }
    /** Cliffs get a natural mix instead of one flat colour. */
    static String rock(int c, int noise) {
        int r = c >> 16 & 255, g = c >> 8 & 255, b = c & 255;
        boolean brown = r > b + 25;
        String[] mix = brown
            ? r + g + b > 480 ? new String[] {"sandstone", "smooth_sandstone", "sandstone", "packed_mud"}
                              : new String[] {"packed_mud", "packed_mud", "coarse_dirt", "terracotta", "granite"}
            : r + g + b > 260 ? new String[] {"stone", "stone", "andesite", "cobblestone"}
                              : new String[] {"deepslate", "cobbled_deepslate", "tuff"};
        return mix[Math.floorMod(noise, mix.length)];
    }
    static String built(int c) { return nearest(BUILT, c); }

    private static String nearest(Object[] list, int c) {
        String best = null;
        long bestD = Long.MAX_VALUE;
        for (int i = 0; i < list.length; i += 2) {
            int o = (Integer) list[i];
            int rm = ((o >> 16 & 255) + (c >> 16 & 255)) / 2;
            int dr = (o >> 16 & 255) - (c >> 16 & 255), dg = (o >> 8 & 255) - (c >> 8 & 255), db = (o & 255) - (c & 255);
            long dist = (long) (512 + rm) * dr * dr / 256 + 4L * dg * dg + (long) (767 - rm) * db * db / 256;
            if (dist < bestD) { bestD = dist; best = (String) list[i + 1]; }
        }
        return best;
    }
}

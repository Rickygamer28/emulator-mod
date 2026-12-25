package hoenncraft.core;

/** How one building should look. A roof is either real stairs or, for colours that have none, stepped blocks. */
record House(int doorX, int width, int floor, String wall, String roof, String roofStairs) {
    static House of(int doorX, int width, int floor, int wallColour, int roofColour) {
        String[] roof = roof(roofColour);
        return new House(doorX, width, floor, Colours.wall(wallColour), roof[0], roof[1]);
    }

    private static String[] roof(int c) {
        int r = c >> 16 & 255, g = c >> 8 & 255, b = c & 255;
        int max = Math.max(r, Math.max(g, b)), min = Math.min(r, Math.min(g, b));
        int hue = Colours.hue(c);
        if (max - min < 30) return max > 150 ? new String[] {"stone_bricks", "stone_brick_stairs"} : new String[] {"deepslate_tiles", "deepslate_tile_stairs"};
        if (hue < 14 || hue >= 340) return new String[] {"red_concrete", null};
        if (hue < 45) return max > 190 ? new String[] {"acacia_planks", "acacia_stairs"} : new String[] {"spruce_planks", "spruce_stairs"};
        if (hue < 70) return new String[] {"birch_planks", "birch_stairs"};
        if (hue < 165) return new String[] {"dark_prismarine", "dark_prismarine_stairs"};
        if (hue < 192) return new String[] {"warped_planks", "warped_stairs"};
        if (hue < 255) return new String[] {max > 170 ? "light_blue_concrete" : "blue_concrete", null};
        if (hue < 300) return new String[] {"purpur_block", "purpur_stairs"};
        return new String[] {"cherry_planks", "cherry_stairs"};
    }

    static java.util.List<String> names() {
        java.util.List<String> all = new java.util.ArrayList<>();
        for (int c : new int[] {0xC0C0C0, 0x404040, 0xE02020, 0xE08030, 0x805020, 0xE0D040, 0x40A040, 0x40C0B0, 0x3090E0, 0x203080, 0x9040D0, 0xE060B0}) {
            String[] r = roof(c);
            all.add(r[0]);
            if (r[1] != null) { all.add(r[1] + "[facing=north]"); all.add(r[1] + "[facing=south]"); }
        }
        return all;
    }
}

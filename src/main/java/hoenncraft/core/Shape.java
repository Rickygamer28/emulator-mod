package hoenncraft.core;

import java.util.Locale;

/** The 3D forms that are not plain cubes, described as Minecraft model elements (16 units to a block). */
public enum Shape {
    CUBE,
    // A tree covers 2x2 cells and is two blocks tall; each cell holds one corner of it.
    TREE_LOW_LEFT_BACK, TREE_LOW_RIGHT_BACK, TREE_LOW_LEFT_FRONT, TREE_LOW_RIGHT_FRONT,
    TREE_HIGH_LEFT_BACK, TREE_HIGH_RIGHT_BACK, TREE_HIGH_LEFT_FRONT, TREE_HIGH_RIGHT_FRONT,
    // Roof slopes climb half a block per cell, so there is a lower and an upper version of each.
    ROOF_FRONT_LOWER, ROOF_FRONT_UPPER, ROOF_BACK_LOWER, ROOF_BACK_UPPER, ROOF_RIDGE_LOWER, ROOF_RIDGE_UPPER,
    // A narrow tree on a single cell, for the odd ones that do not come in a full 2x2.
    TREE_SINGLE_LOW, TREE_SINGLE_HIGH;

    /** From, to (height) and how far in from the edge of the tree. */
    private static final int[][] LOW = {{10, 12, 4}, {12, 15, 2}, {15, 16, 1}};
    private static final int[][] HIGH = {{0, 7, 1}, {7, 10, 2}, {10, 12, 4}, {12, 14, 7}, {14, 15, 10}};
    private static final int TRUNK = 5;

    static Shape tree(boolean high, boolean right, boolean front) { return values()[1 + (high ? 4 : 0) + (front ? 2 : 0) + (right ? 1 : 0)]; }
    static Shape roof(int side, boolean upper) { return values()[9 + side * 2 + (upper ? 1 : 0)]; }

    public String id() { return "shape_" + name().toLowerCase(Locale.ROOT); }

    public String model() {
        StringBuilder s = new StringBuilder();
        if (ordinal() <= 8) {
            int n = ordinal() - 1;
            boolean high = n >= 4, front = (n & 2) != 0, right = (n & 1) != 0;
            if (!high) corner(s, 0, 10, 16 - TRUNK, right, front, false);
            for (int[] band : high ? HIGH : LOW) corner(s, band[0], band[1], band[2], right, front, band[0] == 10 && !high);
        } else if (this == TREE_SINGLE_LOW) {
            single(s, 0, 10, 5);
            single(s, 10, 13, 2);
            single(s, 13, 16, 0);
        } else if (this == TREE_SINGLE_HIGH) {
            int[][] bands = {{0, 7, 0}, {7, 10, 1}, {10, 13, 3}, {13, 15, 5}};
            for (int[] b : bands) single(s, b[0], b[1], b[2]);
        } else {
            int n = ordinal() - 9, base = (n & 1) * 8;
            int[] climb = n < 2 ? new int[] {8, 6, 4, 2} : n < 4 ? new int[] {2, 4, 6, 8} : new int[] {2, 4, 4, 2};
            for (int i = 0; i < 4; i++) box(s, 0, 0, i * 4, 16, base + climb[i], i * 4 + 4, "south", "north", "west", "east", "up");
        }
        return "{\"ambientocclusion\":false,\"render_type\":\"minecraft:solid\",\"textures\":{\"particle\":\"#south\"},\"elements\":[" + s.substring(1) + "]}";
    }

    private static void single(StringBuilder s, int y0, int y1, int inset) {
        box(s, inset, y0, inset, 16 - inset, y1, 16 - inset, "south", "north", "west", "east", "up", "down");
    }

    /** One layer of a tree corner, showing only its outer sides. */
    private static void corner(StringBuilder s, int y0, int y1, int inset, boolean right, boolean front, boolean bottom) {
        int x0 = right ? 0 : inset, x1 = right ? 16 - inset : 16, z0 = front ? 0 : inset, z1 = front ? 16 - inset : 16;
        String a = right ? "east" : "west", b = front ? "south" : "north";
        if (bottom) box(s, x0, y0, z0, x1, y1, z1, a, b, "up", "down");
        else box(s, x0, y0, z0, x1, y1, z1, a, b, "up");
    }

    private static void box(StringBuilder s, int x0, int y0, int z0, int x1, int y1, int z1, String... faces) {
        // Trees are drawn at tile size, and a tile is two blocks wide. Roof pieces are already the size of a block.
        int k = faces.length == 5 ? 1 : 2;
        s.append(",{\"from\":[" + x0 * k + "," + y0 * k + "," + z0 * k + "],\"to\":[" + x1 * k + "," + y1 * k + "," + z1 * k + "],\"faces\":{");
        for (int i = 0; i < faces.length; i++) {
            int[] uv = switch (faces[i]) {
                case "south" -> new int[] {x0, 16 - y1, x1, 16 - y0};
                case "north" -> new int[] {16 - x1, 16 - y1, 16 - x0, 16 - y0};
                case "west" -> new int[] {z0, 16 - y1, z1, 16 - y0};
                case "east" -> new int[] {16 - z1, 16 - y1, 16 - z0, 16 - y0};
                default -> new int[] {x0, z0, x1, z1};
            };
            s.append(i == 0 ? "" : ",").append("\"").append(faces[i]).append("\":{\"uv\":").append(java.util.Arrays.toString(uv))
                .append(",\"texture\":\"#").append(faces[i].equals("down") ? "up" : faces[i]).append("\"}");
        }
        s.append("}}");
    }

    /** Gives a flat picture some thickness, pixel by pixel: signs, posts and plants. Two blocks tall and wide. */
    public static String standing(int[] px, String texture) {
        StringBuilder s = new StringBuilder();
        boolean[] done = new boolean[256];
        for (int y = 0; y < 16; y++) for (int x = 0; x < 16; x++) {
            if (done[y * 16 + x] || px[y * 16 + x] == 0) continue;
            int x1 = x, y1 = y + 1;
            while (x1 < 16 && px[y * 16 + x1] != 0 && !done[y * 16 + x1]) x1++;
            grow:
            for (; y1 < 16; y1++) for (int i = x; i < x1; i++) if (px[y1 * 16 + i] == 0 || done[y1 * 16 + i]) break grow;
            for (int b = y; b < y1; b++) for (int a = x; a < x1; a++) done[b * 16 + a] = true;
            s.append(",{\"from\":[" + x * 2 + "," + (16 - y1) * 2 + ",14],\"to\":[" + x1 * 2 + "," + (16 - y) * 2 + ",18],\"faces\":{");
            int[][] uv = {{x, y, x1, y1}, {x1, y, x, y1}, {x, y, x + 1, y1}, {x1 - 1, y, x1, y1}, {x, y, x1, y + 1}, {x, y1 - 1, x1, y1}};
            String[] names = {"south", "north", "west", "east", "up", "down"};
            for (int f = 0; f < 6; f++) s.append(f == 0 ? "" : ",").append("\"" + names[f] + "\":{\"uv\":" + java.util.Arrays.toString(uv[f]) + ",\"texture\":\"#all\"}");
            s.append("}}");
        }
        return "{\"ambientocclusion\":false,\"textures\":{\"all\":\"" + texture + "\",\"particle\":\"" + texture + "\"},\"elements\":[" + (s.isEmpty() ? "" : s.substring(1)) + "]}";
    }
}

package hoenncraft.core;

import java.util.Locale;

/** The 3D forms that are not plain cubes, described as Minecraft model elements (16 units to a block). */
public enum Shape {
    CUBE,
    // A narrow tree on a single cell, for the odd ones that do not come in a full 2x2.
    TREE_SINGLE_LOW, TREE_SINGLE_HIGH,
    /** A cube that is as bright from below as from above. */
    CEILING;

    public String id() { return "shape_" + name().toLowerCase(Locale.ROOT); }

    public String model() {
        if (this == CEILING) return "{\"ambientocclusion\":false,\"render_type\":\"minecraft:solid\",\"textures\":{\"particle\":\"#south\"},\"elements\":[{\"from\":[0,0,0],\"to\":[16,16,16],\"shade\":false,\"faces\":{\"down\":{\"uv\":[0,0,16,16],\"texture\":\"#up\",\"cullface\":\"down\"}}}]}";
        StringBuilder s = new StringBuilder();
        int[][] low = {{0, 8, 5}, {8, 11, 3}, {11, 16, 0}}, high = {{0, 6, 0}, {6, 9, 1}, {9, 12, 3}, {12, 14, 5}};
        for (int[] b : this == TREE_SINGLE_LOW ? low : high) single(s, b[0], b[1], b[2]);
        return "{\"ambientocclusion\":false,\"render_type\":\"minecraft:solid\",\"textures\":{\"particle\":\"#south\"},\"elements\":[" + s.substring(1) + "]}";
    }

    private static void single(StringBuilder s, int y0, int y1, int inset) {
        box(s, inset, y0, inset, 16 - inset, y1, 16 - inset, "south", "north", "west", "east", "up", "down");
    }

    private static void box(StringBuilder s, int x0, int y0, int z0, int x1, int y1, int z1, String... faces) {
        int k = 2; // a tile is two blocks wide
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
}

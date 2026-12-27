package hoenncraft.core;

import java.nio.IntBuffer;
import java.util.ArrayList;
import java.util.List;

/** One tile-sized chunk of an object's model. The model text refers to its pictures as #t0, #t1 and so on. */
public record Piece(String elements, List<int[]> textures) {
    /** The elements, moved so that they still line up when the block sits in another corner of the tile,
     * or (marked with a d) one block higher than the thing it shows. */
    public String placedElements() {
        int at = elements.lastIndexOf('@');
        if (at < 0) return elements;
        int slot = elements.charAt(at + 1) - '0', dx = (slot >> 1) * 16, dz = (slot & 1) * 16, dy = elements.endsWith("d") ? 16 : 0;
        return java.util.regex.Pattern.compile("(\"(?:from|to|origin)\":\\[)(-?\\d+),(-?\\d+),(-?\\d+)").matcher(elements.substring(0, at))
            .replaceAll(m -> m.group(1) + (Integer.parseInt(m.group(2)) - dx) + "," + (Integer.parseInt(m.group(3)) - dy) + "," + (Integer.parseInt(m.group(4)) - dz));
    }

    List<Object> key() {
        List<Object> key = new ArrayList<>();
        key.add(elements);
        for (int[] t : textures) key.add(IntBuffer.wrap(t));
        return key;
    }
}

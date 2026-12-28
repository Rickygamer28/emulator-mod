package hoenncraft.core;

import java.io.ByteArrayOutputStream;
import java.nio.ByteBuffer;
import java.nio.IntBuffer;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.zip.CRC32;
import java.util.zip.Deflater;

/**
 * Hands out a block for every picture the world needs. Minecraft wants its blocks registered before any game file is
 * read, so there is a fixed stock of numbered blocks and this decides which picture each one shows.
 */
public final class Art {
    public static final int PER_BLOCK = 256;

    public enum Family {
        /** Solid cube. */ GROUND(120),
        /** Flat picture lying on top of water. */ FLAT(8),
        /** Part of an object that blocks the way. */ OBJECT(72),
        /** Part of an object that hangs over open floor. */ OVER(24),
        /** Upright pixel model you can walk through. */ GRASS(2),
        /** Narrow trees and ceilings. */ MODEL(6),
        /** Part of a building. */ BUILDING(48);

        public final int blocks;
        Family(int blocks) { this.blocks = blocks; }
        public String id(int block) { return name().toLowerCase(java.util.Locale.ROOT) + "_" + block; }
    }

    /** What each side of a block shows. */
    public record Skin(int[] south, int[] north, int[] west, int[] east, int[] top, Shape shape) {
        Skin(int[] south, int[] north, int[] west, int[] east, int[] top) { this(south, north, west, east, top, Shape.CUBE); }
        static Skin all(int[] px) { return new Skin(px, px, px, px, px); }
        public boolean same() { return south == north && south == west && south == east && south == top; }
        List<Object> key() {
            return List.of(shape, IntBuffer.wrap(south), IntBuffer.wrap(north), IntBuffer.wrap(west), IntBuffer.wrap(east), IntBuffer.wrap(top));
        }
    }

    private final Map<Family, List<Piece>> pieces = new HashMap<>();
    private final Map<Family, List<Skin>> skins = new HashMap<>();
    private final Map<Family, Map<List<Object>, String>> names = new HashMap<>();
    private boolean closed;
    private int refused;

    Art() {
        for (Family f : Family.values()) {
            skins.put(f, new ArrayList<>());
            pieces.put(f, new ArrayList<>());
            names.put(f, new HashMap<>());
        }
    }

    String block(Family family, int[] argb) { return block(family, Skin.all(argb)); }

    /** About how many surfaces a block has. */
    int weight(String block) {
        int open = block.indexOf('['), line = block.lastIndexOf('_', open);
        if (open < 0 || line < 0 || !block.startsWith("hoenncraft:")) return 6;
        try {
            Family f = Family.valueOf(block.substring(11, line).toUpperCase(java.util.Locale.ROOT));
            int n = Integer.parseInt(block.substring(line + 1, open)) * PER_BLOCK + Integer.parseInt(block.substring(block.indexOf('=') + 1, block.length() - 1));
            List<Piece> known = pieces.get(f);
            if (n >= known.size()) return 6;
            return weights.computeIfAbsent(known.get(n), p -> { int c = 0; for (int at = p.elements().indexOf("\"from\""); at >= 0; at = p.elements().indexOf("\"from\"", at + 6)) c++; return c; });
        } catch (IllegalArgumentException e) { return 6; }
    }
    private final Map<Piece, Integer> weights = new java.util.concurrent.ConcurrentHashMap<>();

    /** The block with this skin, or null once the stock has run out. */
    String block(Family family, Skin skin) { return block(family, skin.key(), skins.get(family), skin); }
    String block(Family family, Piece piece) { return block(family, piece.key(), pieces.get(family), piece); }

    private <T> String block(Family family, List<Object> key, List<T> list, T look) {
        Map<List<Object>, String> known = names.get(family);
        String name = known.get(key);
        if (name != null || closed) return name;
        if (list.size() >= family.blocks * PER_BLOCK) { refused++; return null; }
        name = "hoenncraft:" + family.id(list.size() / PER_BLOCK) + "[tile=" + list.size() % PER_BLOCK + "]";
        list.add(look);
        known.put(key, name);
        return name;
    }

    /** From here on the numbering is final, so worlds stay valid however they are explored. */
    void close() { closed = true; }
    boolean closed() { return closed; }

    public List<Skin> skins(Family family) { return skins.get(family); }
    public List<Piece> pieces(Family family) { return pieces.get(family); }
    public int used(Family family) { return skins.get(family).size() + pieces.get(family).size(); }
    public int refused() { return refused; }

    public static byte[] png(int[] argb) { return png(argb, 16, 16); }

    static byte[] png(int[] argb, int w, int h) {
        byte[] raw = new byte[h * (1 + w * 4)];
        for (int y = 0, o = 0; y < h; y++) {
            o++; // no filter
            for (int x = 0; x < w; x++) {
                int c = argb[y * w + x];
                raw[o++] = (byte) (c >> 16);
                raw[o++] = (byte) (c >> 8);
                raw[o++] = (byte) c;
                raw[o++] = (byte) (c >>> 24);
            }
        }
        Deflater deflater = new Deflater();
        deflater.setInput(raw);
        deflater.finish();
        ByteArrayOutputStream packed = new ByteArrayOutputStream();
        byte[] buffer = new byte[8192];
        while (!deflater.finished()) packed.write(buffer, 0, deflater.deflate(buffer));
        deflater.end();
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        out.writeBytes(new byte[] {(byte) 0x89, 'P', 'N', 'G', '\r', '\n', 0x1A, '\n'});
        chunk(out, "IHDR", ByteBuffer.allocate(13).putInt(w).putInt(h).put((byte) 8).put((byte) 6).array());
        chunk(out, "IDAT", packed.toByteArray());
        chunk(out, "IEND", new byte[0]);
        return out.toByteArray();
    }

    private static void chunk(ByteArrayOutputStream out, String type, byte[] data) {
        byte[] body = ByteBuffer.allocate(4 + data.length).put(type.getBytes(java.nio.charset.StandardCharsets.US_ASCII)).put(data).array();
        CRC32 crc = new CRC32();
        crc.update(body);
        out.writeBytes(ByteBuffer.allocate(4).putInt(data.length).array());
        out.writeBytes(body);
        out.writeBytes(ByteBuffer.allocate(4).putInt((int) crc.getValue()).array());
    }
}

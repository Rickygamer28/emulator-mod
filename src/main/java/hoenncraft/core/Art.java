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
        /** Solid cube. */ GROUND(32),
        /** Cube with see-through parts. */ OBJECT(28),
        /** Flat picture lying on top of water. */ FLAT(6),
        /** Upright pixel model that blocks the way. */ STANDING(10),
        /** Upright pixel model you can walk through. */ GRASS(4);

        public final int blocks;
        Family(int blocks) { this.blocks = blocks; }
        public String id(int block) { return name().toLowerCase(java.util.Locale.ROOT) + "_" + block; }
    }

    private final Map<Family, List<int[]>> pictures = new HashMap<>();
    private final Map<Family, Map<IntBuffer, String>> names = new HashMap<>();
    private boolean closed;
    private int refused;

    Art() {
        for (Family f : Family.values()) {
            pictures.put(f, new ArrayList<>());
            names.put(f, new HashMap<>());
        }
    }

    /** The block showing this picture, or null once the stock has run out. */
    String block(Family family, int[] argb) {
        Map<IntBuffer, String> known = names.get(family);
        String name = known.get(IntBuffer.wrap(argb));
        if (name != null || closed) return name;
        List<int[]> list = pictures.get(family);
        if (list.size() >= family.blocks * PER_BLOCK) { refused++; return null; }
        name = "hoenncraft:" + family.id(list.size() / PER_BLOCK) + "[tile=" + list.size() % PER_BLOCK + "]";
        list.add(argb);
        known.put(IntBuffer.wrap(argb), name);
        return name;
    }

    /** From here on the numbering is final, so worlds stay valid however they are explored. */
    void close() { closed = true; }

    public List<int[]> pictures(Family family) { return pictures.get(family); }
    public int refused() { return refused; }

    public static byte[] png(int[] argb) {
        byte[] raw = new byte[16 * 65];
        for (int y = 0, o = 0; y < 16; y++) {
            o++; // no filter
            for (int x = 0; x < 16; x++) {
                int c = argb[y * 16 + x];
                raw[o++] = (byte) (c >> 16);
                raw[o++] = (byte) (c >> 8);
                raw[o++] = (byte) c;
                raw[o++] = (byte) (c >>> 24);
            }
        }
        Deflater deflater = new Deflater();
        deflater.setInput(raw);
        deflater.finish();
        byte[] packed = new byte[2048];
        int n = deflater.deflate(packed);
        deflater.end();
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        out.writeBytes(new byte[] {(byte) 0x89, 'P', 'N', 'G', '\r', '\n', 0x1A, '\n'});
        chunk(out, "IHDR", ByteBuffer.allocate(13).putInt(16).putInt(16).put((byte) 8).put((byte) 6).array());
        chunk(out, "IDAT", java.util.Arrays.copyOf(packed, n));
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

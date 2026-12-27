package hoenncraft.core;

import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Base64;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.UUID;
import javax.imageio.ImageIO;

/**
 * A model the player made in Blockbench to replace an object or building, read from a Blockbench project. Sixteen units
 * are one block. The back left corner of the object's picture on the floor is at 0, 0, 0 and the front looks south.
 */
public final class Custom {
    /** Four corners seen from outside, counterclockwise from the top left; places in blocks, picture spots from 0 to 1. */
    public record Face(float[] xyz, float[] uv, int texture, float nx, float ny, float nz) {
        float middle(int axis) { return (xyz[axis] + xyz[3 + axis] + xyz[6 + axis] + xyz[9 + axis]) / 4; }
    }
    public record Texture(int[] argb, int w, int h) { public byte[] png() { return Art.png(argb, w, h); } }

    private static final int MOST = 60000, WIDEST = 1024;
    public final List<Face> faces = new ArrayList<>();
    public final List<Texture> textures = new ArrayList<>();
    private final List<float[]> units = new ArrayList<>(); // how many picture units a texture is wide and high, after padding
    private final Map<Object, Integer> byName = new HashMap<>();
    private final Map<String, Map<?, ?>> elements = new LinkedHashMap<>(), groups = new HashMap<>();
    private boolean blocky;
    private int blank = -1;

    /** The object a file is for: its code, with anything you like behind it, as in "1A2B3 my house.bbmodel". */
    public static String code(String file) {
        java.util.regex.Matcher m = java.util.regex.Pattern.compile("(?i)([0-9A-Z]{5})([^0-9A-Z].*)?\\.bbmodel").matcher(file);
        return m.matches() ? m.group(1).toUpperCase(java.util.Locale.ROOT) : null;
    }

    public static Custom read(String text) throws IOException {
        if (!(Json.read(text) instanceof Map<?, ?> root)) throw new IllegalArgumentException("this is not a Blockbench project");
        Custom c = new Custom();
        try {
            c.load(root);
        } catch (ClassCastException e) {
            throw new IllegalArgumentException("this is not a Blockbench project this mod understands");
        }
        if (c.faces.isEmpty()) throw new IllegalArgumentException("there is nothing to see in this model");
        return c;
    }

    private static double num(Object o, double or) { return o instanceof Double d && Double.isFinite(d) ? d : or; }
    private static double[] three(Object o, double or) {
        double[] v = {or, or, or};
        if (o instanceof List<?> l) for (int i = 0; i < 3 && i < l.size(); i++) v[i] = num(l.get(i), or);
        return v;
    }
    private static List<?> list(Object o) { return o instanceof List<?> l ? l : List.of(); }
    private static Map<?, ?> map(Object o) { return o instanceof Map<?, ?> m ? m : Map.of(); }

    private void load(Map<?, ?> root) throws IOException {
        blocky = map(root.get("meta")).get("model_format") instanceof String f && f.startsWith("java_block");
        Map<?, ?> size = map(root.get("resolution"));
        double wide = Math.max(1, num(size.get("width"), 16)), high = Math.max(1, num(size.get("height"), 16));
        for (Object o : list(root.get("textures"))) texture(map(o), wide, high);
        for (Object o : list(root.get("elements"))) if (o instanceof Map<?, ?> e && e.get("uuid") instanceof String id) elements.put(id, e);
        for (Object o : list(root.get("groups"))) if (o instanceof Map<?, ?> g && g.get("uuid") instanceof String id) groups.put(id, g);
        Map<String, Map<?, ?>> left = new LinkedHashMap<>(elements);
        outline(list(root.get("outliner")), List.of(), left, 0);
        for (Map<?, ?> e : left.values()) element(e, List.of());
    }

    private void texture(Map<?, ?> t, double wide, double high) throws IOException {
        int n = textures.size();
        for (String key : new String[] {"uuid", "id"}) if (t.get(key) != null) byName.putIfAbsent(t.get(key), n);
        BufferedImage image = null;
        if (t.get("source") instanceof String s && s.startsWith("data:") && s.indexOf(',') > 0)
            image = ImageIO.read(new ByteArrayInputStream(Base64.getMimeDecoder().decode(s.substring(s.indexOf(',') + 1))));
        if (image == null) throw new IllegalArgumentException("one of its textures is not saved inside the project");
        int w = image.getWidth(), h = image.getHeight(), pw = 16, ph = 16, shrink = 1;
        while (Math.max(w, h) / shrink > WIDEST) shrink *= 2;
        w = Math.max(1, w / shrink);
        h = Math.max(1, h / shrink);
        // Minecraft wants sizes that can be halved over and over.
        while (pw < w) pw *= 2;
        while (ph < h) ph *= 2;
        int[] px = new int[pw * ph];
        for (int y = 0; y < h; y++) for (int x = 0; x < w; x++) px[y * pw + x] = image.getRGB(x * shrink, y * shrink);
        textures.add(new Texture(px, pw, ph));
        double uw = num(t.get("uv_width"), 0), uh = num(t.get("uv_height"), 0);
        if (blocky || uw <= 0 || uh <= 0) { uw = wide; uh = high; }
        units.add(new float[] {(float) (uw * pw / w), (float) (uh * ph / h), (float) w / pw, (float) h / ph});
    }

    private void outline(List<?> nodes, List<Map<?, ?>> above, Map<String, Map<?, ?>> left, int depth) {
        if (depth > 60) return;
        for (Object o : nodes) {
            if (o instanceof String id) {
                Map<?, ?> e = left.remove(id);
                if (e != null) element(e, above);
            } else if (o instanceof Map<?, ?> g) {
                Map<?, ?> own = g.get("uuid") instanceof String id && groups.containsKey(id) ? groups.get(id) : g;
                if (Boolean.FALSE.equals(own.get("export")) || Boolean.FALSE.equals(own.get("visibility"))) { drop(list(g.get("children")), left, depth); continue; }
                List<Map<?, ?>> chain = new ArrayList<>();
                chain.add(own);
                chain.addAll(above);
                outline(list(g.get("children")), chain, left, depth + 1);
            }
        }
    }
    private static void drop(List<?> nodes, Map<String, Map<?, ?>> left, int depth) {
        if (depth < 60) for (Object o : nodes) if (o instanceof String id) left.remove(id); else if (o instanceof Map<?, ?> g) drop(list(g.get("children")), left, depth + 1);
    }

    private void element(Map<?, ?> e, List<Map<?, ?>> above) {
        if (Boolean.FALSE.equals(e.get("export")) || Boolean.FALSE.equals(e.get("visibility"))) return;
        Object type = e.get("type");
        if ("mesh".equals(type)) mesh(e, above);
        else if (type == null || "cube".equals(type)) cube(e, above);
    }

    private void cube(Map<?, ?> e, List<Map<?, ?>> above) {
        if (!(e.get("from") instanceof List<?>) || !(e.get("to") instanceof List<?>)) return;
        double[] a = three(e.get("from"), 0), b = three(e.get("to"), 0);
        double more = num(e.get("inflate"), 0);
        for (int i = 0; i < 3; i++) { double lo = Math.min(a[i], b[i]) - more, hi = Math.max(a[i], b[i]) + more; a[i] = lo; b[i] = hi; }
        for (Map.Entry<?, ?> side : map(e.get("faces")).entrySet()) {
            Map<?, ?> f = map(side.getValue());
            // An empty face is left out on purpose; a face without any texture has just not been painted yet.
            if (f.containsKey("texture") && f.get("texture") == null || Boolean.FALSE.equals(f.get("enabled"))) continue;
            double[][] p = switch (String.valueOf(side.getKey())) {
                case "north" -> new double[][] {{b[0], b[1], a[2]}, {b[0], a[1], a[2]}, {a[0], a[1], a[2]}, {a[0], b[1], a[2]}};
                case "south" -> new double[][] {{a[0], b[1], b[2]}, {a[0], a[1], b[2]}, {b[0], a[1], b[2]}, {b[0], b[1], b[2]}};
                case "west" -> new double[][] {{a[0], b[1], a[2]}, {a[0], a[1], a[2]}, {a[0], a[1], b[2]}, {a[0], b[1], b[2]}};
                case "east" -> new double[][] {{b[0], b[1], b[2]}, {b[0], a[1], b[2]}, {b[0], a[1], a[2]}, {b[0], b[1], a[2]}};
                case "up" -> new double[][] {{a[0], b[1], a[2]}, {a[0], b[1], b[2]}, {b[0], b[1], b[2]}, {b[0], b[1], a[2]}};
                case "down" -> new double[][] {{a[0], a[1], b[2]}, {a[0], a[1], a[2]}, {b[0], a[1], a[2]}, {b[0], a[1], b[2]}};
                default -> null;
            };
            if (p == null) continue;
            List<?> uv = list(f.get("uv"));
            double u0 = uv.size() < 4 ? 0 : num(uv.get(0), 0), v0 = uv.size() < 4 ? 0 : num(uv.get(1), 0), u1 = uv.size() < 4 ? 16 : num(uv.get(2), 0), v1 = uv.size() < 4 ? 16 : num(uv.get(3), 0);
            double[][] spots = {{u0, v0}, {u0, v1}, {u1, v1}, {u1, v0}}, turned = new double[4][];
            int turn = (int) Math.round(num(f.get("rotation"), 0) / 90) & 3;
            for (int i = 0; i < 4; i++) turned[i] = spots[i + turn & 3];
            place(p, turned, picture(f.get("texture")), e, above, false);
        }
    }

    private void mesh(Map<?, ?> e, List<Map<?, ?>> above) {
        Map<?, ?> corners = map(e.get("vertices"));
        double[] origin = three(e.get("origin"), 0);
        for (Object o : map(e.get("faces")).values()) {
            Map<?, ?> f = map(o), uv = map(f.get("uv"));
            List<?> ids = list(f.get("vertices"));
            if (ids.size() < 3 || ids.size() > 4 || f.containsKey("texture") && f.get("texture") == null) continue;
            double[][] p = new double[ids.size()][], t = new double[ids.size()][];
            for (int i = 0; i < p.length; i++) {
                p[i] = three(corners.get(ids.get(i)), 0);
                for (int k = 0; k < 3; k++) p[i][k] += origin[k];
                List<?> at = list(uv.get(ids.get(i)));
                t[i] = new double[] {at.isEmpty() ? 0 : num(at.get(0), 0), at.size() < 2 ? 0 : num(at.get(1), 0)};
            }
            if (p.length == 4) round(p, t);
            place(p, t, picture(f.get("texture")), e, above, true);
        }
    }

    /** Blockbench keeps the corners of a mesh in any order; put them in a ring. */
    private static void round(double[][] p, double[][] t) {
        int[][] ways = {{0, 1, 2, 3}, {0, 2, 1, 3}, {0, 1, 3, 2}};
        double best = Double.MAX_VALUE;
        int[] way = ways[0];
        for (int[] w : ways) {
            double around = 0;
            for (int i = 0; i < 4; i++) around += Math.sqrt(dot(minus(p[w[i]], p[w[i + 1 & 3]]), minus(p[w[i]], p[w[i + 1 & 3]])));
            if (around < best - 1e-6) { best = around; way = w; }
        }
        double[][] q = p.clone(), u = t.clone();
        for (int i = 0; i < 4; i++) { p[i] = q[way[i]]; t[i] = u[way[i]]; }
    }

    private static double[] minus(double[] a, double[] b) { return new double[] {a[0] - b[0], a[1] - b[1], a[2] - b[2]}; }
    private static double dot(double[] a, double[] b) { return a[0] * b[0] + a[1] * b[1] + a[2] * b[2]; }
    private static double[] cross(double[] a, double[] b) { return new double[] {a[1] * b[2] - a[2] * b[1], a[2] * b[0] - a[0] * b[2], a[0] * b[1] - a[1] * b[0]}; }

    private int picture(Object o) {
        if (o instanceof Double d && d >= 0 && d < textures.size()) return d.intValue();
        if (o != null && byName.containsKey(o)) return byName.get(o);
        if (blank < 0) {
            // Not painted yet: plain grey, so that you can already see the shape.
            int[] grey = new int[256];
            java.util.Arrays.fill(grey, 0xFFB8B8B8);
            blank = textures.size();
            textures.add(new Texture(grey, 16, 16));
            units.add(new float[] {0, 0, 1, 1});
        }
        return blank;
    }

    private static void turn(double[][] p, Map<?, ?> how, boolean stretch) {
        double[] r = three(how.get("rotation"), 0), o = three(how.get("origin"), 0);
        // Older projects name one axis and one angle.
        if (how.get("rotation") instanceof Map<?, ?> one) {
            r = new double[] {0, 0, 0};
            int axis = "xyz".indexOf(String.valueOf(one.get("axis")));
            if (axis >= 0) r[axis] = num(one.get("angle"), 0);
            if (one.get("origin") != null) o = three(one.get("origin"), 0);
        }
        if (r[0] == 0 && r[1] == 0 && r[2] == 0) return;
        for (double[] v : p) {
            for (int i = 0; i < 3; i++) v[i] -= o[i];
            for (int axis = 0; axis < 3; axis++) {
                if (r[axis] == 0) continue;
                int a = (axis + 1) % 3, b = (axis + 2) % 3;
                double angle = Math.toRadians(r[axis]), cos = Math.cos(angle), sin = Math.sin(angle), va = v[a], vb = v[b];
                v[a] = va * cos - vb * sin;
                v[b] = va * sin + vb * cos;
                if (stretch && Math.abs(cos) > 0.1) { v[a] /= Math.abs(cos); v[b] /= Math.abs(cos); }
            }
            for (int i = 0; i < 3; i++) v[i] += o[i];
        }
    }

    private void place(double[][] p, double[][] uv, int texture, Map<?, ?> element, List<Map<?, ?>> above, boolean both) {
        for (int i = 0; i < p.length; i++) p[i] = p[i].clone();
        turn(p, element, blocky && Boolean.TRUE.equals(element.get("rescale")));
        // Groups in the format for Minecraft blocks are only folders.
        if (!blocky) for (Map<?, ?> g : above) turn(p, g, false);
        float[] unit = units.get(texture), xyz = new float[12], spots = new float[8];
        double lowU = 9e9, lowV = 9e9;
        for (double[] t : uv) { lowU = Math.min(lowU, t[0]); lowV = Math.min(lowV, t[1]); }
        for (int i = 0; i < 4; i++) {
            int k = Math.min(i, p.length - 1);
            for (int a = 0; a < 3; a++) {
                double v = p[k][a] / 16;
                if (!(Math.abs(v) < 200)) throw new IllegalArgumentException("a part of it is much too far away");
                xyz[i * 3 + a] = (float) v;
            }
            // Pictures that repeat start over.
            double u = unit[0] == 0 ? 0.5 : (uv[k][0] / unit[0] / unit[2] - Math.floor(lowU / unit[0] / unit[2] + 1e-4)) * unit[2];
            double v = unit[1] == 0 ? 0.5 : (uv[k][1] / unit[1] / unit[3] - Math.floor(lowV / unit[1] / unit[3] + 1e-4)) * unit[3];
            spots[i * 2] = (float) Math.max(0, Math.min(unit[2], u));
            spots[i * 2 + 1] = (float) Math.max(0, Math.min(unit[3], v));
        }
        double[] n = cross(minus(p[p.length - 1], p[1]), minus(p[2 % p.length], p[0]));
        for (int i = 0; i < 3; i++) n[i] = -n[i];
        if (p.length == 3) n = cross(minus(p[1], p[0]), minus(p[2], p[0]));
        double size = Math.sqrt(dot(n, n));
        if (size < 1e-7) return;
        if (faces.size() >= MOST) throw new IllegalArgumentException("it has more than " + MOST + " faces");
        float nx = (float) (n[0] / size), ny = (float) (n[1] / size), nz = (float) (n[2] / size);
        faces.add(new Face(xyz, spots, texture, nx, ny, nz));
        if (!both) return;
        float[] back = new float[12], backUv = new float[8];
        for (int i = 0; i < 4; i++) { System.arraycopy(xyz, i * 3, back, (3 - i) * 3, 3); System.arraycopy(spots, i * 2, backUv, (3 - i) * 2, 2); }
        faces.add(new Face(back, backUv, texture, -nx, -ny, -nz));
    }

    /** Which block of the object draws which faces: the nearest one, so that nothing disappears at the edge of the view. */
    public Map<Thing.Spot, List<Face>> share(java.util.Set<Thing.Spot> blocks) {
        Map<Thing.Spot, List<Face>> out = new HashMap<>();
        for (Face f : faces) {
            Thing.Spot best = null;
            double least = Double.MAX_VALUE;
            for (Thing.Spot s : blocks) {
                double x = f.middle(0) - s.x() * 2 - 1, y = f.middle(1) - s.level() * 2 - 1, z = f.middle(2) - s.z() * 2 - 1, far = x * x + y * y + z * z;
                if (far < least || far == least && s.hashCode() < best.hashCode()) { least = far; best = s; }
            }
            if (best != null) out.computeIfAbsent(best, k -> new ArrayList<>()).add(f);
        }
        return out;
    }

    // ---- the other way round: a project to start from ----

    /** The model that was made from the game's picture, as a Blockbench project with one texture. */
    static String project(String name, Map<Thing.Spot, Piece> model) {
        Map<java.nio.IntBuffer, Integer> pictures = new LinkedHashMap<>();
        for (Piece p : model.values()) for (int[] px : p.textures()) pictures.putIfAbsent(java.nio.IntBuffer.wrap(px), pictures.size());
        int side = 1;
        while (side * side < pictures.size()) side *= 2;
        int size = side * 16;
        int[] sheet = new int[size * size];
        for (Map.Entry<java.nio.IntBuffer, Integer> e : pictures.entrySet())
            for (int i = 0; i < 256; i++) sheet[(e.getValue() / side * 16 + (i >> 4)) * size + e.getValue() % side * 16 + (i & 15)] = e.getKey().get(i);
        Custom c = new Custom();
        c.textures.add(new Texture(sheet, size, size));
        c.units.add(new float[] {size, size, 1, 1});
        for (Map.Entry<Thing.Spot, Piece> e : new TreeMap<>(order(model)).values()) for (Object o : list(Json.read("[" + e.getValue().elements() + "]"))) {
            Map<?, ?> cube = map(o);
            double[] from = three(cube.get("from"), 0), to = three(cube.get("to"), 0);
            int[] move = {e.getKey().x() * 32, e.getKey().level() * 32, e.getKey().z() * 32};
            for (int i = 0; i < 3; i++) { from[i] += move[i]; to[i] += move[i]; }
            Map<String, Object> faces = new LinkedHashMap<>();
            map(cube.get("faces")).forEach((way, value) -> {
                Map<?, ?> f = map(value);
                int at = pictures.get(java.nio.IntBuffer.wrap(e.getValue().textures().get(Integer.parseInt(((String) f.get("texture")).substring(2)))));
                List<Object> uv = new ArrayList<>();
                for (int i = 0; i < 4; i++) uv.add(num(list(f.get("uv")).get(i), 0) + (i % 2 == 0 ? at % (size / 16) : at / (size / 16)) * 16);
                faces.put((String) way, Map.of("uv", uv, "texture", 0.0, "rotation", num(f.get("rotation"), 0)));
            });
            c.cube(Map.of("from", List.of(from[0], from[1], from[2]), "to", List.of(to[0], to[1], to[2]), "faces", faces), List.of());
        }
        // One mesh, because thousands of separate cubes would make Blockbench slow.
        Map<String, Integer> corners = new LinkedHashMap<>();
        StringBuilder all = new StringBuilder();
        int n = 0;
        for (Face f : c.faces) {
            StringBuilder uv = new StringBuilder(), ids = new StringBuilder();
            for (int i = 0; i < 4; i++) {
                String at = "[" + plain(f.xyz[i * 3] * 16) + "," + plain(f.xyz[i * 3 + 1] * 16) + "," + plain(f.xyz[i * 3 + 2] * 16) + "]";
                int id = corners.computeIfAbsent(at, k -> corners.size());
                uv.append(i == 0 ? "" : ",").append("\"c").append(id).append("\":[").append(plain(f.uv[i * 2] * size)).append(',').append(plain(f.uv[i * 2 + 1] * size)).append(']');
                ids.append(i == 0 ? "" : ",").append("\"c").append(id).append('"');
            }
            all.append(n == 0 ? "" : ",").append("\"f").append(n++).append("\":{\"uv\":{").append(uv).append("},\"vertices\":[").append(ids).append("],\"texture\":0}");
        }
        StringBuilder spots = new StringBuilder();
        corners.forEach((at, id) -> spots.append(spots.length() == 0 ? "" : ",").append("\"c").append(id).append("\":").append(at));
        String mesh = id(name);
        return "{\"meta\":{\"format_version\":\"4.10\",\"model_format\":\"free\",\"box_uv\":false},\"name\":\"" + name + "\",\"resolution\":{\"width\":" + size + ",\"height\":" + size
            + "},\"elements\":[{\"name\":\"from the game\",\"color\":0,\"origin\":[0,0,0],\"rotation\":[0,0,0],\"export\":true,\"visibility\":true,\"locked\":false,\"type\":\"mesh\",\"uuid\":\"" + mesh
            + "\",\"vertices\":{" + spots + "},\"faces\":{" + all + "}}],\"outliner\":[\"" + mesh + "\"],\"textures\":[{\"name\":\"" + name + ".png\",\"id\":\"0\",\"uuid\":\""
            + id(name + " picture") + "\",\"width\":" + size + ",\"height\":" + size + ",\"uv_width\":" + size + ",\"uv_height\":" + size
            + ",\"internal\":true,\"saved\":false,\"source\":\"data:image/png;base64," + Base64.getEncoder().encodeToString(Art.png(sheet, size, size)) + "\"}]}";
    }
    private static String id(String name) { return UUID.nameUUIDFromBytes(name.getBytes(java.nio.charset.StandardCharsets.UTF_8)).toString(); }
    private static Map<String, Map.Entry<Thing.Spot, Piece>> order(Map<Thing.Spot, Piece> model) {
        Map<String, Map.Entry<Thing.Spot, Piece>> out = new HashMap<>();
        for (Map.Entry<Thing.Spot, Piece> e : model.entrySet()) out.put(String.format("%03d %03d %03d", e.getKey().z() + 500, e.getKey().x() + 500, e.getKey().level() + 500), e);
        return out;
    }
    private static String plain(double v) { double r = Math.round(v * 1000) / 1000.0; return r == Math.rint(r) ? Long.toString((long) r) : Double.toString(r); }
}

package hoenncraft.client;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import hoenncraft.GameFile;
import hoenncraft.HoennCraft;
import hoenncraft.core.Art;
import hoenncraft.core.Piece;
import hoenncraft.core.Shape;
import hoenncraft.core.World;
import java.io.ByteArrayInputStream;
import java.io.InputStream;
import java.nio.IntBuffer;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.TreeMap;
import java.util.function.Function;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.packs.PackLocationInfo;
import net.minecraft.server.packs.PackResources;
import net.minecraft.server.packs.PackSelectionConfig;
import net.minecraft.server.packs.PackType;
import net.minecraft.server.packs.metadata.MetadataSectionSerializer;
import net.minecraft.server.packs.repository.Pack;
import net.minecraft.server.packs.repository.PackSource;
import net.minecraft.server.packs.resources.IoSupplier;
import net.neoforged.neoforge.event.AddPackFindersEvent;

/** A resource pack that only exists in memory, drawn from the player's own game file. */
final class TilePack implements PackResources {
    private static final PackLocationInfo INFO = new PackLocationInfo(
        "hoenncraft_tiles", Component.literal("HoennCraft tiles"), PackSource.BUILT_IN, Optional.empty());

    private static World builtFor;
    private static Map<String, byte[]> files;

    static void register(AddPackFindersEvent event) {
        if (event.getPackType() != PackType.CLIENT_RESOURCES) return;
        Pack.ResourcesSupplier supplier = new Pack.ResourcesSupplier() {
            @Override public PackResources openPrimary(PackLocationInfo info) { fresh(); return new TilePack(); }
            @Override public PackResources openFull(PackLocationInfo info, Pack.Metadata metadata) { fresh(); return new TilePack(); }
        };
        Pack pack = Pack.readMetaAndCreate(INFO, supplier, PackType.CLIENT_RESOURCES,
            new PackSelectionConfig(true, Pack.Position.BOTTOM, false));
        if (pack != null) event.addRepositorySource(add -> add.accept(pack));
    }

    /** False when the game file turned up after the textures were loaded. */
    static synchronized boolean upToDate() { return files != null && builtFor == GameFile.world(); }

    private static Map<String, byte[]> own;
    /** Minecraft is loading its resources again, so look for new models too. */
    private static synchronized void fresh() { own = null; }
    private static synchronized Map<String, byte[]> files() {
        Map<String, byte[]> built = built();
        if (own == null) {
            Replacements.load();
            own = new TreeMap<>(built);
            Replacements.textures(own::put);
        }
        return own;
    }

    private static Map<String, byte[]> built() {
        World world = GameFile.world();
        if (files != null && builtFor == world) return files;
        own = null;
        Map<String, byte[]> out = new TreeMap<>();
        out.put("models/block/none.json", utf8("{\"textures\":{\"particle\":\"minecraft:block/stone\"},\"elements\":[]}"));
        out.put("blockstates/slope.json", utf8("{\"variants\":{\"\":{\"model\":\"hoenncraft:block/none\"}}}"));
        out.put("blockstates/deck.json", utf8("{\"variants\":{\"\":{\"model\":\"hoenncraft:block/none\"}}}"));
        out.put("blockstates/ledge.json", utf8("{\"variants\":{\"\":{\"model\":\"hoenncraft:block/none\"}}}"));
        out.put("blockstates/edge.json", utf8("{\"variants\":{\"\":{\"model\":\"hoenncraft:block/none\"}}}"));
        out.put("models/block/flat.json", utf8("{\"render_type\":\"minecraft:cutout\",\"textures\":{\"particle\":\"#all\"},\"elements\":["
            + "{\"from\":[0,0.1,0],\"to\":[16,0.1,16],\"shade\":false,\"faces\":{"
            + "\"up\":{\"uv\":[0,0,16,16],\"texture\":\"#all\"},\"down\":{\"uv\":[0,16,16,0],\"texture\":\"#all\"}}}]}"));
        // Tall grass
        StringBuilder tuft = new StringBuilder("{\"ambientocclusion\":false,\"render_type\":\"minecraft:cutout\",\"textures\":{\"particle\":\"#all\"},\"elements\":[");
        // The picture shows two rows of tufts, one behind the other, so each row stands where it is drawn.
        for (int row = 0; row < 2; row++) {
            int at = row * 16 + 15;
            String uv = "{\"uv\":[0," + row * 8 + ",16," + (row * 8 + 8) + "],\"texture\":\"#all\"}";
            for (int back = 0; back < 2; back++)
                tuft.append("{\"from\":[0,0,").append(at - back * 8).append("],\"to\":[32,16,").append(at - back * 8).append("],\"shade\":false,\"faces\":{\"north\":").append(uv).append(",\"south\":").append(uv).append("}},");
            tuft.append("{\"from\":[").append(at).append(",0,0],\"to\":[").append(at).append(",16,32],\"shade\":false,\"faces\":{\"west\":").append(uv).append(",\"east\":").append(uv).append("}}").append(row == 0 ? "," : "]}");
        }
        out.put("models/block/tuft.json", utf8(tuft.toString()));
        for (Shape shape : Shape.values()) if (shape != Shape.CUBE) out.put("models/block/" + shape.id() + ".json", utf8(shape.model()));
        Map<IntBuffer, String> textures = new HashMap<>();
        for (Art.Family family : Art.Family.values()) {
            List<Art.Skin> pictures = world == null ? List.of() : world.art.skins(family);
            List<Piece> pieces = world == null ? List.of() : world.art.pieces(family);
            for (int block = 0; block < family.blocks; block++) {
                StringBuilder variants = new StringBuilder("{\"variants\":{");
                for (int t = 0; t < Art.PER_BLOCK; t++) {
                    int n = block * Art.PER_BLOCK + t;
                    String model = "none";
                    if (n < pieces.size()) {
                        model = family.name().toLowerCase(java.util.Locale.ROOT) + "_" + n;
                        out.put("models/block/" + model + ".json", utf8(model(pieces.get(n), px -> textures.computeIfAbsent(IntBuffer.wrap(px), k -> {
                            String name = "tile_" + textures.size();
                            out.put("textures/block/" + name + ".png", Art.png(px));
                            return HoennCraft.ID + ":block/" + name;
                        }))));
                    }
                    if (n < pictures.size()) {
                        Art.Skin skin = pictures.get(n);
                        model = family.name().toLowerCase(java.util.Locale.ROOT) + "_" + n;
                        out.put("models/block/" + model + ".json", utf8(model(family, skin, px -> textures.computeIfAbsent(IntBuffer.wrap(px), k -> {
                            String name = "tile_" + textures.size();
                            out.put("textures/block/" + name + ".png", Art.png(px));
                            return HoennCraft.ID + ":block/" + name;
                        }))));
                    }
                    if (t > 0) variants.append(',');
                    variants.append("\"tile=").append(t).append("\":{\"model\":\"hoenncraft:block/").append(model).append("\"}");
                }
                out.put("blockstates/" + family.id(block) + ".json", utf8(variants.append("}}").toString()));
            }
        }
        HoennCraft.LOG.info("Drew {} tile textures", textures.size());
        builtFor = world;
        files = out;
        return out;
    }

    private static String model(Art.Family family, Art.Skin skin, Function<int[], String> textures) {
        String texture = textures.apply(skin.south());
        if (!skin.same() || skin.shape() != Shape.CUBE) {
            String parent = skin.shape() == Shape.CUBE ? "minecraft:block/cube" : "hoenncraft:block/" + skin.shape().id();
            return "{\"parent\":\"" + parent + "\",\"textures\":{\"particle\":\"" + texture + "\",\"south\":\"" + texture
                + "\",\"north\":\"" + textures.apply(skin.north()) + "\",\"west\":\"" + textures.apply(skin.west())
                + "\",\"east\":\"" + textures.apply(skin.east()) + "\",\"up\":\"" + textures.apply(skin.top())
                + "\",\"down\":\"" + textures.apply(skin.top()) + "\"}}";
        }
        return switch (family) {
            case GROUND, MODEL -> "{\"parent\":\"minecraft:block/cube_all\",\"textures\":{\"all\":\"" + texture + "\"}}";
            case FLAT -> "{\"parent\":\"hoenncraft:block/flat\",\"textures\":{\"all\":\"" + texture + "\"}}";
            case OBJECT, OVER, BUILDING -> throw new IllegalStateException();
            case GRASS -> "{\"parent\":\"hoenncraft:block/tuft\",\"textures\":{\"all\":\"" + texture + "\"}}";
        };
    }

    private static String model(Piece piece, Function<int[], String> textures) {
        StringBuilder s = new StringBuilder("{\"ambientocclusion\":false,").append(piece.textures().stream().anyMatch(t -> { for (int c : t) if (c >>> 24 == 0) return true; return false; }) ? "\"render_type\":\"minecraft:cutout\"," : "").append("\"textures\":{\"particle\":\"#t0\"");
        for (int i = 0; i < piece.textures().size(); i++) s.append(",\"t").append(i).append("\":\"").append(textures.apply(piece.textures().get(i))).append('"');
        return s.append("},\"elements\":[").append(piece.placedElements()).append("]}").toString();
    }

    private static byte[] utf8(String s) { return s.getBytes(StandardCharsets.UTF_8); }
    private static IoSupplier<InputStream> open(byte[] data) { return () -> new ByteArrayInputStream(data); }

    @Override public IoSupplier<InputStream> getRootResource(String... path) { return null; }
    @Override public IoSupplier<InputStream> getResource(PackType type, ResourceLocation id) {
        if (type != PackType.CLIENT_RESOURCES || !id.getNamespace().equals(HoennCraft.ID)) return null;
        byte[] data = files().get(id.getPath());
        return data == null ? null : open(data);
    }
    @Override public void listResources(PackType type, String namespace, String path, ResourceOutput output) {
        if (type != PackType.CLIENT_RESOURCES || !namespace.equals(HoennCraft.ID)) return;
        files().forEach((name, data) -> {
            if (name.startsWith(path + "/")) output.accept(ResourceLocation.fromNamespaceAndPath(HoennCraft.ID, name), open(data));
        });
    }
    @Override public Set<String> getNamespaces(PackType type) { return type == PackType.CLIENT_RESOURCES ? Set.of(HoennCraft.ID) : Set.of(); }
    @Override public <T> T getMetadataSection(MetadataSectionSerializer<T> serializer) {
        JsonObject meta = JsonParser.parseString("{\"pack\":{\"description\":\"HoennCraft tiles\",\"pack_format\":34}}").getAsJsonObject();
        String name = serializer.getMetadataSectionName();
        return meta.has(name) ? serializer.fromJson(meta.getAsJsonObject(name)) : null;
    }
    @Override public PackLocationInfo location() { return INFO; }
    @Override public void close() { }
}

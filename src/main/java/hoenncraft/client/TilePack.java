package hoenncraft.client;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import hoenncraft.GameFile;
import hoenncraft.HoennCraft;
import hoenncraft.core.Art;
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
            @Override public PackResources openPrimary(PackLocationInfo info) { return new TilePack(); }
            @Override public PackResources openFull(PackLocationInfo info, Pack.Metadata metadata) { return new TilePack(); }
        };
        Pack pack = Pack.readMetaAndCreate(INFO, supplier, PackType.CLIENT_RESOURCES,
            new PackSelectionConfig(true, Pack.Position.BOTTOM, false));
        if (pack != null) event.addRepositorySource(add -> add.accept(pack));
    }

    /** False when the game file turned up after the textures were loaded. */
    static synchronized boolean upToDate() { return files != null && builtFor == GameFile.world(); }

    private static synchronized Map<String, byte[]> files() {
        World world = GameFile.world();
        if (files != null && builtFor == world) return files;
        Map<String, byte[]> out = new TreeMap<>();
        out.put("models/block/none.json", utf8("{\"textures\":{\"particle\":\"minecraft:block/stone\"},\"elements\":[]}"));
        out.put("models/block/flat.json", utf8("{\"render_type\":\"minecraft:cutout\",\"textures\":{\"particle\":\"#all\"},\"elements\":["
            + "{\"from\":[0,0.1,0],\"to\":[16,0.1,16],\"shade\":false,\"faces\":{"
            + "\"up\":{\"uv\":[0,0,16,16],\"texture\":\"#all\"},\"down\":{\"uv\":[0,16,16,0],\"texture\":\"#all\"}}}]}"));
        Map<IntBuffer, String> textures = new HashMap<>();
        for (Art.Family family : Art.Family.values()) {
            List<int[]> pictures = world == null ? List.of() : world.art.pictures(family);
            for (int block = 0; block < family.blocks; block++) {
                StringBuilder variants = new StringBuilder("{\"variants\":{");
                for (int t = 0; t < Art.PER_BLOCK; t++) {
                    int n = block * Art.PER_BLOCK + t;
                    String model = "none";
                    if (n < pictures.size()) {
                        int[] picture = pictures.get(n);
                        String texture = textures.computeIfAbsent(IntBuffer.wrap(picture), k -> {
                            String name = "tile_" + textures.size();
                            out.put("textures/block/" + name + ".png", Art.png(picture));
                            return name;
                        });
                        model = family.name().toLowerCase(java.util.Locale.ROOT) + "_" + n;
                        out.put("models/block/" + model + ".json", utf8(model(family, HoennCraft.ID + ":block/" + texture)));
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

    private static String model(Art.Family family, String texture) {
        return switch (family) {
            case GROUND -> "{\"parent\":\"minecraft:block/cube_all\",\"textures\":{\"all\":\"" + texture + "\"}}";
            case OBJECT -> "{\"parent\":\"minecraft:block/cube_all\",\"render_type\":\"minecraft:cutout\",\"textures\":{\"all\":\"" + texture + "\"}}";
            case FLAT -> "{\"parent\":\"hoenncraft:block/flat\",\"textures\":{\"all\":\"" + texture + "\"}}";
            // The same trick that gives held items their thickness turns a flat picture into a pixel model.
            case STANDING -> "{\"parent\":\"minecraft:item/generated\",\"render_type\":\"minecraft:cutout\",\"textures\":{\"layer0\":\""
                + texture + "\",\"particle\":\"" + texture + "\"}}";
            case GRASS -> "{\"parent\":\"minecraft:block/cross\",\"render_type\":\"minecraft:cutout\",\"textures\":{\"cross\":\"" + texture + "\"}}";
        };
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

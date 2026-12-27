package hoenncraft.client;

import hoenncraft.GameFile;
import hoenncraft.HoennCraft;
import hoenncraft.core.Custom;
import hoenncraft.core.Thing;
import hoenncraft.core.World;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.concurrent.ConcurrentHashMap;
import java.util.stream.Stream;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.block.model.BakedQuad;
import net.minecraft.client.renderer.texture.TextureAtlas;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import net.minecraft.client.resources.model.BakedModel;
import net.minecraft.client.resources.model.Material;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.BlockAndTintGetter;
import net.minecraft.world.level.block.state.BlockState;
import net.neoforged.neoforge.client.ChunkRenderTypeSet;
import net.neoforged.neoforge.client.event.ModelEvent;
import net.neoforged.neoforge.client.model.BakedModelWrapper;
import net.neoforged.neoforge.client.model.data.ModelData;
import net.neoforged.neoforge.client.model.data.ModelProperty;

/**
 * The player's own Blockbench models from pokemon/models, shown in place of what was made from the game's pictures.
 * Only the looks change: the blocks in the world stay the same, so models can come and go at any time.
 */
final class Replacements {
    private static final ModelProperty<List<BakedQuad>> LOOK = new ModelProperty<>();
    private static volatile Map<String, Custom> models = Map.of();
    private static volatile Map<Custom, TextureAtlasSprite[]> sprites = Map.of();
    private static final Map<List<Object>, List<BakedQuad>> ready = new ConcurrentHashMap<>();

    private static final Map<List<Object>, Map<Thing.Spot, List<Custom.Face>>> shares = new ConcurrentHashMap<>();

    static Path folder() { return GameFile.folder().resolve("models"); }

    /** Reads the folder again. Happens whenever Minecraft loads its textures, so F3 + T is enough to see a change. */
    static synchronized void load() {
        Map<String, Custom> found = new TreeMap<>();
        World world = GameFile.world();
        if (world == null) { models = found; return; }
        Set<String> known = world.names();
        List<String> report = new ArrayList<>();
        try {
            Files.createDirectories(folder());
            List<Path> files;
            try (Stream<Path> all = Files.list(folder())) { files = all.filter(Files::isRegularFile).sorted().toList(); }
            for (Path file : files) {
                String name = file.getFileName().toString(), code = Custom.code(name);
                if (name.equals("readme.txt") || name.equals("starters.txt") || name.startsWith(".")) continue;
                String problem = null;
                if (!name.toLowerCase(java.util.Locale.ROOT).endsWith(".bbmodel")) problem = "save it as a Blockbench project, which ends in .bbmodel";
                else if (code == null) problem = "the name has to start with the 5 letters and numbers from the overview pictures";
                else if (!known.contains(code)) problem = "there is no object or building called " + code;
                else if (found.containsKey(code)) problem = "there is already another file for " + code;
                else try {
                    if (Files.size(file) > 64_000_000) throw new IllegalArgumentException("the file is too big");
                    found.put(code, Custom.read(Files.readString(file)));
                } catch (Exception | StackOverflowError e) {
                    problem = e instanceof IllegalArgumentException && e.getMessage() != null ? e.getMessage() : "it could not be read (" + e + ")";
                }
                report.add((problem == null ? "used:     " : "NOT used: ") + name + (problem == null ? "" : " - " + problem));
                if (problem != null) HoennCraft.LOG.warn("Model {} is not used: {}", name, problem);
            }
            Files.writeString(folder().resolve("readme.txt"), HELP + (report.isEmpty() ? "No models in this folder yet.\n" : String.join("\n", report) + "\n"));
        } catch (Exception e) {
            HoennCraft.LOG.warn("Could not look for models in {}", folder(), e);
        }
        if (!found.isEmpty()) HoennCraft.LOG.info("{} models of your own replace the built ones", found.size());
        models = found;
    }

    private static final String HELP = """
        YOUR OWN MODELS

        Put a Blockbench project (.bbmodel) in this folder and it replaces that object or building everywhere.

        1. Find the object in the pictures in the overview folder. The 5 letters and numbers above it are its name.
        2. Make an empty file called starters.txt in this folder and start Minecraft once. That fills overview/models with a
           Blockbench project for every object (about 50 MB). It shows how big the object is and where it stands.
        3. Build your own model in the same place and delete the part called "from the game".
        4. Save the project in this folder. Keep the name, or add something behind it, like "1A2B3 my house.bbmodel".
        5. In Minecraft, press F3 + T to see it.

        16 units are one block, and the front looks south. You still walk around it as before.
        Is a model missing or broken? Then you see the usual one. Below is what happened to each file.

        """;

    /** The pictures of the models, for the resource pack. */
    static void textures(java.util.function.BiConsumer<String, byte[]> out) {
        models.forEach((code, model) -> {
            for (int i = 0; i < model.textures.size(); i++) out.accept("textures/block/" + texture(code, i) + ".png", model.textures.get(i).png());
        });
    }
    private static String texture(String code, int number) { return "own_" + code.toLowerCase(java.util.Locale.ROOT) + "_" + number; }

    static void bake(ModelEvent.ModifyBakingResult event) {
        ready.clear();
        shares.clear();
        Map<Custom, TextureAtlasSprite[]> pictures = new java.util.IdentityHashMap<>();
        models.forEach((code, model) -> {
            TextureAtlasSprite[] list = new TextureAtlasSprite[model.textures.size()];
            for (int i = 0; i < list.length; i++)
                list[i] = event.getTextureGetter().apply(new Material(TextureAtlas.LOCATION_BLOCKS, ResourceLocation.fromNamespaceAndPath(HoennCraft.ID, "block/" + texture(code, i))));
            pictures.put(model, list);
        });
        sprites = pictures;
        if (models.isEmpty()) return;
        event.getModels().replaceAll((id, model) -> {
            String path = id.id().getPath();
            boolean part = id.id().getNamespace().equals(HoennCraft.ID) && (path.startsWith("object_") || path.startsWith("over_") || path.startsWith("building_"));
            return part ? new Swap(model) : model;
        });
    }

    private static List<BakedQuad> look(BlockPos pos) {
        World world = GameFile.world();
        Map<String, Custom> all = models;
        if (world == null || all.isEmpty()) return null;
        World.Owner owner = world.owner(pos.getX(), pos.getY(), pos.getZ(), all.keySet());
        Custom model = owner == null ? null : all.get(owner.name());
        TextureAtlasSprite[] pictures = model == null ? null : sprites.get(model);
        if (pictures == null) return null;
        return ready.computeIfAbsent(List.of(owner), k -> {
            List<BakedQuad> quads = new ArrayList<>();
            Thing.Spot s = owner.spot();
            float x = s.x() * 2 + owner.x(), y = s.level() * 2 + owner.y(), z = s.z() * 2 + owner.z();
            for (Custom.Face f : shares.computeIfAbsent(List.of(owner.name(), owner.all()), n -> model.share(owner.all())).getOrDefault(s, List.of())) quads.add(quad(f, pictures[f.texture()], x, y, z));
            return quads;
        });
    }

    private static BakedQuad quad(Custom.Face f, TextureAtlasSprite sprite, float x, float y, float z) {
        int[] data = new int[32];
        int normal = (Math.round(f.nx() * 127) & 255) | (Math.round(f.ny() * 127) & 255) << 8 | (Math.round(f.nz() * 127) & 255) << 16;
        for (int i = 0; i < 4; i++) {
            data[i * 8] = Float.floatToRawIntBits(f.xyz()[i * 3] - x);
            data[i * 8 + 1] = Float.floatToRawIntBits(f.xyz()[i * 3 + 1] - y);
            data[i * 8 + 2] = Float.floatToRawIntBits(f.xyz()[i * 3 + 2] - z);
            data[i * 8 + 3] = -1;
            data[i * 8 + 4] = Float.floatToRawIntBits(sprite.getU(f.uv()[i * 2]));
            data[i * 8 + 5] = Float.floatToRawIntBits(sprite.getV(f.uv()[i * 2 + 1]));
            data[i * 8 + 7] = normal;
        }
        return new BakedQuad(data, -1, Direction.getNearest(f.nx(), f.ny(), f.nz()), sprite, true);
    }

    /** Asks at every place whether something else belongs there. */
    private static final class Swap extends BakedModelWrapper<BakedModel> {
        Swap(BakedModel model) { super(model); }
        @Override public ModelData getModelData(BlockAndTintGetter level, BlockPos pos, BlockState state, ModelData data) {
            List<BakedQuad> look = look(pos);
            return look == null ? super.getModelData(level, pos, state, data) : ModelData.builder().with(LOOK, look).build();
        }
        @Override public List<BakedQuad> getQuads(BlockState state, Direction side, RandomSource random, ModelData data, RenderType type) {
            List<BakedQuad> look = data.get(LOOK);
            return look == null ? super.getQuads(state, side, random, data, type) : side == null ? look : List.of();
        }
        @Override public ChunkRenderTypeSet getRenderTypes(BlockState state, RandomSource random, ModelData data) {
            return data.get(LOOK) == null ? super.getRenderTypes(state, random, data) : ChunkRenderTypeSet.of(RenderType.cutout());
        }
    }
    private Replacements() { }
}

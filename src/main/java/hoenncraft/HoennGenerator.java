package hoenncraft;

import com.mojang.serialization.MapCodec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import hoenncraft.core.World;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderGetter;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.RegistryOps;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.WorldGenRegion;
import net.minecraft.world.level.LevelHeightAccessor;
import net.minecraft.world.level.NoiseColumn;
import net.minecraft.world.level.StructureManager;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.biome.BiomeManager;
import net.minecraft.world.level.biome.FixedBiomeSource;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.LeavesBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.Property;
import net.minecraft.world.level.chunk.ChunkAccess;
import net.minecraft.world.level.chunk.ChunkGenerator;
import net.minecraft.world.level.levelgen.GenerationStep;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.levelgen.RandomState;
import net.minecraft.world.level.levelgen.blending.Blender;

/** Builds each chunk of Hoenn the first time somebody gets near it. */
public final class HoennGenerator extends ChunkGenerator {
    private static final ResourceKey<Biome> BIOME =
        ResourceKey.create(Registries.BIOME, ResourceLocation.fromNamespaceAndPath(HoennCraft.ID, "hoenn"));

    public static final MapCodec<HoennGenerator> CODEC = RecordCodecBuilder.mapCodec(i ->
        i.group(RegistryOps.retrieveGetter(Registries.BIOME)).apply(i, i.stable(HoennGenerator::new)));

    private static final Map<String, BlockState> STATES = new ConcurrentHashMap<>();

    public HoennGenerator(HolderGetter<Biome> biomes) {
        super(new FixedBiomeSource(biomes.getOrThrow(BIOME)));
    }

    /** Turns "oak_door[half=upper]" into the real block. */
    public static BlockState state(String name) {
        if (name == null) return Blocks.AIR.defaultBlockState();
        return STATES.computeIfAbsent(name, n -> {
            int bracket = n.indexOf('[');
            String id = bracket < 0 ? n : n.substring(0, bracket);
            BlockState s = BuiltInRegistries.BLOCK.get(ResourceLocation.withDefaultNamespace(id)).defaultBlockState();
            if (bracket >= 0) for (String part : n.substring(bracket + 1, n.length() - 1).split(",")) {
                String[] pair = part.split("=");
                s = with(s, s.getBlock().getStateDefinition().getProperty(pair[0]), pair[1]);
            }
            // Otherwise the trees would slowly lose their leaves.
            return s.hasProperty(LeavesBlock.PERSISTENT) ? s.setValue(LeavesBlock.PERSISTENT, true) : s;
        });
    }

    private static <T extends Comparable<T>> BlockState with(BlockState state, Property<T> property, String value) {
        return state.setValue(property, property.getValue(value).orElseThrow());
    }

    @Override
    public CompletableFuture<ChunkAccess> fillFromNoise(Blender blender, RandomState random, StructureManager structures, ChunkAccess chunk) {
        World world = GameFile.world();
        if (world == null) return CompletableFuture.completedFuture(chunk);
        BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
        int x0 = chunk.getPos().getMinBlockX(), z0 = chunk.getPos().getMinBlockZ();
        for (int x = 0; x < 16; x++) for (int z = 0; z < 16; z++) {
            String[] column = world.column(x0 + x, z0 + z);
            for (int y = 0; y < column.length; y++) {
                if (column[y] != null) chunk.setBlockState(pos.set(x0 + x, y, z0 + z), state(column[y]), false);
            }
        }
        return CompletableFuture.completedFuture(chunk);
    }

    @Override
    public int getBaseHeight(int x, int z, Heightmap.Types type, LevelHeightAccessor level, RandomState random) {
        World world = GameFile.world();
        if (world == null) return getMinY();
        String[] column = world.column(x, z);
        for (int y = column.length - 1; y >= 0; y--) if (column[y] != null) return y + 1;
        return getMinY();
    }

    @Override
    public NoiseColumn getBaseColumn(int x, int z, LevelHeightAccessor level, RandomState random) {
        World world = GameFile.world();
        String[] column = world == null ? new String[0] : world.column(x, z);
        return new NoiseColumn(0, Arrays.stream(column).map(HoennGenerator::state).toArray(BlockState[]::new));
    }

    @Override protected MapCodec<? extends ChunkGenerator> codec() { return CODEC; }
    @Override public int getGenDepth() { return World.HEIGHT; }
    @Override public int getMinY() { return 0; }
    @Override public int getSeaLevel() { return World.GROUND; }
    @Override public void buildSurface(WorldGenRegion region, StructureManager structures, RandomState random, ChunkAccess chunk) { }
    @Override public void applyCarvers(WorldGenRegion region, long seed, RandomState random, BiomeManager biomes,
                                       StructureManager structures, ChunkAccess chunk, GenerationStep.Carving step) { }
    @Override public void spawnOriginalMobs(WorldGenRegion region) { }
    @Override public void addDebugScreenInfo(List<String> lines, RandomState random, BlockPos pos) { }
}

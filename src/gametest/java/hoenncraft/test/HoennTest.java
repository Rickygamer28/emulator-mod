package hoenncraft.test;

import com.google.gson.JsonParser;
import com.mojang.serialization.JsonOps;
import hoenncraft.GameFile;
import hoenncraft.HoennCraft;
import hoenncraft.HoennGenerator;
import hoenncraft.core.World;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.Reader;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.core.RegistryAccess;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.RegistryOps;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.LevelHeightAccessor;
import net.minecraft.world.level.chunk.ProtoChunk;
import net.minecraft.world.level.chunk.UpgradeData;
import net.minecraft.world.level.dimension.LevelStem;
import net.minecraft.world.level.levelgen.blending.Blender;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

/** Runs in a real Minecraft server, against the invented maps from tests/make_test_cartridge.py. */
@GameTestHolder(HoennCraft.ID)
@PrefixGameTestTemplate(false)
public final class HoennTest {
    @GameTest(templateNamespace = "minecraft", template = "igloo/top")
    public static void hoennIsBuilt(GameTestHelper helper) {
        // The test server never creates extra dimensions, so read ours the way the game does and run its generator.
        RegistryAccess registries = helper.getLevel().registryAccess();
        LevelStem stem;
        try (Reader json = new InputStreamReader(HoennTest.class.getResourceAsStream("/data/hoenncraft/dimension/hoenn.json"), StandardCharsets.UTF_8)) {
            stem = LevelStem.CODEC.parse(RegistryOps.create(JsonOps.INSTANCE, registries), JsonParser.parseReader(json)).getOrThrow();
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        LevelHeightAccessor size = LevelHeightAccessor.create(stem.type().value().minY(), stem.type().value().height());
        World world = GameFile.world();
        if (world == null) { helper.fail(GameFile.problem()); return; }
        // Every block name the world asks for must really exist.
        World.Spot in = world.destination(10, 12);
        for (int[] at : new int[][] {{0, 0}, {10, 10}, {24, 6}, {-40, -40}, {(int) in.x(), (int) in.z()}}) {
            ChunkPos where = new ChunkPos(at[0] >> 4, at[1] >> 4);
            ProtoChunk chunk = new ProtoChunk(where, UpgradeData.EMPTY, size, registries.registryOrThrow(Registries.BIOME), null);
            stem.generator().fillFromNoise(Blender.empty(), null, null, chunk).join();
            for (int x = where.getMinBlockX(); x <= where.getMaxBlockX(); x++) for (int z = where.getMinBlockZ(); z <= where.getMaxBlockZ(); z++) {
                String[] want = world.column(x, z);
                for (int y = 0; y < want.length; y++) {
                    BlockPos pos = new BlockPos(x, y, z);
                    var got = chunk.getBlockState(pos);
                    if (got != HoennGenerator.state(want[y])) {
                        helper.fail("at " + pos.toShortString() + " wanted " + want[y] + " but found " + got);
                        return;
                    }
                }
            }
        }
        for (String name : World.blockNames()) {
            HoennGenerator.state(name); // fails if a property does not exist
            if (!BuiltInRegistries.BLOCK.containsKey(ResourceLocation.withDefaultNamespace(name.replaceAll("\\[.*", "")))) {
                helper.fail("there is no block called " + name);
                return;
            }
        }
        HoennCraft.LOG.info("HOENN TEST PASSED");
        helper.succeed();
    }
}

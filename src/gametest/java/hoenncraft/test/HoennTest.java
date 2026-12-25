package hoenncraft.test;

import hoenncraft.GameFile;
import hoenncraft.HoennCraft;
import hoenncraft.core.World;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.level.ServerLevel;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

/** Runs in a real Minecraft server, against the invented maps from tests/make_test_cartridge.py. */
@GameTestHolder(HoennCraft.ID)
@PrefixGameTestTemplate(false)
public final class HoennTest {
    @GameTest(templateNamespace = "minecraft", template = "igloo/top")
    public static void hoennIsBuilt(GameTestHelper helper) {
        ServerLevel hoenn = helper.getLevel().getServer().getLevel(HoennCraft.HOENN);
        if (hoenn == null) { helper.fail("the Hoenn dimension did not load"); return; }
        World world = GameFile.world();
        if (world == null) { helper.fail(GameFile.problem()); return; }
        // Every block name the world asks for must really exist.
        World.Spot in = world.destination(5, 5);
        for (int[] at : new int[][] {{0, 0}, {5, 5}, {12, 3}, {-40, -40}, {(int) in.x(), (int) in.z()}}) {
            hoenn.getChunk(at[0] >> 4, at[1] >> 4);
            for (int dx = -8; dx < 8; dx++) for (int dz = -8; dz < 8; dz++) {
                String[] want = world.column(at[0] + dx, at[1] + dz);
                for (int y = 0; y < want.length; y++) {
                    BlockPos pos = new BlockPos(at[0] + dx, y, at[1] + dz);
                    String got = BuiltInRegistries.BLOCK.getKey(hoenn.getBlockState(pos).getBlock()).getPath();
                    if (!got.equals(want[y] == null ? "air" : want[y])) {
                        helper.fail("at " + pos.toShortString() + " wanted " + want[y] + " but found " + got);
                        return;
                    }
                }
            }
        }
        HoennCraft.LOG.info("HOENN TEST PASSED");
        helper.succeed();
    }
}

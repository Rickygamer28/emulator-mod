package hoenncraft.test;

import hoenncraft.HoennCraft;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Screenshot;
import net.minecraft.client.gui.screens.TitleScreen;
import net.minecraft.world.Difficulty;
import net.minecraft.world.level.GameRules;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.LevelSettings;
import net.minecraft.world.level.WorldDataConfiguration;
import net.minecraft.world.level.levelgen.WorldOptions;
import net.minecraft.world.level.levelgen.presets.WorldPresets;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.common.Mod;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.common.NeoForge;

/** Plays the mod by itself and photographs it: only used by the automatic tests. */
@Mod(value = HoennCraft.ID, dist = Dist.CLIENT)
public final class ScreenshotRun {
    private static final String[][] SHOTS = {
        {"above", "tp @s 8 78 22 180 42"}, {"street", "tp @s 9.5 66 11.5 160 8"}, {"front", "tp @s 5.5 65 9.5 180 5"},
        {"topdown", "tp @s 11 88 8 180 90"}, {"side", "tp @s 13 67 9 115 12"}, {"back", "tp @s 1.5 71 -1 -40 25"}, {"cliff", "tp @s 13 66.5 8 -160 8"}, {"lone", "tp @s 13 65.5 13.5 -90 5"}, {"door", "tp @s 5.5 65 6.29 180 10"} };
    private static int ticks = -1, shot;

    public ScreenshotRun(IEventBus bus) { NeoForge.EVENT_BUS.addListener(ScreenshotRun::tick); }

    private static void tick(ClientTickEvent.Post event) {
        Minecraft mc = Minecraft.getInstance();
        if (ticks < 0) {
            if (mc.level == null && mc.getOverlay() == null && mc.screen instanceof TitleScreen) {
                ticks = 0;
                mc.createWorldOpenFlows().createFreshLevel("shots" + System.currentTimeMillis(),
                    new LevelSettings("shots", GameType.CREATIVE, false, Difficulty.PEACEFUL, true, new GameRules(), WorldDataConfiguration.DEFAULT),
                    new WorldOptions(1, false, false), WorldPresets::createNormalWorldDimensions, mc.screen);
            }
            return;
        }
        if (mc.player == null) return;
        ticks++;
        if (ticks == 60) { mc.options.hideGui = true; mc.setScreen(null); mc.player.connection.sendCommand("hoenn"); }
        if (ticks < 200) return;
        int phase = (ticks - 200) % 120;
        if (phase == 0) {
            if (shot >= SHOTS.length || Boolean.getBoolean("hoenncraft.quick") && shot >= 2) { mc.stop(); return; }
            mc.player.getAbilities().flying = !SHOTS[shot][0].equals("door");
            mc.player.onUpdateAbilities();
            mc.player.connection.sendCommand(SHOTS[shot][1]);
        }
        if (phase == 110) {
            HoennCraft.LOG.info("SHOT {} at {}", SHOTS[shot][0], mc.player.position());
            Screenshot.grab(mc.gameDirectory, SHOTS[shot++][0] + ".png", mc.getMainRenderTarget(), message -> { });
        }
    }
}

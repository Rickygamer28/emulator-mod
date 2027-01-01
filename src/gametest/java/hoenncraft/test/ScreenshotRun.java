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
        {"above", "tp @s 17 88 42 180 40"}, {"street", "tp @s 19 65 23 160 -2"}, {"side", "tp @s 26 69 18 115 10"},
        {"back", "tp @s 3 73 0 -40 25"}, {"cliff", "tp @s 26 67 17 -160 5"}, {"lone", "tp @s 25 65.5 27 -90 5"},
        {"topdown", "tp @s 22 110 16 180 90"}, {"door", "tp @s 11 65 14.29 180 0"}, {"room", "tp @s ~-1 70 ~3 180 32"}, {"table", "tp @s ~-3 66.5 ~-4 135 18"}, {"bed", "tp @s ~5 67.5 ~-1 -135 25"} };
    private static int asked, ticks = -1, shot;

    public ScreenshotRun(IEventBus bus) { NeoForge.EVENT_BUS.addListener(ScreenshotRun::tick); }

    private static void tick(ClientTickEvent.Post event) {
        Minecraft mc = Minecraft.getInstance();
        if (WorldRun.running) { WorldRun.tick(mc); return; }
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
        // "Just look around", for now.
        if (shot < SHOTS.length && mc.screen != null && mc.screen.getClass().getSimpleName().equals("TalkScreen") && ticks % 5 == 0) mc.screen.keyPressed(asked++ % 3 < 2 ? 264 : 257, 0, 0);
        if (ticks < 200) return;
        int phase = (ticks - 200) % 120;
        if (phase == 0) {
            if (shot >= SHOTS.length && !Boolean.getBoolean("hoenncraft.quick") && StoryRun.play(mc)) { ticks--; return; }
            if (Boolean.getBoolean("hoenncraft.quick") && shot >= 3 && net.neoforged.fml.ModList.get().isLoaded("cobblemon")) { WorldRun.running = true; return; }
            if (shot >= SHOTS.length || Boolean.getBoolean("hoenncraft.quick") && shot >= 3) { mc.stop(); return; }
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

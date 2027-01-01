package hoenncraft.client;

import hoenncraft.GameFile;
import hoenncraft.HoennCraft;
import hoenncraft.story.Net;
import net.minecraft.Util;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.PauseScreen;
import net.minecraft.network.chat.Component;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.common.Mod;
import net.neoforged.neoforge.client.event.ScreenEvent;
import net.neoforged.neoforge.common.NeoForge;

/** Adds the "Load Pokemon" button to the pause menu. */
@Mod(value = HoennCraft.ID, dist = Dist.CLIENT)
public final class HoennCraftClient {
    public HoennCraftClient(IEventBus modBus) {
        modBus.addListener(TilePack::register);
        modBus.addListener(Replacements::bake);
        StoryClient.register(modBus);
        WorldMenu.register(modBus);
        NeoForge.EVENT_BUS.addListener(HoennCraftClient::addButton);
    }

    private static void addButton(ScreenEvent.Init.Post event) {
        Minecraft mc = Minecraft.getInstance();
        if (!(event.getScreen() instanceof PauseScreen) || mc.level == null) return;
        boolean there = mc.level.dimension() == HoennCraft.HOENN;
        event.addListener(Button.builder(Component.literal(there ? "Leave Hoenn" : "Load Pok\u00e9mon"), b -> press(mc, there))
            .bounds(8, 8, 110, 20).build());
        if (there) event.addListener(Button.builder(Component.literal("My adventure"), b -> { mc.setScreen(null); Net.reply("menu", 0, ""); }).bounds(8, 32, 110, 20).build());
    }

    private static void press(Minecraft mc, boolean leaving) {
        if (mc.player == null) return;
        // In single player, no game file yet means: show the folder it belongs in.
        if (!leaving && mc.hasSingleplayerServer() && GameFile.world() == null) {
            mc.player.sendSystemMessage(Component.literal(GameFile.problem()));
            Util.getPlatform().openFile(GameFile.folder().toFile());
            mc.setScreen(null);
            return;
        }
        mc.setScreen(null);
        if (!leaving && GameFile.world() != null && !TilePack.upToDate()) {
            // The game file was added while Minecraft was running, so its pictures still have to be loaded.
            mc.reloadResourcePacks().thenRunAsync(() -> go(mc, "hoenn"), mc);
        } else {
            go(mc, leaving ? "hoenn leave" : "hoenn");
        }
    }

    private static void go(Minecraft mc, String command) {
        if (mc.player != null) mc.player.connection.sendCommand(command);
    }
}

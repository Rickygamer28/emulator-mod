package hoenncraft.test;

import hoenncraft.HoennCraft;
import hoenncraft.PokemonWorld;
import hoenncraft.story.Adventure;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Screenshot;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.GenericMessageScreen;
import net.minecraft.client.gui.screens.TitleScreen;
import net.minecraft.client.gui.screens.worldselection.CreateWorldScreen;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;

/** Makes worlds of the "Pokemon" type with the real menus: one from a saved game, and one from the start. */
final class WorldRun {
    static boolean running;
    private static int step, wait, round, waited;

    private static void shot(Minecraft mc, String name) { Screenshot.grab(mc.gameDirectory, "world_" + name + ".png", mc.getMainRenderTarget(), m -> { }); }
    private static void next(int ticks) { step++; wait = ticks; }
    private static void log(Minecraft mc, String what) {
        mc.getSingleplayerServer().execute(() -> {
            ServerPlayer p = mc.getSingleplayerServer().getPlayerList().getPlayers().get(0);
            HoennCraft.LOG.info("WORLD {} {}: in {} at {} {}", round, what, p.level().dimension().location(), p.position(), p.level().dimension() == HoennCraft.HOENN ? Adventure.of(p).state() : "");
            try {
                var storage = com.cobblemon.mod.common.Cobblemon.INSTANCE.getStorage();
                for (var m : storage.getParty(p)) HoennCraft.LOG.info("WORLD   party {} {} level {} exp {} {} shiny {} {} moves {} ivs {} evs {} ball {} held {}", m.getSpecies().getName(), m.getDisplayName(false).getString(), m.getLevel(), m.getExperience(), m.getGender(), m.getShiny(),
                    m.getNature().getName(), m.getMoveSet().getMoves().stream().map(x -> x.getName()).toList(), m.getIvs(), m.getEvs(), m.getCaughtBall().getName(), m.heldItem());
                for (var m : storage.getPC(p)) HoennCraft.LOG.info("WORLD   stored {} level {}", m.getSpecies().getName(), m.getLevel());
                for (var i : p.getInventory().items) if (!i.isEmpty()) HoennCraft.LOG.info("WORLD   has {}", i);
            } catch (RuntimeException | LinkageError e) { HoennCraft.LOG.error("WORLD no Cobblemon", e); }
        });
    }
    private static void key(Minecraft mc, int key) { if (mc.screen != null) mc.screen.keyPressed(key, 0, 0); }

    static void tick(Minecraft mc) {
        if (wait-- > 0 || mc.getOverlay() != null) return;
        switch (step) {
            case 0 -> {
                mc.options.hideGui = false;
                if (mc.level != null) { mc.level.disconnect(); mc.disconnect(new GenericMessageScreen(Component.literal("Saving"))); }
                mc.setScreen(new TitleScreen());
                next(20);
            }
            case 1 -> { CreateWorldScreen.openFresh(mc, null); next(40); }
            case 2 -> {
                if (!(mc.screen instanceof CreateWorldScreen s)) { wait = 20; return; }
                var state = s.getUiState();
                var all = state.getNormalPresetList();
                HoennCraft.LOG.info("WORLD types {}", all.stream().map(t -> t.describePreset().getString()).toList());
                all.stream().filter(t -> t.preset() != null && t.preset().is(PokemonWorld.TYPE)).findFirst().ifPresent(state::setWorldType);
                // The second tab is the one with the world type.
                for (var c : s.children()) if (c instanceof net.minecraft.client.gui.components.tabs.TabNavigationBar bar) { bar.selectTab(1, false); break; }
                next(20);
            }
            case 3 -> {
                shot(mc, "type");
                CreateWorldScreen s = (CreateWorldScreen) mc.screen;
                for (var c : s.children()) if (c instanceof Button b && b.getMessage().getString().equals("Create New World")) {
                    var e = new net.neoforged.neoforge.client.event.ScreenEvent.MouseButtonPressed.Pre(s, b.getX() + 5, b.getY() + 5, 0);
                    net.neoforged.neoforge.common.NeoForge.EVENT_BUS.post(e);
                    HoennCraft.LOG.info("WORLD create pressed, menu instead: {}", e.isCanceled());
                }
                next(20);
            }
            case 4 -> { HoennCraft.LOG.info("WORLD screen {}", mc.screen); shot(mc, "game"); key(mc, 257); next(60); }
            case 5 -> {
                if (round == 0) { key(mc, 264); key(mc, 264); } // the saved game comes after the two new ones
                next(10);
            }
            case 6 -> { shot(mc, "save_" + round); key(mc, 257); next(20); }
            case 7 -> { if (mc.player == null) { wait = 20; if (mc.screen instanceof net.minecraft.client.gui.screens.ConfirmScreen c) { HoennCraft.LOG.info("WORLD asks {}", c.getTitle().getString()); shot(mc, "asks"); for (var b : java.util.List.copyOf(c.children())) if (b instanceof Button yes) { yes.onPress(); break; } } else if (++waited > 90) { HoennCraft.LOG.error("WORLD never opened"); mc.stop(); } return; } next(160); }
            case 8 -> { shot(mc, "in_" + round); log(mc, "started"); next(20); }
            case 9 -> { mc.getSingleplayerServer().execute(() -> mc.getSingleplayerServer().getPlayerList().getPlayers().get(0).kill()); next(60); }
            case 10 -> { HoennCraft.LOG.info("WORLD dead {}", mc.player.isDeadOrDying()); shot(mc, "dead_" + round); if (mc.player.isDeadOrDying()) mc.player.respawn(); mc.setScreen(null); next(100); }
            case 11 -> { shot(mc, "reborn_" + round); log(mc, "reborn"); next(20); }
            case 12 -> {
                if (round == 1) { next(0); return; }
                // Leaving and coming back must not start everything over.
                String id = mc.getSingleplayerServer().getWorldPath(net.minecraft.world.level.storage.LevelResource.ROOT).normalize().getFileName().toString();
                mc.level.disconnect();
                mc.disconnect(new GenericMessageScreen(Component.literal("Saving")));
                mc.setScreen(new TitleScreen());
                HoennCraft.LOG.info("WORLD opens {} again", id);
                mc.createWorldOpenFlows().openWorld(id, () -> HoennCraft.LOG.error("WORLD did not open again"));
                next(40);
            }
            case 13 -> {
                if (round == 1) { next(0); return; }
                if (mc.player == null) { wait = 20; if (mc.screen instanceof net.minecraft.client.gui.screens.ConfirmScreen c) for (var b : java.util.List.copyOf(c.children())) if (b instanceof Button yes) { yes.onPress(); break; } if (++waited > 200) mc.stop(); return; }
                next(120);
            }
            case 14 -> { if (round == 0) { shot(mc, "again"); log(mc, "again"); } next(20); }
            default -> { if (++round > 1) { mc.stop(); wait = 9999; } else { step = 0; wait = 0; } }
        }
    }
}

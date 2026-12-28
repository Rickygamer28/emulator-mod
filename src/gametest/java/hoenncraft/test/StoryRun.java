package hoenncraft.test;

import hoenncraft.HoennCraft;
import hoenncraft.story.Adventure;
import java.util.function.Consumer;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Screenshot;
import net.minecraft.server.level.ServerPlayer;

/** Plays through the little story on the invented cartridge: talking, a gift, a battle, a shop. */
final class StoryRun {
    /** @param keys whether to press through text and questions meanwhile */
    private record Part(String name, int ticks, boolean keys, Consumer<Adventure> what, String command) { }
    private static final Part[] PARTS = {
        new Part("begin", 60, true, a -> a.startNow(false), null),
        new Part("people", 60, false, null, "tp @s 24 66 24 100 15"),
        new Part("person", 40, false, null, "tp @s 15 65 20 180 0"),
        new Part("pokemon", 50, false, null, "tp @s 17 65 21 180 5"),
        new Part("lying", 40, false, null, "tp @s 9 65 23 0 25"),
        new Part("near", 20, false, null, "tp @s 15 65 20 100 0"),
        new Part("below", 40, false, null, "tp @s 29 65 28 180 0"),
        new Part("above", 40, false, null, "tp @s 29 65 22 0 0"),
        new Part("back again", 20, false, null, "tp @s 15 65 20 180 0"),
        new Part("talk", 50, false, a -> a.meet(1), null),
        new Part("talked", 60, true, null, null),
        new Part("question", 90, false, a -> a.meet(2), null),
        new Part("answered", 100, true, null, null),
        new Part("gift", 100, true, a -> a.meet(5), null),
        new Part("ball", 80, true, a -> a.meet(4), null),
        new Part("grass", 260, false, null, "tp @s 9 66 26 200 20"),
        new Part("roaming", 500, false, null, null),
        new Part("rim", 50, false, null, "tp @s 58 66 17 -90 20"),
        new Part("line", 50, false, null, "tp @s 31 69 5 90 20"),
        new Part("wild", 40, false, null, "tp @s 25 66 24 90 25"),
        new Part("spawned", 10, false, null, "pokespawnat 22 66 24 geodude level=3 no_ai=true"),
        new Part("named", 60, false, null, "tp @s 25 66 24 90 20"),
        new Part("quit", 20, false, a -> a.meet(2), null),
        new Part("back", 70, false, a -> Adventure.forget(player(Minecraft.getInstance())), null),
        new Part("battle", 260, true, a -> a.meet(3), "tp @s 31 65 23 0 5"),
        new Part("won", 900, true, null, null),
        new Part("route", 120, false, null, "tp @s 43 65 17 -90 5"),
        new Part("routed", 60, true, null, null),
        new Part("ride", 40, false, null, "tp @s 13 65 17 -90 5"),
        new Part("riding", 40, false, a -> a.meet(7), null),
        new Part("ridden", 90, false, null, null),
        new Part("landed", 40, true, null, null),
        new Part("porch", 30, true, null, "tp @s 11 65 18 180 0"),
        new Part("door", 80, true, null, "tp @s 11 65 14.29 180 0"),
        new Part("room", 60, true, null, "tp @s ~ ~ ~-3 170 5"),
        new Part("shop", 70, false, a -> a.meet(2), null),
        new Part("shop_list", 20, false, null, null),
        new Part("shop_amount", 20, false, null, null),
        new Part("shop_sure", 20, false, null, null),
        new Part("shop_done", 30, false, null, null),
        new Part("shop_left", 20, false, null, null),
        new Part("bag", 40, false, null, null),
        new Part("starters", 30, false, null, null),
        new Part("starter", 60, false, null, null),
        new Part("bye", 30, false, a -> { }, null),
        new Part("guard", 30, false, null, null),
    };
    private static int part = -1, ticks;

    private static ServerPlayer player(Minecraft mc) { return mc.getSingleplayerServer().getPlayerList().getPlayers().get(0); }

    /** The screen for the first Pokemon, which only Emerald's own story opens. */
    private static void starters(Minecraft mc) {
        var data = new net.minecraft.nbt.CompoundTag();
        var names = new net.minecraft.nbt.ListTag();
        for (String s : new String[] {"FIRST", "SECOND", "THIRD"}) names.add(net.minecraft.nbt.StringTag.valueOf(s));
        data.put("answers", names);
        data.putIntArray("numbers", new int[] {252, 255, 258});
        try {
            var make = Class.forName("hoenncraft.client.StarterScreen").getDeclaredConstructor(net.minecraft.nbt.CompoundTag.class);
            make.setAccessible(true);
            mc.setScreen((net.minecraft.client.gui.screens.Screen) make.newInstance(data));
        } catch (ReflectiveOperationException e) { HoennCraft.LOG.error("STORY no starter screen", e); }
    }

    /** The first room there is, around the battle that is going on. */
    private static void inside(Object arena) throws ReflectiveOperationException {
        var world = hoenncraft.GameFile.world();
        var room = world.maps.stream().filter(m -> m.inside() && m.width > 6).findFirst().orElseThrow();
        var at = world.spot(room, room.width / 2, room.depth / 2);
        var field = new hoenncraft.core.Field(world, (int) at.x(), (int) Math.floor(at.y() + 0.01), (int) at.z(), 0, -1, java.util.List.of());
        HoennCraft.LOG.info("STORY arena room kind {} blocks {} wall {}", field.kind, field.blocks.size(), field.wall != null);
        for (String name : new String[] {"field", "built", "tops"}) {
            var f = arena.getClass().getDeclaredField(name);
            f.setAccessible(true);
            if (name.equals("field")) f.set(arena, field);
            if (name.equals("built")) f.set(arena, false);
            if (name.equals("tops") && field.ground != null) {
                var top = arena.getClass().getDeclaredMethod("top", String.class);
                top.setAccessible(true);
                Object all = f.get(arena);
                for (int i = 0; i < 4; i++) java.lang.reflect.Array.set(all, i, top.invoke(arena, field.ground[i]));
            }
        }
    }

    /** The same battle in a cave, in a building and at the bottom of the sea. */
    private static void elsewhere(Minecraft mc) {
        if (!PARTS[part].name.equals("won") || ticks > 80 || ticks % 20 != 0) return;
        int k = ticks / 20;
        if (k > 1) Screenshot.grab(mc.gameDirectory, "story_arena_" + (k - 1) + ".png", mc.getMainRenderTarget(), message -> { });
        if (k >= 1 && k <= 3) try {
            var here = Class.forName("hoenncraft.client.Looks").getField("HERE");
            here.setAccessible(true);
            Object looks = here.get(null);
            if (looks == null) return;
            var arena = looks.getClass().getDeclaredField("arena");
            arena.setAccessible(true);
            var paint = arena.get(looks).getClass().getDeclaredMethod("paint", int.class);
            paint.setAccessible(true);
            if (k == 2) inside(arena.get(looks));
            paint.invoke(arena.get(looks), k);
        } catch (ReflectiveOperationException e) { HoennCraft.LOG.error("STORY no arena", e); }
    }

    /** @return false when it is over */
    static boolean play(Minecraft mc) {
        if (part >= PARTS.length) return false;
        if (part < 0 || ticks++ >= PARTS[part].ticks) {
            if (part >= 0) {
                String name = PARTS[part].name;
                mc.getSingleplayerServer().execute(() -> HoennCraft.LOG.info("STORY {}: {}", name, Adventure.of(player(mc)).state()));
                HoennCraft.LOG.info("STORY {} screen {} at {}", name, mc.screen == null ? "none" : mc.screen.getClass().getSimpleName(), mc.player.position());
                Screenshot.grab(mc.gameDirectory, "story_" + name + ".png", mc.getMainRenderTarget(), message -> { });
            }
            if (part >= 0 && PARTS[part].name.equals("talk") && mc.screen != null) {
                // No other key and no other window may take the text away.
                for (int key : new int[] {258, 290, 73, 76}) mc.screen.keyPressed(key, 0, 0);
                HoennCraft.LOG.info("STORY keys left {}", mc.screen == null ? "nothing" : mc.screen.getClass().getSimpleName());
                mc.setScreen(null);
            }
            if (part >= 0) HoennCraft.LOG.info("STORY camera is {}", mc.getCameraEntity() == null ? "none" : mc.getCameraEntity().getType());
            if (part == PARTS.length - 1) try {
                for (String line : java.nio.file.Files.readAllLines(hoenncraft.GameFile.report())) HoennCraft.LOG.info("REPORT {}", line);
            } catch (java.io.IOException e) { HoennCraft.LOG.warn("REPORT missing", e); }
            ticks = 0;
            if (++part >= PARTS.length) return true;
            Part p = PARTS[part];
            mc.player.getAbilities().flying = false;
            mc.player.onUpdateAbilities();
            if (p.command != null) mc.player.connection.sendCommand(p.command);
            if (p.name.startsWith("shop_") && mc.screen != null) mc.screen.keyPressed(257, 0, 0);
            if (p.name.equals("shop_left") && mc.screen != null) for (int i = 0; i < 3; i++) if (mc.screen != null) mc.screen.keyPressed(256, 0, 0);
            if (p.name.equals("named")) mc.options.hideGui = false;
            if (p.name.equals("quit")) mc.options.hideGui = true;
            if (p.name.equals("bag")) hoenncraft.story.Net.reply("menu", 0, "");
            if (p.name.equals("starters")) starters(mc);
            if (p.name.equals("starter") && mc.screen != null) { mc.screen.keyPressed(262, 0, 0); mc.screen.keyPressed(257, 0, 0); }
            if (p.name.equals("bye")) mc.setScreen(null);
            if (p.name.equals("guard")) mc.getSingleplayerServer().execute(() -> {
                ServerPlayer me = player(mc);
                var under = me.blockPosition().below();
                me.setGameMode(net.minecraft.world.level.GameType.SURVIVAL);
                boolean broke = me.gameMode.destroyBlock(under), gone = me.level().getBlockState(under).isAir();
                me.setGameMode(net.minecraft.world.level.GameType.CREATIVE);
                HoennCraft.LOG.info("STORY guard: survival broke {} gone {}, creative broke {}", broke, gone, me.gameMode.destroyBlock(under));
            });
            if (p.what != null) mc.getSingleplayerServer().execute(() -> p.what.accept(Adventure.of(player(mc))));
            return true;
        }
        elsewhere(mc);
        // Walking at a ledge from both sides: only the way down may work.
        mc.options.keyUp.setDown((PARTS[part].name.equals("below") || PARTS[part].name.equals("above") || PARTS[part].name.equals("rim") || PARTS[part].name.equals("line")) && ticks > 8);
        if (PARTS[part].keys && ticks % 6 == 0 && mc.screen != null) {
            // Cobblemon's own battle screen: "Fight", and then the first move, which is in the same place.
            if (mc.screen.getClass().getSimpleName().equals("BattleGUI")) { if (ticks % 18 == 0) mc.screen.mouseClicked(45, 167, 0); }
            else mc.screen.keyPressed(257, 0, 0);
        }
        return true;
    }
}

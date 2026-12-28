package hoenncraft.client;

import hoenncraft.HoennCraft;
import hoenncraft.story.Net;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.util.Mth;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.EntityRenderersEvent;
import net.neoforged.neoforge.client.event.MovementInputUpdateEvent;
import net.neoforged.neoforge.client.event.RenderGuiEvent;
import net.neoforged.neoforge.client.event.RenderGuiLayerEvent;
import net.neoforged.neoforge.client.event.RenderHandEvent;
import net.neoforged.neoforge.client.event.RenderLevelStageEvent;
import net.neoforged.neoforge.client.event.RenderLivingEvent;
import net.neoforged.neoforge.client.event.RenderPlayerEvent;
import net.neoforged.neoforge.client.gui.VanillaGuiLayers;
import net.neoforged.neoforge.common.NeoForge;

/** The player's side of the story: text boxes, fades, and being led by a script. */
final class StoryClient {
    private static boolean frozen, dark;
    /** The text box that still waits for the player. Something else may close it for a moment, such as a loading screen. */
    static TalkScreen open;
    private static float shade;
    private static int left, total, looking;
    /** Whoever is speaking. */
    private static Vec3 look;
    private static double fromX, fromY, fromZ, toX, toY, toZ, hop;

    static void register(IEventBus modBus) {
        Net.screen = StoryClient::show;
        modBus.addListener((EntityRenderersEvent.RegisterRenderers e) -> e.registerEntityRenderer(HoennCraft.ACTOR.get(), ActorRenderer::new));
        NeoForge.EVENT_BUS.addListener(StoryClient::tick);
        NeoForge.EVENT_BUS.addListener(StoryClient::input);
        NeoForge.EVENT_BUS.addListener(StoryClient::overlay);
        NeoForge.EVENT_BUS.addListener((RenderPlayerEvent.Pre e) -> { if (Looks.HERE != null && Looks.HERE.watching() && e.getEntity() == Minecraft.getInstance().player) e.setCanceled(true); });
        NeoForge.EVENT_BUS.addListener((RenderLivingEvent.Pre<?, ?> e) -> { if (Looks.HERE != null && !Looks.HERE.shows(e.getEntity())) e.setCanceled(true); });
        NeoForge.EVENT_BUS.addListener((RenderHandEvent e) -> { if (Looks.HERE != null && Looks.HERE.watching()) e.setCanceled(true); });
        NeoForge.EVENT_BUS.addListener((RenderGuiLayerEvent.Pre e) -> { if (Looks.HERE != null && Looks.HERE.watching() && e.getName().equals(VanillaGuiLayers.CROSSHAIR)) e.setCanceled(true); });
        NeoForge.EVENT_BUS.addListener((RenderLevelStageEvent e) -> { if (Looks.HERE != null) Looks.HERE.render(e); });
        NeoForge.EVENT_BUS.addListener((ClientPlayerNetworkEvent.LoggingOut e) -> { frozen = dark = false; shade = 0; left = looking = 0; open = null; });
    }

    private static void show(String what, CompoundTag data) {
        Minecraft mc = Minecraft.getInstance();
        LocalPlayer me = mc.player;
        if (me == null) return;
        if (data.getBoolean("again")) {
            // The story is still waiting. Something took the window away, so bring it back.
            if (mc.screen != null || mc.getOverlay() != null || open != null) return;
            data.remove("again");
        }
        switch (what) {
            case "say" -> {
                if (open == null) open = new TalkScreen(data.getString("text")); else open.say(data.getString("text"));
                mc.setScreen(open);
                if (data.contains("x")) { look = new Vec3(data.getDouble("x"), data.getDouble("y"), data.getDouble("z")); looking = 14; }
            }
            case "ask" -> {
                if (open == null) open = new TalkScreen("");
                open.ask(data.getString("text"), data.getList("answers", 8).stream().map(a -> a.getAsString()).toList(), data.getBoolean("cancel"));
                mc.setScreen(open);
            }
            case "starter" -> { open = null; mc.setScreen(new StarterScreen(data)); }
            case "name" -> mc.setScreen(new NameScreen(data.getString("text")));
            case "shop" -> { if (mc.screen instanceof ShopScreen s) s.update(data); else mc.setScreen(new ShopScreen(data)); }
            case "menu" -> mc.setScreen(new BagScreen(data));
            case "close" -> { open = null; if (mc.screen instanceof TalkScreen) mc.setScreen(null); }
            case "freeze" -> frozen = data.getBoolean("on");
            case "fade" -> dark = data.getBoolean("on");
            case "walk" -> {
                if (data.getBoolean("turn")) { me.setYRot(data.getFloat("yaw")); me.setYHeadRot(me.getYRot()); me.setXRot(Mth.clamp(me.getXRot(), -10, 20)); }
                total = left = data.getInt("ticks");
                if (total == 0) return;
                fromX = me.getX(); fromY = me.getY(); fromZ = me.getZ();
                toX = data.getDouble("x"); toY = data.getDouble("y"); toZ = data.getDouble("z");
                hop = data.getDouble("hop");
            }
            default -> { }
        }
    }

    /** Turns the player's head gently towards whoever is speaking. */
    private static void face(LocalPlayer me) {
        looking--;
        Vec3 to = look.subtract(me.getEyePosition());
        if (to.horizontalDistanceSqr() < 0.04) return;
        float yaw = (float) (Mth.atan2(to.z, to.x) * Mth.RAD_TO_DEG) - 90, pitch = Mth.clamp((float) -(Mth.atan2(to.y, to.horizontalDistance()) * Mth.RAD_TO_DEG), -50, 50);
        me.setYRot(me.getYRot() + Mth.wrapDegrees(yaw - me.getYRot()) * 0.35F);
        me.setXRot(me.getXRot() + (pitch - me.getXRot()) * 0.35F);
        me.setYHeadRot(me.getYRot());
    }

    private static void tick(ClientTickEvent.Pre event) {
        shade = Mth.clamp(shade + (dark ? 0.2F : -0.12F), 0, 1);
        Minecraft mc = Minecraft.getInstance();
        LocalPlayer me = mc.player;
        if (me != null && open != null && mc.screen == null && mc.getOverlay() == null) mc.setScreen(open);
        if (Looks.HERE != null) {
            Looks.HERE.tick();
            if (mc.level != null && mc.level.dimension() == HoennCraft.HOENN) Looks.HERE.hush();
        }
        if (me != null && left <= 0 && looking > 0) face(me);
        if (me == null || left <= 0) return;
        left--;
        double t = 1 - (double) left / total;
        me.setDeltaMovement(0, 0, 0);
        me.fallDistance = 0;
        me.setPos(Mth.lerp(t, fromX, toX), Mth.lerp(t, fromY, toY) + Math.sin(t * Math.PI) * hop, Mth.lerp(t, fromZ, toZ));
    }

    private static void input(MovementInputUpdateEvent event) {
        if (!frozen && left <= 0) return;
        var in = event.getInput();
        in.forwardImpulse = in.leftImpulse = 0;
        in.up = in.down = in.left = in.right = in.jumping = in.shiftKeyDown = false;
    }

    private static void overlay(RenderGuiEvent.Post event) {
        float shade = Math.max(StoryClient.shade, Looks.HERE == null ? 0 : Looks.HERE.veil());
        if (shade <= 0) return;
        GuiGraphics g = event.getGuiGraphics();
        g.fill(0, 0, g.guiWidth(), g.guiHeight(), (int) (shade * 255) << 24);
    }
}

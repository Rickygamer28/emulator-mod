package hoenncraft.client;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.math.Axis;
import hoenncraft.GameFile;
import hoenncraft.core.Figure;
import hoenncraft.core.World;
import hoenncraft.story.Actor;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.entity.EntityRenderer;
import net.minecraft.client.renderer.entity.EntityRendererProvider;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemDisplayContext;
import net.minecraft.world.item.ItemStack;

/** Draws the people of Hoenn as little figures made out of the pixels of their own pictures. */
final class ActorRenderer extends EntityRenderer<Actor> {
    private static final ResourceLocation WHITE = ResourceLocation.withDefaultNamespace("textures/misc/white.png");
    private static final float PERSON = 0.095F, THING = 0.125F;
    private static final Map<Integer, Optional<Figure>> FIGURES = new HashMap<>();
    private static World from;

    ActorRenderer(EntityRendererProvider.Context context) { super(context); shadowRadius = 0.5F; }

    /** During a battle only those who fight are in the picture. */
    @Override public boolean shouldRender(Actor actor, net.minecraft.client.renderer.culling.Frustum frustum, double x, double y, double z) {
        return (Looks.HERE == null || !Looks.HERE.watching()) && super.shouldRender(actor, frustum, x, y, z);
    }

    @Override public ResourceLocation getTextureLocation(Actor actor) { return WHITE; }

    private static Figure figure(int id) {
        World world = GameFile.world();
        if (world != from) { FIGURES.clear(); from = world; }
        return world == null ? null : FIGURES.computeIfAbsent(id, k -> Optional.ofNullable(Figure.of(world.book, k))).orElse(null);
    }

    @Override public void render(Actor actor, float yaw, float partial, PoseStack pose, MultiBufferSource buffers, int light) {
        if (actor.hidden()) return;
        int id = actor.figure();
        Integer pokemon = Looks.POKEMON.get(id);
        if (pokemon != null && Looks.HERE != null) {
            float high = Looks.HERE.draw(pokemon, actor, partial, pose, buffers, light);
            if (high > 0) { if (actor.emote() > 0) emote(actor, pose, buffers, high + 0.35F); return; }
        }
        if (id == Looks.BALL && ball(actor, pose, buffers, light)) return;
        Figure f = figure(id);
        if (f == null) return;
        float walked = net.minecraft.util.Mth.lerp(partial, actor.walkedBefore, actor.walked), size = f.thing ? THING * Figure.scale(id) : f.parts.isEmpty() ? PERSON : 0.09F;
        boolean walking = actor.walked != actor.walkedBefore;
        pose.pushPose();
        if (!f.thing) pose.mulPose(Axis.YP.rotationDegrees(switch (actor.direction()) { case 1 -> 180; case 2 -> -90; case 3 -> 90; default -> 0; }));
        pose.scale(size, size, size);
        pose.translate(-f.wide / 2F, 0, -f.wide / 2F);
        VertexConsumer out = buffers.getBuffer(RenderType.entityCutoutNoCull(WHITE));
        if (f.parts.isEmpty()) {
            int stride = (int) Math.floor(walked / 0.55F) & 3;
            for (Figure.Quad q : f.poses.get(f.poses.size() < 3 || !walking || (stride & 1) == 0 ? 0 : stride == 1 ? 1 : 2)) quad(out, pose.last(), q, light);
        } else {
            float swing = walking ? net.minecraft.util.Mth.sin(walked * 3.2F) * 0.7F : 0, breath = net.minecraft.util.Mth.sin((actor.tickCount + partial) * 0.07F) * 0.04F;
            for (Figure.Part p : f.parts) {
                pose.pushPose();
                if (p.swing() != 0) {
                    pose.translate(p.x(), p.y(), p.z());
                    pose.mulPose(Axis.XP.rotation(p.swing() * swing));
                    if (p.x() < f.wide / 2F - 3) pose.mulPose(Axis.ZP.rotation(-0.04F - breath));
                    else if (p.x() > f.wide / 2F + 3) pose.mulPose(Axis.ZP.rotation(0.04F + breath));
                    pose.translate(-p.x(), -p.y(), -p.z());
                }
                for (Figure.Quad q : p.quads()) quad(out, pose.last(), q, light);
                pose.popPose();
            }
        }
        pose.popPose();
        if (actor.emote() > 0) emote(actor, pose, buffers, (f.parts.isEmpty() ? f.high : f.tall) * size + 0.35F);
    }

    private static ItemStack ball;
    /** Items lie around in Poke Balls. */
    private static boolean ball(Actor actor, PoseStack pose, MultiBufferSource buffers, int light) {
        if (ball == null) ball = new ItemStack(BuiltInRegistries.ITEM.get(ResourceLocation.fromNamespaceAndPath("cobblemon", "poke_ball")));
        if (ball.isEmpty()) return false;
        pose.pushPose();
        pose.translate(0, 0.28, 0);
        pose.scale(2.2F, 2.2F, 2.2F);
        Minecraft.getInstance().getItemRenderer().renderStatic(ball, ItemDisplayContext.GROUND, light, OverlayTexture.NO_OVERLAY, pose, buffers, actor.level(), actor.getId());
        pose.popPose();
        return true;
    }

    private static void quad(VertexConsumer out, PoseStack.Pose at, Figure.Quad q, int light) {
        float a = q.x0(), b = q.x1(), c = q.y0(), d = q.y1(), e = q.z0(), f = q.z1();
        int rgb = 0xFF000000 | q.rgb();
        float x = q.nx(), y = q.ny(), z = q.nz();
        switch (q.face()) {
            case 's' -> { put(out, at, a, c, f, rgb, light, x, y, z); put(out, at, b, c, f, rgb, light, x, y, z); put(out, at, b, d, f, rgb, light, x, y, z); put(out, at, a, d, f, rgb, light, x, y, z); }
            case 'n' -> { put(out, at, b, c, e, rgb, light, x, y, z); put(out, at, a, c, e, rgb, light, x, y, z); put(out, at, a, d, e, rgb, light, x, y, z); put(out, at, b, d, e, rgb, light, x, y, z); }
            case 'w' -> { put(out, at, a, c, e, rgb, light, x, y, z); put(out, at, a, c, f, rgb, light, x, y, z); put(out, at, a, d, f, rgb, light, x, y, z); put(out, at, a, d, e, rgb, light, x, y, z); }
            case 'e' -> { put(out, at, b, c, f, rgb, light, x, y, z); put(out, at, b, c, e, rgb, light, x, y, z); put(out, at, b, d, e, rgb, light, x, y, z); put(out, at, b, d, f, rgb, light, x, y, z); }
            case 'u' -> { put(out, at, a, d, f, rgb, light, x, y, z); put(out, at, b, d, f, rgb, light, x, y, z); put(out, at, b, d, e, rgb, light, x, y, z); put(out, at, a, d, e, rgb, light, x, y, z); }
            default -> { put(out, at, a, c, e, rgb, light, x, y, z); put(out, at, b, c, e, rgb, light, x, y, z); put(out, at, b, c, f, rgb, light, x, y, z); put(out, at, a, c, f, rgb, light, x, y, z); }
        }
    }
    private static void put(VertexConsumer out, PoseStack.Pose at, float x, float y, float z, int rgb, int light, float nx, float ny, float nz) {
        out.addVertex(at, x, y, z).setColor(rgb).setUv(0.5F, 0.5F).setOverlay(OverlayTexture.NO_OVERLAY).setLight(light).setNormal(at, nx, ny, nz);
    }

    private void emote(Actor actor, PoseStack pose, MultiBufferSource buffers, float y) {
        String sign = actor.emote() == 1 ? "!" : actor.emote() == 2 ? "?" : "\u2764";
        pose.pushPose();
        pose.translate(0, y + 0.5F, 0);
        pose.mulPose(entityRenderDispatcher.cameraOrientation());
        pose.scale(0.07F, -0.07F, 0.07F);
        getFont().drawInBatch(sign, -getFont().width(sign) / 2F, 0, actor.emote() == 3 ? 0xFFE04060 : 0xFFE02020, false, pose.last().pose(), buffers, Font.DisplayMode.NORMAL, 0xC0FFFFFF, LightTexture.FULL_BRIGHT);
        pose.popPose();
    }
}

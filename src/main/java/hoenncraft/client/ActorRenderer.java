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
import net.minecraft.client.gui.Font;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.entity.EntityRenderer;
import net.minecraft.client.renderer.entity.EntityRendererProvider;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.resources.ResourceLocation;

/** Draws the people of Hoenn as little figures made out of the pixels of their own pictures. */
final class ActorRenderer extends EntityRenderer<Actor> {
    private static final ResourceLocation WHITE = ResourceLocation.withDefaultNamespace("textures/misc/white.png");
    private static final float PERSON = 0.095F, THING = 0.125F;
    private static final Map<Integer, Optional<Figure>> FIGURES = new HashMap<>();
    private static World from;

    ActorRenderer(EntityRendererProvider.Context context) { super(context); shadowRadius = 0.5F; }

    @Override public ResourceLocation getTextureLocation(Actor actor) { return WHITE; }

    private static Figure figure(int id) {
        World world = GameFile.world();
        if (world != from) { FIGURES.clear(); from = world; }
        return world == null ? null : FIGURES.computeIfAbsent(id, k -> Optional.ofNullable(Figure.of(world.book, k))).orElse(null);
    }

    @Override public void render(Actor actor, float yaw, float partial, PoseStack pose, MultiBufferSource buffers, int light) {
        if (actor.hidden()) return;
        Figure f = figure(actor.figure());
        if (f == null) return;
        float walked = net.minecraft.util.Mth.lerp(partial, actor.walkedBefore, actor.walked), size = f.thing ? THING : PERSON;
        int stride = (int) Math.floor(walked / 0.55F) & 3;
        boolean walking = actor.walked != actor.walkedBefore;
        List<Figure.Quad> quads = f.poses.get(f.poses.size() < 3 || !walking || (stride & 1) == 0 ? 0 : stride == 1 ? 1 : 2);
        pose.pushPose();
        if (!f.thing) pose.mulPose(Axis.YP.rotationDegrees(switch (actor.direction()) { case 1 -> 180; case 2 -> -90; case 3 -> 90; default -> 0; }));
        pose.scale(size, size, size);
        pose.translate(-f.wide / 2F, 0, -f.wide / 2F);
        VertexConsumer out = buffers.getBuffer(RenderType.entityCutoutNoCull(WHITE));
        PoseStack.Pose at = pose.last();
        for (Figure.Quad q : quads) quad(out, at, q, light);
        pose.popPose();
        if (actor.emote() > 0) emote(actor, pose, buffers, f.high * size + 0.35F);
    }

    private static void quad(VertexConsumer out, PoseStack.Pose at, Figure.Quad q, int light) {
        float a = q.x0(), b = q.x1(), c = q.y0(), d = q.y1(), e = q.z0(), f = q.z1();
        int rgb = 0xFF000000 | q.rgb();
        switch (q.face()) {
            case 's' -> { put(out, at, a, c, f, rgb, light, 0, 0, 1); put(out, at, b, c, f, rgb, light, 0, 0, 1); put(out, at, b, d, f, rgb, light, 0, 0, 1); put(out, at, a, d, f, rgb, light, 0, 0, 1); }
            case 'n' -> { put(out, at, b, c, e, rgb, light, 0, 0, -1); put(out, at, a, c, e, rgb, light, 0, 0, -1); put(out, at, a, d, e, rgb, light, 0, 0, -1); put(out, at, b, d, e, rgb, light, 0, 0, -1); }
            case 'w' -> { put(out, at, a, c, e, rgb, light, -1, 0, 0); put(out, at, a, c, f, rgb, light, -1, 0, 0); put(out, at, a, d, f, rgb, light, -1, 0, 0); put(out, at, a, d, e, rgb, light, -1, 0, 0); }
            case 'e' -> { put(out, at, b, c, f, rgb, light, 1, 0, 0); put(out, at, b, c, e, rgb, light, 1, 0, 0); put(out, at, b, d, e, rgb, light, 1, 0, 0); put(out, at, b, d, f, rgb, light, 1, 0, 0); }
            case 'u' -> { put(out, at, a, d, f, rgb, light, 0, 1, 0); put(out, at, b, d, f, rgb, light, 0, 1, 0); put(out, at, b, d, e, rgb, light, 0, 1, 0); put(out, at, a, d, e, rgb, light, 0, 1, 0); }
            default -> { put(out, at, a, c, e, rgb, light, 0, -1, 0); put(out, at, b, c, e, rgb, light, 0, -1, 0); put(out, at, b, c, f, rgb, light, 0, -1, 0); put(out, at, a, c, f, rgb, light, 0, -1, 0); }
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

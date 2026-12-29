package hoenncraft.client;

import com.cobblemon.mod.common.CobblemonEntities;
import com.cobblemon.mod.common.api.pokemon.PokemonProperties;
import com.cobblemon.mod.common.api.pokemon.PokemonSpecies;
import com.cobblemon.mod.common.client.CobblemonClient;
import com.cobblemon.mod.common.entity.pokemon.PokemonEntity;
import com.cobblemon.mod.common.pokemon.Species;
import com.mojang.blaze3d.vertex.PoseStack;
import hoenncraft.HoennCraft;
import hoenncraft.story.Actor;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.WeakHashMap;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.decoration.ArmorStand;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;

/** The drawing side of Cobblemon: Pokemon that belong to the story, and the camera in battles. */
final class CobblemonLooks implements Looks {
    private static final float TALLEST = 4.5F;
    private final Map<Actor, PokemonEntity> bodies = new WeakHashMap<>();
    private final Map<Actor, Integer> ticked = new WeakHashMap<>();
    private final Set<Integer> failed = new HashSet<>();

    @Override public void hush() {
        if (CobblemonClient.INSTANCE.getCheckedStarterScreen()) return;
        CobblemonClient.INSTANCE.setCheckedStarterScreen(true);
        Minecraft.getInstance().getToasts().clear();
    }

    private long shownAt;
    private final Map<Integer, PokemonEntity> shown = new java.util.HashMap<>();
    @Override public void portrait(int number, net.minecraft.client.gui.GuiGraphics g, int x, int y, float size, float turn) {
        var level = Minecraft.getInstance().level;
        if (level == null || failed.contains(number)) return;
        try {
            PokemonEntity body = shown.get(number);
            if (body == null || body.level() != level) {
                Species species = PokemonSpecies.getByPokedexNumber(number, "cobblemon");
                if (species == null) return;
                body = new PokemonEntity(level, PokemonProperties.Companion.parse(species.getResourceIdentifier() + " level=5").create(), CobblemonEntities.POKEMON);
                body.setNoGravity(true);
                shown.put(number, body);
            }
            if (body.tickCount == 0 || shownAt != level.getGameTime()) {
                shownAt = level.getGameTime();
                if (Minecraft.getInstance().player != null) body.setPos(Minecraft.getInstance().player.position());
                body.tick();
                body.setDeltaMovement(Vec3.ZERO);
            }
            body.setYRot(180);
            body.yRotO = body.yBodyRot = body.yBodyRotO = body.yHeadRot = body.yHeadRotO = 180;
            body.setXRot(0);
            float high = Math.max(0.4F, Math.max(body.getBbHeight(), body.getBbWidth()));
            g.flush();
            net.minecraft.client.gui.screens.inventory.InventoryScreen.renderEntityInInventory(g, x, y, size * 1.15F / high, new org.joml.Vector3f(),
                new org.joml.Quaternionf().rotateZ((float) Math.PI).rotateX(-0.12F).rotateY((float) Math.toRadians(turn)), null, body);
        } catch (RuntimeException | LinkageError e) {
            failed.add(number);
            HoennCraft.LOG.warn("Could not show Pokemon {}", number, e);
        }
    }

    @Override public float draw(int number, Actor actor, float partial, PoseStack pose, MultiBufferSource buffers, int light) {
        if (failed.contains(number)) return 0;
        try {
            PokemonEntity body = bodies.get(actor);
            if (body == null || body.level() != actor.level() || body.getPokemon().getSpecies().getNationalPokedexNumber() != number) {
                Species species = PokemonSpecies.getByPokedexNumber(number, "cobblemon");
                if (species == null) return 0;
                body = new PokemonEntity(actor.level(), PokemonProperties.Companion.parse(species.getResourceIdentifier() + " level=20").create(), CobblemonEntities.POKEMON);
                body.setPos(actor.position());
                body.setNoGravity(true);
                bodies.put(actor, body);
            }
            int now = actor.tickCount;
            if (ticked.getOrDefault(actor, -1) != now) {
                ticked.put(actor, now);
                follow(body, actor);
            }
            float high = Math.max(0.3F, body.getBbHeight()), size = high > TALLEST ? TALLEST / high : 1;
            pose.pushPose();
            pose.scale(size, size, size);
            Minecraft.getInstance().getEntityRenderDispatcher().getRenderer(body).render(body, body.getYRot(), partial, pose, buffers, light);
            pose.popPose();
            return high * size;
        } catch (RuntimeException | LinkageError e) {
            HoennCraft.LOG.warn("Cobblemon could not draw number {}", number, e);
            failed.add(number);
            return 0;
        }
    }
    /** The body is not part of the world, so it has to be told where it is and that time passes. */
    private static void follow(PokemonEntity body, Actor actor) {
        body.tick();
        body.xo = body.xOld = actor.xo;
        body.yo = body.yOld = actor.yo;
        body.zo = body.zOld = actor.zo;
        body.setPos(actor.position());
        body.setDeltaMovement(Vec3.ZERO);
        float yaw = actor.getYRot();
        body.setYRot(yaw);
        body.yRotO = yaw;
        body.yBodyRot = body.yBodyRotO = yaw;
        body.yHeadRot = body.yHeadRotO = yaw;
        float moved = (float) Math.sqrt((actor.getX() - actor.xo) * (actor.getX() - actor.xo) + (actor.getZ() - actor.zo) * (actor.getZ() - actor.zo));
        body.walkAnimation.update(Math.min(1, moved * 4), 0.4F);
    }

    // ---- battles ----

    private ArmorStand camera;
    private Vec3 eye, aim;

    private final Arena arena = new Arena();
    private UUID battleId;

    @Override public boolean watching() { return camera != null; }
    @Override public boolean shows(net.minecraft.world.entity.Entity e) { return camera == null || e instanceof PokemonEntity p && battleId != null && battleId.equals(p.getBattleId()); }
    @Override public void render(net.neoforged.neoforge.client.event.RenderLevelStageEvent event) { if (camera != null) arena.render(event); }
    @Override public float veil() { return arena.veil; }
    @Override public void tick() {
        Minecraft mc = Minecraft.getInstance();
        LocalPlayer me = mc.player;
        arena.veil = Math.max(0, arena.veil - 0.1F);
        if (me == null || mc.level == null) { camera = null; arena.off(); return; }
        var battle = CobblemonClient.INSTANCE.getBattle();
        PokemonEntity mine = null, foe = null;
        java.util.List<PokemonEntity> all = new java.util.ArrayList<>();
        if (battle != null && !battle.getMinimised() && mc.level.dimension() == HoennCraft.HOENN && mc.options.getCameraType().isFirstPerson()) {
            UUID id = battleId = battle.getBattleId();
            for (PokemonEntity e : mc.level.getEntitiesOfClass(PokemonEntity.class, me.getBoundingBox().inflate(40))) {
                if (!id.equals(e.getBattleId())) continue;
                all.add(e);
                if (me.getUUID().equals(e.getOwnerUUID())) { if (mine == null) mine = e; } else if (foe == null) foe = e;
            }
        }
        if (battle == null || mine == null && foe == null && camera == null || battle.getMinimised() || mc.level.dimension() != HoennCraft.HOENN || !mc.options.getCameraType().isFirstPerson()) {
            if (camera != null) { if (mc.getCameraEntity() == camera) mc.setCameraEntity(me); camera = null; eye = aim = null; }
            arena.off();
            return;
        }
        boolean before = arena.on();
        arena.tick(mc.level, all, mine != null && foe != null ? foe.position().subtract(mine.position()) : me.getLookAngle());
        boolean cut = arena.on() && !before;
        // While somebody is switched, the picture stays as it was.
        if (mine != null && foe != null || eye == null) {
            Vec3 near = mine != null ? mine.position() : me.position(), far = foe != null ? foe.position() : near.add(Vec3.directionFromRotation(0, me.getYRot()).scale(4));
            float nearHigh = mine != null ? mine.getBbHeight() : 1.6F, farHigh = foe != null ? foe.getBbHeight() : 1, wide = mine != null ? mine.getBbWidth() : 0.6F;
            Vec3 back = new Vec3(near.x - far.x, 0, near.z - far.z);
            back = back.lengthSqr() < 0.01 ? Vec3.directionFromRotation(0, me.getYRot()).scale(-1) : back.normalize();
            // Behind your own Pokemon and to its right, so that it stands at the lower left and the other at the upper right.
            Vec3 right = new Vec3(back.z, 0, -back.x), chest = near.add(0, Math.max(0.8, nearHigh * 0.8), 0);
            Vec3 want = place(mc, me, chest, chest.add(back.scale(2.2 + wide)).add(right.scale(1.3 + wide * 0.6)).add(0, 0.7 + nearHigh * 0.25, 0));
            if (want.distanceTo(chest) < 1.6) {
                Vec3 other = place(mc, me, chest, chest.add(back.scale(2.2 + wide)).add(right.scale(-1.3 - wide * 0.6)).add(0, 0.7 + nearHigh * 0.25, 0));
                if (other.distanceTo(chest) > want.distanceTo(chest)) want = other;
            }
            Vec3 look = near.add(0, nearHigh * 0.5, 0).lerp(far.add(0, farHigh * 0.55, 0), 0.72);
            eye = cut ? want : eye == null ? me.getEyePosition() : eye.lerp(want, 0.18);
            aim = cut ? look : aim == null ? me.getEyePosition().add(me.getLookAngle().scale(4)) : aim.lerp(look, 0.22);
        }
        boolean fresh = camera == null || cut;
        if (camera == null) camera = new ArmorStand(mc.level, eye.x, eye.y, eye.z);
        Vec3 to = aim.subtract(eye);
        float yaw = (float) (Mth.atan2(to.z, to.x) * Mth.RAD_TO_DEG) - 90, pitch = (float) -(Mth.atan2(to.y, to.horizontalDistance()) * Mth.RAD_TO_DEG);
        float oldYaw = fresh ? yaw : camera.getYRot(), oldPitch = fresh ? pitch : camera.getXRot();
        yaw = oldYaw + Mth.wrapDegrees(yaw - oldYaw);
        double x = camera.getX(), y = camera.getY(), z = camera.getZ();
        camera.setPos(eye.x, eye.y - camera.getEyeHeight(), eye.z);
        camera.xo = camera.xOld = fresh ? camera.getX() : x;
        camera.yo = camera.yOld = fresh ? camera.getY() : y;
        camera.zo = camera.zOld = fresh ? camera.getZ() : z;
        camera.setYRot(yaw);
        camera.setXRot(pitch);
        camera.setYHeadRot(yaw);
        camera.yRotO = camera.yHeadRotO = oldYaw;
        camera.xRotO = oldPitch;
        if (mc.getCameraEntity() != camera) mc.setCameraEntity(camera);
    }
    /** Walls push the camera closer. */
    private Vec3 place(Minecraft mc, LocalPlayer me, Vec3 from, Vec3 to) {
        if (arena.on()) return to;
        HitResult hit = mc.level.clip(new ClipContext(from, to, ClipContext.Block.VISUAL, ClipContext.Fluid.NONE, me));
        return hit.getType() == HitResult.Type.MISS ? to : from.lerp(hit.getLocation(), 0.85);
    }
}

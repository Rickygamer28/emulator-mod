package hoenncraft.story;

import java.util.UUID;
import net.minecraft.network.syncher.EntityDataAccessor;
import net.minecraft.network.syncher.EntityDataSerializers;
import net.minecraft.network.syncher.SynchedEntityData;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;

/** Somebody or something from the game standing in the world. Everyone sees their own, because everyone has their own story. */
public final class Actor extends Mob {
    private static final EntityDataAccessor<Integer> FIGURE = SynchedEntityData.defineId(Actor.class, EntityDataSerializers.INT);
    private static final EntityDataAccessor<Integer> DIRECTION = SynchedEntityData.defineId(Actor.class, EntityDataSerializers.INT);
    private static final EntityDataAccessor<Integer> EMOTE = SynchedEntityData.defineId(Actor.class, EntityDataSerializers.INT);
    private static final EntityDataAccessor<Boolean> HIDDEN = SynchedEntityData.defineId(Actor.class, EntityDataSerializers.BOOLEAN);

    UUID owner;
    /** The map they belong to and their number there. */
    int map, person;
    /** How far they have walked, for the steps; only on the client. */
    public float walked, walkedBefore;

    public Actor(EntityType<? extends Actor> type, Level level) {
        super(type, level);
        setNoAi(true);
        setNoGravity(true);
        setSilent(true);
        setInvulnerable(true);
        noPhysics = true;
    }

    @Override protected void defineSynchedData(SynchedEntityData.Builder data) {
        super.defineSynchedData(data);
        data.define(FIGURE, 0).define(DIRECTION, 0).define(EMOTE, 0).define(HIDDEN, false);
    }
    public int figure() { return entityData.get(FIGURE); }
    /** 0 down (south), 1 up, 2 left, 3 right. */
    public int direction() { return entityData.get(DIRECTION); }
    /** 1 surprise, 2 a question, 3 a heart. */
    public int emote() { return entityData.get(EMOTE); }
    public boolean hidden() { return entityData.get(HIDDEN); }
    void figure(int id) { entityData.set(FIGURE, id); }
    void direction(int d) {
        entityData.set(DIRECTION, d);
        float yaw = Adventure.yaw(d);
        setYRot(yaw);
        setYHeadRot(yaw);
        yBodyRot = yaw;
    }
    void emote(int e) { entityData.set(EMOTE, e); }
    void hidden(boolean h) { entityData.set(HIDDEN, h); }

    @Override public void tick() {
        super.tick();
        if (level().isClientSide) {
            walkedBefore = walked;
            walked += (float) Math.sqrt((getX() - xo) * (getX() - xo) + (getZ() - zo) * (getZ() - zo));
        } else if (owner == null || Adventure.isStray(this)) discard();
    }

    @Override public InteractionResult mobInteract(Player player, InteractionHand hand) {
        if (hand != InteractionHand.MAIN_HAND) return InteractionResult.PASS;
        if (player instanceof ServerPlayer p && p.getUUID().equals(owner)) Adventure.of(p).talk(map, person);
        return InteractionResult.sidedSuccess(level().isClientSide);
    }

    @Override public boolean broadcastToPlayer(ServerPlayer player) { return player.getUUID().equals(owner); }
    /** Only the player who sees them is held up by them, so only that player's own game stops them. */
    @Override public boolean canBeCollidedWith() { return level().isClientSide && !hidden(); }
    @Override public boolean isPickable() { return !hidden(); }
    @Override public boolean isPushable() { return false; }
    @Override protected void pushEntities() { }
    @Override public boolean hurt(DamageSource source, float amount) { return false; }
    @Override public boolean isAttackable() { return false; }
    @Override public boolean skipAttackInteraction(Entity by) { return true; }
    @Override public boolean shouldBeSaved() { return false; }
    @Override public boolean removeWhenFarAway(double distance) { return false; }
    @Override public void checkDespawn() { }
    @Override public boolean canBeLeashed() { return false; }
}

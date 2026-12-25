package hoenncraft;

import com.mojang.logging.LogUtils;
import com.mojang.serialization.MapCodec;
import hoenncraft.core.Art;
import hoenncraft.core.World;
import java.io.IOException;
import java.nio.file.Files;
import net.minecraft.commands.Commands;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.Mth;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.ai.attributes.AttributeInstance;
import net.minecraft.world.entity.ai.attributes.AttributeModifier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.chunk.ChunkGenerator;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.common.Mod;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.RegisterCommandsEvent;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.entity.player.PlayerInteractEvent;
import net.neoforged.neoforge.event.tick.PlayerTickEvent;
import net.neoforged.neoforge.registries.DeferredRegister;
import org.slf4j.Logger;

@Mod(HoennCraft.ID)
public final class HoennCraft {
    public static final String ID = "hoenncraft";
    public static final Logger LOG = LogUtils.getLogger();
    public static final ResourceKey<Level> HOENN =
        ResourceKey.create(Registries.DIMENSION, ResourceLocation.fromNamespaceAndPath(ID, "hoenn"));

    private static final DeferredRegister<MapCodec<? extends ChunkGenerator>> GENERATORS =
        DeferredRegister.create(Registries.CHUNK_GENERATOR, ID);

    private static final DeferredRegister.Blocks BLOCKS = DeferredRegister.createBlocks(ID);
    private static final ResourceLocation STEP = ResourceLocation.fromNamespaceAndPath(ID, "hoenn_stairs");

    // Names of the notes kept on each player.
    private static final String HOME = "hoenncraft_home", LAST_WARP = "hoenncraft_last_warp", WAITING = "hoenncraft_waiting";

    public HoennCraft(IEventBus modBus) {
        GENERATORS.register("hoenn", () -> HoennGenerator.CODEC);
        GENERATORS.register(modBus);
        for (Art.Family family : Art.Family.values())
            for (int i = 0; i < family.blocks; i++) BLOCKS.register(family.id(i), () -> new TileBlock(family));
        BLOCKS.register(modBus);
        NeoForge.EVENT_BUS.addListener(HoennCraft::commands);
        NeoForge.EVENT_BUS.addListener(HoennCraft::tick);
        NeoForge.EVENT_BUS.addListener(HoennCraft::login);
        NeoForge.EVENT_BUS.addListener(HoennCraft::read);
        try {
            Files.createDirectories(GameFile.folder());
        } catch (IOException e) {
            LOG.warn("Could not create {}", GameFile.folder(), e);
        }
    }

    private static void commands(RegisterCommandsEvent event) {
        event.getDispatcher().register(Commands.literal("hoenn")
            .executes(c -> enter(c.getSource().getPlayerOrException()))
            .then(Commands.literal("leave").executes(c -> leave(c.getSource().getPlayerOrException()))));
    }

    private static int enter(ServerPlayer player) {
        World world = GameFile.world();
        ServerLevel hoenn = player.server.getLevel(HOENN);
        if (world == null || hoenn == null) {
            player.sendSystemMessage(Component.literal(world == null ? GameFile.problem() : "The Hoenn dimension did not load."));
            return 0;
        }
        if (player.level().dimension() != HOENN) {
            CompoundTag home = new CompoundTag();
            home.putString("dimension", player.level().dimension().location().toString());
            home.putDouble("x", player.getX());
            home.putDouble("y", player.getY());
            home.putDouble("z", player.getZ());
            player.getPersistentData().put(HOME, home);
        }
        send(player, hoenn, world.start());
        player.sendSystemMessage(Component.literal("Welcome to Hoenn! Use /hoenn leave to go back."));
        return 1;
    }

    private static int leave(ServerPlayer player) {
        if (player.level().dimension() != HOENN) return 0;
        CompoundTag data = player.getPersistentData();
        if (data.contains(HOME)) {
            CompoundTag home = data.getCompound(HOME);
            ServerLevel level = player.server.getLevel(
                ResourceKey.create(Registries.DIMENSION, ResourceLocation.parse(home.getString("dimension"))));
            if (level != null) {
                player.teleportTo(level, home.getDouble("x"), home.getDouble("y"), home.getDouble("z"), player.getYRot(), player.getXRot());
                return 1;
            }
        }
        ServerLevel overworld = player.server.overworld();
        BlockPos spawn = overworld.getSharedSpawnPos();
        player.teleportTo(overworld, spawn.getX() + 0.5, spawn.getY() + 1, spawn.getZ() + 0.5, player.getYRot(), player.getXRot());
        return 1;
    }

    private static void send(ServerPlayer player, ServerLevel level, World.Spot spot) {
        player.fallDistance = 0;
        // Build the place first, so there is a floor to arrive on.
        level.getChunk((int) Math.floor(spot.x()) >> 4, (int) Math.floor(spot.z()) >> 4);
        player.teleportTo(level, spot.x(), spot.y(), spot.z(), player.getYRot(), player.getXRot());
        // Do not use a door again until the player has stepped off the one they arrived on.
        player.getPersistentData().putBoolean(WAITING, true);
    }

    /** Doors, ladders and exit mats. */
    private static void tick(PlayerTickEvent.Post event) {
        if (!(event.getEntity() instanceof ServerPlayer player)) return;
        boolean here = player.level().dimension() == HOENN;
        // Stairs in the game are one tile long, so let people walk up a whole block there.
        AttributeInstance step = player.getAttribute(Attributes.STEP_HEIGHT);
        if (step != null && here != step.hasModifier(STEP)) {
            if (here) step.addTransientModifier(new AttributeModifier(STEP, 0.5, AttributeModifier.Operation.ADD_VALUE));
            else step.removeModifier(STEP);
        }
        if (!here) return;
        World world = GameFile.world();
        if (world == null || player.isSpectator()) return;
        CompoundTag data = player.getPersistentData();
        ServerLevel level = player.serverLevel();
        if (player.getY() < World.FLOOR - 8) {
            send(player, level, world.start());
            return;
        }
        int x = player.getBlockX(), z = player.getBlockZ();
        // Pushing against a door: the game's doors open when you walk north into them.
        boolean north = Math.abs(Mth.wrapDegrees(player.getYRot() - 180)) < 60;
        if (north && player.getZ() - z < 0.32 && world.isTouchDoor(x, z - 1)) z--;
        if (!world.isWarp(x, z) || player.getY() > World.GROUND + 30) {
            data.remove(WAITING);
            return;
        }
        if (data.getBoolean(WAITING)) return;

        World.Spot to = world.destination(x, z);
        if (to == null) {
            to = data.contains(LAST_WARP) ? world.comeBack(data.getIntArray(LAST_WARP)[0], data.getIntArray(LAST_WARP)[1]) : world.start();
        }
        data.putIntArray(LAST_WARP, new int[] {x, z});
        send(player, level, to);
    }

    /** Right-clicking a sign (or anything else with text) reads it out in chat. */
    private static void read(PlayerInteractEvent.RightClickBlock event) {
        if (event.getLevel().dimension() != HOENN) return;
        if (event.getLevel().isClientSide() || event.getHand() != InteractionHand.MAIN_HAND) return;
        World world = GameFile.world();
        String text = world == null ? null : world.text(event.getPos().getX(), event.getPos().getZ());
        if (text != null) event.getEntity().sendSystemMessage(Component.literal(text));
    }

    private static void login(PlayerEvent.PlayerLoggedInEvent event) {
        if (event.getEntity() instanceof ServerPlayer player && player.level().dimension() == HOENN && GameFile.world() == null) {
            player.sendSystemMessage(Component.literal(GameFile.problem()));
            leave(player);
        }
    }
}

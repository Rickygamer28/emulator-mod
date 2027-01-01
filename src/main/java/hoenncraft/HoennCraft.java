package hoenncraft;

import com.mojang.logging.LogUtils;
import com.mojang.serialization.MapCodec;
import hoenncraft.core.Art;
import hoenncraft.core.World;
import hoenncraft.story.Actor;
import hoenncraft.story.Adventure;
import hoenncraft.story.Net;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.function.Supplier;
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
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.MobCategory;
import net.minecraft.world.entity.ai.attributes.AttributeInstance;
import net.minecraft.world.entity.ai.attributes.AttributeModifier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.chunk.ChunkGenerator;
import net.minecraft.world.level.storage.LevelResource;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.common.Mod;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.RegisterCommandsEvent;
import net.neoforged.neoforge.event.entity.EntityAttributeCreationEvent;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.entity.player.PlayerInteractEvent;
import net.neoforged.neoforge.event.server.ServerAboutToStartEvent;
import net.neoforged.neoforge.event.server.ServerStoppedEvent;
import net.neoforged.neoforge.event.tick.PlayerTickEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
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
    private static final DeferredRegister<EntityType<?>> ENTITIES = DeferredRegister.create(Registries.ENTITY_TYPE, ID);
    public static final Supplier<EntityType<Actor>> ACTOR = ENTITIES.register("actor",
        () -> EntityType.Builder.of(Actor::new, MobCategory.MISC).sized(1.7F, 2.2F).clientTrackingRange(6).updateInterval(1).build("actor"));
    private static final ResourceLocation STEP = ResourceLocation.fromNamespaceAndPath(ID, "hoenn_stairs");

    private static final ResourceLocation PACE = ResourceLocation.fromNamespaceAndPath(ID, "hoenn_pace");
    /** Goes up whenever Hoenn is laid out differently, so that worlds made by older versions get rebuilt. */
    private static final int LAYOUT = 25;
    /** The first layout in which every map already lay where it lies now; from there on nobody has to be moved. */
    private static final int SAME_PLACES = 12;

    // Names of the notes kept on each player.
    private static final String HOME = "hoenncraft_home", LAST_WARP = "hoenncraft_last_warp", WAITING = "hoenncraft_waiting", LAID_OUT = "hoenncraft_layout", DIED = "hoenncraft_died";

    public HoennCraft(IEventBus modBus) {
        GENERATORS.register("hoenn", () -> HoennGenerator.CODEC);
        GENERATORS.register(modBus);
        for (Art.Family family : Art.Family.values())
            for (int i = 0; i < family.blocks; i++) BLOCKS.register(family.id(i), () -> new TileBlock(family));
        BLOCKS.register("ledge", LedgeBlock::new);
        BLOCKS.register("edge", EdgeBlock::new);
        BLOCKS.register("deck", DeckBlock::new);
        BLOCKS.register("slope", SlopeBlock::new);
        BLOCKS.register(modBus);
        ENTITIES.register(modBus);
        modBus.addListener(Net::register);
        modBus.addListener((EntityAttributeCreationEvent e) -> e.put(ACTOR.get(), Mob.createMobAttributes().build()));
        NeoForge.EVENT_BUS.addListener((PlayerEvent.PlayerLoggedOutEvent e) -> { if (e.getEntity() instanceof ServerPlayer p) Adventure.forget(p); });
        NeoForge.EVENT_BUS.addListener((ServerAboutToStartEvent e) -> Adventure.starting());
        NeoForge.EVENT_BUS.addListener((net.neoforged.neoforge.event.server.ServerStartedEvent e) -> PokemonWorld.started(e.getServer()));
        NeoForge.EVENT_BUS.addListener((ServerStoppedEvent e) -> Adventure.clear());
        NeoForge.EVENT_BUS.addListener(HoennCraft::reborn);
        NeoForge.EVENT_BUS.addListener((ServerTickEvent.Post e) -> { Adventure.serverTick(); if (e.getServer().getTickCount() % 100 == 0 && !e.getServer().getPlayerList().getPlayers().isEmpty()) Adventure.compare(e.getServer()); });
        NeoForge.EVENT_BUS.addListener((net.neoforged.neoforge.event.entity.EntityJoinLevelEvent e) -> { if (e.loadedFromDisk() && e.getLevel().dimension() == HOENN && Adventure.stray(e.getEntity())) e.setCanceled(true); });
        Guard.register(NeoForge.EVENT_BUS);
        NeoForge.EVENT_BUS.addListener(HoennCraft::commands);
        NeoForge.EVENT_BUS.addListener(HoennCraft::tick);
        NeoForge.EVENT_BUS.addListener(HoennCraft::login);
        NeoForge.EVENT_BUS.addListener(HoennCraft::read);
        NeoForge.EVENT_BUS.addListener(HoennCraft::refresh);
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

    static int enter(ServerPlayer player) {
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

    public static void send(ServerPlayer player, ServerLevel level, World.Spot spot) {
        player.fallDistance = 0;
        // Build the place first, so there is a floor to arrive on.
        level.getChunk((int) Math.floor(spot.x()) >> 4, (int) Math.floor(spot.z()) >> 4);
        player.teleportTo(level, spot.x(), spot.y(), spot.z(), player.getYRot(), player.getXRot());
        // Do not use a door again until the player has stepped off the one they arrived on.
        player.getPersistentData().putBoolean(WAITING, true);
        player.getPersistentData().putInt(LAID_OUT, LAYOUT);
    }

    /** Whoever dies in Hoenn wakes up there as well, and keeps the notes about where they came from. */
    private static void reborn(PlayerEvent.Clone event) {
        if (!event.isWasDeath() || event.getOriginal().level().dimension() != HOENN) return;
        CompoundTag from = event.getOriginal().getPersistentData(), to = event.getEntity().getPersistentData();
        for (String note : new String[] {HOME, LAID_OUT}) if (from.contains(note)) to.put(note, from.get(note).copy());
        to.putBoolean(DIED, true);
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
        // Tiles are two blocks wide, so walk a bit faster to keep the game's pace.
        AttributeInstance speed = player.getAttribute(Attributes.MOVEMENT_SPEED);
        if (speed != null && here != speed.hasModifier(PACE)) {
            if (here) speed.addTransientModifier(new AttributeModifier(PACE, 0.4, AttributeModifier.Operation.ADD_MULTIPLIED_BASE));
            else speed.removeModifier(PACE);
        }
        if (!here && PokemonWorld.arrive(player)) return;
        World world = GameFile.world();
        if (world == null || player.isSpectator()) return;
        if (!here) {
            Adventure a = Adventure.of(player);
            ServerLevel hoenn = player.server.getLevel(HOENN);
            a.outside();
            if (player.getPersistentData().getBoolean(DIED) && hoenn != null && player.isAlive() && player.tickCount > 2) {
                player.getPersistentData().remove(DIED);
                send(player, hoenn, a.refuge());
            }
            return;
        }
        Adventure adventure = Adventure.of(player);
        adventure.tick();
        if (player.tickCount % 10 == 0 && adventure.settled()) PokemonWorld.begin(player, adventure);
        CompoundTag data = player.getPersistentData();
        ServerLevel level = player.serverLevel();
        if (player.getY() < World.FLOOR - 8) {
            send(player, level, world.start());
            return;
        }
        if (adventure.held()) { data.putBoolean(WAITING, true); return; } // scripts lead the way
        int x = player.getBlockX(), z = player.getBlockZ();
        // Pushing against a door: the game's doors open when you walk north into them.
        boolean north = Math.abs(Mth.wrapDegrees(player.getYRot() - 180)) < 60;
        if (north && player.getZ() - z < 0.32 && world.isTouchDoor(x, z - 1)) z--;
        if (!adventure.doorAt(x, z) || player.getY() > World.GROUND + 30) {
            data.remove(WAITING);
            return;
        }
        if (data.getBoolean(WAITING)) return;

        World.Spot to = world.destination(x, z);
        if (to == null) to = adventure.door();
        if (to == null) {
            to = data.contains(LAST_WARP) ? world.comeBack(data.getIntArray(LAST_WARP)[0], data.getIntArray(LAST_WARP)[1]) : world.start();
        }
        data.putIntArray(LAST_WARP, new int[] {x, z});
        adventure.arrived();
        send(player, level, to);
    }

    /** Right-clicking a sign (or anything else with text) reads it out in chat. */
    private static void read(PlayerInteractEvent.RightClickBlock event) {
        if (event.getLevel().dimension() != HOENN) return;
        if (event.getLevel().isClientSide() || event.getHand() != InteractionHand.MAIN_HAND) return;
        World world = GameFile.world();
        if (world != null && event.getEntity() instanceof ServerPlayer p && Adventure.of(p).use(event.getPos())) return;
        String text = world == null ? null : world.text(event.getPos().getX(), event.getPos().getZ());
        if (text != null) event.getEntity().sendSystemMessage(Component.literal(text));
    }

    /** Puts an outdated Hoenn aside before the world opens, so the new version can build it again. Nothing is deleted. */
    private static void refresh(ServerAboutToStartEvent event) {
        Path hoenn = event.getServer().getWorldPath(LevelResource.ROOT).resolve("dimensions").resolve(ID).resolve("hoenn");
        Path note = hoenn.resolve("layout.txt");
        try {
            if (Files.exists(note) && Files.readString(note).trim().equals(String.valueOf(LAYOUT))) return;
            if (Files.exists(hoenn)) {
                Path old = hoenn.resolveSibling("hoenn_old_" + System.currentTimeMillis());
                Files.move(hoenn, old);
                LOG.info("Hoenn was made by another version; rebuilding it. The old one is kept in {}", old);
            }
            Files.createDirectories(hoenn);
            Files.writeString(note, String.valueOf(LAYOUT));
        } catch (IOException e) {
            LOG.error("Could not rebuild Hoenn", e);
        }
    }

    private static void login(PlayerEvent.PlayerLoggedInEvent event) {
        if (!(event.getEntity() instanceof ServerPlayer player) || player.level().dimension() != HOENN) return;
        World world = GameFile.world();
        if (world == null) {
            player.sendSystemMessage(Component.literal(GameFile.problem()));
            leave(player);
        } else if (player.getPersistentData().getInt(LAID_OUT) >= SAME_PLACES) {
            // The same spot, but the ground there may be higher or lower than it was.
            if (player.getPersistentData().getInt(LAID_OUT) < LAYOUT) {
                World.Cell cell = world.cell(player.getBlockX(), player.getBlockZ());
                boolean safe = cell != null && (cell.map().walkable(cell.x(), cell.z()) || cell.map().isOpenWater(cell.x(), cell.z()));
                send(player, player.serverLevel(), safe ? world.spot(cell.map(), cell.x(), cell.z()) : world.start());
            }
        } else {
            send(player, player.serverLevel(), world.start());
            player.sendSystemMessage(Component.literal("Hoenn was rebuilt by the new version, so you are back in Littleroot."));
        }
    }
}

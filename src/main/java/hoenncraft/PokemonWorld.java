package hoenncraft;

import hoenncraft.core.World;
import hoenncraft.story.Adventure;
import java.util.LinkedHashSet;
import java.util.Set;
import java.util.UUID;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.StringTag;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.levelgen.presets.WorldPreset;
import net.minecraft.world.level.saveddata.SavedData;

/** The "Pokemon" world type: everybody starts in Hoenn, with the game and the save that were chosen when the world was made. */
public final class PokemonWorld extends SavedData {
    public static final ResourceKey<WorldPreset> TYPE = ResourceKey.create(Registries.WORLD_PRESET, ResourceLocation.fromNamespaceAndPath(HoennCraft.ID, "pokemon"));
    public static final String BOY = "boy", GIRL = "girl", LOOK = "look", SAVE = "save:";

    /** @param start one of the words above; "save:" is followed by the name of the file */
    public record Choice(String game, String start) { }
    /** Set by the menu right before the world is made. */
    public static volatile Choice chosen;

    private boolean pokemon;
    private String game = "", start = "";
    private final Set<UUID> met = new LinkedHashSet<>();

    private static PokemonWorld of(MinecraftServer server) {
        return server.overworld().getDataStorage().computeIfAbsent(new SavedData.Factory<>(PokemonWorld::new, PokemonWorld::read), "hoenncraft_world");
    }
    private static PokemonWorld read(CompoundTag tag, HolderLookup.Provider registries) {
        PokemonWorld w = new PokemonWorld();
        w.pokemon = tag.getBoolean("pokemon");
        w.game = tag.getString("game");
        w.start = tag.getString("start");
        for (var id : tag.getList("met", 8)) w.met.add(UUID.fromString(id.getAsString()));
        return w;
    }
    @Override public CompoundTag save(CompoundTag tag, HolderLookup.Provider registries) {
        tag.putBoolean("pokemon", pokemon);
        tag.putString("game", game);
        tag.putString("start", start);
        ListTag all = new ListTag();
        met.forEach(id -> all.add(StringTag.valueOf(id.toString())));
        tag.put("met", all);
        return tag;
    }

    /** The world is open, and nobody is in it yet. */
    static void started(MinecraftServer server) {
        PokemonWorld w = of(server);
        Choice c = chosen;
        chosen = null;
        if (c != null && server.overworld().getGameTime() == 0) {
            w.pokemon = true;
            w.game = c.game();
            w.start = c.start();
            w.setDirty();
            HoennCraft.LOG.info("A new Pokemon world with {}, starting as {}", c.game(), c.start());
        }
        if (!w.game.isEmpty()) GameFile.choose(w.game);
    }

    /** Takes somebody who is here for the first time straight to Hoenn. @return true when that just happened */
    static boolean arrive(ServerPlayer player) {
        PokemonWorld w = of(player.server);
        if (!w.pokemon || w.met.contains(player.getUUID()) || player.tickCount < 5) return false;
        World world = GameFile.world();
        ServerLevel hoenn = player.server.getLevel(HoennCraft.HOENN);
        if (world == null || hoenn == null) {
            if (player.tickCount % 400 == 5) player.sendSystemMessage(Component.literal(GameFile.problem()));
            return false;
        }
        w.met.add(player.getUUID());
        w.setDirty();
        HoennCraft.enter(player);
        return true;
    }
    /** Starts the adventure that was chosen in the menu, for the player who made the world. */
    static void begin(ServerPlayer player, Adventure adventure) {
        if (player.isChangingDimension()) return;
        PokemonWorld w = of(player.server);
        if (w.start.isEmpty() || w.met.isEmpty() || !w.met.iterator().next().equals(player.getUUID())) return;
        String start = w.start;
        w.start = "";
        w.setDirty();
        adventure.begin(start);
    }
}

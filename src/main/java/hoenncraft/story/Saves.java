package hoenncraft.story;

import hoenncraft.core.Story;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.level.saveddata.SavedData;

/** Everybody's progress, kept with the world. */
final class Saves extends SavedData {
    private final Map<UUID, String> stories = new HashMap<>();

    static Saves of(MinecraftServer server) {
        return server.overworld().getDataStorage().computeIfAbsent(new SavedData.Factory<>(Saves::new, Saves::read), "hoenncraft_stories");
    }
    private static Saves read(CompoundTag tag, HolderLookup.Provider registries) {
        Saves s = new Saves();
        for (String id : tag.getAllKeys()) s.stories.put(UUID.fromString(id), tag.getString(id));
        return s;
    }
    @Override public CompoundTag save(CompoundTag tag, HolderLookup.Provider registries) {
        stories.forEach((id, text) -> tag.putString(id.toString(), text));
        return tag;
    }
    Story load(UUID player) { String s = stories.get(player); return s == null ? new Story() : Story.load(s); }
    void store(UUID player, Story story) {
        String now = story.save();
        if (!now.equals(stories.put(player, now))) setDirty();
    }
}

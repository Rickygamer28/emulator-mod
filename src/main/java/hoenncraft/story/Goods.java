package hoenncraft.story;

import hoenncraft.core.Book;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

/** Finds the Cobblemon or Minecraft item for each of the game's items. */
final class Goods {
    private static final Map<String, String> OTHER_NAMES = Map.ofEntries(
        Map.entry("parlyzheal", "paralyzeheal"), Map.entry("xdefend", "xdefence"), Map.entry("xspecial", "xspecialattack"), Map.entry("elixer", "elixir"), Map.entry("maxelixer", "maxelixir"),
        Map.entry("blackglasses", "blackglasses"), Map.entry("charcoal", "charcoalstick"), Map.entry("upgrade", "upgrade"), Map.entry("freshwater", "potion"), Map.entry("sodapop", "superpotion"),
        Map.entry("lemonade", "superpotion"), Map.entry("moomoomilk", "moomoomilk"), Map.entry("energypowder", "superpotion"), Map.entry("twistedspoon", "twistedspoon"),
        Map.entry("escaperope", "minecraft:lead"), Map.entry("tinymushroom", "minecraft:brown_mushroom"), Map.entry("bigmushroom", "minecraft:red_mushroom"), Map.entry("nugget", "minecraft:gold_ingot"),
        Map.entry("pearl", "minecraft:ender_pearl"), Map.entry("bigpearl", "minecraft:nautilus_shell"), Map.entry("stardust", "minecraft:glowstone_dust"), Map.entry("starpiece", "minecraft:nether_star"));
    private static Map<String, Item> known;

    private static String plain(String name) { return name.toLowerCase(Locale.ROOT).replace('é', 'e').replaceAll("[^a-z0-9]", ""); }

    private static Map<String, Item> known() {
        if (known != null) return known;
        Map<String, Item> all = new HashMap<>();
        for (Item item : BuiltInRegistries.ITEM) {
            ResourceLocation id = BuiltInRegistries.ITEM.getKey(item);
            if (id.getNamespace().equals("cobblemon")) all.put(plain(id.getPath()), item);
        }
        return known = all;
    }

    /** The item in the world, or null when it belongs in the story's own bag. */
    static Item find(Book.Item it) {
        if (it.id() == 0 || it.pocket() == 3 || it.pocket() == 5) return null; // TMs and key items
        String name = plain(it.name()), other = OTHER_NAMES.getOrDefault(name, name);
        if (other.startsWith("minecraft:")) {
            Item item = BuiltInRegistries.ITEM.get(ResourceLocation.parse(other));
            return item == Items.AIR ? null : item;
        }
        return known().get(other);
    }

    /** What to draw for it in a menu. */
    static String picture(Book.Item it) {
        Item item = find(it);
        if (item != null) return BuiltInRegistries.ITEM.getKey(item).toString();
        return it.pocket() == 3 ? "minecraft:music_disc_wait" : it.pocket() == 5 ? "minecraft:bundle" : "minecraft:paper";
    }

    static boolean give(ServerPlayer player, Book.Item it, int count) {
        Item item = find(it);
        if (item == null) return false;
        for (int left = count; left > 0; ) {
            ItemStack stack = new ItemStack(item, Math.min(left, item.getDefaultMaxStackSize()));
            left -= stack.getCount();
            if (!player.getInventory().add(stack)) player.drop(stack, false);
        }
        return true;
    }
    static int count(ServerPlayer player, Book.Item it) {
        Item item = find(it);
        return item == null ? 0 : player.getInventory().countItem(item);
    }
    static boolean take(ServerPlayer player, Book.Item it, int count) {
        Item item = find(it);
        if (item == null || count(player, it) < count) return false;
        for (int slot = 0; slot < player.getInventory().getContainerSize() && count > 0; slot++) {
            ItemStack stack = player.getInventory().getItem(slot);
            if (!stack.is(item)) continue;
            int n = Math.min(count, stack.getCount());
            stack.shrink(n);
            count -= n;
        }
        return true;
    }
}

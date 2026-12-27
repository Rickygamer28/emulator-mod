package hoenncraft.story;

import hoenncraft.HoennCraft;
import hoenncraft.core.Book;
import java.util.function.IntConsumer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.ItemStack;
import net.neoforged.fml.ModList;

/** Pokemon themselves come from Cobblemon. This is everything the story asks of it. Pokemon go by national number. */
interface Mons {
    /** Null when Cobblemon is not installed. */
    Mons HERE = find();

    private static Mons find() {
        if (!ModList.get().isLoaded("cobblemon")) return null;
        try {
            // By name, so that nothing of Cobblemon is touched without it.
            return (Mons) Class.forName("hoenncraft.story.CobblemonMons").getDeclaredConstructor().newInstance();
        } catch (ReflectiveOperationException | LinkageError e) {
            HoennCraft.LOG.error("This version of Cobblemon does not fit HoennCraft", e);
            return null;
        }
    }

    /** Pokemon that were caught or given, not counting empty places. */
    int size(ServerPlayer player);
    boolean exists(int number);
    int able(ServerPlayer player);
    int number(ServerPlayer player, int slot);
    String name(ServerPlayer player, int slot);
    void rename(ServerPlayer player, int slot, String name);
    void heal(ServerPlayer player);
    boolean give(ServerPlayer player, int number, int level, ItemStack held, String nickname);
    void remove(ServerPlayer player, int slot);
    /** Where a Pokemon in the party knows this move, or 6. */
    int knows(ServerPlayer player, int move);
    boolean teach(ServerPlayer player, int slot, int move);
    void openStorage(ServerPlayer player);
    /** Professor Birch hands out the first Pokemon, so Cobblemon need not offer one. */
    void noStarter(ServerPlayer player);

    /** Ends with 1 won, 2 lost, 4 ran, 7 caught. @return false when the battle could not start */
    boolean fight(ServerPlayer player, Book book, Book.Trainer trainer, LivingEntity body, IntConsumer end);
    boolean fightWild(ServerPlayer player, int number, int level, IntConsumer end);
    boolean fighting(ServerPlayer player);
    Entity spawn(ServerLevel level, double x, double y, double z, int number, int strength);
    /** Called every tick, to notice battles that ended in an unusual way. */
    void tick();
}

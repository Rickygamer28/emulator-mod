package hoenncraft;

import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.BucketItem;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.LevelAccessor;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.common.util.TriState;
import net.neoforged.neoforge.event.entity.EntityMobGriefingEvent;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.entity.player.PlayerInteractEvent;
import net.neoforged.neoforge.event.level.BlockEvent;
import net.neoforged.neoforge.event.level.ExplosionEvent;

/** Hoenn stays the way it is: nobody can break it or build in it, except in creative mode. */
final class Guard {
    private Guard() { }

    static void register(IEventBus bus) {
        bus.addListener((BlockEvent.BreakEvent e) -> { if (keeps(e.getPlayer())) e.setCanceled(true); });
        bus.addListener((BlockEvent.EntityPlaceEvent e) -> { if (e.getEntity() instanceof Player p ? keeps(p) : in(e.getLevel())) e.setCanceled(true); });
        // Without this the cracks would still show, and thin things such as grass would be gone for a moment.
        bus.addListener((PlayerInteractEvent.LeftClickBlock e) -> { if (keeps(e.getEntity())) e.setCanceled(true); });
        bus.addListener((PlayerEvent.BreakSpeed e) -> { if (keeps(e.getEntity())) e.setCanceled(true); });
        // Signs and machines still work; only what is held in the hand is not used on them.
        bus.addListener((PlayerInteractEvent.RightClickBlock e) -> { if (keeps(e.getEntity())) e.setUseItem(TriState.FALSE); });
        bus.addListener((PlayerInteractEvent.RightClickItem e) -> {
            if (!keeps(e.getEntity()) || !(e.getItemStack().getItem() instanceof BucketItem)) return;
            e.setCancellationResult(InteractionResult.FAIL);
            e.setCanceled(true);
        });
        bus.addListener((ExplosionEvent.Detonate e) -> { if (in(e.getLevel())) e.getAffectedBlocks().clear(); });
        bus.addListener((EntityMobGriefingEvent e) -> { if (in(e.getEntity().level())) e.setCanGrief(false); });
    }

    private static boolean in(LevelAccessor level) { return level instanceof Level l && l.dimension() == HoennCraft.HOENN; }
    private static boolean keeps(Player player) { return player != null && !player.isCreative() && in(player.level()); }
}

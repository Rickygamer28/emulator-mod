package hoenncraft.client;

import com.mojang.blaze3d.vertex.PoseStack;
import hoenncraft.HoennCraft;
import hoenncraft.story.Actor;
import java.util.HashMap;
import java.util.Map;
import net.minecraft.client.renderer.MultiBufferSource;
import net.neoforged.fml.ModList;

/** Pokemon look the way Cobblemon draws them, when it is there. */
interface Looks {
    Looks HERE = find();

    private static Looks find() {
        if (!ModList.get().isLoaded("cobblemon")) return null;
        try {
            return (Looks) Class.forName("hoenncraft.client.CobblemonLooks").getDeclaredConstructor().newInstance();
        } catch (ReflectiveOperationException | LinkageError e) {
            HoennCraft.LOG.error("This version of Cobblemon does not fit HoennCraft", e);
            return null;
        }
    }

    /** The game's numbers for its pictures of Pokemon, and their national numbers. */
    Map<Integer, Integer> POKEMON = pokemon(95, 288, 96, 288, 98, 263, 208, 263, 41, 384, 207, 384, 187, 380, 188, 381, 197, 382, 205, 382, 221, 382, 198, 383, 206, 383, 222, 383,
        200, 377, 201, 378, 202, 379, 203, 300, 204, 352, 209, 25, 210, 184, 211, 278, 214, 298, 220, 261, 225, 281, 226, 356, 228, 185, 229, 151, 232, 386, 237, 249, 238, 250);
    int BALL = 59;

    private static Map<Integer, Integer> pokemon(int... pairs) {
        Map<Integer, Integer> out = new HashMap<>();
        for (int i = 0; i < pairs.length; i += 2) out.put(pairs[i], pairs[i + 1]);
        return out;
    }

    /** @return its height, or 0 when it could not be drawn */
    float draw(int number, Actor actor, float partial, PoseStack pose, MultiBufferSource buffers, int light);
    /** One of them in a menu, standing at x, y and turned around. */
    void portrait(int number, net.minecraft.client.gui.GuiGraphics g, int x, int y, float size, float turn);
    /** Moves the camera during battles. Called every tick. */
    void tick();
    /** Cobblemon invites everybody to pick a starter; in Hoenn the story hands it out. */
    void hush();
    /** Is the camera away from the player? Then their own back would only be in the picture. */
    boolean watching();
    /** While the camera is away, only those who fight are in the picture. */
    boolean shows(net.minecraft.world.entity.Entity e);
    /** Draws the place of the battle. */
    void render(net.neoforged.neoforge.client.event.RenderLevelStageEvent event);
    /** How dark the screen still is after the change from the world to a battle or back, from 0 to 1. */
    float veil();
}

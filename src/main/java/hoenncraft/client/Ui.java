package hoenncraft.client;

import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.resources.sounds.SimpleSoundInstance;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.world.item.ItemStack;

/** The windows, cursors and pictures that all menus share, in the manner of the handheld games. */
final class Ui {
    static final int INK = 0xFF404048, FAINT = 0xFF8890A8, RED = 0xFFD84838;

    /** A white window with a soft blue edge. */
    static void window(GuiGraphics g, int x, int y, int w, int h) {
        g.fill(x + 2, y, x + w - 2, y + h, 0xFF405078);
        g.fill(x + 1, y + 1, x + w - 1, y + h - 1, 0xFF405078);
        g.fill(x, y + 2, x + w, y + h - 2, 0xFF405078);
        g.fill(x + 2, y + 1, x + w - 2, y + h - 1, 0xFF88A8D8);
        g.fill(x + 1, y + 2, x + w - 1, y + h - 2, 0xFF88A8D8);
        g.fill(x + 3, y + 2, x + w - 3, y + 3, 0xFFC0D8F0);
        g.fill(x + 3, y + 3, x + w - 3, y + h - 3, 0xFFF8F8F8);
        g.fill(x + 3, y + h - 4, x + w - 3, y + h - 3, 0xFFD8E0E8);
    }
    /** A window with a coloured bar and a name at the top. */
    static void titled(GuiGraphics g, Font font, String title, int x, int y, int w, int h, int colour) {
        window(g, x, y, w, h);
        g.fill(x + 3, y + 3, x + w - 3, y + 15, colour);
        g.fill(x + 3, y + 14, x + w - 3, y + 15, darker(colour));
        g.drawString(font, title, x + 8, y + 5, 0xFFFFFFFF, true);
    }
    static int darker(int c) { return 0xFF000000 | (c >> 16 & 255) * 3 / 4 << 16 | (c >> 8 & 255) * 3 / 4 << 8 | (c & 255) * 3 / 4; }

    static void text(GuiGraphics g, Font font, String s, int x, int y, int colour) {
        // The letters of the games have a light shadow.
        g.drawString(font, s, x + 1, y + 1, 0xFFD0D0D8, false);
        g.drawString(font, s, x, y, colour, false);
    }
    static void right(GuiGraphics g, Font font, String s, int x, int y, int colour) { text(g, font, s, x - font.width(s), y, colour); }
    static void lines(GuiGraphics g, Font font, String s, int x, int y, int w, int most) {
        var all = font.split(Component.literal(s), w);
        for (int i = 0; i < Math.min(most, all.size()); i++) g.drawString(font, all.get(i), x, y + i * 11, INK, false);
    }

    /** The little arrow in front of the line that is chosen. */
    static void cursor(GuiGraphics g, int x, int y) {
        for (int i = 0; i < 4; i++) g.fill(x + i, y + i, x + i + 1, y + 7 - i, INK);
    }
    /** An arrow that bobs up and down where there is more to see. */
    static void more(GuiGraphics g, int x, int y, boolean up) {
        int bob = (int) (System.currentTimeMillis() / 250 & 1);
        for (int i = 0; i < 4; i++) {
            int row = up ? y + i - bob : y + 3 - i + bob;
            g.fill(x - i, row, x + i + 1, row + 1, RED);
        }
    }

    static void disc(GuiGraphics g, int cx, int cy, int r, int colour) {
        for (int y = -r; y <= r; y++) {
            int half = (int) Math.round(Math.sqrt(r * r + r * 0.6 - y * y));
            g.fill(cx - half, cy + y, cx + half + 1, cy + y + 1, colour);
        }
    }

    /** An item, drawn bigger. */
    static void item(GuiGraphics g, String id, int x, int y, float size) {
        ItemStack stack = stack(id);
        if (stack.isEmpty()) return;
        PoseStack pose = g.pose();
        pose.pushPose();
        pose.translate(x, y, 0);
        pose.scale(size, size, 1);
        g.renderItem(stack, 0, 0);
        pose.popPose();
    }
    static ItemStack stack(String id) {
        ResourceLocation at = id.isEmpty() ? null : ResourceLocation.tryParse(id);
        return at == null ? ItemStack.EMPTY : new ItemStack(BuiltInRegistries.ITEM.get(at));
    }

    static void click(float pitch) { Minecraft.getInstance().getSoundManager().play(SimpleSoundInstance.forUI(SoundEvents.UI_BUTTON_CLICK.value(), pitch, 0.25F)); }

    // ---- keys: the arrows or W A S D, Enter, Space or E to choose, Escape or Backspace to go back ----

    static boolean yes(int key) { return key == 32 || key == 257 || key == 335 || key == 69 || key == 90; }
    static boolean no(int key) { return key == 256 || key == 259 || key == 88; }
    /** @return -1 up, 1 down, 0 neither */
    static int vertical(int key) { return key == 265 || key == 87 ? -1 : key == 264 || key == 83 ? 1 : 0; }
    static int sideways(int key) { return key == 263 || key == 65 ? -1 : key == 262 || key == 68 ? 1 : 0; }
    private Ui() { }
}

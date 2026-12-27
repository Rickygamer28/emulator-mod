package hoenncraft.client;

import hoenncraft.story.Net;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

/** Asks for a nickname. */
final class NameScreen extends Screen {
    private EditBox box;
    private boolean sent;

    NameScreen(String title) { super(Component.literal(title)); }

    @Override protected void init() {
        box = addRenderableWidget(new EditBox(font, width / 2 - 80, height / 2 - 10, 160, 20, title));
        box.setMaxLength(12);
        setInitialFocus(box);
        addRenderableWidget(Button.builder(Component.literal("Done"), b -> onClose()).bounds(width / 2 - 40, height / 2 + 18, 80, 20).build());
    }
    @Override public void renderBackground(GuiGraphics g, int x, int y, float partial) {
        g.fill(0, 0, width, height, 0x60101828);
        int w = Math.max(200, font.width(title) + 24);
        Ui.window(g, (width - w) / 2, height / 2 - 40, w, 88);
    }
    @Override public void render(GuiGraphics g, int x, int y, float partial) {
        super.render(g, x, y, partial);
        Ui.text(g, font, title.getString(), (width - font.width(title)) / 2, height / 2 - 28, Ui.INK);
    }
    @Override public boolean isPauseScreen() { return false; }
    @Override public boolean keyPressed(int key, int scan, int mods) {
        if (key == 257 || key == 335) { onClose(); return true; }
        return super.keyPressed(key, scan, mods);
    }
    @Override public void onClose() {
        if (!sent) { sent = true; Net.reply("name", 0, box.getValue()); }
        super.onClose();
    }
}

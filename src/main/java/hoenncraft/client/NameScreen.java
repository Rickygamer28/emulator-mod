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
    @Override public void render(GuiGraphics g, int x, int y, float partial) {
        super.render(g, x, y, partial);
        g.drawCenteredString(font, title, width / 2, height / 2 - 28, 0xFFFFFF);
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

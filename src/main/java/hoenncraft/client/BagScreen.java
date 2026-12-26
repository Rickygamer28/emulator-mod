package hoenncraft.client;

import hoenncraft.story.Net;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.network.chat.Component;

/** Badges, money, key items and TMs. Everything else is in the ordinary inventory. */
final class BagScreen extends Screen {
    private static final int ROW = 14;
    private final CompoundTag data;
    private int selected = -1, scroll;

    BagScreen(CompoundTag data) { super(Component.literal("My adventure")); this.data = data; }

    private ListTag bag() { return data.getList("bag", 10); }
    private int left() { return width / 2 - 120; }
    private int rows() { return Math.max(3, (height - 130) / ROW); }

    @Override protected void init() {
        int y = 60 + rows() * ROW + 30;
        if (data.getBoolean("started")) addRenderableWidget(Button.builder(Component.literal("Use"), b -> { if (selected >= 0 && selected < bag().size()) { int id = bag().getCompound(selected).getInt("id"); super.onClose(); Net.reply("use", id, ""); } }).bounds(left(), y, 70, 20).build());
        else addRenderableWidget(Button.builder(Component.literal("Start the story"), b -> { super.onClose(); Net.reply("story", 0, ""); }).bounds(left(), y, 110, 20).build());
        addRenderableWidget(Button.builder(Component.literal("Close"), b -> onClose()).bounds(left() + 170, y, 70, 20).build());
    }
    @Override public void render(GuiGraphics g, int mx, int my, float partial) {
        super.render(g, mx, my, partial);
        int x = left();
        g.drawString(font, title, x, 14, 0xFFFFFFFF);
        String money = "$" + data.getInt("money");
        g.drawString(font, money, x + 240 - font.width(money), 14, 0xFFFFFFFF);
        int badges = data.getInt("badges");
        for (int i = 0; i < 8; i++) {
            int bx = x + i * 20;
            g.fill(bx, 30, bx + 14, 44, 0xFF303848);
            if (i < badges) g.fill(bx + 2, 32, bx + 12, 42, 0xFFF0C040);
        }
        g.drawString(font, badges + " of 8 badges", x + 166, 33, 0xFFFFFFFF);
        TalkScreen.frame(g, x, 52, 240, rows() * ROW + 6);
        ListTag bag = bag();
        for (int i = 0; i < rows() && i + scroll < bag.size(); i++) {
            CompoundTag t = bag.getCompound(i + scroll);
            int ry = 55 + i * ROW;
            if (i + scroll == selected) g.fill(x + 3, ry, x + 237, ry + ROW, 0xFFC8DCF8);
            g.drawString(font, t.getString("name") + (t.getInt("count") > 1 ? "  x" + t.getInt("count") : ""), x + 10, ry + 3, 0xFF404048, false);
        }
        if (bag.isEmpty()) g.drawString(font, "No key items or TMs yet.", x + 10, 60, 0xFF8088A0, false);
        if (selected >= 0 && selected < bag.size()) {
            var lines = font.split(Component.literal(bag.getCompound(selected).getString("about")), 240);
            for (int i = 0; i < Math.min(2, lines.size()); i++) g.drawString(font, lines.get(i), x, 62 + rows() * ROW + i * 10, 0xFFFFFFFF);
        }
    }
    @Override public boolean mouseClicked(double mx, double my, int button) {
        int row = (int) Math.floor((my - 55) / ROW);
        if (mx >= left() && mx < left() + 240 && row >= 0 && row < rows() && row + scroll < bag().size()) { selected = row + scroll; return true; }
        return super.mouseClicked(mx, my, button);
    }
    @Override public boolean mouseScrolled(double x, double y, double dx, double dy) { scroll = Math.max(0, Math.min(Math.max(0, bag().size() - rows()), scroll - (int) Math.signum(dy))); return true; }
    @Override public boolean isPauseScreen() { return false; }
}

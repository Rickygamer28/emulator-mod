package hoenncraft.client;

import hoenncraft.story.Net;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.network.chat.Component;

/** Badges, money, key items and TMs. Everything else is in the ordinary inventory. */
final class BagScreen extends Screen {
    private static final int W = 288, ROW = 14;
    private final CompoundTag data;
    private int selected, scroll;

    BagScreen(CompoundTag data) { super(Component.literal("My adventure")); this.data = data; }

    private ListTag bag() { return data.getList("bag", 10); }
    private boolean started() { return data.getBoolean("started"); }
    /** The list ends with a line of its own: to start, or to close. */
    private boolean last() { return selected >= bag().size(); }
    private int left() { return (width - W) / 2; }
    private int rows() { return Math.max(4, Math.min(10, (height - 100) / ROW)); }
    private int listHigh() { return rows() * ROW + 22; }
    private int top() { return Math.max(4, (height - listHigh() - 54) / 2); }

    @Override public void renderBackground(GuiGraphics g, int x, int y, float partial) { g.fill(0, 0, width, height, 0x60101828); }
    @Override public void render(GuiGraphics g, int mx, int my, float partial) {
        super.render(g, mx, my, partial);
        int x = left(), y = top(), side = 112;
        Ui.titled(g, font, "TRAINER", x, y, side, 74, 0xFF50A078);
        Ui.text(g, font, "MONEY", x + 8, y + 20, Ui.FAINT);
        Ui.right(g, font, "$" + data.getInt("money"), x + side - 8, y + 20, Ui.INK);
        Ui.text(g, font, "BADGES", x + 8, y + 33, Ui.FAINT);
        int badges = data.getInt("badges");
        Ui.right(g, font, badges + " of 8", x + side - 8, y + 33, Ui.INK);
        for (int i = 0; i < 8; i++) {
            int cx = x + 14 + i * 12;
            Ui.disc(g, cx, y + 56, 5, 0xFF606880);
            Ui.disc(g, cx, y + 56, 4, i < badges ? 0xFFF0C040 : 0xFFD0D8E0);
            if (i < badges) Ui.disc(g, cx - 1, y + 55, 1, 0xFFFFF0B0);
        }
        int ph = listHigh() - 78;
        Ui.window(g, x, y + 78, side, ph);
        if (!last()) {
            int size = Math.min(44, ph - 12), cx = x + side / 2, cy = y + 78 + ph / 2;
            Ui.disc(g, cx, cy, size / 2, 0xFFE4EEF6);
            Ui.item(g, bag().getCompound(selected).getString("item"), cx - size * 3 / 8, cy - size * 3 / 8, size * 0.75F / 16);
        }
        int lx = x + side + 4, w = W - side - 4;
        Ui.titled(g, font, "KEY ITEMS & TMs", lx, y, w, listHigh(), 0xFF5080C8);
        ListTag bag = bag();
        for (int i = 0; i < rows() && i + scroll <= bag.size(); i++) {
            int n = i + scroll, ry = y + 20 + i * ROW;
            if (mx >= lx && mx < lx + w && my >= ry - 3 && my < ry - 3 + ROW && (mx != lastX || my != lastY)) selected = n;
            if (n == selected) { g.fill(lx + 4, ry - 3, lx + w - 4, ry + ROW - 4, 0xFFE0ECF8); Ui.cursor(g, lx + 8, ry); }
            if (n == bag.size()) { Ui.text(g, font, started() ? "CLOSE BAG" : "START THE STORY", lx + 18, ry, Ui.INK); continue; }
            CompoundTag t = bag.getCompound(n);
            Ui.text(g, font, font.plainSubstrByWidth(t.getString("name"), w - 48), lx + 18, ry, Ui.INK);
            if (t.getInt("count") > 1) Ui.right(g, font, "x" + t.getInt("count"), lx + w - 9, ry, Ui.FAINT);
        }
        if (scroll > 0) Ui.more(g, lx + w / 2, y + 12, true);
        if (scroll + rows() <= bag.size()) Ui.more(g, lx + w / 2, y + listHigh() - 6, false);
        Ui.window(g, x, y + listHigh() + 4, W, 50);
        Ui.lines(g, font, !last() ? bag.getCompound(selected).getString("about") : !started() ? "Begin your adventure in Hoenn." : bag.isEmpty() ? "There are no key items or TMs in here yet." : "Return to the field.", x + 10, y + listHigh() + 13, W - 20, 3);
        lastX = mx;
        lastY = my;
    }
    private int lastX = -1, lastY = -1;

    private void enter() {
        Ui.click(1.3F);
        if (!last()) { int id = bag().getCompound(selected).getInt("id"); super.onClose(); Net.reply("use", id, ""); }
        else { super.onClose(); if (!started()) Net.reply("story", 0, ""); }
    }
    private void show(int at) {
        selected = Math.floorMod(at, bag().size() + 1);
        scroll = Math.max(0, Math.max(Math.min(scroll, selected), selected - rows() + 1));
    }
    @Override public boolean keyPressed(int key, int scan, int mods) {
        if (Ui.no(key)) onClose();
        else if (Ui.yes(key)) enter();
        else if (Ui.vertical(key) != 0) show(selected + Ui.vertical(key));
        return true;
    }
    @Override public boolean mouseClicked(double mx, double my, int button) {
        int row = (int) Math.floor((my - top() - 17) / ROW), x = left() + 116;
        if (button == 1) onClose();
        else if (mx >= x && mx < left() + W && row >= 0 && row < rows() && row + scroll <= bag().size()) { selected = row + scroll; enter(); }
        return true;
    }
    @Override public boolean mouseScrolled(double x, double y, double dx, double dy) {
        scroll = Math.max(0, Math.min(Math.max(0, bag().size() + 1 - rows()), scroll - (int) Math.signum(dy)));
        selected = Math.max(scroll, Math.min(selected, scroll + rows() - 1));
        return true;
    }
    @Override public boolean isPauseScreen() { return false; }
}

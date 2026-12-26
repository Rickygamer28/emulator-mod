package hoenncraft.client;

import hoenncraft.story.Net;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.network.chat.Component;

/** A Poke Mart: buying on one page, selling on the other. */
final class ShopScreen extends Screen {
    private static final int ROW = 16;
    private CompoundTag data;
    private boolean selling;
    private int selected, scroll, amount = 1;

    ShopScreen(CompoundTag data) { super(Component.literal("Shop")); this.data = data; }
    void update(CompoundTag now) { data = now; selected = Math.max(0, Math.min(selected, list().size() - 1)); }

    private ListTag list() { return data.getList(selling ? "own" : "goods", 10); }
    private int left() { return width / 2 - 130; }
    private int rows() { return Math.max(3, (height - 130) / ROW); }

    @Override protected void init() {
        int x = left(), y = 36 + rows() * ROW + 34;
        addRenderableWidget(Button.builder(Component.literal("Buy"), b -> turn(false)).bounds(x, 14, 50, 18).build());
        addRenderableWidget(Button.builder(Component.literal("Sell"), b -> turn(true)).bounds(x + 54, 14, 50, 18).build());
        addRenderableWidget(Button.builder(Component.literal("-"), b -> amount = Math.max(1, hasShiftDown() ? amount - 10 : amount - 1)).bounds(x, y, 20, 20).build());
        addRenderableWidget(Button.builder(Component.literal("+"), b -> amount = Math.min(64, hasShiftDown() ? amount + 10 : amount + 1)).bounds(x + 50, y, 20, 20).build());
        addRenderableWidget(Button.builder(Component.literal("OK"), b -> deal()).bounds(x + 80, y, 70, 20).build());
        addRenderableWidget(Button.builder(Component.literal("Leave"), b -> onClose()).bounds(x + 190, y, 70, 20).build());
    }
    private void turn(boolean sell) { selling = sell; selected = scroll = 0; amount = 1; }
    private void deal() {
        if (selected >= list().size()) return;
        Net.reply(selling ? "sell" : "buy", list().getCompound(selected).getInt("id"), "" + amount);
    }

    @Override public void render(GuiGraphics g, int mx, int my, float partial) {
        super.render(g, mx, my, partial);
        int x = left(), y = 36, w = 260;
        TalkScreen.frame(g, x, y, w, rows() * ROW + 6);
        ListTag list = list();
        for (int i = 0; i < rows() && i + scroll < list.size(); i++) {
            CompoundTag t = list.getCompound(i + scroll);
            int ry = y + 3 + i * ROW;
            if (i + scroll == selected) g.fill(x + 3, ry, x + w - 3, ry + ROW, 0xFFC8DCF8);
            g.drawString(font, t.getString("name"), x + 10, ry + 4, 0xFF404048, false);
            String price = "$" + t.getInt("price"), have = t.getInt("count") > 0 ? "x" + t.getInt("count") : "";
            g.drawString(font, have, x + 170, ry + 4, 0xFF8088A0, false);
            g.drawString(font, price, x + w - 10 - font.width(price), ry + 4, 0xFF404048, false);
        }
        if (list.isEmpty()) g.drawString(font, "Nothing here.", x + 10, y + 8, 0xFF8088A0, false);
        int below = y + rows() * ROW + 10;
        if (selected < list.size()) {
            CompoundTag t = list.getCompound(selected);
            var lines = font.split(Component.literal(t.getString("about")), w);
            for (int i = 0; i < Math.min(2, lines.size()); i++) g.drawString(font, lines.get(i), x, below + i * 10, 0xFFFFFFFF);
            g.drawString(font, "= $" + t.getInt("price") * amount, x + 155, below + 30, 0xFFFFFFFF);
        }
        g.drawCenteredString(font, "" + amount, x + 35, below + 30, 0xFFFFFFFF);
        String money = "Money: $" + data.getInt("money");
        g.drawString(font, money, x + w - font.width(money), 19, 0xFFFFFFFF);
    }
    @Override public boolean mouseClicked(double mx, double my, int button) {
        int row = (int) Math.floor((my - 39) / ROW);
        if (mx >= left() && mx < left() + 260 && row >= 0 && row < rows() && row + scroll < list().size()) { selected = row + scroll; amount = 1; return true; }
        return super.mouseClicked(mx, my, button);
    }
    @Override public boolean mouseScrolled(double x, double y, double dx, double dy) { scroll = Math.max(0, Math.min(Math.max(0, list().size() - rows()), scroll - (int) Math.signum(dy))); return true; }
    @Override public boolean isPauseScreen() { return false; }
    @Override public void onClose() { Net.reply("done", 0, ""); super.onClose(); }
}

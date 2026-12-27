package hoenncraft.client;

import hoenncraft.story.Net;
import java.util.List;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.network.chat.Component;

/**
 * A Poke Mart, laid out like the game's: first buying, selling or leaving, then the money and the item on the left, the
 * list with its prices on the right, and the assistant's words below.
 */
final class ShopScreen extends Screen {
    private static final int W = 288, ROW = 14, MENU = 0, LIST = 1, AMOUNT = 2, SURE = 3, THANKS = 4;
    private static final List<String> CHOICES = List.of("BUY", "SELL", "QUIT"), SURELY = List.of("YES", "NO");
    private CompoundTag data;
    private boolean selling, gone;
    private int state = MENU, choice, selected, scroll, amount = 1, sure;

    ShopScreen(CompoundTag data) { super(Component.literal("Shop")); this.data = data; }
    /** After every deal the story sends the new amounts. */
    void update(CompoundTag now) { data = now; clamp(); }

    private ListTag list() { return data.getList(selling ? "own" : "goods", 10); }
    private CompoundTag line() { return list().getCompound(selected); }
    private boolean cancel() { return selected >= list().size(); }
    private int rows() { return Math.max(4, Math.min(10, (height - 92) / ROW)); }
    private int left() { return (width - W) / 2; }
    private int top() { return Math.max(4, (height - high()) / 2); }
    private int listHigh() { return rows() * ROW + 22; }
    private int high() { return listHigh() + 54; }
    private int most() { return selling ? Math.max(1, Math.min(64, line().getInt("count"))) : Math.max(1, Math.min(64, data.getInt("money") / Math.max(1, line().getInt("price")))); }
    private void clamp() {
        selected = Math.max(0, Math.min(selected, list().size()));
        scroll = Math.max(Math.min(scroll, selected), selected - rows() + 1);
        scroll = Math.max(0, Math.min(scroll, Math.max(0, list().size() + 1 - rows())));
    }

    @Override public void renderBackground(GuiGraphics g, int x, int y, float partial) { g.fill(0, 0, width, height, 0x60101828); }

    @Override public void render(GuiGraphics g, int mx, int my, float partial) {
        super.render(g, mx, my, partial);
        int x = left(), y = top(), side = 104, bottom = y + listHigh() + 4;
        Ui.titled(g, font, "MONEY", x, y, side, 34, 0xFF50A078);
        Ui.right(g, font, "$" + data.getInt("money"), x + side - 8, y + 20, Ui.INK);
        String words;
        if (state == MENU) {
            words = "Welcome! How may I help you?";
            Ui.window(g, x, y + 38, side, CHOICES.size() * ROW + 12);
            for (int i = 0; i < CHOICES.size(); i++) {
                int ry = y + 45 + i * ROW;
                if (over(mx, my, x, ry - 3, side, ROW) && moved(mx, my)) choice = i;
                if (i == choice) Ui.cursor(g, x + 9, ry);
                Ui.text(g, font, CHOICES.get(i), x + 19, ry, Ui.INK);
            }
        } else {
            goods(g, x + side + 4, y, W - side - 4, mx, my);
            picture(g, x, y + 38, side, listHigh() - 38);
            CompoundTag t = cancel() ? null : line();
            String name = t == null ? "" : t.getString("name");
            words = switch (state) {
                case AMOUNT -> name + (selling ? "? How many would you like to sell?" : "? Certainly. How many would you like?");
                case SURE -> selling ? "I can pay $" + t.getInt("price") * amount + ". Would that be okay?" : name + ", and you want " + amount + ". That will be $" + t.getInt("price") * amount + ".";
                case THANKS -> selling ? "Handed over the goods and got the money." : "Here you go! Thank you very much.";
                default -> t == null ? selling ? "Stop selling." : "Quit shopping." : t.getString("about");
            };
        }
        Ui.window(g, x, bottom, W, 50);
        Ui.lines(g, font, words, x + 10, bottom + 9, W - 20, 3);
        if (state == THANKS && (System.currentTimeMillis() / 300 & 1) == 0) Ui.more(g, x + W - 14, bottom + 38, false);
        if (state == AMOUNT || state == SURE) {
            int ax = x + W - 104, ay = bottom - 34;
            Ui.window(g, ax, ay, 104, 30);
            Ui.text(g, font, "x" + (amount < 10 ? "0" : "") + amount, ax + 12, ay + 11, Ui.INK);
            Ui.right(g, font, "$" + line().getInt("price") * amount, ax + 95, ay + 11, Ui.INK);
            if (state == AMOUNT) { Ui.more(g, ax + 22, ay + 4, true); Ui.more(g, ax + 22, ay + 22, false); }
        }
        if (state == SURE) {
            int ax = x + W - 54, ay = bottom - 34 - 38;
            Ui.window(g, ax, ay, 54, 36);
            for (int i = 0; i < 2; i++) {
                int ry = ay + 7 + i * ROW;
                if (over(mx, my, ax, ry - 3, 54, ROW) && moved(mx, my)) sure = i;
                if (i == sure) Ui.cursor(g, ax + 8, ry);
                Ui.text(g, font, SURELY.get(i), ax + 18, ry, Ui.INK);
            }
        }
        lastX = mx;
        lastY = my;
    }
    private void goods(GuiGraphics g, int x, int y, int w, int mx, int my) {
        Ui.titled(g, font, selling ? "SELL" : "BUY", x, y, w, listHigh(), selling ? 0xFFC87850 : 0xFF5080C8);
        ListTag list = list();
        for (int i = 0; i < rows() && i + scroll <= list.size(); i++) {
            int n = i + scroll, ry = y + 20 + i * ROW;
            if (state == LIST && over(mx, my, x, ry - 3, w, ROW) && moved(mx, my)) selected = n;
            if (n == selected) { g.fill(x + 4, ry - 3, x + w - 4, ry + ROW - 4, 0xFFE0ECF8); Ui.cursor(g, x + 8, ry); }
            if (n == list.size()) { Ui.text(g, font, "CANCEL", x + 18, ry, Ui.INK); continue; }
            CompoundTag t = list.getCompound(n);
            Ui.text(g, font, font.plainSubstrByWidth(t.getString("name"), w - 72), x + 18, ry, Ui.INK);
            if (selling) Ui.right(g, font, "x" + t.getInt("count"), x + w - 50, ry, Ui.FAINT);
            Ui.right(g, font, "$" + t.getInt("price"), x + w - 9, ry, Ui.INK);
        }
        if (scroll > 0) Ui.more(g, x + w / 2, y + 12, true);
        if (scroll + rows() <= list.size()) Ui.more(g, x + w / 2, y + listHigh() - 6, false);
    }
    private void picture(GuiGraphics g, int x, int y, int w, int h) {
        Ui.window(g, x, y, w, h);
        if (cancel()) return;
        int size = Math.min(48, h - 26), cx = x + w / 2, cy = y + 6 + size / 2;
        Ui.disc(g, cx, cy, size / 2, 0xFFE4EEF6);
        Ui.item(g, line().getString("item"), cx - size * 3 / 8, cy - size * 3 / 8, size * 0.75F / 16);
        String have = "IN BAG: " + line().getInt("count");
        Ui.text(g, font, have, cx - font.width(have) / 2, y + h - 14, Ui.INK);
    }
    private int lastX = -1, lastY = -1;
    private boolean moved(int mx, int my) { return mx != lastX || my != lastY; }
    private static boolean over(double mx, double my, int x, int y, int w, int h) { return mx >= x && my >= y && mx < x + w && my < y + h; }

    private void enter() {
        Ui.click(1.3F);
        switch (state) {
            case MENU -> { if (choice == 2) { onClose(); return; } selling = choice == 1; selected = scroll = 0; state = LIST; }
            case LIST -> {
                if (cancel()) { state = MENU; return; }
                if (!selling && data.getInt("money") < line().getInt("price")) return;
                amount = 1;
                state = AMOUNT;
            }
            case AMOUNT -> { sure = 0; state = SURE; }
            case SURE -> {
                if (sure == 1) { state = LIST; return; }
                Net.reply(selling ? "sell" : "buy", line().getInt("id"), "" + amount);
                state = THANKS;
            }
            default -> { state = LIST; clamp(); }
        }
    }
    private void back() {
        Ui.click(0.9F);
        if (state == MENU) onClose(); else state = state == LIST ? MENU : LIST;
    }
    private void step(int by) {
        switch (state) {
            case MENU -> choice = Math.floorMod(choice + by, CHOICES.size());
            case LIST -> { selected = Math.floorMod(selected + by, list().size() + 1); clamp(); }
            case AMOUNT -> amount = Math.floorMod(amount - by - 1, most()) + 1;
            case SURE -> sure = 1 - sure;
            default -> { }
        }
    }
    @Override public boolean keyPressed(int key, int scan, int mods) {
        if (Ui.no(key)) { back(); return true; }
        if (Ui.yes(key)) { enter(); return true; }
        if (Ui.vertical(key) != 0) step(Ui.vertical(key));
        else if (Ui.sideways(key) != 0 && state == AMOUNT) amount = Math.max(1, Math.min(most(), amount + Ui.sideways(key) * 10));
        return true;
    }
    @Override public boolean mouseClicked(double mx, double my, int button) {
        if (button == 1) { back(); return true; }
        int x = left(), y = top(), side = 104, bottom = y + listHigh() + 4;
        if (state == MENU) {
            for (int i = 0; i < CHOICES.size(); i++) if (over(mx, my, x, y + 42 + i * ROW, side, ROW)) { choice = i; enter(); return true; }
        } else if (state == LIST) {
            int row = (int) Math.floor((my - y - 17) / ROW);
            if (mx >= x + side + 4 && mx < x + W && row >= 0 && row < rows() && row + scroll <= list().size()) { selected = row + scroll; enter(); }
        } else if (state == AMOUNT) {
            if (over(mx, my, x + W - 104, bottom - 34, 46, 14)) { step(-1); Ui.click(1.5F); }
            else if (over(mx, my, x + W - 104, bottom - 20, 46, 16)) { step(1); Ui.click(1.5F); }
            else enter();
        } else if (state == SURE) {
            for (int i = 0; i < 2; i++) if (over(mx, my, x + W - 54, bottom - 68 + i * ROW, 54, ROW)) { sure = i; enter(); return true; }
        } else enter();
        return true;
    }
    @Override public boolean mouseScrolled(double x, double y, double dx, double dy) {
        if (state == LIST) { scroll = Math.max(0, Math.min(Math.max(0, list().size() + 1 - rows()), scroll - (int) Math.signum(dy))); selected = Math.max(scroll, Math.min(selected, scroll + rows() - 1)); }
        else if (state == AMOUNT) step(-(int) Math.signum(dy));
        return true;
    }
    @Override public boolean isPauseScreen() { return false; }
    @Override public boolean shouldCloseOnEsc() { return false; }
    @Override public void onClose() { if (!gone) { gone = true; Net.reply("done", 0, ""); } super.onClose(); }
}

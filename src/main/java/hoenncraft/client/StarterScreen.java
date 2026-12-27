package hoenncraft.client;

import hoenncraft.story.Net;
import java.util.List;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.util.Mth;

/** The professor's bag in the grass with three Poke Balls in it. Choosing one shows who is inside. */
final class StarterScreen extends Screen {
    private final List<String> names;
    private final int[] numbers;
    private int ball, sure, lastX = -1, lastY = -1;
    private boolean looking, done;
    private float open;

    StarterScreen(CompoundTag data) {
        super(Component.literal("Choose a Pok\u00e9mon"));
        names = data.getList("answers", 8).stream().map(a -> a.getAsString()).toList();
        numbers = data.getIntArray("numbers");
    }

    private int cx() { return width / 2; }
    private int cy() { return height / 2 + 14; }
    private int size() { return Mth.clamp(height / 5, 34, 72); }
    /** The middle one lies a little further to the front. */
    private int ballX(int n) { return cx() + (n - 1) * size() * 3 / 2; }
    private int ballY(int n) { return cy() - 6 + (n == 1 ? size() / 3 : 0); }

    @Override public void tick() { open = Mth.clamp(open + (looking ? 0.2F : -0.25F), 0, 1); }
    @Override public void renderBackground(GuiGraphics g, int mx, int my, float partial) {
        // Grass, lighter towards the front, with tufts.
        g.fillGradient(0, 0, width, height, 0xFF58A060, 0xFF98D888);
        for (int row = 0, y = 6; y < height; row++, y += 14) for (int x = row % 2 * 18 - 6; x < width; x += 36) {
            int shade = 0xFF4C9058 + (y * 40 / Math.max(1, height) << 8);
            g.fill(x, y + 2, x + 2, y + 6, shade);
            g.fill(x + 3, y, x + 5, y + 6, shade);
            g.fill(x + 6, y + 2, x + 8, y + 6, shade);
        }
        // The open bag.
        int s = size(), w = s * 9 / 2, h = s * 7 / 4, x = cx() - w / 2, y = cy() - h / 2 + 4;
        round(g, x - 4, y + 8, w + 8, h, 0x50204020);
        round(g, x + w / 5, y - s / 2, w * 3 / 5, s, 0xFF6C4428);
        round(g, x + w / 5 + 6, y - s / 2 + 6, w * 3 / 5 - 12, s, 0xFF58A060);
        round(g, x, y, w, h, 0xFF5C3820);
        round(g, x + 3, y + 3, w - 6, h - 6, 0xFFB47840);
        round(g, x + 6, y + 5, w - 12, h - 12, 0xFFD09858);
        round(g, x + 12, y + 12, w - 24, h - 28, 0xFF5C3820);
        round(g, x + 15, y + 15, w - 30, h - 34, 0xFF3C2418);
    }
    private static void round(GuiGraphics g, int x, int y, int w, int h, int colour) {
        int r = Math.min(10, Math.min(w, h) / 3);
        for (int i = 0; i < r; i++) {
            int in = r - (int) Math.round(Math.sqrt(r * r - (r - i - 0.5) * (r - i - 0.5)));
            g.fill(x + in, y + i, x + w - in, y + i + 1, colour);
            g.fill(x + in, y + h - 1 - i, x + w - in, y + h - i, colour);
        }
        g.fill(x, y + r, x + w, y + h - r, colour);
    }

    @Override public void render(GuiGraphics g, int mx, int my, float partial) {
        super.render(g, mx, my, partial);
        int s = size();
        for (int n = 0; n < names.size(); n++) {
            if (!looking && at(n, mx, my) && (mx != lastX || my != lastY)) ball = n;
            int bob = n == ball && !looking ? (int) Math.round(Math.sin(System.currentTimeMillis() / 110.0) * 2) : 0;
            Ui.disc(g, ballX(n), ballY(n) + s / 4, s / 3, 0x60180C08);
            ball(g, ballX(n), ballY(n) + bob, s);
        }
        int bw = Math.min(width - 20, 300), bx = (width - bw) / 2, by = height - 58;
        if (!looking) hand(g, ballX(ball), ballY(ball) - s * 3 / 4 + (int) Math.round(Math.sin(System.currentTimeMillis() / 160.0) * 3));
        float grown = Mth.clamp(open + (looking ? 0.2F : -0.25F) * partial, 0, 1);
        if (grown > 0) {
            int r = (int) (Math.min(height / 3.2F, width / 5F) * grown), x = cx(), y = Math.max(r + 8, by / 2);
            g.pose().pushPose();
            g.pose().translate(0, 0, 200);
            Ui.disc(g, x, y, r + 4, 0xFF405078);
            Ui.disc(g, x, y, r + 2, 0xFFC8E0F0);
            Ui.disc(g, x, y, r, 0xFFF0F8FF);
            g.pose().popPose();
            if (looking && open >= 1 && Looks.HERE != null && ball < numbers.length) {
                g.pose().pushPose();
                g.pose().translate(0, 0, 400);
                Looks.HERE.portrait(numbers[ball], g, x, y + r * 3 / 5, r * 0.95F, (float) Math.sin(System.currentTimeMillis() / 900.0) * 28);
                g.pose().popPose();
            }
        }
        g.pose().pushPose();
        g.pose().translate(0, 0, 800);
        Ui.window(g, bx, by, bw, 48);
        if (looking) {
            Ui.text(g, font, names.get(ball), bx + 12, by + 10, Ui.INK);
            Ui.text(g, font, "Do you choose this Pok\u00e9mon?", bx + 12, by + 25, Ui.INK);
            int ax = bx + bw - 54, ay = by - 40;
            Ui.window(g, ax, ay, 54, 36);
            for (int i = 0; i < 2; i++) {
                int ry = ay + 7 + i * 14;
                if (mx >= ax && my >= ry - 3 && my < ry + 11 && (mx != lastX || my != lastY)) sure = i;
                if (i == sure) Ui.cursor(g, ax + 8, ry);
                Ui.text(g, font, i == 0 ? "YES" : "NO", ax + 18, ry, Ui.INK);
            }
        } else Ui.lines(g, font, "Three Pok\u00e9 Balls lie in the bag. Which one do you take?", bx + 12, by + 10, bw - 24, 3);
        g.pose().popPose();
        lastX = mx;
        lastY = my;
    }
    /** Cobblemon's own Poke Ball, or a drawn one without it. */
    private static void ball(GuiGraphics g, int x, int y, int s) {
        if (!Ui.stack("cobblemon:poke_ball").isEmpty()) { Ui.item(g, "cobblemon:poke_ball", x - s / 2, y - s / 2, s / 16F); return; }
        int r = s / 3;
        Ui.disc(g, x, y, r, 0xFF282830);
        Ui.disc(g, x, y, r - 1, 0xFFF0F0F0);
        for (int k = 1 - r; k < 0; k++) { int half = (int) Math.sqrt((r - 1) * (r - 1) - k * k); g.fill(x - half, y + k, x + half + 1, y + k + 1, 0xFFD84038); }
        g.fill(x - r, y - 1, x + r + 1, y + 1, 0xFF282830);
        Ui.disc(g, x, y, r / 3, 0xFF282830);
        Ui.disc(g, x, y, r / 3 - 1, 0xFFF0F0F0);
    }
    /** A pointing glove. */
    private static void hand(GuiGraphics g, int x, int y) {
        g.pose().pushPose();
        g.pose().translate(0, 0, 250);
        round(g, x - 9, y - 16, 19, 15, 0xFF303040);
        round(g, x - 8, y - 15, 17, 13, 0xFFF8F8F8);
        g.fill(x - 4, y - 4, x + 4, y + 8, 0xFF303040);
        g.fill(x - 3, y - 5, x + 3, y + 7, 0xFFF8F8F8);
        g.fill(x - 9, y - 19, x + 10, y - 15, 0xFF303040);
        g.fill(x - 8, y - 18, x + 9, y - 16, 0xFFD84838);
        g.pose().popPose();
    }
    private boolean at(int n, double mx, double my) { int s = size(); return Math.abs(mx - ballX(n)) < s * 0.6 && Math.abs(my - ballY(n)) < s * 0.6; }

    private void enter() {
        if (done) return;
        Ui.click(1.3F);
        if (!looking) { looking = true; sure = 0; return; }
        if (open < 1) return;
        if (sure == 1) { looking = false; return; }
        done = true;
        Net.reply("answer", ball, "");
        super.onClose();
    }
    @Override public boolean keyPressed(int key, int scan, int mods) {
        if (Ui.yes(key)) enter();
        else if (Ui.no(key)) { if (looking) { Ui.click(0.9F); looking = false; } }
        else if (looking && Ui.vertical(key) != 0) sure = 1 - sure;
        else if (!looking && Ui.sideways(key) != 0) { ball = Math.floorMod(ball + Ui.sideways(key), names.size()); Ui.click(1.6F); }
        return true;
    }
    @Override public boolean mouseClicked(double mx, double my, int button) {
        if (looking) {
            int bw = Math.min(width - 20, 300), ax = (width - bw) / 2 + bw - 54, ay = height - 98;
            if (button == 1) looking = false;
            else if (mx >= ax && mx < ax + 54 && my >= ay && my < ay + 36) { sure = my < ay + 18 ? 0 : 1; enter(); }
            return true;
        }
        for (int n = 0; n < names.size(); n++) if (at(n, mx, my)) { ball = n; enter(); return true; }
        return true;
    }
    @Override public boolean isPauseScreen() { return false; }
    /** The story waits for an answer, so there is no way out but choosing. */
    @Override public boolean shouldCloseOnEsc() { return false; }
}

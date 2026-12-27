package hoenncraft.client;

import hoenncraft.story.Net;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.resources.sounds.SimpleSoundInstance;
import net.minecraft.network.chat.Component;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.util.FormattedCharSequence;

/** The game's text box: one page at a time, letter by letter, and sometimes a question at the end. */
final class TalkScreen extends Screen {
    private static final int LINE = 12, ROWS = 4;
    private final List<String> pages = new ArrayList<>();
    private int page, letters, selected, scroll;
    private List<String> answers = List.of();
    private boolean extra, told;
    private static final List<String> LEAVING = List.of("NO", "EXIT", "CANCEL", "QUIT", "LOG OFF", "JUST LOOK AROUND");

    TalkScreen(String text) {
        super(Component.literal(""));
        say(text);
    }

    void say(String text) {
        pages.clear();
        for (String p : text.split("\f")) if (!p.isBlank()) pages.add(p.strip());
        page = letters = 0;
        answers = List.of();
        told = pages.isEmpty();
    }
    void ask(String text, List<String> answers, boolean cancel) {
        if (!text.isEmpty()) { say(text); told = true; page = Math.max(0, pages.size() - 1); letters = 9999; }
        // A question only goes away by answering it, so leaving is an answer like the others.
        boolean leave = cancel && !answers.isEmpty() && !LEAVING.contains(answers.get(answers.size() - 1).toUpperCase(java.util.Locale.ROOT));
        this.answers = new ArrayList<>(answers);
        if (leave) this.answers.add("Cancel");
        extra = leave;
        selected = scroll = 0;
    }

    /** Only the story closes this, not other mods or keys. */
    @Override public void onClose() { if (StoryClient.open != this) super.onClose(); }
    @Override public boolean isPauseScreen() { return false; }
    @Override public boolean shouldCloseOnEsc() { return false; }
    @Override public void renderBackground(GuiGraphics g, int x, int y, float partial) { }
    @Override public void tick() { letters += 2; }

    private boolean asking() { return !answers.isEmpty() && (told || pages.isEmpty()); }

    private void next() {
        if (asking()) { choose(selected); return; }
        if (told || page >= pages.size()) return;
        if (letters < pages.get(page).length()) { letters = 9999; return; }
        minecraft.getSoundManager().play(SimpleSoundInstance.forUI(SoundEvents.UI_BUTTON_CLICK.value(), 1.4F, 0.2F));
        if (page + 1 < pages.size()) { page++; letters = 0; return; }
        told = true;
        Net.reply("read", 0, "");
    }
    private void choose(int n) {
        if (extra && n == answers.size() - 1) n = -1;
        answers = List.of();
        minecraft.getSoundManager().play(SimpleSoundInstance.forUI(SoundEvents.UI_BUTTON_CLICK.value(), 1.2F, 0.3F));
        Net.reply("answer", n, "");
        if (pages.isEmpty() || told) { StoryClient.open = null; onClose(); }
    }

    private int boxWidth() { return Math.min(width - 20, 300); }

    @Override public void render(GuiGraphics g, int mouseX, int mouseY, float partial) {
        super.render(g, mouseX, mouseY, partial);
        int w = boxWidth(), h = LINE * ROWS + 14, x = (width - w) / 2, y = height - h - 26;
        if (!pages.isEmpty()) {
            frame(g, x, y, w, h);
            String text = pages.get(Math.min(page, pages.size() - 1));
            int shown = Math.min(letters, text.length());
            List<FormattedCharSequence> lines = font.split(Component.literal(text.substring(0, shown)), w - 20);
            for (int i = Math.max(0, lines.size() - ROWS), row = 0; i < lines.size(); i++, row++) g.drawString(font, lines.get(i), x + 10, y + 8 + row * LINE, 0xFF404048, false);
            if (shown == text.length() && !told && (System.currentTimeMillis() / 300 & 1) == 0) g.drawString(font, "\u25BC", x + w - 16, y + h - 13, 0xFFD04040, false);
        }
        if (!asking()) return;
        int rows = rows(), aw = 40;
        for (String a : answers) aw = Math.max(aw, font.width(a) + 30);
        int ax = x + w - aw, ay = answersTop();
        frame(g, ax, ay, aw, rows * 14 + 10);
        for (int i = 0; i < rows; i++) {
            int n = i + scroll, ry = ay + 5 + i * 14;
            if (mouseX >= ax && mouseX < ax + aw && mouseY >= ry && mouseY < ry + 14 && (mouseX != lastX || mouseY != lastY)) selected = n;
            if (n == selected) g.drawString(font, "\u25B6", ax + 7, ry + 3, 0xFF404048, false);
            g.drawString(font, answers.get(n), ax + 18, ry + 3, 0xFF404048, false);
        }
        lastX = mouseX;
        lastY = mouseY;
    }
    private int lastX, lastY;
    private int rows() { return Math.min(answers.size(), Math.max(3, (height - 130) / 14)); }
    private int answersTop() { return height - (LINE * ROWS + 14) - 26 - (rows() * 14 + 10) - 4; }

    static void frame(GuiGraphics g, int x, int y, int w, int h) {
        g.fill(x + 1, y, x + w - 1, y + h, 0xFF506890);
        g.fill(x, y + 1, x + w, y + h - 1, 0xFF506890);
        g.fill(x + 2, y + 1, x + w - 2, y + h - 1, 0xFFA8C0E0);
        g.fill(x + 3, y + 3, x + w - 3, y + h - 3, 0xFFF8F8F8);
    }

    @Override public boolean mouseClicked(double mx, double my, int button) {
        if (asking()) {
            int w = boxWidth(), aw = 40;
            for (String a : answers) aw = Math.max(aw, font.width(a) + 30);
            int ax = (width - w) / 2 + w - aw, row = (int) Math.floor((my - answersTop() - 5) / 14);
            if (mx >= ax && mx < ax + aw && row >= 0 && row < rows()) choose(row + scroll);
            return true;
        }
        next();
        return true;
    }
    @Override public boolean keyPressed(int key, int scan, int mods) {
        if (key == 256) { if (!asking()) next(); return true; } // Escape
        if (key == 32 || key == 257 || key == 335 || key == 69 || key == 90) { next(); return true; }
        if (asking() && (key == 264 || key == 83)) { selected = (selected + 1) % answers.size(); follow(); return true; }
        if (asking() && (key == 265 || key == 87)) { selected = (selected + answers.size() - 1) % answers.size(); follow(); return true; }
        return true; // no other key may take the text away
    }
    private void follow() { scroll = Math.max(Math.min(scroll, selected), selected - rows() + 1); }
    @Override public boolean mouseScrolled(double x, double y, double dx, double dy) { scroll = Math.max(0, Math.min(answers.size() - rows(), scroll - (int) Math.signum(dy))); return true; }
}

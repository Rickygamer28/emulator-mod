package hoenncraft.client;

import hoenncraft.GameFile;
import hoenncraft.PokemonWorld;
import hoenncraft.core.World;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import net.minecraft.Util;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.components.events.GuiEventListener;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.worldselection.CreateWorldScreen;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.contents.TranslatableContents;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.ModList;
import net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent;
import net.neoforged.neoforge.client.event.RegisterPresetEditorsEvent;
import net.neoforged.neoforge.client.event.ScreenEvent;
import net.neoforged.neoforge.common.NeoForge;

/** For a new world of the "Pokemon" type: first which game, then which save. */
final class WorldMenu extends Screen {
    /** What was picked, and on which "create world" screen. */
    private static PokemonWorld.Choice picked;
    private static Screen pickedOn;

    static void register(IEventBus modBus) {
        modBus.addListener((RegisterPresetEditorsEvent e) -> e.register(PokemonWorld.TYPE, (screen, context) -> new WorldMenu(screen, false)));
        NeoForge.EVENT_BUS.addListener((ScreenEvent.MouseButtonPressed.Pre e) -> {
            if (!(e.getScreen() instanceof CreateWorldScreen s) || e.getButton() != 0 || !(createButton(s) instanceof Button b) || !b.active || !b.isMouseOver(e.getMouseX(), e.getMouseY())) return;
            if (ask(s)) e.setCanceled(true);
        });
        NeoForge.EVENT_BUS.addListener((ScreenEvent.KeyPressed.Pre e) -> {
            if (!(e.getScreen() instanceof CreateWorldScreen s)) return;
            int key = e.getKeyCode();
            GuiEventListener at = s.getFocused();
            boolean enter = key == 257 || key == 335, create = at != null && at == createButton(s);
            if ((create && (enter || key == 32) || enter && (at == null || at instanceof EditBox)) && ask(s)) e.setCanceled(true);
        });
        // Another game than last time has other pictures.
        NeoForge.EVENT_BUS.addListener((ClientPlayerNetworkEvent.LoggingIn e) -> {
            Minecraft mc = Minecraft.getInstance();
            if (mc.hasSingleplayerServer() && GameFile.loaded() && !TilePack.upToDate()) mc.reloadResourcePacks();
        });
    }
    private static Button createButton(CreateWorldScreen s) {
        for (GuiEventListener c : s.children()) if (c instanceof Button b && b.getMessage().getContents() instanceof TranslatableContents t && t.getKey().equals("selectWorld.create")) return b;
        return null;
    }
    /** @return true when the menu opens first, and the world is only made after that */
    private static boolean ask(CreateWorldScreen s) {
        var type = s.getUiState().getWorldType().preset();
        PokemonWorld.chosen = null;
        if (type == null || !type.is(PokemonWorld.TYPE)) return false;
        if (picked != null && pickedOn == s) { PokemonWorld.chosen = picked; return false; }
        Minecraft.getInstance().setScreen(new WorldMenu(s, true));
        return true;
    }

    private static final int W = 300, ROW = 16;
    private record Line(String title, String note, String about, boolean usable, Runnable go) { }
    private final CreateWorldScreen parent;
    /** Make the world as soon as everything is chosen, or go back to the other settings first? */
    private final boolean create;
    private boolean saves, drawn;
    private GameFile.Game game;
    private CompletableFuture<World> reading;
    private String problem;
    private List<Line> lines = List.of();
    private int selected, scroll, age, lastX = -1, lastY = -1;

    WorldMenu(CreateWorldScreen parent, boolean create) { super(Component.literal("Pok\u00e9mon")); this.parent = parent; this.create = create; look(); }

    private void look() {
        List<Line> out = new ArrayList<>();
        if (!saves) {
            for (GameFile.Game g : GameFile.games()) out.add(new Line(g.title(), g.problem() == null ? "" : "not yet", g.problem() == null ? "Play in the world of " + g.title() + ".\n" + g.file() : g.problem(), g.problem() == null, () -> read(g)));
            out.add(new Line("OPEN FOLDER", "", out.isEmpty() ? "There is no game here yet. Put your own Pok\u00e9mon Emerald .gba file in this folder and it will show up." : "Opens the folder for your games (.gba) and saves (.sav).", true, WorldMenu::folder));
        } else {
            boolean story = GameFile.world() != null && GameFile.world().book.complete, mons = ModList.get().isLoaded("cobblemon");
            if (story && mons) {
                out.add(new Line("NEW GAME", "boy", "Start a new adventure in Hoenn as a boy.", true, () -> done(PokemonWorld.BOY)));
                out.add(new Line("NEW GAME", "girl", "Start a new adventure in Hoenn as a girl.", true, () -> done(PokemonWorld.GIRL)));
                for (GameFile.Saved s : GameFile.saves()) {
                    var f = s.save();
                    if (f == null) out.add(new Line(s.file(), "", s.problem(), false, () -> { }));
                    else out.add(new Line("CONTINUE  " + f.name, String.format("%d:%02d", f.hours, f.minutes), f.badges() + (f.badges() == 1 ? " badge, " : " badges, ") + f.party.size() + " Pok\u00e9mon with you, " + f.boxes.size() + " in the PC, $" + f.money + ".\n" + s.file(),
                        true, () -> done(PokemonWorld.SAVE + s.file())));
                }
            }
            out.add(new Line("JUST LOOK AROUND", "", !mons ? "The story needs the mod Cobblemon. Without it you can still explore Hoenn." : !story ? "The story only works with the English Emerald. You can still explore Hoenn." : "Explore Hoenn without the story. You can still start it later.", true, () -> done(PokemonWorld.LOOK)));
            out.add(new Line("OPEN FOLDER", "", "Put a .sav file from Pok\u00e9mon Emerald in this folder to continue it here. Your file is only read, never changed.", true, WorldMenu::folder));
        }
        lines = out;
        show(Math.min(selected, out.size() - 1));
    }
    private static void folder() { Util.getPlatform().openFile(GameFile.folder().toFile()); }

    private void read(GameFile.Game g) {
        game = g;
        problem = null;
        drawn = false;
        reading = CompletableFuture.supplyAsync(() -> { GameFile.choose(g.file()); return GameFile.world(); }, Util.backgroundExecutor());
    }
    private void done(String start) {
        picked = new PokemonWorld.Choice(game.file(), start);
        pickedOn = parent;
        minecraft.setScreen(parent);
        if (!create) return;
        Button b = createButton(parent);
        if (b == null) return;
        PokemonWorld.chosen = picked;
        b.onPress();
    }
    private void back() {
        Ui.click(0.9F);
        if (reading != null) return;
        if (!saves) { minecraft.setScreen(parent); return; }
        saves = false;
        selected = scroll = 0;
        look();
    }

    @Override public void tick() {
        if (reading == null) { if (++age % 20 == 0) look(); return; }
        if (!reading.isDone() || minecraft.getOverlay() != null) return;
        World world = reading.isCompletedExceptionally() ? null : reading.join();
        if (world == null) { reading = null; problem = GameFile.problem(); return; }
        if (!TilePack.upToDate() && !drawn) { drawn = true; minecraft.reloadResourcePacks(); return; }
        reading = null;
        saves = true;
        selected = scroll = 0;
        look();
    }

    private int left() { return (width - W) / 2; }
    private int rows() { return Math.max(3, Math.min(8, (height - 92) / ROW)); }
    private int listHigh() { return rows() * ROW + 22; }
    private int top() { return Math.max(4, (height - listHigh() - 58) / 2); }

    @Override public void renderBackground(GuiGraphics g, int mx, int my, float partial) { g.fillGradient(0, 0, width, height, 0xFF3868A8, 0xFF88C0E8); }
    @Override public void render(GuiGraphics g, int mx, int my, float partial) {
        super.render(g, mx, my, partial);
        int x = left(), y = top();
        Ui.titled(g, font, saves ? "CHOOSE A SAVE" : "CHOOSE A GAME", x, y, W, listHigh(), saves ? 0xFF5080C8 : 0xFF50A078);
        if (reading == null) for (int i = 0; i < rows() && i + scroll < lines.size(); i++) {
            int n = i + scroll, ry = y + 21 + i * ROW;
            Line l = lines.get(n);
            if (mx >= x && mx < x + W && my >= ry - 4 && my < ry - 4 + ROW && (mx != lastX || my != lastY)) { selected = n; problem = null; }
            if (n == selected) { g.fill(x + 4, ry - 4, x + W - 4, ry + ROW - 5, 0xFFE0ECF8); Ui.cursor(g, x + 9, ry); }
            Ui.text(g, font, font.plainSubstrByWidth(l.title(), W - 80), x + 20, ry, l.usable() ? Ui.INK : Ui.FAINT);
            Ui.right(g, font, l.note(), x + W - 12, ry, Ui.FAINT);
        }
        else Ui.text(g, font, "Reading the game" + ".".repeat((int) (System.currentTimeMillis() / 400 % 4)), x + 20, y + 21, Ui.INK);
        if (reading == null && scroll > 0) Ui.more(g, x + W / 2, y + 12, true);
        if (reading == null && scroll + rows() < lines.size()) Ui.more(g, x + W / 2, y + listHigh() - 6, false);
        Ui.window(g, x, y + listHigh() + 4, W, 54);
        String about = reading != null ? "All of Hoenn is being built from your game. This can take a moment." : problem != null ? problem : lines.isEmpty() ? "" : lines.get(selected).about();
        int row = 0;
        for (String part : about.split("\n")) { int many = Math.min(3 - row, font.split(Component.literal(part), W - 24).size()); if (many > 0) Ui.lines(g, font, part, x + 12, y + listHigh() + 13 + row * 11, W - 24, many); row += many; }
        lastX = mx;
        lastY = my;
    }

    private void enter() {
        if (reading != null || lines.isEmpty()) return;
        Ui.click(1.3F);
        problem = null;
        if (lines.get(selected).usable()) lines.get(selected).go().run();
    }
    private void show(int at) {
        if (lines.isEmpty()) return;
        selected = Math.floorMod(at, lines.size());
        scroll = Math.max(0, Math.max(Math.min(scroll, selected), selected - rows() + 1));
    }
    @Override public boolean keyPressed(int key, int scan, int mods) {
        if (Ui.no(key)) back();
        else if (Ui.yes(key)) enter();
        else if (Ui.vertical(key) != 0) { show(selected + Ui.vertical(key)); problem = null; }
        return true;
    }
    @Override public boolean mouseClicked(double mx, double my, int button) {
        int row = (int) Math.floor((my - top() - 17) / ROW);
        if (button == 1) back();
        else if (mx >= left() && mx < left() + W && row >= 0 && row < rows() && row + scroll < lines.size()) { selected = row + scroll; enter(); }
        return true;
    }
    @Override public boolean mouseScrolled(double x, double y, double dx, double dy) {
        scroll = Math.max(0, Math.min(Math.max(0, lines.size() - rows()), scroll - (int) Math.signum(dy)));
        selected = Math.max(scroll, Math.min(selected, scroll + rows() - 1));
        return true;
    }
}

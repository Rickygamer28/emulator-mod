package hoenncraft;

import hoenncraft.core.Art;
import hoenncraft.core.Rom;
import hoenncraft.core.Rules;
import hoenncraft.core.SaveFile;
import hoenncraft.core.SelfTest;
import hoenncraft.core.Sheet;
import hoenncraft.core.World;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.stream.Stream;
import net.neoforged.fml.ModList;
import net.neoforged.fml.loading.FMLPaths;

/** Finds the player's own game file in the "pokemon" folder and keeps the loaded world. */
public final class GameFile {
    private static volatile World world;
    private static volatile String problem = "";
    private static long lastTry;
    /** The file that was chosen for this world, or null for the first one; and the one that is loaded. */
    private static String wanted, open;

    public static Path folder() { return FMLPaths.GAMEDIR.get().resolve("pokemon"); }
    public static String problem() { return problem; }
    public static boolean loaded() { return world != null; }

    /** A game in the folder. @param problem why it cannot be used, or null */
    public record Game(String file, String title, String problem) { }
    /** A save in the folder. @param save null when it cannot be used, and then the problem says why */
    public record Saved(String file, SaveFile save, String problem) { }

    private static List<Path> files(String... endings) {
        try (Stream<Path> all = Files.list(folder())) {
            return all.filter(p -> { String n = p.getFileName().toString().toLowerCase(Locale.ROOT); return Stream.of(endings).anyMatch(n::endsWith) && Files.isRegularFile(p); }).sorted().toList();
        } catch (Exception e) {
            return List.of();
        }
    }
    public static List<Game> games() {
        List<Game> out = new ArrayList<>();
        for (Path p : files(".gba")) {
            String code = "";
            try (InputStream in = Files.newInputStream(p)) { byte[] head = in.readNBytes(0xB0); if (head.length == 0xB0) code = new String(head, 0xAC, 4, StandardCharsets.ISO_8859_1); } catch (IOException e) { HoennCraft.LOG.warn("Could not read {}", p, e); }
            String file = p.getFileName().toString();
            String title = switch (code.length() < 3 ? "" : code.substring(0, 3)) { case "BPE" -> "Pok\u00e9mon Emerald"; case "AXV" -> "Pok\u00e9mon Ruby"; case "AXP" -> "Pok\u00e9mon Sapphire"; case "BPR" -> "Pok\u00e9mon FireRed"; case "BPG" -> "Pok\u00e9mon LeafGreen"; default -> file; };
            out.add(new Game(file, title, code.startsWith("BPE") ? null : "This game does not work with HoennCraft yet. Only Pok\u00e9mon Emerald does."));
        }
        return out;
    }
    public static List<Saved> saves() {
        List<Saved> out = new ArrayList<>();
        for (Path p : files(".sav", ".srm", ".sa1")) {
            String file = p.getFileName().toString();
            try { out.add(new Saved(file, SaveFile.open(p), null)); } catch (IOException | RuntimeException e) { out.add(new Saved(file, null, e instanceof IOException && e.getMessage() != null ? e.getMessage() : "This save cannot be read.")); }
        }
        return out;
    }
    /** Which game this world is played with. Another one that was loaded before makes room for it. */
    public static synchronized void choose(String file) {
        wanted = file;
        if (world == null) { lastTry = 0; return; }
        List<Path> order = order();
        // Without a wish, or when the file is gone, whatever is open will do.
        if (order.stream().noneMatch(p -> p.getFileName().toString().equals(file)) || file.equals(open)) return;
        world = null;
        lastTry = 0;
    }
    private static List<Path> order() {
        List<Path> all = new ArrayList<>(files(".gba"));
        all.sort(Comparator.comparing(p -> !p.getFileName().toString().equals(wanted)));
        return all;
    }

    /** The loaded world, or null if there is no usable game file yet. */
    public static World world() {
        World w = world;
        return w != null ? w : load();
    }

    /** The player's own corrections, one per line, in pokemon/shapes.txt. */
    private static List<String> corrections() {
        try {
            Path file = folder().resolve("shapes.txt");
            return Files.exists(file) ? Files.readAllLines(file) : List.of();
        } catch (Exception e) {
            HoennCraft.LOG.warn("Could not read shapes.txt", e);
            return List.of();
        }
    }

    private static World drawn;
    /** Somebody is in Hoenn now. Only then the game is looked through, and never before the player asked for it. */
    public static synchronized void entered() {
        if (world == null || world == drawn) return;
        drawn = world;
        overview(world);
    }

    /** Saves the numbered pictures in the background, so loading does not have to wait for them. */
    private static void overview(World loaded) {
        Thread thread = new Thread(() -> {
            selfTest(loaded);
            try {
                Sheet.all(loaded, folder().resolve("overview"));
                if (Files.exists(folder().resolve("models").resolve("starters.txt"))) Sheet.projects(loaded, folder().resolve("overview").resolve("models"));
                Sheet.maps(loaded, folder().resolve("overview").resolve("maps"));
                HoennCraft.LOG.info("Saved the overview pictures in {}", folder().resolve("overview"));
            } catch (Exception e) {
                HoennCraft.LOG.warn("Could not save the overview pictures", e);
            }
        }, "HoennCraft overview");
        thread.setDaemon(true);
        thread.setPriority(Thread.MIN_PRIORITY);
        thread.start();
    }

    /** A finished self-test that still has to be compared with Cobblemon, or null. */
    private static volatile SelfTest tested;
    public static Path report() { return folder().resolve("selftest.txt"); }
    /** Once per version: goes through the whole story and writes down, in numbers, what does not work. */
    private static void selfTest(World loaded) {
        String version = ModList.get().getModContainerById(HoennCraft.ID).map(c -> c.getModInfo().getVersion().toString()).orElse("?");
        try {
            if (Files.exists(report()) && Files.readString(report()).startsWith("HoennCraft " + version + " ")) return;
            SelfTest test = SelfTest.run(loaded, version, 360_000);
            Files.writeString(report(), test.text());
            HoennCraft.LOG.info("Self-test written to {}", report());
            tested = test;
        } catch (Exception e) {
            HoennCraft.LOG.warn("The self-test did not finish", e);
        }
    }
    public static SelfTest takeTest() { SelfTest t = tested; tested = null; return t; }

    private static synchronized World load() {
        if (world != null) return world;
        // World generation asks for this constantly, so do not hammer the disk while there is no file.
        long now = System.currentTimeMillis();
        if (now - lastTry < 1000) return null;
        lastTry = now;
        problem = "Put your Pokemon Emerald .gba file in this folder, then try again: " + folder();
        for (Path file : order()) {
            try {
                World loaded = new World(Rom.open(file), new Rules(corrections()));
                HoennCraft.LOG.info("Loaded {} maps from {}", loaded.maps.size(), file.getFileName());
                for (Art.Family f : Art.Family.values())
                    HoennCraft.LOG.info("  {} pictures: {} of {}", f, loaded.art.used(f), f.blocks * Art.PER_BLOCK);
                if (loaded.art.refused() > 0) HoennCraft.LOG.warn("  {} pictures did not fit", loaded.art.refused());
                HoennCraft.LOG.info("Analysed the whole game: {}", loaded.summary());
                open = file.getFileName().toString();
                world = loaded;
                return loaded;
            } catch (Exception e) {
                problem = "Could not load " + file.getFileName() + ": " + e.getMessage();
                HoennCraft.LOG.error("Could not load {}", file, e);
            }
        }
        return null;
    }
}

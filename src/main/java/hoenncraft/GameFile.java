package hoenncraft;

import hoenncraft.core.Art;
import hoenncraft.core.Rom;
import hoenncraft.core.World;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.stream.Stream;
import net.neoforged.fml.loading.FMLPaths;

/** Finds the player's own game file in the "pokemon" folder and keeps the loaded world. */
public final class GameFile {
    private static volatile World world;
    private static volatile String problem = "";
    private static long lastTry;

    public static Path folder() { return FMLPaths.GAMEDIR.get().resolve("pokemon"); }
    public static String problem() { return problem; }

    /** The loaded world, or null if there is no usable game file yet. */
    public static World world() {
        World w = world;
        return w != null ? w : load();
    }

    private static synchronized World load() {
        if (world != null) return world;
        // World generation asks for this constantly, so do not hammer the disk while there is no file.
        long now = System.currentTimeMillis();
        if (now - lastTry < 1000) return null;
        lastTry = now;
        problem = "Put your Pokemon Emerald .gba file in this folder, then try again: " + folder();
        List<Path> files;
        try (Stream<Path> all = Files.list(folder())) {
            files = all.filter(p -> p.getFileName().toString().toLowerCase().endsWith(".gba")).sorted().toList();
        } catch (Exception e) {
            return null;
        }
        for (Path file : files) {
            try {
                World loaded = new World(Rom.open(file));
                HoennCraft.LOG.info("Loaded {} maps from {}", loaded.maps.size(), file.getFileName());
                for (Art.Family f : Art.Family.values())
                    HoennCraft.LOG.info("  {} pictures: {} of {}", f, loaded.art.pictures(f).size(), f.blocks * Art.PER_BLOCK);
                if (loaded.art.refused() > 0) HoennCraft.LOG.warn("  {} pictures did not fit", loaded.art.refused());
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

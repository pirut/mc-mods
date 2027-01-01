package io.github.pirut.clamorworks.skarn;

import io.github.pirut.clamorworks.Clamorworks;
import io.github.pirut.lib.Loader;
import io.github.pirut.mcmods.lib.PropertiesFile;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Properties;
import net.minecraft.util.Mth;

/** The mod's settings file, {@code config/clamorworks.properties}. Read once, when the game starts. */
public final class SkarnConfig {
    private static final String[][] SETTINGS = {
            {"skarn", "true", "true: loud works wake the Skarn. false: a peaceful factory, no nests and no attacks."},
            {"swarm", "1.0", "How many Skarn come, compared to normal: 0.5 is half as many, 2 twice as many. 0 to 5."},
            {"swarm_cap", "800", "The most Skarn that are out for an attack at any one time. Lower it if the server can't keep up. 0 to 3000."},
            {"reactor_blast", "false", "true: an ember reactor that cracks blows up what is built round it. false: it only burns who stands near."},
            {"train_chunks", "stations", "Which land trains keep loaded. stations: where one is loading or about to arrive. always: all along its way. never: none. They run on either way."},
            {"train_chunk_cap", "200", "The most chunks kept loaded for trains. 0 to 2000."},
    };

    private static boolean skarn = true;
    private static double swarm = 1;
    private static int cap = 800;

    /** False: geodes don't appear in new chunks, and the ones there are never wake. */
    public static boolean skarn() {
        return skarn;
    }

    /** A factor on the size of attacks and, below 1, of the guards round nests. */
    public static double swarm() {
        return swarm;
    }

    /** The most marching at once, in each dimension. */
    public static int cap() {
        return cap;
    }

    static void load() {
        Path file = Loader.get().configDir().resolve("clamorworks.properties");
        Properties p = PropertiesFile.read(file, (path, e) -> Clamorworks.LOG.warn("Could not read {}; using the defaults", path, e));
        skarn = PropertiesFile.bool(p, "skarn", true);
        cap = Mth.clamp(PropertiesFile.integer(p, "swarm_cap", 800), 0, 3000);
        try {
            swarm = Mth.clamp(Double.parseDouble(PropertiesFile.string(p, "swarm", "1")), 0, 5);
        } catch (NumberFormatException e) {
            Clamorworks.LOG.warn("{}: swarm is not a number; using 1", file);
        }
        StringBuilder missing = new StringBuilder();
        for (String[] s : SETTINGS) if (p.getProperty(s[0]) == null) missing.append("\n# ").append(s[2]).append('\n').append(s[0]).append('=').append(s[1]).append('\n');
        if (missing.isEmpty()) return;
        // Settings that came with an update are added below what the player has written
        String text = "# Clamorworks settings. Restart the game (or the server) after a change.\n";
        try {
            if (Files.exists(file)) text = Files.readString(file);
        } catch (IOException e) {
            Clamorworks.LOG.warn("Could not read {}", file, e);
            return;
        }
        PropertiesFile.writeText(file, text + missing, (path, e) -> Clamorworks.LOG.warn("Could not write {}", path, e));
    }

    private SkarnConfig() {}
}

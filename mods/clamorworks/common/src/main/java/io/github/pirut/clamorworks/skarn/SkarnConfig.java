package io.github.pirut.clamorworks.skarn;

import io.github.pirut.clamorworks.Clamorworks;
import io.github.pirut.lib.Loader;
import io.github.pirut.mcmods.lib.PropertiesFile;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Properties;

/** The mod's settings file, {@code config/clamorworks.properties}. Read once, when the game starts. */
public final class SkarnConfig {
    private static boolean skarn = true;

    /** False: geodes don't appear in new chunks, and the ones there are never wake. */
    public static boolean skarn() {
        return skarn;
    }

    static void load() {
        Path file = Loader.get().configDir().resolve("clamorworks.properties");
        Properties p = PropertiesFile.read(file, (path, e) -> Clamorworks.LOG.warn("Could not read {}; using the defaults", path, e));
        skarn = PropertiesFile.bool(p, "skarn", true);
        if (!Files.exists(file)) {
            PropertiesFile.writeText(file, """
                    # Clamorworks settings. Restart the game (or the server) after a change.

                    # true: loud works wake the Skarn. false: a peaceful factory, no geodes and no waves.
                    skarn=true
                    """, (path, e) -> Clamorworks.LOG.warn("Could not write {}", path, e));
        }
    }

    private SkarnConfig() {}
}

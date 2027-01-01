package io.github.pirut.clamorworks.rail;

import io.github.pirut.clamorworks.Clamorworks;
import io.github.pirut.lib.Loader;
import io.github.pirut.mcmods.lib.PropertiesFile;
import java.nio.file.Path;
import java.util.Locale;
import java.util.Properties;
import net.minecraft.util.Mth;

/** The trains' settings in {@code config/clamorworks.properties}. The file itself, with its comments, is written by {@code skarn.SkarnConfig}. */
final class RailConfig {
    /** When trains keep the land around them loaded. They run on through land that isn't, in any case. */
    enum Load { NEVER, STATIONS, ALWAYS }

    static Load load = Load.STATIONS;
    /** The most chunks that are kept loaded for trains, in each dimension. */
    static int cap = 200;

    static void load() {
        Path file = Loader.get().configDir().resolve("clamorworks.properties");
        Properties p = PropertiesFile.read(file, (path, e) -> Clamorworks.LOG.warn("Could not read {}; using the defaults", path, e));
        load = switch (PropertiesFile.string(p, "train_chunks", "stations").trim().toLowerCase(Locale.ROOT)) {
            case "never" -> Load.NEVER;
            case "always" -> Load.ALWAYS;
            default -> Load.STATIONS;
        };
        cap = Mth.clamp(PropertiesFile.integer(p, "train_chunk_cap", 200), 0, 2000);
    }

    private RailConfig() {}
}

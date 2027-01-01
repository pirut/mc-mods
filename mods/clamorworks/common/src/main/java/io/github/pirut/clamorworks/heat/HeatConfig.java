package io.github.pirut.clamorworks.heat;

import io.github.pirut.clamorworks.Clamorworks;
import io.github.pirut.lib.Loader;
import io.github.pirut.mcmods.lib.PropertiesFile;
import java.util.Properties;

/** Our line in the mod's settings file, {@code config/clamorworks.properties}. Read once, when the game starts. */
public final class HeatConfig {
    private static boolean blast;

    /** True: a reactor that cracks also blows up what stands round it. Off by default: it only burns who is near, and wakes the land. */
    public static boolean blast() {
        return blast;
    }

    static void load() {
        Properties p = PropertiesFile.read(Loader.get().configDir().resolve("clamorworks.properties"),
                (path, e) -> Clamorworks.LOG.warn("Could not read {}; using the defaults", path, e));
        blast = PropertiesFile.bool(p, "reactor_blast", false);
    }

    private HeatConfig() {}
}

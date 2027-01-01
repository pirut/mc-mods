package io.github.pirut.clamorworks.rail;

import io.github.pirut.clamorworks.core.settings.AllSettings;

/** What the settings say about trains. They can change while the game runs. */
final class RailConfig {
    /** When trains keep the land around them loaded. They run on through land that isn't, in any case. */
    enum Load { NEVER, STATIONS, ALWAYS }

    static volatile Load load = Load.STATIONS;
    /** The most chunks that are kept loaded for trains, in each dimension. */
    static volatile int cap = 200;

    static void load() {
        AllSettings.listen(RailConfig::take);
        take();
    }

    private static void take() {
        load = switch (AllSettings.TRAIN_CHUNKS.value()) {
            case "never" -> Load.NEVER;
            case "always" -> Load.ALWAYS;
            default -> Load.STATIONS;
        };
        cap = AllSettings.TRAIN_CHUNK_CAP.whole();
    }

    private RailConfig() {}
}

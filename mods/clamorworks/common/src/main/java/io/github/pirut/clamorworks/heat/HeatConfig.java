package io.github.pirut.clamorworks.heat;

import io.github.pirut.clamorworks.core.settings.AllSettings;

/** What the settings say about reactors. They can change while the game runs. */
public final class HeatConfig {
    /** True: a reactor that cracks also blows up what stands round it. Off by default: it only burns who is near, and wakes the land. */
    public static boolean blast() {
        return AllSettings.REACTOR_BLAST.on();
    }

    private HeatConfig() {}
}

package io.github.pirut.clamorworks.skarn;

import io.github.pirut.clamorworks.core.settings.AllSettings;

/** What the settings say about the Skarn. They can change while the game runs. */
public final class SkarnConfig {
    /** False: geodes don't appear in new chunks, and the ones there are never wake. */
    public static boolean skarn() {
        return AllSettings.SKARN.on();
    }

    /** A factor on the size of attacks and, below 1, of the guards round nests. */
    public static double swarm() {
        return AllSettings.SWARM.number();
    }

    /** The most marching at once, in all worlds together. */
    public static int cap() {
        return AllSettings.SWARM_CAP.whole();
    }

    private SkarnConfig() {}
}

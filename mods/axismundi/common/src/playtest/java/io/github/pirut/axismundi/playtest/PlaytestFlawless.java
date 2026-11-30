package io.github.pirut.axismundi.playtest;

import java.util.function.Consumer;
import java.util.function.Function;

/**
 * Takes Chunks3's "flawless frames" switch (the FREX convention, named in this mod's {@code neoforge.mods.toml}).
 * While it is on, Chunks3 meshes and uploads every near cube and far column it can before each frame draws, so a
 * screenshot shows the terrain the client has, not one still streaming in.
 */
public final class PlaytestFlawless {
    private static volatile Consumer<Boolean> control;

    private PlaytestFlawless() {}

    public static void acceptController(Function<String, Consumer<Boolean>> provider) {
        control = provider.apply(PlaytestMod.MOD_ID);
    }

    static boolean available() {
        return control != null;
    }

    static void set(boolean on) {
        Consumer<Boolean> c = control;
        if (c != null) c.accept(on);
    }
}

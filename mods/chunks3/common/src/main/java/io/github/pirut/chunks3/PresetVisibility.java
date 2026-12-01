package io.github.pirut.chunks3;

import java.util.List;
import java.util.function.Function;

/** Picker policy only: presets and dimension types remain registered and saved worlds remain loadable. */
public final class PresetVisibility {
    public static final String SHOW_STANDALONE = "chunks3.showStandalonePreset";
    private static final String STANDALONE = "chunks3:cubic";

    private static volatile boolean hiddenByDefault;

    /** Call during client initialization, before opening a world picker. An explicit pack setting wins. */
    public static void hideStandaloneByDefault() { hiddenByDefault = true; }

    private PresetVisibility() {}

    /**
     * Removes only the standalone Cubic choice when a consumer opts in. Read at picker initialization
     * and every datapack refresh, independent of either mod's initialization order. Packs may explicitly keep
     * the choice with {@code -Dchunks3.showStandalonePreset=true}, or hide it with {@code false}.
     * Never use this policy to filter a registry, selected preset, dimension or saved world.
     */
    public static <T> void filterPicker(List<T> entries, Function<T, String> presetId) {
        filterPicker(entries, presetId, hiddenByDefault, System.getProperty(SHOW_STANDALONE));
    }

    static <T> void filterPicker(List<T> entries, Function<T, String> presetId, boolean hiddenByDefault, String override) {
        if (showStandalone(hiddenByDefault, override)) return;
        entries.removeIf(entry -> STANDALONE.equals(presetId.apply(entry)));
    }

    static boolean showStandalone(boolean hiddenByDefault, String override) {
        if ("true".equalsIgnoreCase(override)) return true;
        if ("false".equalsIgnoreCase(override)) return false;
        return !hiddenByDefault;
    }
}

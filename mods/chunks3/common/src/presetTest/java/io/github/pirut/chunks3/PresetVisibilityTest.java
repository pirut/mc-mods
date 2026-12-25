package io.github.pirut.chunks3;

import static org.junit.jupiter.api.Assertions.*;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.function.Function;
import org.junit.jupiter.api.Test;

class PresetVisibilityTest {
    private static final List<String> PRESETS = Arrays.asList("minecraft:normal", "chunks3:cubic",
            "earthplatform:earth", "axismundi:axis", "another:cubic", null);

    @Test void earthFiltersBothPickerListsAndDatapackRefreshesWithoutChangingSource() {
        // The policy receives picker copies, never the source collection or a selected preset.
        var registry = new ArrayList<>(PRESETS);
        var normal = new ArrayList<>(registry);
        var alternate = new ArrayList<>(registry);
        for (var picker : List.of(normal, alternate)) {
            PresetVisibility.filterPicker(picker, Function.identity(), true, null);
            assertEquals(Arrays.asList("minecraft:normal", "earthplatform:earth", "axismundi:axis", "another:cubic", null), picker);
        }
        assertEquals(PRESETS, registry);
        // A refreshed datapack list is filtered too, and repeated filtering is idempotent.
        normal.clear();
        normal.addAll(registry);
        PresetVisibility.filterPicker(normal, Function.identity(), true, null);
        PresetVisibility.filterPicker(normal, Function.identity(), true, null);
        assertEquals(alternate, normal);
    }

    @Test void standaloneAndAxisKeepTheirExistingChoicesAndOrder() {
        // Axis alone is deliberately not an Earth integration: the consumer must opt in.
        var picker = new ArrayList<>(PRESETS);
        PresetVisibility.filterPicker(picker, Function.identity(), false, null);
        assertEquals(PRESETS, picker);
    }

    @Test void packOverrideCanShowInEarthOrHideInStandalone() {
        for (boolean earth : List.of(false, true)) {
            var shown = new ArrayList<>(PRESETS);
            PresetVisibility.filterPicker(shown, Function.identity(), earth, "true");
            assertEquals(PRESETS, shown);
            var hidden = new ArrayList<>(PRESETS);
            PresetVisibility.filterPicker(hidden, Function.identity(), earth, "false");
            assertFalse(hidden.contains("chunks3:cubic"));
            assertEquals(PRESETS.size() - 1, hidden.size());
        }
        assertTrue(PresetVisibility.showStandalone(true, "TRUE"));
        assertFalse(PresetVisibility.showStandalone(false, "FALSE"));
        assertFalse(PresetVisibility.showStandalone(true, "invalid"));
        assertTrue(PresetVisibility.showStandalone(false, "invalid"));
    }

    @Test void emptyAndCustomOnlyPickersAreSafe() {
        var empty = new ArrayList<String>();
        PresetVisibility.filterPicker(empty, Function.identity(), true, null);
        assertTrue(empty.isEmpty());
        var custom = new ArrayList<>(Arrays.asList((String) null));
        PresetVisibility.filterPicker(custom, Function.identity(), true, null);
        assertEquals(Arrays.asList((String) null), custom);
    }
}

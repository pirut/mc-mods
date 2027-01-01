package io.github.pirut.chunks3.config;

import java.util.Locale;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.pirut.chunks3.far.Far;
import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** Chunks3's settings file: what is saved is read back, and the defaults leave the engine as it was. */
class Chunks3ConfigTest {
    @Test void aNewFileHoldsTheDefaultsAndSetsNoSwitch(@TempDir Path dir) {
        Chunks3Config.load(dir);
        assertTrue(Files.isRegularFile(dir.resolve("chunks3-client.properties")));
        assertEquals(Far.DEFAULT_DETAIL, Chunks3Config.FAR_DETAIL.get());
        assertEquals(Chunks3Config.Sharpness.BALANCED, Chunks3Config.FAR_SHARPNESS.get());
        assertEquals(Far.MAX_LEVEL, Chunks3Config.FAR_TEXTURED_LEVELS.get());
        assertEquals(Chunks3Config.FarSmooth.OFF, Chunks3Config.FAR_SMOOTH.get());
        for (EngineToggles.Toggle toggle : EngineToggles.ALL) {
            assertEquals(toggle.defaultValue(), EngineToggles.get(toggle), toggle.key());
            assertNull(System.getProperty(toggle.systemProperty()), toggle.key());
        }
    }

    @Test void whatIsSavedIsReadBackAndApplied(@TempDir Path dir) {
        Chunks3Config.load(dir);
        EngineToggles.Toggle smooth = EngineToggles.ALL.getFirst();
        Chunks3Config.setSmooth(Chunks3Config.FarSmooth.ON);
        try {
            Chunks3Config.setDetail(20);
            Chunks3Config.setSharpness(Chunks3Config.Sharpness.SHARP);
            Chunks3Config.setToggle(smooth, true);
            Chunks3Config.FAR_DETAIL.set(4);
            Chunks3Config.load(dir);
            assertEquals(20, Chunks3Config.FAR_DETAIL.get());
            assertEquals(20, Far.detail(), "in effect at once");
            assertEquals(Chunks3Config.Sharpness.SHARP, Chunks3Config.FAR_SHARPNESS.get());
            assertEquals(Far.hole(Chunks3Config.Sharpness.SHARP.scale, 20), Far.hole());
            assertEquals("true", System.getProperty(smooth.systemProperty()));
            assertEquals(Chunks3Config.FarSmooth.ON, Chunks3Config.FAR_SMOOTH.get());
            assertEquals("true", System.getProperty("chunks3.far.smooth"));
        } finally {
            Chunks3Config.setDetail(Far.DEFAULT_DETAIL);
            Chunks3Config.setSharpness(Chunks3Config.Sharpness.FAST);
            Chunks3Config.setToggle(smooth, false);
            Chunks3Config.setSmooth(Chunks3Config.FarSmooth.OFF);
            Chunks3Config.load(dir);
        }
        assertNull(System.getProperty(smooth.systemProperty()));
        assertNull(System.getProperty("chunks3.far.smooth"), "the default leaves it unset: blocks everywhere");
        assertEquals(Far.DEFAULT_DETAIL, Far.detail());
    }

    /** Each setting saved before version 2 moves once to the sharpness that keeps the middle it had. */
    @Test void aSavedSharpnessFromBeforeKeepsThePictureItHad(@TempDir Path dir) throws Exception {
        Path file = dir.resolve("chunks3-client.properties");
        try {
            for (Chunks3Config.Sharpness old : Chunks3Config.Sharpness.values()) {
                if (old.name().equals("SHARPEST_PLUS")) continue;
                for (int detail = 4; detail <= Far.MAX_DETAIL; detail++) {
                    String setting = old + " at " + detail;
                    // The middle it had: the normal choices scaled the whole distance, to 24 columns at most.
                    long had = old.scale > 2.5 ? Math.clamp(Math.round(11 * old.scale), 25, Far.MAX_HOLE)
                            : Math.clamp(Math.round(Math.min(detail, 24) * old.scale), 4, Math.min(2 * detail, 24));
                    String now = detail <= 11 || old.scale > 2.5 ? old.name()
                            : had <= 11 ? "FAST" : had <= 14 ? "BALANCED" : had <= 18 ? "SHARP" : had <= 22 ? "SHARPEST" : "SHARPEST_PLUS";
                    Files.writeString(file, "farDetail=" + detail + "\nfarSharpness=" + old.name().toLowerCase(Locale.ROOT) + "\n");
                    Chunks3Config.load(dir);
                    assertEquals(now, Chunks3Config.FAR_SHARPNESS.get().name(), setting);
                    assertTrue(Far.hole() >= had, setting);
                    assertTrue(Files.readString(file).contains("settingsVersion=2"), setting);
                    // Once only: what is there now stays.
                    Chunks3Config.load(dir);
                    assertEquals(now, Chunks3Config.FAR_SHARPNESS.get().name(), setting);
                }
            }
            // No sharpness saved was Balanced.
            Files.writeString(file, "farDetail=16\n");
            Chunks3Config.load(dir);
            assertEquals("SHARPEST", Chunks3Config.FAR_SHARPNESS.get().name());
            // A choice made since the move is not moved again at a far distance.
            Chunks3Config.setSharpness(Chunks3Config.Sharpness.FAST);
            Chunks3Config.setDetail(22);
            Chunks3Config.load(dir);
            assertEquals(Chunks3Config.Sharpness.FAST, Chunks3Config.FAR_SHARPNESS.get());
            assertEquals(11, Far.hole());
        } finally {
            Files.deleteIfExists(file);
            Chunks3Config.load(dir);
            Chunks3Config.setSharpness(Chunks3Config.Sharpness.FAST);
            Chunks3Config.setDetail(Far.DEFAULT_DETAIL);
        }
    }
}

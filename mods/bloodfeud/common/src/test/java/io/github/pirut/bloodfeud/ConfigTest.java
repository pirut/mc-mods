package io.github.pirut.bloodfeud;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ConfigTest {
    @Test
    void titlesAreOnUntilTurnedOff(@TempDir Path dir) throws Exception {
        Path file = dir.resolve("bloodfeud.properties");
        assertTrue(Config.load(file).showTitles);
        assertTrue(Files.readString(file).contains("showTitles=true"));

        Files.writeString(file, "showTitles=false\n");
        Config off = Config.load(file);
        assertFalse(off.showTitles);
        // Loading writes the file out again in full: the choice has to survive that.
        assertTrue(Files.readString(file).contains("showTitles=false"));
        assertFalse(Config.load(file).showTitles);
    }
}

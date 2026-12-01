package io.github.pirut.chunks3.config;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.pirut.chunks3.config.LegacyFlags.Disposition;
import io.github.pirut.chunks3.config.LegacyFlags.Entry;
import io.github.pirut.chunks3.config.LegacyFlags.Impact;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashSet;
import java.util.List;
import java.util.Properties;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** Earth Platform's old {@code -Dearthplatform.*} engine flags: each is aliased to its {@code chunks3.*} twin, or listed as Earth's own. */
class LegacyFlagsTest {
    @AfterEach void restore() {
        LegacyFlags.reset(null);
        Chunks3Config.forgetStartup();
        ConfigImport.clearRegistered();
        System.clearProperty("earthplatform.far.gpuTimers");
        System.clearProperty("chunks3.far.gpuTimers");
        System.clearProperty("earthplatform.far.removedLongAgo");
    }

    private static Path root() {
        for (Path dir = Path.of("").toAbsolutePath(); dir != null; dir = dir.getParent()) {
            if (Files.isDirectory(dir.resolve("common")) && Files.isRegularFile(dir.resolve("FLAGS.md"))) return dir;
        }
        throw new IllegalStateException("mods/chunks3 not found from " + Path.of("").toAbsolutePath());
    }

    @Test void theInventoryIsWellFormed() {
        List<Entry> inventory = LegacyFlags.inventory();
        assertTrue(inventory.size() >= 100, "the inventory lists every flag Earth read: " + inventory.size());
        Set<String> seen = new HashSet<>();
        for (Entry entry : inventory) {
            assertTrue(seen.add(entry.oldKey()), "listed twice: " + entry.oldKey());
            assertTrue(entry.oldKey().startsWith("earthplatform."), entry.oldKey());
            switch (entry.disposition()) {
                case ALIAS -> assertEquals("chunks3." + entry.oldKey().substring("earthplatform.".length()), entry.newKey(), "twin of " + entry.oldKey());
                case RETAINED, REMOVED -> assertTrue(entry.newKey().isEmpty(), entry.oldKey() + " has no twin");
            }
        }
    }

    /** Every twin is a flag the engine reads, which FLAGS.md (in step with the engine's reads, see FlagsInSyncTest) documents. */
    @Test void everyAliasNamesADocumentedEngineFlag() throws IOException {
        String flags = Files.readString(root().resolve("FLAGS.md"));
        Set<String> documented = new HashSet<>();
        Matcher row = Pattern.compile("(?m)^\\| `(chunks3\\.[^`]+)`").matcher(flags);
        while (row.find()) documented.add(row.group(1));
        for (Entry entry : LegacyFlags.inventory()) {
            if (entry.disposition() == Disposition.ALIAS) assertTrue(documented.contains(entry.newKey()), entry.oldKey() + " becomes " + entry.newKey() + ", which FLAGS.md lacks");
        }
    }

    @Test void everyFlagThatChangesTheWorldIsAliased() {
        List<String> worldFlags = LegacyFlags.inventory().stream().filter(entry -> entry.impact() != Impact.NONE).map(Entry::oldKey).toList();
        assertTrue(worldFlags.containsAll(List.of("earthplatform.cubes.plainRandom", "earthplatform.cubes.fastBlobs", "earthplatform.cubic.buried")), worldFlags.toString());
        for (Entry entry : LegacyFlags.inventory()) {
            if (entry.impact() != Impact.NONE) assertEquals(Disposition.ALIAS, entry.disposition(), entry.oldKey() + " changes the world and needs a twin");
        }
    }

    @Test void anOldFlagSetsItsTwinAndTheValueIsEqual() {
        for (Entry entry : LegacyFlags.inventory()) {
            if (entry.disposition() != Disposition.ALIAS) continue;
            Properties given = new Properties();
            given.setProperty(entry.oldKey(), "probe-" + entry.oldKey());
            LegacyFlags.Report report = LegacyFlags.apply(given, LegacyFlags.inventory());
            assertEquals("probe-" + entry.oldKey(), given.getProperty(entry.newKey()), entry.oldKey());
            assertEquals(1, report.aliased().size(), entry.oldKey());
            assertTrue(report.warnings().isEmpty() && report.failures().isEmpty(), entry.oldKey());
        }
    }

    @Test void aRetainedFlagIsLeftToItsOwner() {
        Properties given = new Properties();
        given.setProperty("earthplatform.earth.offline", "true");
        given.setProperty("earthplatform.clouds.layered", "true");
        LegacyFlags.Report report = LegacyFlags.apply(given, LegacyFlags.inventory());
        assertEquals(Set.of("earthplatform.earth.offline", "earthplatform.clouds.layered"), given.stringPropertyNames());
        assertTrue(report.aliased().isEmpty() && report.warnings().isEmpty() && report.failures().isEmpty());
    }

    @Test void aNewFlagGivenToosWins() {
        Properties given = new Properties();
        given.setProperty("earthplatform.far.detail", "15");
        given.setProperty("chunks3.far.detail", "30");
        LegacyFlags.Report report = LegacyFlags.apply(given, LegacyFlags.inventory());
        assertEquals("30", given.getProperty("chunks3.far.detail"));
        assertTrue(report.aliased().isEmpty());
        assertEquals(1, report.warnings().size());
        assertTrue(report.warnings().getFirst().contains("chunks3.far.detail=30"), report.warnings().toString());

        Properties same = new Properties();
        same.setProperty("earthplatform.far.detail", "15");
        same.setProperty("chunks3.far.detail", "15");
        assertTrue(LegacyFlags.apply(same, LegacyFlags.inventory()).warnings().isEmpty(), "the same value twice says nothing");
    }

    @Test void anUnknownOldFlagIsWarnedAboutOnceAndStartupSucceeds(@TempDir Path dir) {
        System.setProperty("earthplatform.far.removedLongAgo", "1");
        System.setProperty("earthplatform.far.gpuTimers", "true");
        LegacyFlags.reset(null);
        for (boolean client : new boolean[] {false, true}) {
            Path config = dir.resolve(client ? "client" : "dedicated");
            assertDoesNotThrow(() -> Chunks3Config.startup(config, client));
            assertTrue(Files.isRegularFile(config.resolve("chunks3-server.properties")));
            assertEquals(client, Files.isRegularFile(config.resolve("chunks3-client.properties")));
        }
        LegacyFlags.Report report = LegacyFlags.startup();
        assertEquals("true", System.getProperty("chunks3.far.gpuTimers"), "an old performance flag still works");
        assertEquals(1, report.warnings().size());
        assertTrue(report.warnings().getFirst().contains("earthplatform.far.removedLongAgo"));
        assertTrue(LegacyFlags.hasNotes(), "the operators are told");
        assertTrue(LegacyFlags.takeNote().contains("removedLongAgo"));
        assertFalse(LegacyFlags.hasNotes(), "once");
        assertNull(LegacyFlags.takeNote());
        assertSame(report, LegacyFlags.startup(), "one pass per JVM");
    }

    private static final Entry REMOVED_SAVE = new Entry("earthplatform.cubic.oldFormat", "", Disposition.REMOVED, Impact.SAVE, "ServerCubeWorld", "", "off", "the save format it chose is gone");
    private static final Entry REMOVED_PERF = new Entry("earthplatform.far.oldSpeedup", "", Disposition.REMOVED, Impact.NONE, "FarRenderer", "", "on", "");

    @Test void aRemovedFlagThatChangesTheWorldStopsStartupOnBothSides(@TempDir Path dir) {
        LegacyFlags.reset(List.of(REMOVED_SAVE));
        System.setProperty("earthplatform.cubic.oldFormat", "true");
        try {
            for (boolean client : new boolean[] {false, true}) {
                Chunks3Config.forgetStartup();
                IllegalStateException stopped = assertThrows(IllegalStateException.class, () -> Chunks3Config.startup(dir, client), "client=" + client);
                assertTrue(stopped.getMessage().contains("earthplatform.cubic.oldFormat") && stopped.getMessage().contains("saves"), stopped.getMessage());
            }
            assertFalse(Files.exists(dir.resolve("chunks3-client.properties")), "nothing was read or written after the stop");
            assertFalse(Files.exists(dir.resolve("chunks3-server.properties")));
        } finally {
            System.clearProperty("earthplatform.cubic.oldFormat");
        }
    }

    @Test void aRemovedFlagThatChangesNothingOnlyWarns() {
        Properties given = new Properties();
        given.setProperty("earthplatform.far.oldSpeedup", "false");
        LegacyFlags.Report report = LegacyFlags.apply(given, List.of(REMOVED_PERF));
        assertFalse(report.failed());
        assertEquals(1, report.warnings().size());
    }
}

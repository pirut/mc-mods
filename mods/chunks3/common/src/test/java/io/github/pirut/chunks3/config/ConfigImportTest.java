package io.github.pirut.chunks3.config;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.pirut.chunks3.config.ConfigImporter.Side;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Properties;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * An older mod's settings reach Chunks3's files once, before they are read: absent, partial and explicit files,
 * invalid values, a restart, a client and a headless server. The importer here stands in for Earth Platform's, which
 * reads its own TOML and answers BALANCED where Chunks3's own default is FAST.
 */
class ConfigImportTest {
    /** A stand-in importer: what it says for each side, how often it was asked, and an error to fail with. */
    static final class Fake implements ConfigImporter {
        final String id;
        final Map<Side, Map<String, String>> says = new LinkedHashMap<>();
        final AtomicInteger asked = new AtomicInteger();
        volatile IOException failWith;

        Fake(String id) { this.id = id; }

        Fake client(String key, String value) { says.computeIfAbsent(Side.CLIENT, side -> new LinkedHashMap<>()).put(key, value); return this; }
        Fake server(String key, String value) { says.computeIfAbsent(Side.SERVER, side -> new LinkedHashMap<>()).put(key, value); return this; }

        @Override public String id() { return id; }

        @Override public Map<String, String> read(Path configDir, Side side) throws IOException {
            asked.incrementAndGet();
            if (failWith != null) throw failWith;
            return says.getOrDefault(side, Map.of());
        }
    }

    private static Fake earth() {
        return new Fake("earthplatform").client("farSharpness", "balanced").client("farDetail", "24").client("farSmooth", "off")
                .client("farTargetFps", "60").client("farTexturedLevels", "5").client("farBlockTextures", "true").server("chunkLoaderCubeLimit", "4096");
    }

    @AfterEach void restore() throws IOException {
        ConfigImport.clearRegistered();
        LegacyFlags.reset(null);
        Chunks3Config.forgetStartup();
        Path clean = Files.createTempDirectory("chunks3-restore");
        Chunks3Config.load(clean);
        Chunks3Config.loadServer(clean);
        try (var files = Files.walk(clean)) { files.sorted(java.util.Comparator.reverseOrder()).forEach(file -> file.toFile().delete()); }
    }

    private static Properties read(Path file) throws IOException {
        Properties out = new Properties();
        try (var in = Files.newBufferedReader(file)) { out.load(in); }
        return out;
    }

    @Test void filesAbsentTheOldSettingsBecomeTheSettingsAndBalancedStays(@TempDir Path dir) throws IOException {
        Fake earth = earth();
        ConfigImport.register(earth);
        Chunks3Config.startup(dir, true);

        Properties client = read(dir.resolve("chunks3-client.properties"));
        assertEquals("balanced", client.getProperty("farSharpness"));
        assertEquals("24", client.getProperty("farDetail"));
        assertEquals("off", client.getProperty("farSmooth"));
        assertEquals("60", client.getProperty("farTargetFps"));
        assertEquals("true", client.getProperty("farBlockTextures"));
        assertEquals("true", client.getProperty("farFade"), "what the importer did not say is Chunks3's default");
        assertEquals("4096", read(dir.resolve("chunks3-server.properties")).getProperty("chunkLoaderCubeLimit"));
        assertEquals(Chunks3Config.Sharpness.BALANCED, Chunks3Config.FAR_SHARPNESS.get());
        assertEquals(24, Chunks3Config.FAR_DETAIL.get());
        assertEquals(4096, Chunks3Config.CHUNK_LOADER_CUBES.get());
        Properties marker = read(dir.resolve("chunks3-import.properties"));
        assertEquals("done", marker.getProperty("client.earthplatform"));
        assertEquals("done", marker.getProperty("server.earthplatform"));
    }

    @Test void aRestartImportsNothingAgainAndChangesNoByte(@TempDir Path dir) throws IOException {
        Fake earth = earth();
        ConfigImport.register(earth);
        Chunks3Config.startup(dir, true);
        byte[] client = Files.readAllBytes(dir.resolve("chunks3-client.properties"));
        byte[] server = Files.readAllBytes(dir.resolve("chunks3-server.properties"));
        byte[] marker = Files.readAllBytes(dir.resolve("chunks3-import.properties"));
        int asked = earth.asked.get();
        // The person changes a setting in the file, then the game restarts: the old value is not brought back.
        Files.writeString(dir.resolve("chunks3-client.properties"), Files.readString(dir.resolve("chunks3-client.properties")).replace("farDetail=24", "farDetail=9"));
        Chunks3Config.forgetStartup();
        Chunks3Config.startup(dir, true);
        assertEquals(asked, earth.asked.get(), "asked once per side");
        assertEquals(9, Chunks3Config.FAR_DETAIL.get());
        assertTrue(read(dir.resolve("chunks3-client.properties")).getProperty("farDetail").equals("9"));
        assertEquals(new String(server), Files.readString(dir.resolve("chunks3-server.properties")));
        assertEquals(new String(marker), Files.readString(dir.resolve("chunks3-import.properties")));
        assertTrue(client.length > 0);
    }

    @Test void aPartialFileKeepsWhatAPersonSetAndTheDefaultsAreFilledIn(@TempDir Path dir) throws IOException {
        Files.writeString(dir.resolve("chunks3-client.properties"), """
                # my own notes stay
                farDetail=30
                farSharpness=fast
                farTargetFps=75
                """);
        ConfigImport.register(earth());
        Chunks3Config.startup(dir, true);
        Properties client = read(dir.resolve("chunks3-client.properties"));
        assertEquals("30", client.getProperty("farDetail"), "set by a person, differs from the default: kept");
        assertEquals("75", client.getProperty("farTargetFps"), "kept");
        assertEquals("balanced", client.getProperty("farSharpness"), "still Chunks3's default (FAST): a file Chunks3 wrote, so Earth's choice stands in");
        assertEquals("off", client.getProperty("farSmooth"), "missing: filled in");
        assertEquals("5", client.getProperty("farTexturedLevels"));
        assertTrue(Files.readString(dir.resolve("chunks3-client.properties")).startsWith("# my own notes stay\n"), "comments are not rewritten");
        assertEquals(30, Chunks3Config.FAR_DETAIL.get());
        assertEquals(Chunks3Config.Sharpness.BALANCED, Chunks3Config.FAR_SHARPNESS.get());
    }

    @Test void aFileTheEngineWroteBeforeTheModWasInstalledTakesTheModsSettings(@TempDir Path dir) throws IOException {
        Chunks3Config.startup(dir, true);
        assertEquals("fast", read(dir.resolve("chunks3-client.properties")).getProperty("farSharpness"), "Chunks3's own default, written on a first start");
        Chunks3Config.forgetStartup();
        ConfigImport.register(earth());
        Chunks3Config.startup(dir, true);
        assertEquals("balanced", read(dir.resolve("chunks3-client.properties")).getProperty("farSharpness"));
        assertEquals(Chunks3Config.Sharpness.BALANCED, Chunks3Config.FAR_SHARPNESS.get());
    }

    @Test void invalidValuesAreRefusedAndOthersStillImport(@TempDir Path dir) throws IOException {
        Fake bad = new Fake("earthplatform").client("farDetail", "banana").client("farSharpness", "huge").client("farTargetFps", "9999")
                .client("farFade", "maybe").client("nonsense", "1").client("farSmooth", "ON").server("chunkLoaderCubeLimit", "-5").server("zoomCubesEnabled", "yes");
        ConfigImport.register(bad);
        Chunks3Config.startup(dir, true);
        Properties client = read(dir.resolve("chunks3-client.properties"));
        assertEquals("11", client.getProperty("farDetail"), "not a number: the default");
        assertEquals("fast", client.getProperty("farSharpness"), "not a choice: the default");
        assertEquals("240", client.getProperty("farTargetFps"), "past the range: kept in range");
        assertEquals("true", client.getProperty("farFade"), "not true or false: the default");
        assertEquals("on", client.getProperty("farSmooth"), "any case");
        assertFalse(client.containsKey("nonsense"));
        Properties server = read(dir.resolve("chunks3-server.properties"));
        assertEquals("0", server.getProperty("chunkLoaderCubeLimit"));
        assertEquals("true", server.getProperty("zoomCubesEnabled"));
    }

    @Test void anImporterThatCannotReadIsAskedAgainNextStart(@TempDir Path dir) throws IOException {
        Fake earth = earth();
        earth.failWith = new IOException("earthplatform-client.toml is cut off");
        ConfigImport.register(earth);
        Chunks3Config.startup(dir, true);
        assertFalse(Files.exists(dir.resolve("chunks3-import.properties")), "nothing is recorded");
        assertEquals("fast", read(dir.resolve("chunks3-client.properties")).getProperty("farSharpness"), "the game starts with Chunks3's own defaults meanwhile");
        earth.failWith = null;
        Chunks3Config.forgetStartup();
        Chunks3Config.startup(dir, true);
        assertEquals("balanced", read(dir.resolve("chunks3-client.properties")).getProperty("farSharpness"));
        assertEquals("done", read(dir.resolve("chunks3-import.properties")).getProperty("client.earthplatform"));
    }

    @Test void aHeadlessServerImportsOnlyTheServerSide(@TempDir Path dir) throws IOException {
        Fake earth = earth();
        ConfigImport.register(earth);
        Chunks3Config.startup(dir, false);
        assertFalse(Files.exists(dir.resolve("chunks3-client.properties")), "a dedicated server has no client settings");
        assertEquals("4096", read(dir.resolve("chunks3-server.properties")).getProperty("chunkLoaderCubeLimit"));
        Properties marker = read(dir.resolve("chunks3-import.properties"));
        assertEquals("done", marker.getProperty("server.earthplatform"));
        assertFalse(marker.containsKey("client.earthplatform"));
        assertEquals(1, earth.asked.get());
    }

    @Test void aClientThenImportsTheClientSideLaterOnTheSameFolder(@TempDir Path dir) throws IOException {
        ConfigImport.register(earth());
        Chunks3Config.startup(dir, false);
        Chunks3Config.forgetStartup();
        Chunks3Config.startup(dir, true);
        assertEquals("balanced", read(dir.resolve("chunks3-client.properties")).getProperty("farSharpness"));
    }

    @Test void startupAsksOncePerFolderEvenWhenBothEntryPointsCallIt(@TempDir Path dir) {
        Fake earth = earth();
        ConfigImport.register(earth);
        Chunks3Config.startup(dir, true);
        Chunks3Config.startup(dir, true);
        Chunks3Config.startup(dir, false);
        assertEquals(2, earth.asked.get(), "client and server, once each");
    }

    @Test void theFirstImporterToSayAValueWinsAndTwoOfOneIdAreOne(@TempDir Path dir) throws IOException {
        ConfigImport.register(new Fake("a").client("farDetail", "20"));
        ConfigImport.register(new Fake("b").client("farDetail", "40").client("farTargetFps", "30"));
        ConfigImport.register(new Fake("a").client("farDetail", "99"));
        Chunks3Config.startup(dir, true);
        Properties client = read(dir.resolve("chunks3-client.properties"));
        assertEquals("20", client.getProperty("farDetail"));
        assertEquals("30", client.getProperty("farTargetFps"));
    }

    @Test void aWriteThatFailsLeavesNoMarkerAndNoStagedFile(@TempDir Path dir) throws IOException {
        // A folder where the file belongs: the staged file cannot replace it.
        Files.createDirectories(dir.resolve("chunks3-client.properties").resolve("inside"));
        ConfigImport.register(earth());
        ConfigImport.run(dir, Side.CLIENT);
        assertFalse(Files.exists(dir.resolve("chunks3-import.properties")));
        try (var names = Files.list(dir)) {
            assertEquals(List.of("chunks3-client.properties"), names.map(path -> path.getFileName().toString()).toList(), "no .tmp left behind");
        }
    }

    @Test void anUnreadableFileIsLeftAloneAndTheImportWaits(@TempDir Path dir) throws IOException {
        Files.writeString(dir.resolve("chunks3-client.properties"), "farDetail=\\u12\n");
        ConfigImport.register(earth());
        ConfigImport.run(dir, Side.CLIENT);
        assertEquals("farDetail=\\u12\n", Files.readString(dir.resolve("chunks3-client.properties")));
        assertFalse(Files.exists(dir.resolve("chunks3-import.properties")));
    }

    @Test void patchReplacesKeysKeepsEverythingElseAndAppendsTheMissing() {
        List<String> lines = List.of("# note", "farDetail = 5", "", "  farFade:true", "other=1", "farDetail=6");
        Map<String, String> values = new LinkedHashMap<>();
        values.put("farDetail", "9");
        values.put("farFade", "false");
        values.put("farSmooth", "on");
        assertEquals(List.of("# note", "farDetail=9", "", "farFade=false", "other=1", "farDetail=9", "farSmooth=on"), ConfigImport.patch(lines, values));
    }
}

package io.github.pirut.chunks3.config;

import io.github.pirut.chunks3.Cubic;
import io.github.pirut.chunks3.config.ConfigImporter.Side;
import java.io.IOException;
import java.io.Reader;
import java.io.StringReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Properties;
import java.util.ServiceLoader;
import java.util.Set;
import java.util.concurrent.CopyOnWriteArrayList;

/**
 * Offers each {@link ConfigImporter}'s older settings to the settings files once, before {@link Chunks3Config}
 * reads them. A value a person already set stays; a missing one is filled in, and so is one still at its default
 * (a file Chunks3 wrote itself, before the importing mod was installed). The write is staged and atomic; the
 * import is recorded in {@code config/chunks3-import.properties} only after it, so an interrupted import is
 * tried again and one that finished never runs twice.
 */
public final class ConfigImport {
    private ConfigImport() {}

    static final String MARKER = "chunks3-import.properties";
    private static final List<ConfigImporter> REGISTERED = new CopyOnWriteArrayList<>();

    /** Adds an importer in code, for a mod that cannot declare a service. Offered at the next {@link #run}. */
    public static void register(ConfigImporter importer) { REGISTERED.add(importer); }

    static void clearRegistered() { REGISTERED.clear(); }

    /** The importers, registered ones first, then services; one per {@link ConfigImporter#id}. */
    static List<ConfigImporter> importers() {
        Map<String, ConfigImporter> byId = new LinkedHashMap<>();
        for (ConfigImporter importer : REGISTERED) byId.putIfAbsent(importer.id(), importer);
        try {
            for (ConfigImporter importer : ServiceLoader.load(ConfigImporter.class, ConfigImporter.class.getClassLoader())) byId.putIfAbsent(importer.id(), importer);
        } catch (java.util.ServiceConfigurationError failure) {
            Cubic.LOGGER.warn("Could not load a Chunks3 settings importer; its settings are not imported", failure);
        }
        return new ArrayList<>(byId.values());
    }

    /** Imports for one side, for the importers that have not finished it. Never throws. */
    public static synchronized void run(Path configDir, Side side) {
        try {
            doRun(configDir, side);
        } catch (RuntimeException | IOException failure) {
            Cubic.LOGGER.warn("Could not import older {} settings into Chunks3; they will be tried again at the next start", side.name().toLowerCase(java.util.Locale.ROOT), failure);
        }
    }

    private static void doRun(Path configDir, Side side) throws IOException {
        Properties marker = readMarker(configDir);
        String sideName = side.name().toLowerCase(java.util.Locale.ROOT);
        List<ConfigImporter> pending = new ArrayList<>();
        for (ConfigImporter importer : importers()) if (!"done".equals(marker.getProperty(sideName + "." + importer.id()))) pending.add(importer);
        if (pending.isEmpty()) return;

        Path target = configDir.resolve(side == Side.CLIENT ? Chunks3Config.CLIENT_FILE : Chunks3Config.SERVER_FILE);
        boolean found = Files.isRegularFile(target);
        List<String> lines = found ? Files.readAllLines(target, StandardCharsets.UTF_8) : List.of();
        Properties existing = new Properties();
        if (found) {
            try (Reader in = new StringReader(String.join("\n", lines))) { existing.load(in); }
            catch (IllegalArgumentException malformed) {
                Cubic.LOGGER.warn("{} is not readable ({}); older {} settings are left out of it for now", target, malformed.getMessage(), sideName);
                return;
            }
        }
        Map<String, String> defaults = Chunks3Config.defaults(side);
        boolean generatedDefaults = found && lines.equals(side == Side.CLIENT
                ? Chunks3Config.clientLines(defaults) : Chunks3Config.serverLines(defaults));
        Map<String, String> toWrite = new LinkedHashMap<>();
        Set<String> finished = new LinkedHashSet<>();
        for (ConfigImporter importer : pending) {
            Map<String, String> values;
            try {
                values = importer.read(configDir, side);
            } catch (IOException | RuntimeException failure) {
                Cubic.LOGGER.warn("Could not read {}'s older {} settings; they will be tried again at the next start", importer.id(), sideName, failure);
                continue;
            }
            for (Map.Entry<String, String> entry : values.entrySet()) {
                String key = entry.getKey();
                String value = Chunks3Config.normalize(side, key, entry.getValue());
                if (value == null) {
                    Cubic.LOGGER.warn("{}'s older setting {} = '{}' is not valid for Chunks3; the default stands", importer.id(), key, entry.getValue());
                    continue;
                }
                String have = existing.getProperty(key);
                String haveValue = have == null ? null : Chunks3Config.normalize(side, key, have);
                // A value in an edited file is explicit, even when it matches the engine default.
                if (have != null && !generatedDefaults) continue;
                if (!value.equals(haveValue)) toWrite.putIfAbsent(key, value);
            }
            finished.add(importer.id());
        }
        if (!found) {
            Map<String, String> all = new LinkedHashMap<>(defaults);
            all.putAll(toWrite);
            AtomicFiles.write(target, side == Side.CLIENT ? Chunks3Config.clientLines(all) : Chunks3Config.serverLines(all));
        } else if (!toWrite.isEmpty()) {
            AtomicFiles.write(target, patch(lines, toWrite));
        }
        if (finished.isEmpty()) return;
        for (String id : finished) marker.setProperty(sideName + "." + id, "done");
        List<String> out = new ArrayList<>();
        out.add("# Which older settings Chunks3 has already imported. Delete a line to import again; the files themselves are never read back from here.");
        for (String name : new java.util.TreeSet<>(marker.stringPropertyNames())) out.add(name + "=" + marker.getProperty(name));
        AtomicFiles.write(configDir.resolve(MARKER), out);
    }

    private static Properties readMarker(Path configDir) {
        Properties marker = new Properties();
        Path file = configDir.resolve(MARKER);
        if (Files.isRegularFile(file)) {
            try (Reader in = Files.newBufferedReader(file, StandardCharsets.UTF_8)) { marker.load(in); }
            catch (IOException | IllegalArgumentException failure) { Cubic.LOGGER.warn("Could not read {}; importing again", file, failure); }
        }
        return marker;
    }

    /** The file's lines with each key's value replaced, and keys it lacks added at the end; comments and other lines stay as they were. */
    static List<String> patch(List<String> lines, Map<String, String> values) {
        Set<String> missing = new LinkedHashSet<>(values.keySet());
        List<String> out = new ArrayList<>();
        for (String line : lines) {
            String key = keyOf(line);
            if (key != null && values.containsKey(key)) {
                out.add(key + "=" + values.get(key));
                missing.remove(key);
            } else out.add(line);
        }
        for (String key : missing) out.add(key + "=" + values.get(key));
        return out;
    }

    private static String keyOf(String line) {
        String trimmed = line.stripLeading();
        if (trimmed.isEmpty() || trimmed.startsWith("#") || trimmed.startsWith("!")) return null;
        int end = 0;
        while (end < trimmed.length() && "=: \t".indexOf(trimmed.charAt(end)) < 0) end++;
        return trimmed.substring(0, end);
    }
}

package io.github.pirut.chunks3.config;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.junit.jupiter.api.Test;

/**
 * A player-facing switch is listed three times: in {@link EngineToggles}, in {@code FLAGS.md} and in the language
 * file (a name and a description). Adding one in one place and forgetting the others fails here. Read from the
 * source tree; the tests run in {@code mods/chunks3/neoforge}.
 */
class FlagsInSyncTest {
    private static Path root() {
        for (Path dir = Path.of("").toAbsolutePath(); dir != null; dir = dir.getParent()) {
            if (Files.isDirectory(dir.resolve("common")) && Files.isRegularFile(dir.resolve("FLAGS.md"))) return dir;
        }
        throw new IllegalStateException("mods/chunks3 not found from " + Path.of("").toAbsolutePath());
    }

    @Test void everyToggleIsInFlagsMdAndTheLanguageFile() throws IOException {
        String flags = Files.readString(root().resolve("FLAGS.md"));
        JsonObject lang = JsonParser.parseString(Files.readString(root().resolve("common/src/main/resources/assets/chunks3/lang/en_us.json"))).getAsJsonObject();
        List<String> missing = new ArrayList<>();
        for (EngineToggles.Toggle toggle : EngineToggles.ALL) {
            if (!flags.contains("| `" + toggle.systemProperty() + "` |")) missing.add("FLAGS.md row for " + toggle.systemProperty());
            if (!lang.has(toggle.langKey())) missing.add("language key " + toggle.langKey());
            if (!lang.has(toggle.langKey() + ".tooltip")) missing.add("language key " + toggle.langKey() + ".tooltip");
        }
        assertTrue(missing.isEmpty(), "toggles missing from the docs or the language file: " + missing);
    }

    /** A read of a {@code chunks3.*} system property: the JDK's four readers (fully qualified or not), given the name as a literal. */
    private static final Pattern PROPERTY_READ = Pattern.compile(
            "(?:System\\s*\\.\\s*getProperty|Boolean\\s*\\.\\s*getBoolean|Integer\\s*\\.\\s*getInteger|Long\\s*\\.\\s*getLong)\\s*\\(\\s*\"(chunks3\\.[^\"]+)\"");

    @Test void flagsMdRowsAreExactlyTheSystemPropertiesTheEngineReads() throws IOException {
        Set<String> read = new TreeSet<>();
        try (var files = Files.walk(root().resolve("common/src/main/java"))) {
            for (Path file : files.filter(f -> f.toString().endsWith(".java")).toList()) {
                Matcher found = PROPERTY_READ.matcher(Files.readString(file));
                while (found.find()) read.add(found.group(1));
            }
        }
        // The switches are read by name through Chunks3Config (System.getProperty(toggle.systemProperty())).
        for (EngineToggles.Toggle toggle : EngineToggles.ALL) read.add(toggle.systemProperty());
        assertTrue(read.size() > 20, "the scan found only " + read.size() + " reads; it has stopped matching the engine's code");

        Set<String> documented = new TreeSet<>();
        Matcher row = Pattern.compile("(?m)^\\| `(chunks3\\.[^`]+)`").matcher(Files.readString(root().resolve("FLAGS.md")));
        while (row.find()) documented.add(row.group(1));

        Set<String> undocumented = new TreeSet<>(read);
        undocumented.removeAll(documented);
        Set<String> unread = new TreeSet<>(documented);
        unread.removeAll(read);
        assertEquals(Set.of(), undocumented, "read by the engine but missing from FLAGS.md");
        assertEquals(Set.of(), unread, "in FLAGS.md but not read by the engine");
    }

    @Test void everyFlagsMdRowNamesAFlagTheEngineReads() throws IOException {
        // The reverse needs the code: each row's "Read in" class must exist (a flag moved or removed leaves a stale row).
        Path sources = root().resolve("common/src/main/java");
        List<String> stale = new ArrayList<>();
        List<String> classes;
        try (var files = Files.walk(sources)) {
            classes = files.map(file -> file.getFileName().toString()).filter(name -> name.endsWith(".java")).map(name -> name.replace(".java", "")).toList();
        }
        for (String line : Files.readAllLines(root().resolve("FLAGS.md"))) {
            if (!line.startsWith("| `chunks3.")) continue;
            String[] cells = line.split("\\|");
            String flag = cells[1].trim().replace("`", "");
            String readIn = cells[cells.length - 1].trim();
            for (String name : readIn.split(",")) {
                String cls = name.trim().replace("`", "").replaceAll("\\(.*", "").replaceAll("\\..*", "").trim();
                if (!cls.isEmpty() && !classes.contains(cls)) stale.add(flag + " is read in " + cls + ", which is not in the engine");
            }
        }
        assertTrue(stale.isEmpty(), String.join("\n", stale));
    }
}

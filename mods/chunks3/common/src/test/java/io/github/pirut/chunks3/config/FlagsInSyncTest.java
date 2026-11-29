package io.github.pirut.chunks3.config;

import static org.junit.jupiter.api.Assertions.assertTrue;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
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

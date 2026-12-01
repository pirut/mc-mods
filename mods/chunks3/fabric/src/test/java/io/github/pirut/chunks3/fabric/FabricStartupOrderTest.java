package io.github.pirut.chunks3.fabric;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;

/**
 * Fabric runs its main entry point before the client's, even on a client, so the main one reads the client's
 * settings too, ahead of everything it does; the client's entry point calls the same {@code Chunks3Config.startup},
 * which does nothing the second time. Pinned here: both call it first, the main one says which side it is on, and
 * nothing reads the settings files or the old flags by another route.
 */
class FabricStartupOrderTest {
    private static Path root() {
        for (Path dir = Path.of("").toAbsolutePath(); dir != null; dir = dir.getParent()) {
            if (Files.isDirectory(dir.resolve("common")) && Files.isRegularFile(dir.resolve("FLAGS.md"))) return dir;
        }
        throw new IllegalStateException("mods/chunks3 not found from " + Path.of("").toAbsolutePath());
    }

    private static String code(String relative) throws IOException {
        return Files.readString(root().resolve(relative)).replaceAll("(?s)/\\*.*?\\*/", "").replaceAll("(?m)//.*$", "");
    }

    /** The statements of {@code method}'s body, in order. */
    private static List<String> statements(String source, String method) {
        int open = source.indexOf(method);
        assertTrue(open >= 0, method + " exists");
        int i = source.indexOf('{', open) + 1, depth = 1, start = i;
        List<String> out = new ArrayList<>();
        for (; depth > 0; i++) {
            char c = source.charAt(i);
            if (c == '{') depth++;
            else if (c == '}') depth--;
            else if (c == ';' && depth == 1) { out.add(source.substring(start, i + 1).replaceAll("\\s+", " ").trim()); start = i + 1; }
        }
        return out;
    }

    @Test void theMainEntryPointReadsTheSettingsFirstAndKnowsWhetherItIsAClient() throws IOException {
        List<String> main = statements(code("fabric/src/main/java/io/github/pirut/chunks3/fabric/Chunks3Fabric.java"), "public void onInitialize()");
        assertEquals("io.github.pirut.chunks3.config.Chunks3Config.startup(FabricLoader.getInstance().getConfigDir(), FabricLoader.getInstance().getEnvironmentType() == net.fabricmc.api.EnvType.CLIENT);",
                main.getFirst());
    }

    @Test void theClientEntryPointCallsTheSameStartupFirst() throws IOException {
        List<String> client = statements(code("fabric/src/main/java/io/github/pirut/chunks3/fabric/Chunks3FabricClient.java"), "public void onInitializeClient()");
        assertEquals("Chunks3Config.startup(FabricLoader.getInstance().getConfigDir(), true);", client.getFirst());
    }

    @Test void noOtherEntryReadsTheFilesOrTheOldFlagsItself() throws IOException {
        try (var files = Files.walk(root().resolve("fabric/src/main/java"))) {
            for (Path file : files.filter(f -> f.toString().endsWith(".java")).toList()) {
                String code = Files.readString(file).replaceAll("(?s)/\\*.*?\\*/", "").replaceAll("(?m)//.*$", "");
                assertFalse(code.contains("Chunks3Config.load(") || code.contains("Chunks3Config.loadServer("), file.getFileName() + " reads a settings file outside Chunks3Config.startup");
                assertFalse(code.contains("\"earthplatform."), file.getFileName() + " reads an old flag itself instead of LegacyFlags");
            }
        }
    }
}

package io.github.pirut.chunks3.neoforge;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.junit.jupiter.api.Test;

/**
 * NeoForge reads the engine's settings in the mod's constructor, on a client and a dedicated server alike, before
 * anything else of the engine runs; {@code Chunks3Config.startup} (tested in common) does the work, so what this
 * pins is that the constructor calls it first, with the side it runs on, and that nothing reads the files by another route.
 */
class NeoForgeStartupOrderTest {
    private static Path root() {
        for (Path dir = Path.of("").toAbsolutePath(); dir != null; dir = dir.getParent()) {
            if (Files.isDirectory(dir.resolve("common")) && Files.isRegularFile(dir.resolve("FLAGS.md"))) return dir;
        }
        throw new IllegalStateException("mods/chunks3 not found from " + Path.of("").toAbsolutePath());
    }

    private static String code(String relative) throws IOException {
        return Files.readString(root().resolve(relative)).replaceAll("(?s)/\\*.*?\\*/", "").replaceAll("(?m)//.*$", "");
    }

    /** The statements of the first constructor of {@code className}, in order. */
    private static List<String> constructorStatements(String source, String className) {
        Matcher open = Pattern.compile("public\\s+" + className + "\\s*\\([^)]*\\)\\s*\\{").matcher(source);
        assertTrue(open.find(), className + " has a constructor");
        int depth = 1, i = open.end(), start = i;
        List<String> statements = new ArrayList<>();
        for (; depth > 0; i++) {
            char c = source.charAt(i);
            if (c == '{') depth++;
            else if (c == '}') depth--;
            else if (c == ';' && depth == 1) { statements.add(source.substring(start, i + 1).trim()); start = i + 1; }
        }
        return statements;
    }

    @Test void theConstructorReadsTheSettingsFirstWithTheSideItRunsOn() throws IOException {
        List<String> statements = constructorStatements(code("neoforge/src/main/java/io/github/pirut/chunks3/neoforge/Chunks3NeoForge.java"), "Chunks3NeoForge");
        assertEquals("io.github.pirut.chunks3.config.Chunks3Config.startup(net.neoforged.fml.loading.FMLPaths.CONFIGDIR.get(), dist.isClient());", statements.getFirst().replaceAll("\\s+", " "));
        assertTrue(statements.stream().anyMatch(s -> s.startsWith("if (dist.isClient()) NeoForgeClientEvents.construct(container);")), "the client's screen is registered after");
    }

    @Test void noOtherEntryReadsTheFilesOrTheOldFlagsItself() throws IOException {
        Path sources = root().resolve("neoforge/src/main/java");
        try (var files = Files.walk(sources)) {
            for (Path file : files.filter(f -> f.toString().endsWith(".java")).toList()) {
                String code = Files.readString(file).replaceAll("(?s)/\\*.*?\\*/", "").replaceAll("(?m)//.*$", "");
                assertFalse(code.contains("Chunks3Config.load(") || code.contains("Chunks3Config.loadServer("), file.getFileName() + " reads a settings file outside Chunks3Config.startup");
                assertFalse(code.contains("\"earthplatform."), file.getFileName() + " reads an old flag itself instead of LegacyFlags");
            }
        }
    }

    @Test void theClientSetupReadsNothingAndKeepsTheConfigScreen() throws IOException {
        String client = code("neoforge/src/main/java/io/github/pirut/chunks3/neoforge/NeoForgeClientEvents.java");
        int construct = client.indexOf("static void construct(");
        String body = client.substring(construct, client.indexOf("\n    }", construct));
        assertTrue(body.contains("registerExtensionPoint(net.neoforged.neoforge.client.gui.IConfigScreenFactory.class"), "Mods > Chunks3 > Config stays");
        assertFalse(body.contains("Chunks3Config.load"), "the constructor's startup call already read the settings");
    }
}

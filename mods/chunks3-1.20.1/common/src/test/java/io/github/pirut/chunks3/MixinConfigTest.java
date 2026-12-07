package io.github.pirut.chunks3;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;
import java.util.regex.Pattern;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;

/**
 * Mixin configs and where they are registered. Each config is named once in {@code mixin_configs} of the mod's
 * {@code gradle.properties}, which the Forge 1.20.1 build writes to the jar manifest's {@code MixinConfigs}, and
 * nothing that is not a mixin sits in a config's package (Mixin refuses to load such a class), nor a mixin that uses
 * client classes in the lists every side loads. Read from the source tree: the tests run in the NeoForge project,
 * whose working directory is {@code mods/chunks3-1.20.1/forge}.
 */
class MixinConfigTest {
    private static final String MOD_ID = "chunks3";
    /** Packages only a client has: a mixin every side loads must not name them. */
    private static final List<String> CLIENT_PACKAGES = List.of("net.minecraft.client.", "com.mojang.blaze3d.", "io.github.pirut.chunks3.client.");
    private static final Set<String> COMMON = Set.of("chunks3.mixins.json", "chunks3.compat.mixins.json", "chunks3.axiom.mixins.json"),
            FORGE = Set.of("chunks3.forge.mixins.json", "chunks3.create.mixins.json");

    private static Path root() {
        for (Path dir = Path.of("").toAbsolutePath(); dir != null; dir = dir.getParent()) {
            if (Files.isDirectory(dir.resolve("common")) && Files.isRegularFile(dir.resolve("FLAGS.md"))) return dir;
        }
        throw new IllegalStateException("mods/chunks3-1.20.1 not found from " + Path.of("").toAbsolutePath());
    }

    private static List<Path> sourceRoots() {
        return List.of(root().resolve("common/src/main/java"), root().resolve("forge/src/main/java"));
    }

    private static List<Path> resourceDirs() {
        return List.of(root().resolve("common/src/main/resources"), root().resolve("forge/src/main/resources"));
    }

    private static JsonObject config(String name) throws IOException {
        for (Path dir : resourceDirs()) {
            Path file = dir.resolve(name);
            if (Files.isRegularFile(file)) return JsonParser.parseString(Files.readString(file)).getAsJsonObject();
        }
        throw new AssertionError(name + " is registered but no such file is in any loader's resources");
    }

    private static List<String> registeredInForge() throws IOException {
        java.util.Properties properties = new java.util.Properties();
        try (var in = Files.newBufferedReader(root().resolve("gradle.properties"))) { properties.load(in); }
        List<String> values = new ArrayList<>();
        for (String name : properties.getProperty("mixin_configs", "").split(",")) if (!name.isBlank()) values.add(name.trim());
        return values;
    }

    private static Set<String> union(Set<String> a, Set<String> b) {
        Set<String> all = new TreeSet<>(a);
        all.addAll(b);
        return all;
    }

    @Test void forgeRegistersEachConfigOnce() throws Exception {
        List<String> forge = registeredInForge();
        assertEquals(forge.size(), new HashSet<>(forge).size(), "a config is named twice in mixin_configs: " + forge);
        assertEquals(union(COMMON, FORGE), new TreeSet<>(forge));
    }

    @Test void everyConfigFileIsRegistered() throws Exception {
        Set<String> everyFile = new TreeSet<>();
        for (Path dir : resourceDirs()) {
            try (Stream<Path> files = Files.list(dir)) {
                files.map(file -> file.getFileName().toString()).filter(name -> name.endsWith(".mixins.json")).forEach(everyFile::add);
            }
        }
        assertEquals(union(COMMON, FORGE), everyFile, "a mixin config the jar manifest doesn't name, or one listed here that is not there");
    }

    @Test void everyListedMixinExistsOnceAndNothingElseSitsInItsPackage() throws Exception {
        for (String name : union(COMMON, FORGE)) {
            JsonObject config = config(name);
            String pkg = config.get("package").getAsString();
            List<String> listed = new ArrayList<>();
            for (String list : List.of("mixins", "client", "server")) {
                if (config.has(list)) for (JsonElement element : config.getAsJsonArray(list)) listed.add(element.getAsString());
            }
            assertEquals(listed.size(), new HashSet<>(listed).size(), name + " lists a mixin twice");
            Set<String> files = new TreeSet<>();
            for (Path sources : sourceRoots()) {
                Path dir = sources.resolve(pkg.replace('.', '/'));
                if (!Files.isDirectory(dir)) continue;
                try (Stream<Path> found = Files.walk(dir)) {
                    // A package inside this one that another config holds (the hooks into other mods) is that config's to list.
                    found.filter(file -> file.toString().endsWith(".java")).filter(file -> !inAnotherConfig(file, sources, pkg, name)).forEach(file -> files.add(dir.relativize(file).toString().replace(java.io.File.separatorChar, '.').replaceAll("\\.java$", "")));
                }
            }
            assertEquals(new TreeSet<>(listed), files, name + ": a listed mixin with no source in " + pkg + ", or a class there that no list names (Mixin refuses to load an application class from a mixin package)");
            String plugin = config.has("plugin") ? config.get("plugin").getAsString() : null;
            if (plugin != null) assertFalse(plugin.startsWith(pkg + "."), name + " has its plugin inside its own mixin package");
        }
    }

    private static boolean inAnotherConfig(Path file, Path sources, String pkg, String name) {
        try {
            for (String other : union(COMMON, FORGE)) {
                if (other.equals(name)) continue;
                String otherPkg = config(other).get("package").getAsString();
                if (otherPkg.startsWith(pkg + ".") && file.startsWith(sources.resolve(otherPkg.replace('.', '/')))) return true;
            }
            return false;
        } catch (IOException failure) {
            throw new java.io.UncheckedIOException(failure);
        }
    }

    @Test void mixinsEverySideLoadsUseNoClientClasses() throws Exception {
        for (String name : union(COMMON, FORGE)) {
            JsonObject config = config(name);
            String pkg = config.get("package").getAsString();
            for (String list : List.of("mixins", "server")) {
                if (!config.has(list)) continue;
                JsonArray mixins = config.getAsJsonArray(list);
                for (JsonElement element : mixins) {
                    String relative = pkg.replace('.', '/') + "/" + element.getAsString().replace('.', '/') + ".java";
                    Path source = sourceRoots().stream().map(dir -> dir.resolve(relative)).filter(Files::isRegularFile).findFirst().orElseThrow();
                    String text = Files.readString(source);
                    // Imported or written out in full; either loads the class.
                    boolean usesClient = CLIENT_PACKAGES.stream().anyMatch(text::contains);
                    assertFalse(usesClient, name + " lists " + element.getAsString() + " under \"" + list + "\" but it uses client classes: move it to \"client\"");
                }
            }
        }
    }
}

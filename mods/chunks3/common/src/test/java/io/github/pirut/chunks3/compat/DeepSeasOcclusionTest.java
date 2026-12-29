package io.github.pirut.chunks3.compat;

import com.google.gson.JsonElement;
import com.google.gson.JsonParser;
import java.io.InputStream;
import java.net.URL;
import java.net.URLClassLoader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.TimeUnit;
import java.util.jar.JarFile;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.zip.ZipFile;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.junit.jupiter.api.io.TempDir;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.MethodInsnNode;
import static org.junit.jupiter.api.Assertions.*;

/**
 * Deep Seas is not in the repository (all rights reserved), so stand-ins of ours answer for its two
 * methods. With its jar in {@code EARTH_COMPAT_JARS} the compile tests run its real patch as well.
 */
public class DeepSeasOcclusionTest {
    private static final String UNIFORMS = "uniform sampler2D SableCloseSampler;\nuniform sampler2D SableFarSampler;\n"
            + "uniform float SableWaterOcclusionEnabled;\n";
    private static final String WATER = "#version 150\nout vec4 c;\nvoid main() {\n    c = vec4(1.0);\n}\n";
    private static final String VERTEX = "#version 150\nvoid main() {\n    gl_Position = vec4(0.0);\n}\n";

    static int applied, bound;
    static String scaleGiven;

    public enum Stage { VERTEX, GEOMETRY, FRAGMENT }

    public static final class Patch {
        public static String apply(String source, boolean atStart, String scale) {
            applied++;
            scaleGiven = scale;
            if (source.contains("SableWaterOcclusionEnabled")) return source;
            Matcher main = Pattern.compile("void\\s+main\\s*\\(\\s*\\)\\s*\\{").matcher(source);
            if (!main.find()) return source;
            String test = "\n    if (SableWaterOcclusionEnabled > 0.0 && gl_FragCoord.z > texelFetch(SableCloseSampler, ivec2(gl_FragCoord.xy), 0).r"
                    + " && gl_FragCoord.z < texelFetch(SableFarSampler, ivec2(gl_FragCoord.xy), 0).r) discard;";
            String body = source.substring(0, main.start()) + UNIFORMS + source.substring(main.start(), main.end()) + test;
            return body + source.substring(main.end());
        }
    }

    public static final class Bridge {
        public static void applyToProgram(int program, boolean translucent) { bound = program; }
    }

    public static final class ChangedPatch {
        public static String apply(String source) { return "changed"; }
    }

    public static final class ThrowingPatch {
        public static String apply(String source, boolean atStart, String scale) {
            applied++;
            throw new IllegalStateException("changed inside");
        }
    }

    public static final class ThrowingBridge {
        public static void applyToProgram(int program, boolean translucent) {
            bound++;
            throw new NoSuchFieldError("gone");
        }
    }

    @BeforeEach void reset() {
        applied = 0;
        bound = 0;
        scaleGiven = null;
    }

    private static DeepSeasOcclusion with(Class<?> patch, Class<?> bridge, String failure) {
        return new DeepSeasOcclusion(name -> {
            Class<?> found = name.equals(DeepSeasOcclusion.PATCH) ? patch : bridge;
            if (found == null) throw new ClassNotFoundException(name);
            return found;
        }, stages -> failure);
    }

    @Test void patchesOnlyTheTranslucentTerrain() {
        DeepSeasOcclusion occlusion = with(Patch.class, Bridge.class, null);
        Map<Stage, String> stages = new HashMap<>();
        stages.put(Stage.VERTEX, VERTEX);
        stages.put(Stage.GEOMETRY, null);
        stages.put(Stage.FRAGMENT, WATER);
        for (String other : List.of("terrain_solid", "terrain_translucent (far terrain)", "gbuffers_water (far terrain)", "moving_block"))
            assertSame(stages, occlusion.packTerrain(other, stages), other);
        assertEquals("#version 150\n", occlusion.coreFragment("rendertype_solid", "#version 150\n"));
        assertEquals(0, applied);

        Map<Stage, String> patched = occlusion.packTerrain("terrain_translucent", stages);
        assertNotSame(stages, patched);
        assertTrue(patched.get(Stage.FRAGMENT).contains("SableWaterOcclusionEnabled"));
        assertEquals(VERTEX, patched.get(Stage.VERTEX));
        assertEquals(WATER, stages.get(Stage.FRAGMENT), "Iris keeps the map it was given");
        assertNull(scaleGiven, "full scale");

        stages.put(Stage.VERTEX, "void main() { gl_Position = x; gl_Position.xy = gl_Position.xy * vec2 ( 0.75, 0.75 ); }");
        occlusion.packTerrain("terrain_translucent", stages);
        assertEquals("0.75", scaleGiven);

        for (String name : List.of("rendertype_translucent", "minecraft:rendertype_translucent"))
            assertTrue(occlusion.coreFragment(name, WATER).contains("SableWaterOcclusionEnabled"), name);
        assertTrue(occlusion.bind(7));
        assertEquals(7, bound);
    }

    @Test void aProgramThatDoesNotCompileStaysAsItWas() {
        DeepSeasOcclusion occlusion = with(Patch.class, Bridge.class, "0:1: no");
        Map<Stage, String> stages = new HashMap<>(Map.of(Stage.VERTEX, VERTEX, Stage.FRAGMENT, WATER));
        assertSame(stages, occlusion.packTerrain("terrain_translucent", stages));
        assertEquals(WATER, stages.get(Stage.FRAGMENT));
        assertSame(WATER, occlusion.coreFragment("rendertype_translucent", WATER));
    }

    @Test void carriesOnWhenDeepSeasMethodsAreMissingChangedOrThrow() {
        for (DeepSeasOcclusion occlusion : List.of(with(null, Bridge.class, null), with(Patch.class, null, null),
                with(ChangedPatch.class, Bridge.class, null), with(Patch.class, Patch.class, null))) {
            assertSame(WATER, occlusion.coreFragment("rendertype_translucent", WATER));
            assertFalse(occlusion.bind(1));
        }
        assertEquals(0, applied, "without both methods nothing is patched");

        DeepSeasOcclusion throwing = with(ThrowingPatch.class, Bridge.class, null);
        assertSame(WATER, throwing.coreFragment("rendertype_translucent", WATER));
        assertSame(WATER, throwing.coreFragment("rendertype_translucent", WATER));
        assertEquals(1, applied, "not asked again after it failed");
        assertFalse(throwing.bind(1));

        DeepSeasOcclusion broken = with(Patch.class, ThrowingBridge.class, null);
        assertFalse(broken.bind(1));
        assertFalse(broken.bind(1));
        assertEquals(1, bound);
    }

    @Test void theMixinsAreRegisteredAndLeftOutWithoutDeepSeas() throws Exception {
        List<String> client = new ArrayList<>();
        try (var in = getClass().getClassLoader().getResourceAsStream("chunks3.compat.mixins.json")) {
            for (JsonElement name : JsonParser.parseString(new String(in.readAllBytes(), StandardCharsets.UTF_8)).getAsJsonObject().getAsJsonArray("client"))
                client.add(name.getAsString());
        }
        assertTrue(client.containsAll(List.of("DeepSeasCoreShaderMixin", "DeepSeasPackTerrainMixin")));
        String pkg = "io.github.pirut.chunks3.mixin.compat.";
        OptionalMixins plugin = new OptionalMixins();
        assertFalse(plugin.shouldApplyMixin("com.mojang.blaze3d.shaders.Program", pkg + "DeepSeasCoreShaderMixin"));
        assertFalse(plugin.shouldApplyMixin("net.irisshaders.iris.pipeline.transform.TransformPatcher", pkg + "DeepSeasPackTerrainMixin"));
        assertFalse(OptionalMixins.appliesOnFabric(pkg + "DeepSeasCoreShaderMixin"), "Deep Seas is NeoForge only");
        assertNull(DeepSeasOcclusion.game());
    }

    /**
     * The game's class is the client's, which these tests (a dedicated server) cannot load, so the
     * mixin is checked against its bytecode: the call it wraps is there once.
     */
    @Test void theGameShaderMixinFitsTheGame() throws Exception {
        ClassNode program = node("com/mojang/blaze3d/shaders/Program");
        assertNull(MixinTargetCheck.problem(node("io/github/pirut/chunks3/mixin/compat/DeepSeasCoreShaderMixin"), program, 1));
        int calls = 0;
        for (var method : program.methods) {
            if (!method.name.equals("compileShaderInternal")) continue;
            assertTrue(method.desc.startsWith("(Lcom/mojang/blaze3d/shaders/Program$Type;Ljava/lang/String;"), method.desc);
            for (var instruction : method.instructions)
                if (instruction instanceof MethodInsnNode call && call.owner.equals("com/mojang/blaze3d/platform/GlStateManager")
                        && call.name.equals("glShaderSource") && call.desc.equals("(ILjava/util/List;)V")) calls++;
        }
        assertEquals(1, calls);
    }

    @Test @EnabledIfEnvironmentVariable(named = "EARTH_GLSLANG", matches = ".+")
    void thePatchedGameWaterCompiles(@TempDir Path dir) throws Exception {
        String fog = resource("assets/minecraft/shaders/include/fog.glsl").replaceAll("(?m)^#version.*$", "");
        String vanilla = resource("assets/minecraft/shaders/core/rendertype_translucent.fsh")
                .replaceAll("(?m)^#moj_import.*fog\\.glsl.*$", Matcher.quoteReplacement(fog));
        for (var occlusion : patches())
            for (String version : List.of("150", "330 core", "410 core")) {
                String patched = occlusion.coreFragment("rendertype_translucent",
                        vanilla.replaceFirst("#version [^\r\n]*", "#version " + version));
                assertTrue(patched.contains("discard;") && patched.contains("SableFarSampler"), patched);
                compile(dir, patched);
            }
    }

    /** Photon asks for GLSL 4.0, so there is no lower version of it to try; Iris builds it at 4.1 on a Mac. */
    @Test @EnabledIfEnvironmentVariable(named = "EARTH_GLSLANG", matches = ".+")
    @EnabledIfEnvironmentVariable(named = "EARTH_PHOTON_ZIP", matches = ".+")
    void thePatchedPhotonWaterCompiles(@TempDir Path dir) throws Exception {
        String water;
        try (ZipFile zip = new ZipFile(System.getenv("EARTH_PHOTON_ZIP"))) {
            String program = zip.stream().map(entry -> entry.getName()).filter(name -> name.endsWith("shaders/world0/gbuffers_water.fsh"))
                    .findFirst().orElseThrow();
            water = include(zip, program.substring(0, program.indexOf("shaders/") + 7), program).replaceAll("\\\\\r?\n", " ");
        }
        // What Iris defines for every pack and Photon reads here.
        String defines = "\n#define MC_VERSION 12101\n#define MC_GL_VERSION 410\n#define MC_GLSL_VERSION 410\n#define IS_IRIS\n"
                + "#define MC_SHADOW_QUALITY 1.0\n#define MC_RENDER_QUALITY 1.0\n#define MC_HAND_DEPTH 0.125\n";
        Map<Stage, String> stages = new HashMap<>();
        for (var occlusion : patches())
            for (String version : List.of("400", "410")) {
                stages.put(Stage.FRAGMENT, water.replaceFirst("#version [^\r\n]*", "#version " + version + " compatibility" + defines));
                String patched = occlusion.packTerrain("terrain_translucent", stages).get(Stage.FRAGMENT);
                assertTrue(patched.contains("discard;") && patched.contains("SableFarSampler"), "not patched");
                compile(dir, patched);
            }
    }

    /** The real jar has the two methods in the shape they are called in. */
    @Test @EnabledIfEnvironmentVariable(named = "EARTH_COMPAT_JARS", matches = ".+")
    void theRealDeepSeasMethodsAreThere() throws Exception {
        List<DeepSeasOcclusion> all = patches();
        Assumptions.assumeTrue(all.size() == 2, "no Deep Seas jar in the folder");
        DeepSeasOcclusion real = all.get(1);
        String patched = real.coreFragment("rendertype_translucent", WATER);
        assertTrue(patched.contains("SableWaterOcclusionEnabled"), patched);
    }

    /** The stand-in, and Deep Seas' own patch when its jar is to hand. */
    private static List<DeepSeasOcclusion> patches() throws Exception {
        List<DeepSeasOcclusion> all = new ArrayList<>(List.of(with(Patch.class, Bridge.class, null)));
        String folder = System.getenv("EARTH_COMPAT_JARS");
        if (folder == null) return all;
        List<Path> jars;
        try (var files = Files.list(Path.of(folder))) {
            jars = files.filter(path -> path.toString().endsWith(".jar")).toList();
        }
        for (Path jar : jars) {
            try (JarFile opened = new JarFile(jar.toFile())) {
                if (opened.getEntry(DeepSeasOcclusion.PATCH.replace('.', '/') + ".class") == null) continue;
            }
            // Left open: the classes are used after this returns, and the test run ends soon after.
            var loader = new URLClassLoader(new URL[] {jar.toUri().toURL()}, DeepSeasOcclusionTest.class.getClassLoader());
            all.add(new DeepSeasOcclusion(name -> Class.forName(name, false, loader), stages -> null));
            break;
        }
        return all;
    }

    private static String include(ZipFile zip, String root, String path) throws Exception {
        StringBuilder out = new StringBuilder();
        try (InputStream in = zip.getInputStream(zip.getEntry(path))) {
            for (String line : new String(in.readAllBytes(), StandardCharsets.UTF_8).split("\r?\n")) {
                Matcher named = Pattern.compile("\\s*#include\\s+\"([^\"]+)\".*").matcher(line);
                if (!named.matches()) out.append(line);
                else {
                    String other = named.group(1);
                    out.append(include(zip, root, other.startsWith("/") ? root + other : path.substring(0, path.lastIndexOf('/') + 1) + other));
                }
                out.append('\n');
            }
        }
        return out.toString();
    }

    private static void compile(Path dir, String source) throws Exception {
        Path file = Files.writeString(dir.resolve("water.frag"), source);
        Path log = dir.resolve("glslang.log");
        Process process = new ProcessBuilder(System.getenv("EARTH_GLSLANG"), file.toString())
                .redirectErrorStream(true).redirectOutput(log.toFile()).start();
        assertTrue(process.waitFor(30, TimeUnit.SECONDS), "glslang did not finish");
        assertEquals(0, process.exitValue(), Files.readString(log));
    }

    private static String resource(String path) throws Exception {
        try (InputStream in = DeepSeasOcclusionTest.class.getClassLoader().getResourceAsStream(path)) {
            assertNotNull(in, path);
            return new String(in.readAllBytes(), StandardCharsets.UTF_8);
        }
    }

    private static ClassNode node(String name) throws Exception {
        try (InputStream in = DeepSeasOcclusionTest.class.getClassLoader().getResourceAsStream(name + ".class")) {
            ClassNode node = new ClassNode();
            new ClassReader(in.readAllBytes()).accept(node, 0);
            return node;
        }
    }
}

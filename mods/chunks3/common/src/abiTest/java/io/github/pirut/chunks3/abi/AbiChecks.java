package io.github.pirut.chunks3.abi;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

/**
 * Checks {@link Abi}'s tables against class files, from either of two sources: the classes this loader's tests run on
 * (Mojang names, exact descriptors), or the jar the loader ships. Fabric's jar is remapped to intermediary names, so
 * expected Minecraft class names are translated to their pinned intermediary names; everything
 * else, including each Chunks3 and library type, argument count and position, is still exact.
 */
public final class AbiChecks {
    private AbiChecks() {}

    /** Where class files come from. */
    public interface Source extends AutoCloseable {
        /** The class's facts, or null when this source has no such class. */
        ClassFacts facts(String internalName);

        /** Whether the class names {@code net.minecraft} types by intermediary names, so those are compared in the intermediary namespace. */
        boolean remapped();

        String describe();

        /** Every class file path (internal names) this source holds, or null when it can't list them. */
        default List<String> classNames() { return null; }

        @Override
        default void close() {}
    }

    /** The classes this test runs on. */
    public static Source classpath() {
        return new Source() {
            public ClassFacts facts(String internalName) {
                try (InputStream in = AbiChecks.class.getClassLoader().getResourceAsStream(internalName + ".class")) {
                    return in == null ? null : ClassFacts.read(in.readAllBytes());
                } catch (IOException e) {
                    throw new UncheckedIOException(e);
                }
            }

            public boolean remapped() { return false; }

            public String describe() { return "the classes on the test classpath"; }
        };
    }

    /** A packaged jar. {@code remapped} when it is the loader's remapped (Fabric) jar. */
    public static Source jar(Path path, boolean remapped) {
        try {
            ZipFile zip = new ZipFile(path.toFile());
            return new Source() {
                public ClassFacts facts(String internalName) {
                    ZipEntry entry = zip.getEntry(internalName + ".class");
                    if (entry == null) return null;
                    try (InputStream in = zip.getInputStream(entry)) {
                        return ClassFacts.read(in.readAllBytes());
                    } catch (IOException e) {
                        throw new UncheckedIOException(e);
                    }
                }

                public boolean remapped() { return remapped; }

                public String describe() { return "the packaged jar " + path.getFileName(); }

                @Override
                public List<String> classNames() {
                    List<String> names = new ArrayList<>();
                    zip.stream().map(ZipEntry::getName).filter(n -> n.endsWith(".class")).forEach(n -> names.add(n.substring(0, n.length() - 6)));
                    return names;
                }

                @Override
                public void close() {
                    try {
                        zip.close();
                    } catch (IOException e) {
                        throw new UncheckedIOException(e);
                    }
                }
            };
        } catch (IOException e) {
            throw new UncheckedIOException("cannot open " + path, e);
        }
    }

    /** The packaged jar Gradle built for this loader, or null when not run through Gradle. */
    public static Path packagedJar() {
        String path = System.getProperty("chunks3.abi.jar");
        return path == null || path.isBlank() ? null : Path.of(path);
    }

    /** {@code fabric} or {@code neoforge}, as Gradle names the project under test. */
    public static String loader() { return System.getProperty("chunks3.abi.loader", "unknown"); }

    public static boolean remappedLoader() { return loader().equals("fabric"); }

    // Pinned from Loom's Minecraft 1.21.1 named/intermediary class mapping.
    private static final java.util.regex.Pattern MINECRAFT_TYPE = java.util.regex.Pattern.compile("L(net/minecraft/[^;]+);");
    private static final java.util.Map<String, String> INTERMEDIARY = java.util.Map.ofEntries(
            java.util.Map.entry("net/minecraft/client/Camera", "net/minecraft/class_4184"),
            java.util.Map.entry("net/minecraft/client/renderer/FogRenderer$FogMode", "net/minecraft/class_758$class_4596"),
            java.util.Map.entry("net/minecraft/commands/CommandSourceStack", "net/minecraft/class_2168"),
            java.util.Map.entry("net/minecraft/core/BlockPos", "net/minecraft/class_2338"),
            java.util.Map.entry("net/minecraft/core/Holder", "net/minecraft/class_6880"),
            java.util.Map.entry("net/minecraft/server/MinecraftServer", "net/minecraft/server/MinecraftServer"),
            java.util.Map.entry("net/minecraft/server/level/ServerLevel", "net/minecraft/class_3218"),
            java.util.Map.entry("net/minecraft/server/level/ServerPlayer", "net/minecraft/class_3222"),
            java.util.Map.entry("net/minecraft/util/thread/BlockableEventLoop", "net/minecraft/class_1255"),
            java.util.Map.entry("net/minecraft/world/entity/Entity", "net/minecraft/class_1297"),
            java.util.Map.entry("net/minecraft/world/level/Level", "net/minecraft/class_1937"),
            java.util.Map.entry("net/minecraft/world/level/LevelAccessor", "net/minecraft/class_1936"),
            java.util.Map.entry("net/minecraft/world/level/LevelReader", "net/minecraft/class_4538"),
            java.util.Map.entry("net/minecraft/world/level/biome/Biome", "net/minecraft/class_1959"),
            java.util.Map.entry("net/minecraft/world/level/biome/Biome$Precipitation", "net/minecraft/class_1959$class_1963"),
            java.util.Map.entry("net/minecraft/world/level/chunk/LevelChunkSection", "net/minecraft/class_2826"),
            java.util.Map.entry("net/minecraft/world/level/material/FogType", "net/minecraft/class_5636"),
            java.util.Map.entry("net/minecraft/world/level/portal/DimensionTransition", "net/minecraft/class_5454"),
            java.util.Map.entry("net/minecraft/world/phys/AABB", "net/minecraft/class_238"),
            java.util.Map.entry("net/minecraft/world/phys/Vec3", "net/minecraft/class_243"));

    /** A descriptor as compared against this source. */
    public static String shown(String desc, boolean remapped) {
        if (!remapped) return desc;
        return MINECRAFT_TYPE.matcher(desc).replaceAll(match ->
                java.util.regex.Matcher.quoteReplacement("L" + INTERMEDIARY.getOrDefault(match.group(1), match.group(1)) + ";"));
    }

    public static List<String> members(Source source, Collection<Abi.Member> members) {
        List<String> problems = new ArrayList<>();
        for (Abi.Member want : members) {
            ClassFacts owner = source.facts(want.owner());
            if (owner == null) {
                problems.add("missing class " + want.owner() + " (needed by " + want.pinnedBy() + ")");
                continue;
            }
            String wantDesc = shown(want.desc(), source.remapped());
            ClassFacts.Member found = null;
            for (ClassFacts.Member have : want.isMethod() ? owner.methodsNamed(want.name()) : owner.fields) {
                if (have.name().equals(want.name()) && shown(have.desc(), source.remapped()).equals(wantDesc)) found = have;
            }
            if (found == null) {
                List<String> others = new ArrayList<>();
                for (ClassFacts.Member have : want.isMethod() ? owner.methodsNamed(want.name()) : owner.fields) {
                    if (have.name().equals(want.name())) others.add(have.desc());
                }
                problems.add("missing " + want.show() + " (needed by " + want.pinnedBy() + ")"
                        + (others.isEmpty() ? "" : "; this name exists with " + others));
                continue;
            }
            if ((found.access() & want.required()) != want.required()) {
                problems.add(want.show() + " lost a required modifier " + Integer.toHexString(want.required() & ~found.access())
                        + " (has " + Integer.toHexString(found.access()) + "; needed by " + want.pinnedBy() + ")");
            }
            if ((found.access() & want.forbidden()) != 0) {
                problems.add(want.show() + " gained a forbidden modifier " + Integer.toHexString(found.access() & want.forbidden())
                        + " (has " + Integer.toHexString(found.access()) + "; needed by " + want.pinnedBy() + ")");
            }
            if (want.unique()) {
                int same = want.isMethod() ? owner.methodsNamed(want.name()).size() : 1;
                if (same != 1) problems.add(want.owner() + "#" + want.name() + " must be the only member of that name, found " + same + " (needed by " + want.pinnedBy() + ")");
            }
        }
        return problems;
    }

    public static List<String> types(Source source, Collection<Abi.Type> types) {
        List<String> problems = new ArrayList<>();
        for (Abi.Type want : types) {
            ClassFacts facts = source.facts(want.owner());
            if (facts == null) {
                problems.add("missing class " + want.owner() + " (needed by " + want.pinnedBy() + ")");
            } else if ((facts.declaredAccess() & want.required()) != want.required()) {
                problems.add(want.owner() + " lost a required modifier " + Integer.toHexString(want.required() & ~facts.declaredAccess())
                        + " (has " + Integer.toHexString(facts.declaredAccess()) + "; needed by " + want.pinnedBy() + ")");
            }
        }
        return problems;
    }

    public static List<String> calls(Source source, Collection<Abi.Call> calls) {
        List<String> problems = new ArrayList<>();
        for (Abi.Call want : calls) {
            ClassFacts owner = source.facts(want.owner());
            List<ClassFacts.Call> made = owner == null ? null : owner.calls.get(
                    want.method() + findDesc(owner, want.method(), want.methodDesc(), source.remapped()));
            if (made == null) {
                problems.add("missing " + want.owner() + "#" + want.method() + want.methodDesc() + ", which must call " + want.targetOwner() + "#" + want.targetName() + " (needed by " + want.pinnedBy() + ")");
                continue;
            }
            String wantTarget = shown(want.targetDesc(), source.remapped());
            boolean present = made.stream().anyMatch(c -> c.owner().equals(want.targetOwner()) && c.name().equals(want.targetName())
                    && shown(c.desc(), source.remapped()).equals(wantTarget));
            if (!present) {
                problems.add(want.show() + " no longer makes that call, so a mixin injecting at it fails (needed by " + want.pinnedBy() + ")");
            }
        }
        return problems;
    }

    /** The descriptor as the class file has it, for a method named {@code name} whose descriptor shows as {@code wanted}. */
    private static String findDesc(ClassFacts owner, String name, String wanted, boolean remapped) {
        String blank = shown(wanted, remapped);
        for (ClassFacts.Member method : owner.methodsNamed(name)) if (shown(method.desc(), remapped).equals(blank)) return method.desc();
        return wanted;
    }

    /** Fails with every problem at once, listed, so one run shows all that moved. */
    public static void assertNoProblems(String what, Source source, List<String> problems) {
        if (!problems.isEmpty()) {
            throw new AssertionError(what + " in " + source.describe() + ": " + problems.size() + " problem(s)\n  - " + String.join("\n  - ", problems)
                    + "\nSee mods/chunks3/ABI.md before changing a pinned member: Pirut Compat, Blood Feud and Axis Mundi are built against it.");
        }
    }

    public static String read(Path file) {
        try {
            return Files.readString(file);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }
}

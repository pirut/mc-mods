package io.github.pirut.chunks3.abi;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;

/**
 * The private and package-private members Axis Mundi binds to ({@link Abi#AXIS}). They are not API, but Axis ships against
 * them: a refactor of arrivals, synchronous loads or the saves queue that moves one breaks Axis when it loads, in a
 * world that otherwise tests green. Checked in the classes under test and in the shipped jar of each loader, and
 * against the mixins Axis actually has, so a new Axis target must be added to the table.
 */
class AxisPrivateTargetsTest {
    @Test
    void classesKeepWhatAxisBindsTo() {
        try (AbiChecks.Source source = AbiChecks.classpath()) {
            check(source);
        }
    }

    @Test
    void packagedJarKeepsWhatAxisBindsTo() {
        var jar = AbiChecks.packagedJar();
        assertNotNull(jar, "chunks3.abi.jar is not set: run this through Gradle (:chunks3:" + AbiChecks.loader() + ":test), which builds the jar");
        try (AbiChecks.Source source = AbiChecks.jar(jar, AbiChecks.remappedLoader())) {
            check(source);
        }
    }

    private static void check(AbiChecks.Source source) {
        AbiChecks.assertNoProblems("Axis Mundi targets", source, AbiChecks.types(source, Abi.AXIS_TYPES));
        AbiChecks.assertNoProblems("Axis Mundi targets", source, AbiChecks.members(source, Abi.AXIS));
        AbiChecks.assertNoProblems("Axis Mundi injection points", source, AbiChecks.calls(source, Abi.AXIS_CALLS));
    }

    /** Every call the table says Axis injects at is made by a method the table also pins. */
    @Test
    void injectionPointsBelongToPinnedMethods() {
        List<String> problems = new ArrayList<>();
        for (Abi.Call call : Abi.AXIS_CALLS) {
            boolean pinned = Abi.AXIS.stream().anyMatch(m -> m.isMethod() && m.owner().equals(call.owner()) && m.name().equals(call.method()) && m.desc().equals(call.methodDesc()));
            if (!pinned) problems.add(call.show() + ": its method is not in Abi.AXIS");
        }
        assertTrue(problems.isEmpty(), String.join("\n", problems));
    }

    /**
     * Reads Axis Mundi's mixin sources and requires every Chunks3 target in them to be in the table. A new
     * {@code @Shadow}, accessor, injector method or injection point in Axis fails here until it is pinned.
     */
    @Test
    void everyAxisMixinTargetIsPinned() {
        String property = System.getProperty("chunks3.abi.axisSources", "");
        List<Path> roots = new ArrayList<>();
        for (String entry : property.split(java.io.File.pathSeparator)) if (!entry.isBlank() && Files.isDirectory(Path.of(entry))) roots.add(Path.of(entry));
        assumeTrue(!roots.isEmpty(), "Axis Mundi sources are not beside this mod: nothing to read");
        AxisMixinTargets.Found found = AxisMixinTargets.scan(roots);
        // The scan must find the targets that are known to exist, or it silently checks nothing.
        assertTrue(found.methods().stream().anyMatch(m -> m.owner().equals(Abi.C + "CubicEvents") && m.name().equals("cancelArrival")), "scan found no CubicEvents.cancelArrival injector: " + found);
        assertTrue(found.fields().stream().anyMatch(f -> f.name().equals("ARRIVALS")), "scan found no ARRIVALS shadow or accessor: " + found);
        assertTrue(found.calls().stream().anyMatch(c -> c.targetName().equals("await")), "scan found no ServerTasks.await injection point: " + found);

        List<String> unpinned = new ArrayList<>();
        for (AxisMixinTargets.MethodTarget target : found.methods()) {
            boolean pinned = Abi.AXIS.stream().anyMatch(m -> m.isMethod() && m.owner().equals(target.owner()) && m.name().equals(target.name())
                    && (target.desc() == null || m.desc().equals(target.desc())));
            if (!pinned) unpinned.add("method " + target.owner() + "#" + target.name() + (target.desc() == null ? "" : target.desc()) + " (" + target.file() + ")");
        }
        for (AxisMixinTargets.FieldTarget target : found.fields()) {
            boolean pinned = Abi.AXIS.stream().anyMatch(m -> !m.isMethod() && m.owner().equals(target.owner()) && m.name().equals(target.name()));
            if (!pinned) unpinned.add("field " + target.owner() + "#" + target.name() + " (" + target.file() + ")");
        }
        for (AxisMixinTargets.CallTarget target : found.calls()) {
            boolean pinned = Abi.AXIS_CALLS.stream().anyMatch(c -> c.owner().equals(target.owner()) && c.method().equals(target.method())
                    && (target.methodDesc() == null || c.methodDesc().equals(target.methodDesc()))
                    && c.targetOwner().equals(target.targetOwner()) && c.targetName().equals(target.targetName()) && c.targetDesc().equals(target.targetDesc()));
            if (!pinned) unpinned.add("injection point " + target.owner() + "#" + target.method() + " -> " + target.targetOwner() + "#" + target.targetName() + target.targetDesc() + " (" + target.file() + ")");
        }
        assertFalse(!unpinned.isEmpty(), "Axis Mundi mixins bind to Chunks3 members that Abi.AXIS does not pin:\n  - " + String.join("\n  - ", unpinned));
    }
}

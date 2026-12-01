package io.github.pirut.chunks3.abi;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import org.junit.jupiter.api.Test;

/** The gate must fail when a pinned member moves: each way it can, shown on a class whose contents are known. */
class AbiChecksTest {
    private static final String SAMPLE = "io/github/pirut/chunks3/abi/ClassFactsTest$Sample";
    private static final AbiChecks.Source SOURCE = AbiChecks.classpath();

    private static Abi.Member method(String name, String desc, int required, int forbidden, boolean unique) {
        return new Abi.Member(SAMPLE, name, desc, required, forbidden, unique, "a test");
    }

    @Test
    void acceptsWhatIsThere() {
        assertEquals(List.of(), AbiChecks.members(SOURCE, List.of(
                method("dense", "(I)I", ClassFacts.STATIC, ClassFacts.PUBLIC, true),
                new Abi.Member(SAMPLE, "hidden", "Ljava/util/List;", ClassFacts.PRIVATE | ClassFacts.STATIC | ClassFacts.FINAL, 0, false, "a test"))));
    }

    @Test
    void reportsAChangedDescriptorAndNamesWhatIsThereNow() {
        List<String> problems = AbiChecks.members(SOURCE, List.of(method("dense", "(J)I", 0, 0, false)));
        assertEquals(1, problems.size(), problems.toString());
        assertTrue(problems.get(0).contains("missing") && problems.get(0).contains("(I)I"), problems.get(0));
    }

    @Test
    void reportsAMissingMemberAndAMissingClass() {
        assertEquals(1, AbiChecks.members(SOURCE, List.of(method("gone", "()V", 0, 0, false))).size());
        assertEquals(1, AbiChecks.members(SOURCE, List.of(new Abi.Member(SAMPLE + "Gone", "x", "()V", 0, 0, false, "a test"))).size());
        assertEquals(1, AbiChecks.types(SOURCE, List.of(new Abi.Type(SAMPLE + "Gone", 0, "a test"))).size());
    }

    @Test
    void reportsALostOrGainedModifier() {
        assertEquals(1, AbiChecks.members(SOURCE, List.of(method("dense", "(I)I", ClassFacts.PUBLIC, 0, false))).size(), "dense is not public");
        assertEquals(1, AbiChecks.members(SOURCE, List.of(method("dense", "(I)I", 0, ClassFacts.STATIC, false))).size(), "dense is static");
    }

    @Test
    void reportsAnOverloadAMixinCouldNowMistake() {
        // A mixin that names a method without its descriptor binds to every overload of the name.
        assertEquals(1, AbiChecks.members(SOURCE, List.of(new Abi.Member("java/util/ArrayList", "add", "(Ljava/lang/Object;)Z", 0, 0, true, "a test"))).size());
    }

    @Test
    void reportsAnInjectionPointThatIsNoLongerCalled() {
        Abi.Call there = new Abi.Call(SAMPLE, "dense", "(I)I", "java/lang/Math", "abs", "(I)I", "a test");
        Abi.Call gone = new Abi.Call(SAMPLE, "dense", "(I)I", "java/lang/Math", "floorMod", "(II)I", "a test");
        Abi.Call noMethod = new Abi.Call(SAMPLE, "absent", "()V", "java/lang/Math", "abs", "(I)I", "a test");
        assertEquals(List.of(), AbiChecks.calls(SOURCE, List.of(there)));
        assertEquals(1, AbiChecks.calls(SOURCE, List.of(gone)).size());
        assertEquals(1, AbiChecks.calls(SOURCE, List.of(noMethod)).size());
    }

    @Test
    void comparesExactIntermediaryTypesInPackagedDescriptors() {
        String desc = "(Lnet/minecraft/world/level/Level;ILio/github/pirut/chunks3/CubeWorld;[Lnet/minecraft/core/BlockPos;)V";
        assertEquals(desc, AbiChecks.shown(desc, false));
        assertEquals("(Lnet/minecraft/class_1937;ILio/github/pirut/chunks3/CubeWorld;[Lnet/minecraft/class_2338;)V", AbiChecks.shown(desc, true));
        // Swapping two Minecraft classes must fail even with the same argument count.
        assertEquals(AbiChecks.shown(desc, true), AbiChecks.shown("(Lnet/minecraft/class_1937;ILio/github/pirut/chunks3/CubeWorld;[Lnet/minecraft/class_2338;)V", true));
        assertTrue(!AbiChecks.shown(desc, true).equals(AbiChecks.shown("(Lnet/minecraft/class_2338;ILio/github/pirut/chunks3/CubeWorld;[Lnet/minecraft/class_1937;)V", true)));
    }

    @Test
    void theTablesHaveNoDuplicates() {
        List<String> seen = new java.util.ArrayList<>(), repeated = new java.util.ArrayList<>();
        for (Abi.Member member : Abi.everything()) if (!seen.add(member.show())) repeated.add(member.show());
        for (Abi.Member member : Abi.EARTH_WORLDS) if (!seen.add(member.show())) repeated.add(member.show());
        assertEquals(List.of(), repeated);
    }
}

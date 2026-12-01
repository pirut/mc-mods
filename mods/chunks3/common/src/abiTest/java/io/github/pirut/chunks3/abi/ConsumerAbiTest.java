package io.github.pirut.chunks3.abi;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;

import java.util.List;
import org.junit.jupiter.api.Test;

/**
 * The public API Pirut Compat and Blood Feud reflect on once Earth's engine is Chunks3 ({@link Abi#CONSUMER}), checked in
 * the classes this loader's tests run on and in the jar it ships. Runs on both loaders: NeoForge's jar is read as built,
 * Fabric's after remapping (Minecraft types blanked; see {@link AbiChecks}).
 */
class ConsumerAbiTest {
    @Test
    void classesMatchTheConsumerContract() {
        try (AbiChecks.Source source = AbiChecks.classpath()) {
            AbiChecks.assertNoProblems("consumer ABI", source, AbiChecks.types(source, Abi.CONSUMER_TYPES));
            AbiChecks.assertNoProblems("consumer ABI", source, AbiChecks.members(source, Abi.CONSUMER));
        }
    }

    @Test
    void packagedJarMatchesTheConsumerContract() {
        var jar = AbiChecks.packagedJar();
        assertNotNull(jar, "chunks3.abi.jar is not set: run this through Gradle (:chunks3:" + AbiChecks.loader() + ":test), which builds the jar");
        try (AbiChecks.Source source = AbiChecks.jar(jar, AbiChecks.remappedLoader())) {
            AbiChecks.assertNoProblems("consumer ABI", source, AbiChecks.types(source, Abi.CONSUMER_TYPES));
            AbiChecks.assertNoProblems("consumer ABI", source, AbiChecks.members(source, Abi.CONSUMER));
        }
    }

    /** Companions size their loops and checks by these, so the build range is part of the contract, not only the field. */
    @Test
    void buildRangeKeepsItsValues() {
        try (AbiChecks.Source source = AbiChecks.classpath()) {
            ClassFacts world = source.facts(Abi.C + "CubeWorld");
            assertNotNull(world);
            assertEquals(Abi.MIN_Y, world.intConstants.get("MIN_Y"), "CubeWorld.MIN_Y");
            assertEquals(Abi.MAX_Y, world.intConstants.get("MAX_Y"), "CubeWorld.MAX_Y");
        }
    }

    @Test
    void thePackagedJarHoldsTheSameConstants() {
        var jar = AbiChecks.packagedJar();
        assertNotNull(jar, "chunks3.abi.jar is not set");
        try (AbiChecks.Source source = AbiChecks.jar(jar, AbiChecks.remappedLoader())) {
            ClassFacts world = source.facts(Abi.C + "CubeWorld");
            assertNotNull(world);
            assertEquals(List.of(Abi.MIN_Y, Abi.MAX_Y), List.of(world.intConstants.get("MIN_Y"), world.intConstants.get("MAX_Y")));
        }
    }
}

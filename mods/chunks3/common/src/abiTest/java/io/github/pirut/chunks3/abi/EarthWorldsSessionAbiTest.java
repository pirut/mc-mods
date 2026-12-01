package io.github.pirut.chunks3.abi;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import org.junit.jupiter.api.Test;

/**
 * Blood Feud reads the server and landing of an Earth session by reflection on {@code io.earthplatform.minecraft.cubic.play.EarthWorlds}.
 * That class stays in Earth, in that package, so Chunks3 must not own one and the engine's relocation must not touch it.
 * This pins the shape Earth has to keep ({@link Abi#EARTH_WORLDS}) against {@code io.earthplatform.minecraft.cubic.play.EarthWorlds}
 * in this module's test sources, a copy of the class Blood Feud's own tests use; Earth runs the same table against its own
 * class before the switch (see mods/chunks3/ABI.md).
 */
class EarthWorldsSessionAbiTest {
    @Test
    void theFixtureHasTheShapeBloodFeudReads() {
        try (AbiChecks.Source source = AbiChecks.classpath()) {
            AbiChecks.assertNoProblems("EarthWorlds session ABI", source, AbiChecks.members(source, Abi.EARTH_WORLDS));
        }
    }

    /** Blood Feud's own lookup, step by step, against the class bytes: the lookup that must keep working. */
    @Test
    void bloodFeudsLookupResolvesTheSession() {
        try (AbiChecks.Source source = AbiChecks.classpath()) {
            ClassFacts worlds = source.facts(Abi.EARTH_WORLDS_CLASS);
            assertNotNull(worlds, "EarthWorlds fixture");
            ClassFacts.Member session = worlds.field("session");
            assertNotNull(session, "getDeclaredField(\"session\")");
            assertTrue((session.access() & ClassFacts.STATIC) != 0, "session is read with get(null): it must be static");
            assertTrue(session.desc().startsWith("L") && session.desc().endsWith(";"), "session's declared type must be a class: " + session.desc());
            ClassFacts held = source.facts(session.desc().substring(1, session.desc().length() - 1));
            assertNotNull(held, "session.getType()");
            ClassFacts.Member server = held.field("server"), landing = held.field("landing");
            assertNotNull(server, "getDeclaredField(\"server\") on the session's declared type");
            assertNotNull(landing, "getDeclaredField(\"landing\") on the session's declared type");
            assertEquals("Lnet/minecraft/server/MinecraftServer;", server.desc(), "server is compared with level.getServer()");
            assertEquals("[I", landing.desc(), "landing is cast to int[]");
            assertEquals(0, (server.access() | landing.access()) & ClassFacts.STATIC, "server and landing are read from an instance");
        }
    }

    /** The class stays Earth's: nothing in a Chunks3 jar may define it or shadow it. */
    @Test
    void chunks3DoesNotOwnEarthWorlds() {
        var jar = AbiChecks.packagedJar();
        assertNotNull(jar, "chunks3.abi.jar is not set: run this through Gradle (:chunks3:" + AbiChecks.loader() + ":test), which builds the jar");
        try (AbiChecks.Source source = AbiChecks.jar(jar, AbiChecks.remappedLoader())) {
            List<String> names = source.classNames();
            assertNotNull(names);
            assertFalse(names.isEmpty(), "the jar holds no classes");
            assertEquals(List.of(), names.stream().filter(n -> n.startsWith("io/earthplatform/")).toList(),
                    "a Chunks3 jar must hold no class in Earth's namespace");
            assertEquals(List.of(), names.stream().filter(n -> n.endsWith("/play/EarthWorlds")).toList(),
                    "EarthWorlds is Earth's, not the engine's");
        }
    }
}

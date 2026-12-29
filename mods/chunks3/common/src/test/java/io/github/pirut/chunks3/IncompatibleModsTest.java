package io.github.pirut.chunks3;

import static org.junit.jupiter.api.Assertions.*;

import com.google.gson.JsonParser;
import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.Test;

/** The mods Chunks3 cannot share a game with are declared to both loaders, so they stop it with a reason. */
class IncompatibleModsTest {
    private static final Path MOD = Path.of(System.getProperty("chunks3.test.projectDirectory")).getParent();

    /** Earth Platform carries its own copy of the engine; the two crash while loading (mc-mods#164). */
    @Test void earthPlatformWithItsOwnEngineIsRefused() throws Exception {
        String toml = Files.readString(MOD.resolve("neoforge/src/main/resources/META-INF/neoforge.mods.toml"));
        assertTrue(java.util.Arrays.stream(toml.split("\\[\\[dependencies")).anyMatch(block -> block.contains("modId=\"earthplatform\"")
                && block.contains("type=\"incompatible\"") && block.contains("versionRange=\"(,0.2.0)\"")));
        var fabric = JsonParser.parseString(Files.readString(MOD.resolve("fabric/src/main/resources/fabric.mod.json"))).getAsJsonObject();
        assertEquals("<0.2.0", fabric.getAsJsonObject("breaks").get("earthplatform").getAsString());
    }
}

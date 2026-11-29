package io.github.pirut.compat;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.Map;
import java.util.TreeMap;
import org.junit.jupiter.api.Test;

/**
 * The jar ships {@code pirutcompat-pins.json} (mod id to the one version its mixins were validated against) so the
 * Pirut Pack's CI can check its pinned jars without this source. It must match {@link PirutCompatPins}.
 */
class PinsResourceTest {
    @Test
    void pinsResourceMatchesTheMixinPlugin() throws Exception {
        Map<String, String> expected = new TreeMap<>();
        PirutCompatPins.PINNED_VERSIONS.forEach((mixin, version) -> {
            String modId = PirutCompatPins.REQUIRED_MODS.get(mixin);
            assertNotNull(modId, "pinned mixin " + mixin + " has no required mod");
            String other = expected.putIfAbsent(modId, version);
            assertTrue(other == null || other.equals(version),
                "mixins for " + modId + " are pinned to two versions: " + other + " and " + version);
        });

        Map<String, String> actual = new TreeMap<>();
        try (InputStream in = getClass().getResourceAsStream("/pirutcompat-pins.json")) {
            assertNotNull(in, "pirutcompat-pins.json is missing from the jar's resources");
            JsonObject json = JsonParser.parseReader(new InputStreamReader(in, StandardCharsets.UTF_8)).getAsJsonObject();
            json.entrySet().forEach(e -> actual.put(e.getKey(), e.getValue().getAsString()));
        }

        assertEquals(expected, actual, "pirutcompat-pins.json is out of date with PirutCompatPins.PINNED_VERSIONS");
    }
}

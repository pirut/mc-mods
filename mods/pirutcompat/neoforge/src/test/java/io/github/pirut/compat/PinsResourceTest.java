package io.github.pirut.compat;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.google.gson.stream.JsonReader;
import com.google.gson.stream.JsonToken;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.Reader;
import java.io.StringReader;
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

        Map<String, String> actual;
        try (InputStream in = getClass().getResourceAsStream("/pirutcompat-pins.json")) {
            assertNotNull(in, "pirutcompat-pins.json is missing from the jar's resources");
            actual = readPins(new InputStreamReader(in, StandardCharsets.UTF_8));
        }

        assertEquals(expected, actual, "pirutcompat-pins.json is out of date with PirutCompatPins.PINNED_VERSIONS");
    }

    @Test
    void duplicateKeysAreRejected() {
        IOException e = assertThrows(IOException.class,
            () -> readPins(new StringReader("{\"quark\": \"1\", \"quark\": \"2\"}")));
        assertTrue(e.getMessage().contains("quark"), e.getMessage());
    }

    /** A flat object of string values. Gson's tree parser keeps the last of two equal keys, so read it by hand. */
    private static Map<String, String> readPins(Reader source) throws IOException {
        Map<String, String> pins = new TreeMap<>();
        try (JsonReader reader = new JsonReader(source)) {
            reader.beginObject();
            while (reader.hasNext()) {
                String key = reader.nextName();
                if (reader.peek() != JsonToken.STRING) {
                    throw new IOException("pin for " + key + " is not a string");
                }
                String previous = pins.put(key, reader.nextString());
                if (previous != null) {
                    throw new IOException("duplicate key " + key + " in pirutcompat-pins.json");
                }
            }
            reader.endObject();
            assertNull(reader.peek() == JsonToken.END_DOCUMENT ? null : reader.peek(), "trailing data after pins");
        }
        return pins;
    }
}

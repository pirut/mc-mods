package io.github.pirut.chunks3.gen;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.google.gson.JsonParser;
import com.mojang.serialization.JsonOps;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import net.minecraft.world.level.dimension.DimensionType;
import org.junit.jupiter.api.Test;

/** The cubic dimension type must read with 1.20.1's codec: a 1.21-shaped file stops every world from loading. */
class CubicDimensionTypeTest {
    @Test void cubicDimensionTypeReadsWithThisVersionsCodec() throws Exception {
        try (InputStream in = getClass().getClassLoader().getResourceAsStream("data/chunks3/dimension_type/cubic.json")) {
            assertNotNull(in, "data/chunks3/dimension_type/cubic.json");
            var json = JsonParser.parseReader(new InputStreamReader(in, StandardCharsets.UTF_8));
            var result = DimensionType.DIRECT_CODEC.parse(JsonOps.INSTANCE, json);
            assertTrue(result.error().isEmpty(), () -> "cubic.json does not parse: " + result.error().get().message());
            DimensionType type = result.result().orElseThrow();
            assertEquals(0, type.minY());
            assertEquals(16, type.height());
        }
    }
}

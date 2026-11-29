package io.github.pirut.chunks3.client;

import static org.junit.jupiter.api.Assertions.*;

import io.github.pirut.chunks3.VerticalView;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.Set;
import java.util.TreeSet;
import java.util.regex.Pattern;
import org.junit.jupiter.api.Test;

class VerticalViewClientTest {
    @Test void viewHeightsRelativeReusesSharedArrayWhenInactive() {
        float[] first = ViewHeights.relative(null, 64.0);
        float[] second = ViewHeights.relative(null, -128.0);
        float[] all = ViewHeights.relative(VerticalView.ALL, 32.0);
        float[] buf = new float[4];
        float[] bufferedNull = ViewHeights.relative(null, 64.0, buf);
        assertSame(first, second);
        assertSame(first, all);
        assertSame(first, bufferedNull);

        VerticalView view = VerticalView.between(10.0, 90.0, 20.0);
        float[] active = ViewHeights.relative(view, 50.0, buf);
        assertSame(buf, active);
        assertArrayEquals(new float[] {-60.0F, -40.0F, 40.0F, 60.0F}, active, 1e-4F);
    }

    @Test void nearViewShaderMatchesUniformsAndFadesCoverage() throws IOException {
        String json = readShader("chunks3_view.json");
        String vsh = readShader("chunks3_view.vsh");
        String fsh = readShader("chunks3_view.fsh");
        assertEquals(names(Pattern.compile("uniform \\w+ (\\w+);"), vsh + fsh),
                names(Pattern.compile("\"name\": \"(\\w+)\""), json));
        assertTrue(fsh.contains("uniform float Translucent;"));
        assertTrue(fsh.contains("if (seen < 1.0)"), "inactive path must skip fade and dither work");
        assertTrue(fsh.contains("Translucent > 0.5"));
        assertTrue(fsh.contains("color.a *= fade"));
        assertTrue(fsh.contains("gl_FragCoord.xy"), "opaque/cutout fade must dither coverage per fragment");
        assertTrue(fsh.contains("discard;"));
    }

    @Test void farShadersEvaluateVerticalFadePerFragmentNotPerVertex() {
        assertTrue(FarShaders.VERTEX.contains("out float earth_worldY;"));
        assertFalse(FarShaders.VERTEX.contains("earth_seen"), "fade must not be interpolated from vertex shader");
        assertTrue(FarShaders.FRAGMENT.contains("earth_verticalFade()"));
        assertTrue(FarShaders.FRAGMENT.contains("in float earth_worldY;"));
        assertTrue(FarShaders.FRAGMENT.contains("uniform vec4 earth_VerticalView;"));
        assertTrue(FarShaders.FRAGMENT.contains("gl_FragCoord.xy"));

        String prepass = FarShaders.packPrepassFragment("#version 330 core\n", "void voxy_emitFragment(VoxyFragmentParameters p) {}", 0);
        assertTrue(prepass.contains("earth_verticalFade()"));
        assertTrue(prepass.contains("float earth_verticalFade()"));

        String pack = FarShaders.packFragment("#version 330 core\n", "void voxy_emitFragment(VoxyFragmentParameters p) {}", true, 0, false);
        assertTrue(pack.contains("earth_verticalFade()"));
        assertTrue(pack.contains("in float earth_worldY;"));

        String shade = FarShaders.packShadeFragment("#version 330 core\n", "void voxy_emitFragment(VoxyFragmentParameters p) {}", 0);
        assertTrue(shade.contains("earth_verticalFade()"));
        assertTrue(shade.contains("in float earth_worldY;"));
    }

    @Test void farWaterDepthVertexShaderAppliesVerticalClipPlanes() {
        assertTrue(FarLodShaders.DEEPEN_VERTEX.contains("uniform vec4 earth_VerticalView;"));
        assertTrue(FarLodShaders.DEEPEN_VERTEX.contains("gl_ClipDistance[0]"));
        assertTrue(FarLodShaders.DEEPEN_VERTEX.contains("gl_ClipDistance[1]"));
    }

    @Test void waterBoundsCullIndependentlyFromTallDryTerrainInSameColumn() {
        // Simulates a column with dry mountains up to Y = 220 and an ocean surface at Y = 62..63.
        VerticalView endOnly = VerticalView.between(120.0, 400.0, 20.0);
        // Column terrain [0, 220] overlaps the view, so terrain must draw...
        assertTrue(endOnly.anySeen(0.0, 220.0));
        // ...but the column's water mesh [62, 63] lies completely outside [100, 420] and must be culled.
        assertFalse(endOnly.anySeen(62.0, 63.0));
        // Flat single-Y water surface inside the window is still seen.
        assertTrue(endOnly.anySeen(150.0, 150.0));
        // Empty water bounds (+Inf, -Inf) are never seen.
        assertFalse(endOnly.anySeen(Double.POSITIVE_INFINITY, Double.NEGATIVE_INFINITY));
    }

    private static Set<String> names(Pattern pattern, String text) {
        Set<String> names = new TreeSet<>();
        pattern.matcher(text).results().forEach(match -> names.add(match.group(1)));
        return names;
    }

    private static String readShader(String file) throws IOException {
        try (InputStream in = VerticalViewClientTest.class.getResourceAsStream("/assets/chunks3/shaders/core/" + file)) {
            assertNotNull(in, file);
            return new String(in.readAllBytes(), StandardCharsets.UTF_8);
        }
    }
}

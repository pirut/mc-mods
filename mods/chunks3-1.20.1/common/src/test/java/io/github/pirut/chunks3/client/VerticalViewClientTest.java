package io.github.pirut.chunks3.client;

import static org.junit.jupiter.api.Assertions.*;

import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.VertexFormatElement;
import io.github.pirut.chunks3.Cubic;
import io.github.pirut.chunks3.VerticalView;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.world.phys.AABB;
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

        FarShaders.PackPatch terrain = FarShaders.terrainPatch(
                "#version 330 core\nin vec3 iris_Position;\nvoid main() { gl_Position = vec4(iris_Position, 1.0); }\n",
                "#version 330 core\nout vec4 fragColor;\nvoid main() { fragColor = vec4(1.0); }\n", 1);
        assertNotNull(terrain);
        String terrainVert = FarShaders.terrainVertex("#version 330 core\n", terrain);
        assertTrue(terrainVert.contains("uniform vec4 earth_VerticalView;"));
        assertTrue(terrainVert.contains("gl_ClipDistance[0]"));
        assertTrue(terrainVert.contains("out float earth_worldY;"));
        String terrainFrag = FarShaders.terrainFragment("#version 330 core\n", terrain, 0, false);
        assertTrue(terrainFrag.contains("uniform vec4 earth_VerticalView;"));
        assertTrue(terrainFrag.contains("in float earth_worldY;"));
        assertTrue(terrainFrag.contains("earth_verticalFade();"));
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

    @Test void tripwireUsesTranslucentAlphaFadeWithCutout() {
        assertTrue(ViewShader.translucent(RenderType.translucent()));
        assertTrue(ViewShader.translucent(RenderType.tripwire()));
        assertFalse(ViewShader.translucent(RenderType.solid()));
        assertFalse(ViewShader.translucent(RenderType.cutout()));
        assertEquals(0.1F, ViewShader.cutout(RenderType.tripwire()));
    }

    @Test void particleRenderBoundsIncludeQuadExtentAndInterpolatedY() {
        // Particle collision box sits below hidden cut (Y 98..99), while its billboard radius (2.0) overlaps Y >= 100.
        VerticalView view = VerticalView.between(120.0, 300.0, 20.0); // hidden below 100
        AABB below = new AABB(0, 98.0, 0, 0.2, 99.0, 0.2);
        assertFalse(ViewHeights.particleVisible(view, below, 98.5, 0.1F));
        assertTrue(ViewHeights.particleVisible(view, below, 98.5, 2.0F));
        // Fast particle already ticked below the cut (box 96..97) whose interpolated renderY (101) is still visible.
        AABB fastBelow = new AABB(0, 96.0, 0, 0.2, 97.0, 0.2);
        assertFalse(ViewHeights.particleVisible(view, fastBelow, 96.5, 0.1F));
        assertTrue(ViewHeights.particleVisible(view, fastBelow, 101.0, 0.1F));
    }

    @Test void droppingAdoptedDimensionClearsVerticalViewFastPathFlag() {
        var key = ResourceKey.create(Registries.DIMENSION, new ResourceLocation("chunks3", "test_adopted_view"));
        try {
            Cubic.adoptLevel(key, true);
            var dim = Cubic.dimension(key);
            assertNotNull(dim);
            dim.verticalView(y -> VerticalView.between(0, 100, 10));
            assertTrue(Cubic.hasAnyVerticalView());
            Cubic.dropClientAdopted();
            assertNull(Cubic.dimension(key));
            assertFalse(Cubic.hasAnyVerticalView());
        } finally {
            Cubic.dropClientAdopted();
        }
    }

    @Test void farWaterPackClipDropsHiddenQuadsAndClampsStraddlingWalls() {
        var fmt = DefaultVertexFormat.BLOCK;
        int stride = fmt.getVertexSize();
        int posOff = MeshBuffer.offsetOf(fmt, DefaultVertexFormat.ELEMENT_POSITION);
        int uvOff = MeshBuffer.offsetOf(fmt, DefaultVertexFormat.ELEMENT_UV0);
        int quadBytes = stride * 4;
        // 3 quads in one mesh:
        // 0: flat ocean at Y 62 (visible inside [-64, 320])
        // 1: flat sky pond at Y 350 (hidden above 320 -> dropped)
        // 2: vertical waterfall wall spanning Y 300..340 with UV.v 1.0 (bottom) to 0.0 (top) -> clamped to 300..320, top UV.v = 0.5
        byte[] src = new byte[quadBytes * 3];
        ByteBuffer b = ByteBuffer.wrap(src).order(ByteOrder.nativeOrder());
        // Quad 0: ocean at 62
        for (int k = 0; k < 4; k++) {
            b.putFloat(k * stride + posOff + 4, 62.0F);
        }
        // Quad 1: sky pond at 350
        for (int k = 0; k < 4; k++) {
            b.putFloat(quadBytes + k * stride + posOff + 4, 350.0F);
        }
        // Quad 2: vertical wall from 300 (bottom, v=1) to 340 (top, v=0)
        float[] wy = {340.0F, 300.0F, 300.0F, 340.0F};
        float[] wv = {0.0F, 1.0F, 1.0F, 0.0F};
        for (int k = 0; k < 4; k++) {
            int o = quadBytes * 2 + k * stride;
            b.putFloat(o + posOff + 4, wy[k]);
            b.putFloat(o + uvOff + 4, wv[k]);
        }
        byte[] clipped = FarWaterBuffers.clipQuads(src, fmt, -64.0F, 320.0F);
        assertEquals(quadBytes * 2, clipped.length, "ocean and clamped waterfall remain; sky pond dropped");
        ByteBuffer out = ByteBuffer.wrap(clipped).order(ByteOrder.nativeOrder());
        for (int k = 0; k < 4; k++) {
            assertEquals(62.0F, out.getFloat(k * stride + posOff + 4), 1e-4F);
        }
        float[] expectedY = {320.0F, 300.0F, 300.0F, 320.0F};
        float[] expectedV = {0.5F, 1.0F, 1.0F, 0.5F};
        for (int k = 0; k < 4; k++) {
            int o = quadBytes + k * stride;
            assertEquals(expectedY[k], out.getFloat(o + posOff + 4), 1e-4F);
            assertEquals(expectedV[k], out.getFloat(o + uvOff + 4), 1e-4F);
        }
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

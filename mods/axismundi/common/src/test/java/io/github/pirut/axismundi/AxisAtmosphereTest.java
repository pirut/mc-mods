package io.github.pirut.axismundi;

import static org.junit.jupiter.api.Assertions.*;

import org.junit.jupiter.api.Test;

class AxisAtmosphereTest {
    private static final double EPS = 1.0E-5;

    @Test
    void bossFogReversesContinuouslyEvenAfterAStalledFrame() {
        float progress = 0;
        for (boolean present : new boolean[]{true, false, true, false}) {
            int frames = present ? 18 : 60;
            for (int i = 0; i < frames; i++) {
                float next = AxisAtmosphere.advanceBossFog(progress, present, i % 2 == 0 ? 1F / 60 : 2);
                float change = AxisAtmosphere.smoothstep(next) - AxisAtmosphere.smoothstep(progress);
                assertTrue(present ? change >= 0 : change <= 0);
                assertTrue(Math.abs(change) <= 0.05001F);
                progress = next;
            }
            if (!present) assertEquals(0, progress);
        }
        for (int i = 0; i < 91; i++) progress = AxisAtmosphere.advanceBossFog(progress, true, 1F / 60);
        assertEquals(1, progress);
    }

    @Test
    void weightsRunAcrossTheTransitionBandsOnly() {
        assertEquals(0.0F, AxisAtmosphere.netherWeight(64), EPS);
        assertEquals(0.0F, AxisAtmosphere.netherWeight(-64), EPS);
        assertEquals(1.0F, AxisAtmosphere.netherWeight(-273), EPS);
        assertEquals(1.0F, AxisAtmosphere.netherWeight(-350), EPS);
        assertEquals(0.0F, AxisAtmosphere.endWeight(319), EPS);
        assertEquals(1.0F, AxisAtmosphere.endWeight(640), EPS);
        assertEquals(1.0F, AxisAtmosphere.endWeight(700), EPS);
        // Midpoints of each transition are half way on a smoothstep.
        assertEquals(0.5F, AxisAtmosphere.netherWeight((-64 + -273) / 2.0), EPS);
        assertEquals(0.5F, AxisAtmosphere.endWeight((319 + 640) / 2.0), EPS);
        // Only one ramp is ever non-zero.
        for (int y = -400; y <= 900; y++) {
            assertTrue(AxisAtmosphere.netherWeight(y) == 0.0F || AxisAtmosphere.endWeight(y) == 0.0F, "y=" + y);
        }
    }

    @Test
    void weightsAreMonotonicAndSmooth() {
        float prevN = AxisAtmosphere.netherWeight(0);
        float prevE = AxisAtmosphere.endWeight(0);
        for (double y = 0; y >= -400; y -= 0.25) {
            float w = AxisAtmosphere.netherWeight(y);
            assertTrue(w >= prevN - EPS, "nether weight must rise going down at " + y);
            assertTrue(w - prevN < 0.01F, "nether weight must not jump at " + y);
            prevN = w;
        }
        for (double y = 0; y <= 900; y += 0.25) {
            float w = AxisAtmosphere.endWeight(y);
            assertTrue(w >= prevE - EPS, "end weight must rise going up at " + y);
            assertTrue(w - prevE < 0.01F, "end weight must not jump at " + y);
            prevE = w;
        }
    }

    @Test
    void looksSwitchAtTheLayerEdges() {
        assertEquals(AxisAtmosphere.Look.NETHER, AxisAtmosphere.look(-350));
        assertEquals(AxisAtmosphere.Look.NETHER, AxisAtmosphere.look(-273));
        assertEquals(AxisAtmosphere.Look.NETHER, AxisAtmosphere.look(-272.5), "camera inside the roof block -273");
        assertEquals(AxisAtmosphere.Look.OVERWORLD, AxisAtmosphere.look(-272.0));
        assertEquals(AxisAtmosphere.Look.OVERWORLD, AxisAtmosphere.look(-150));
        assertEquals(AxisAtmosphere.Look.OVERWORLD, AxisAtmosphere.look(64));
        assertEquals(AxisAtmosphere.Look.OVERWORLD, AxisAtmosphere.look(480));
        assertEquals(AxisAtmosphere.Look.OVERWORLD, AxisAtmosphere.look(639.9));
        assertEquals(AxisAtmosphere.Look.END, AxisAtmosphere.look(640));
        assertEquals(AxisAtmosphere.Look.END, AxisAtmosphere.look(700));
    }

    @Test
    void skyFadesToBlackTowardBothLayers() {
        double[] day = {0.5, 0.7, 1.0};
        assertArrayEquals(day, AxisAtmosphere.skyColor(day[0], day[1], day[2], 64), EPS);
        assertArrayEquals(new double[]{0, 0, 0}, AxisAtmosphere.skyColor(day[0], day[1], day[2], -350), EPS);
        assertArrayEquals(new double[]{0, 0, 0}, AxisAtmosphere.skyColor(day[0], day[1], day[2], 700), EPS);
        double[] mid = AxisAtmosphere.skyColor(day[0], day[1], day[2], 480);
        assertTrue(mid[2] > 0 && mid[2] < 1.0, "sky at 480 is part dark");
        double[] low = AxisAtmosphere.skyColor(day[0], day[1], day[2], -150);
        assertTrue(low[2] > 0 && low[2] < 1.0, "sky at -150 is part dark");
    }

    @Test
    void fogMeetsTheLayersOwnSampledFogAtBothSeams() {
        double[] ow = {0.75, 0.85, 1.0};
        double[] nether = {0.2, 0.03, 0.03}; // the same biome sample through NetherEffects
        double[] end = {0.09, 0.07, 0.09};   // the same biome sample through EndEffects
        assertEquals(AxisAtmosphere.Look.OVERWORLD, AxisAtmosphere.farFogLook(64));
        assertEquals(AxisAtmosphere.Look.NETHER, AxisAtmosphere.farFogLook(-150));
        assertEquals(AxisAtmosphere.Look.END, AxisAtmosphere.farFogLook(480));
        assertEquals(AxisAtmosphere.Look.OVERWORLD, AxisAtmosphere.farFogLook(-350), "inside a layer no blend");
        assertArrayEquals(ow, AxisAtmosphere.fogBlend(ow, nether, 64), 1.0E-9);
        // Seam continuity: just above the Nether roof the blend has reached the Nether-look sample, and at
        // Y -273 the Nether layer draws its own sample (its local colour, kept as is).
        double[] aboveRoof = AxisAtmosphere.fogBlend(ow, nether, -272.0);
        double[] atRoof = AxisAtmosphere.fogBlend(nether, ow, -273.0);
        assertArrayEquals(atRoof, aboveRoof, 1.0E-3);
        assertArrayEquals(nether, atRoof, 1.0E-9);
        double[] belowFloor = AxisAtmosphere.fogBlend(ow, end, 639.999);
        double[] atFloor = AxisAtmosphere.fogBlend(end, ow, 640.0);
        assertArrayEquals(atFloor, belowFloor, 1.0E-4);
        assertArrayEquals(end, atFloor, 1.0E-9);
        // Smooth in between.
        double prev = AxisAtmosphere.fogBlend(ow, end, 319)[2];
        for (double y = 319; y < 640; y += 0.5) {
            double b = AxisAtmosphere.fogBlend(ow, end, y)[2];
            assertTrue(b <= prev + 1.0E-9 && prev - b < 0.01, "smooth at " + y);
            prev = b;
        }
    }

    @Test
    void fogThickensOnlyBelowTheOverworld() {
        float rd = 192.0F;
        float start = rd - 19.2F;
        assertEquals(start, AxisAtmosphere.fogStart(start, rd, 64), EPS);
        assertEquals(start, AxisAtmosphere.fogStart(start, rd, 480), EPS);
        assertEquals(start, AxisAtmosphere.fogStart(start, rd, 700), EPS);
        assertEquals(start, AxisAtmosphere.fogStart(start, rd, -350), EPS, "the Nether's own foggy flag handles the band");
        assertEquals(AxisAtmosphere.netherFogStart(rd), AxisAtmosphere.fogStart(start, rd, -272.0), 0.05);
        assertEquals(AxisAtmosphere.netherFogEnd(rd), AxisAtmosphere.fogEnd(rd, rd, -272.0), 0.05);
        float mid = AxisAtmosphere.fogEnd(rd, rd, -150);
        assertTrue(mid < rd && mid > AxisAtmosphere.netherFogEnd(rd), "fog end at -150 is between");
    }

    @Test
    void starsGoOutBelowAndComeOutAbove() {
        assertEquals(0.0F, AxisAtmosphere.starBrightness(0.0F, 64), EPS);
        assertEquals(0.5F, AxisAtmosphere.starBrightness(0.5F, 64), EPS);
        assertEquals(0.0F, AxisAtmosphere.starBrightness(0.5F, -273), EPS);
        assertTrue(AxisAtmosphere.starBrightness(0.5F, -150) < 0.5F);
        assertEquals(AxisAtmosphere.SPACE_STAR_BRIGHTNESS, AxisAtmosphere.starBrightness(0.0F, 640), EPS);
        float noon480 = AxisAtmosphere.starBrightness(0.0F, 480);
        assertTrue(noon480 > 0.0F && noon480 < AxisAtmosphere.SPACE_STAR_BRIGHTNESS, "daytime stars show part way up");
    }

    @Test
    void lightmapAmbientAndEndBlend() {
        assertEquals(0.0F, AxisAtmosphere.ambientLight(64), EPS);
        assertEquals(0.0F, AxisAtmosphere.ambientLight(700), EPS);
        assertEquals(AxisAtmosphere.NETHER_AMBIENT_LIGHT, AxisAtmosphere.ambientLight(-350), EPS);
        assertTrue(AxisAtmosphere.ambientLight(-150) > 0.0F && AxisAtmosphere.ambientLight(-150) < 0.1F);
        // Vanilla LightTexture.getBrightness with ambient 0 and 0.1.
        for (int level = 0; level <= 15; level++) {
            float f = level / 15.0F;
            float curve = f / (4.0F - 3.0F * f);
            assertEquals(curve, AxisAtmosphere.brightness(0.0F, level), EPS);
            assertEquals(curve + (1.0F - curve) * 0.1F, AxisAtmosphere.brightness(0.1F, level), EPS);
        }
        assertEquals(0.0F, AxisAtmosphere.endLightmapWeight(64), EPS);
        assertEquals(0.0F, AxisAtmosphere.endLightmapWeight(700), EPS, "inside the End vanilla's forced-bright branch runs");
        assertEquals(1.0F, AxisAtmosphere.endLightmapWeight(639.999), 1.0E-4);
        // End colour for a dark texel: vanilla lerps toward (0.99, 1.12, 1.0) by 0.25 and clamps.
        assertArrayEquals(new float[]{0.2475F, 0.28F, 0.25F}, AxisAtmosphere.endLightmapColor(0.0F), 1.0E-5F);
        float[] bright = AxisAtmosphere.endLightmapColor(1.5F);
        for (float c : bright) assertTrue(c >= 0.0F && c <= 1.0F);
    }

    @Test
    void weatherFadesQuicklyOutsideTheOverworldBand() {
        assertEquals(1.0F, AxisAtmosphere.weatherScale(64), EPS);
        assertEquals(1.0F, AxisAtmosphere.weatherScale(319), EPS);
        assertEquals(1.0F, AxisAtmosphere.weatherScale(-64), EPS);
        assertEquals(0.0F, AxisAtmosphere.weatherScale(480), EPS);
        assertEquals(0.0F, AxisAtmosphere.weatherScale(700), EPS);
        assertEquals(0.0F, AxisAtmosphere.weatherScale(-150), EPS);
        assertEquals(0.0F, AxisAtmosphere.weatherScale(-350), EPS);
        assertEquals(0.5F, AxisAtmosphere.weatherScale(319 + 32), EPS);
    }

    @Test
    void chunks3TerrainFogClosesInToTheNethersAtTheRoof() {
        float rd = 192.0F, start = 2000.0F, end = 4000.0F;
        assertArrayEquals(new float[]{start, end}, AxisAtmosphere.terrainFog(start, end, rd, 64), 1.0E-3F);
        assertArrayEquals(new float[]{start, end}, AxisAtmosphere.terrainFog(start, end, rd, 480), 1.0E-3F);
        float[] nether = {AxisAtmosphere.netherFogStart(rd), AxisAtmosphere.netherFogEnd(rd)};
        assertArrayEquals(nether, AxisAtmosphere.terrainFog(start, end, rd, -273), 1.0E-3F, "vanilla Nether fog at the seam");
        assertArrayEquals(nether, AxisAtmosphere.terrainFog(start, end, rd, -350), 1.0E-3F, "and inside the Nether layer");
        float[] mid = AxisAtmosphere.terrainFog(start, end, rd, -150);
        assertTrue(mid[1] < end && mid[1] > nether[1]);
        // Continuous across the roof.
        float[] above = AxisAtmosphere.terrainFog(start, end, rd, -272.0);
        assertEquals(nether[1], above[1], 1.0F);
    }

    @Test
    void chunks3TerrainFogClosesInToTheEndsAtTheFloor() {
        float rd = 160.0F, start = 2000.0F, end = 4000.0F;
        float[] end0 = {AxisAtmosphere.clearFogStart(rd), rd};
        assertArrayEquals(new float[]{144.0F, 160.0F}, end0, 1.0E-3F, "vanilla's fog for a clear dimension");
        assertArrayEquals(end0, AxisAtmosphere.terrainFog(start, end, rd, 640), 1.0E-3F, "vanilla End fog at the floor");
        assertArrayEquals(end0, AxisAtmosphere.terrainFog(start, end, rd, 700), 1.0E-3F, "and inside the End layer");
        float[] mid = AxisAtmosphere.terrainFog(start, end, rd, 560);
        assertTrue(mid[1] < end && mid[1] > rd);
        // Smooth across the floor and from 480 up: no step over 2% of the range per 2 blocks.
        float[] prev = AxisAtmosphere.terrainFog(start, end, rd, 470);
        for (double y = 472; y <= 660; y += 2) {
            float[] now = AxisAtmosphere.terrainFog(start, end, rd, y);
            assertTrue(Math.abs(now[1] - prev[1]) <= 0.02F * (end - rd), "fog end step at " + y);
            prev = now;
        }
    }

    @Test
    void farFogIsSampledAtTheFarLayersNearestHeight() {
        assertEquals(-273.0, AxisAtmosphere.farFogY(-150), EPS);
        assertEquals(-273.0, AxisAtmosphere.farFogY(-272.0), EPS);
        assertEquals(640.0, AxisAtmosphere.farFogY(500), EPS);
        assertEquals(64.0, AxisAtmosphere.farFogY(64), EPS);
        assertEquals(-300.0, AxisAtmosphere.farFogY(-300), EPS);
    }

    @Test
    void netherVeilCoversTheSkyByTheRoof() {
        assertEquals(0.0F, AxisAtmosphere.netherSkyVeil(-64), EPS);
        assertEquals(0.5F, AxisAtmosphere.netherSkyVeil((-64 + -273) / 2.0), EPS);
        assertEquals(1.0F, AxisAtmosphere.netherSkyVeil(-272.0), 1.0E-3);
        assertEquals(0.0F, AxisAtmosphere.netherSkyVeil(-300), EPS);
        assertEquals(0.0F, AxisAtmosphere.netherSkyVeil(500), EPS);
    }

    @Test
    void endSkyboxFadesInBelowTheEndFloor() {
        assertEquals(0.0F, AxisAtmosphere.endSkyFade(480), EPS);
        assertEquals(0.0F, AxisAtmosphere.endSkyFade(608), EPS);
        assertEquals(0.5F, AxisAtmosphere.endSkyFade(624), EPS);
        assertEquals(1.0F, AxisAtmosphere.endSkyFade(639.999), 1.0E-4);
        assertEquals(0.0F, AxisAtmosphere.endSkyFade(700), EPS, "inside the End the End look draws the skybox itself");
        float prev = 0.0F;
        for (double y = 600; y < 640; y += 0.25) {
            float a = AxisAtmosphere.endSkyFade(y);
            assertTrue(a >= prev && a - prev < 0.02F, "smooth at " + y);
            prev = a;
        }
    }

    @Test
    void nightVisionMatchesVanillasLightmapStep() {
        float[] dim = {0.25F, 0.28F, 0.25F};
        assertArrayEquals(dim, AxisAtmosphere.nightVision(dim, 0.0F), 1.0E-6F);
        float[] full = AxisAtmosphere.nightVision(dim, 1.0F);
        assertEquals(1.0F, full[1], 1.0E-5F, "brightest channel scaled to 1");
        assertEquals(0.25F / 0.28F, full[0], 1.0E-5F);
        float[] half = AxisAtmosphere.nightVision(dim, 0.5F);
        assertEquals((0.28F + 1.0F) / 2.0F, half[1], 1.0E-5F);
        assertArrayEquals(new float[]{1.0F, 0.5F, 0.5F}, AxisAtmosphere.nightVision(new float[]{1.0F, 0.5F, 0.5F}, 1.0F), 1.0E-6F);
    }

    /** Vanilla FogRenderer.setupColor's sunrise step on one channel. */
    private static double withSunrise(double fog, float[] tint, int channel, float lookFactor) {
        if (tint == null) return fog;
        float f = lookFactor * tint[3];
        return fog * (1.0F - f) + tint[channel] * f;
    }

    @Test
    void dawnFogIsContinuousAcrossTheEndFloor() {
        float[] sunrise = {0.9F, 0.45F, 0.2F, 0.8F}; // an Overworld sunrise tint
        double[] ow = {0.75, 0.85, 1.0};
        double[] end = {0.09, 0.07, 0.09};
        for (float look : new float[]{0.3F, 1.0F}) {
            // Just below Y 640: Overworld look with the faded tint. At Y 640: End look, no tint (null).
            double[] below = AxisAtmosphere.fogBlend(ow, end, 639.999);
            float[] belowTint = AxisAtmosphere.sunriseTint(sunrise, 639.999);
            double[] at = AxisAtmosphere.fogBlend(end, ow, 640.0);
            for (int c = 0; c < 3; c++) {
                assertEquals(withSunrise(at[c], null, c, look), withSunrise(below[c], belowTint, c, look), 1.0E-3,
                        "channel " + c + " at look " + look);
            }
        }
        assertSame(sunrise, AxisAtmosphere.sunriseTint(sunrise, 64), "full tint in the Overworld band");
        assertNull(AxisAtmosphere.sunriseTint(null, 480));
        assertEquals(0.8F * (1.0F - AxisAtmosphere.endWeight(480)), AxisAtmosphere.sunriseTint(sunrise, 480)[3], 1.0E-6F);
        assertEquals(0.8F, sunrise[3], 0.0F, "vanilla's shared array untouched");
    }

    @Test
    void fogFactorMatchesShaderSmoothstepAndStaysContinuousAcrossAllSeams() {
        // Matches fog.glsl smoothstep(start, end, d): at t = 0.25 -> 0.15625, t = 0.5 -> 0.5, t = 0.75 -> 0.84375.
        assertEquals(0.15625F, AxisAtmosphere.fogFactor(25, 0, 0, 0.0F, 100.0F, true), 1e-6F);
        assertEquals(0.5F, AxisAtmosphere.fogFactor(50, 0, 0, 0.0F, 100.0F, true), 1e-6F);
        assertEquals(0.84375F, AxisAtmosphere.fogFactor(75, 0, 0, 0.0F, 100.0F, true), 1e-6F);

        for (double y : new double[]{-350, -273, -272, -65, -64, 64, 320, 640, 700}) {
            assertTrue(AxisAtmosphere.useSphericalFog(y), "common spherical fog at Y " + y);
        }

        // Oblique sightlines strictly inside the active fog band (0 < f < 1) across BOTH Y -64 and Y -273.
        float rd = 80.0F;
        float owStart = 72.0F, owEnd = 80.0F;
        // At Y -64 (fog [72, 80]), (54, -54, 0) has sphere dist 76.37 (mid-band).
        // At Y -273 (Nether fog [4, 40]), (16, -16, 0) has sphere dist 22.63 and (20, -20, 0) has 28.28 (mid-band).
        double[][][] seamOffsets = {
            {{54, -54, 0}, {54, 54, 0}, {68, -34, 0}, {0, -76, 0}},
            {{12, -12, 0}, {16, -16, 0}, {20, -20, 0}, {18, 18, 0}, {24, -12, 0}},
        };
        double[][] seams = {{-64.0, -64.5}, {-272.0, -273.0}};
        for (int si = 0; si < seams.length; si++) {
            double yAbove = seams[si][0], yBelow = seams[si][1];
            float[] above = AxisAtmosphere.terrainFog(owStart, owEnd, rd, yAbove);
            float[] below = AxisAtmosphere.terrainFog(owStart, owEnd, rd, yBelow);
            boolean shapeAbove = AxisAtmosphere.useSphericalFog(yAbove);
            boolean shapeBelow = AxisAtmosphere.useSphericalFog(yBelow);
            assertEquals(shapeBelow, shapeAbove, "fog shape must not flip across Y " + yAbove + "/" + yBelow);
            boolean sawMidBand = false;
            for (double[] off : seamOffsets[si]) {
                float fAbove = AxisAtmosphere.fogFactor(off[0], off[1], off[2], above[0], above[1], shapeAbove);
                float fBelow = AxisAtmosphere.fogFactor(off[0], off[1], off[2], below[0], below[1], shapeBelow);
                if (fBelow > 0.05F && fBelow < 0.95F) sawMidBand = true;
                assertEquals(fBelow, fAbove, 0.02F, "oblique terrain fog across " + yAbove + "/" + yBelow + " at " + java.util.Arrays.toString(off));

                float vAboveStart = AxisAtmosphere.fogStart(owStart, rd, yAbove);
                float vAboveEnd = AxisAtmosphere.fogEnd(owEnd, rd, yAbove);
                float vBelowStart = AxisAtmosphere.fogStart(yBelow <= -273 ? AxisAtmosphere.netherFogStart(rd) : owStart, rd, yBelow);
                float vBelowEnd = AxisAtmosphere.fogEnd(yBelow <= -273 ? AxisAtmosphere.netherFogEnd(rd) : owEnd, rd, yBelow);
                float vfAbove = AxisAtmosphere.fogFactor(off[0], off[1], off[2], vAboveStart, vAboveEnd, shapeAbove);
                float vfBelow = AxisAtmosphere.fogFactor(off[0], off[1], off[2], vBelowStart, vBelowEnd, shapeBelow);
                assertEquals(vfBelow, vfAbove, 0.02F, "oblique vanilla fog across " + yAbove + "/" + yBelow + " at " + java.util.Arrays.toString(off));
            }
            assertTrue(sawMidBand, "must exercise non-saturated mid-band fog across Y " + yAbove + "/" + yBelow);
        }
    }
}

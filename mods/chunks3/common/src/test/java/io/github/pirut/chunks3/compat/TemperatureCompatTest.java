package io.github.pirut.chunks3.compat;

import com.google.gson.JsonElement;
import com.google.gson.JsonParser;
import java.nio.charset.StandardCharsets;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.tree.AnnotationNode;
import org.objectweb.asm.tree.ClassNode;

import static org.junit.jupiter.api.Assertions.*;

/** Verifies real-°C temperature conversions and mixin registration for Homeostatic, Cold Sweat and Tough as Nails. */
class TemperatureCompatTest {
    private static final List<String> TEMPERATURE_MIXINS = List.of(
            "compat.HomeostaticHeightMixin",
            "compat.HomeostaticSectionMixin",
            "compat.ColdSweatWorldHelperMixin",
            "compat.ColdSweatCaveBiomeMixin",
            "compat.ColdSweatElevationMixin",
            "compat.ColdSweatDepthBoundMixin",
            "compat.ColdSweatBiomeTempMixin",
            "compat.ColdSweatHearthMixin",
            "compat.ToughAsNailsTemperatureMixin");

    @Test void mcTemperatureMatchesKeyBenchmarks() {
        assertEquals(0.15f, CubicTemperature.mcTemperature(0.0), 1e-5f);
        assertEquals(0.80f, CubicTemperature.mcTemperature(20.0), 1e-5f);
        assertEquals(1.45f, CubicTemperature.mcTemperature(40.0), 1e-5f);
        assertEquals(-0.50f, CubicTemperature.mcTemperature(-20.0), 1e-5f);
        assertTrue(CubicTemperature.mcTemperature(-30.0) < CubicTemperature.mcTemperature(10.5));
        assertTrue(CubicTemperature.mcTemperature(10.5) < CubicTemperature.mcTemperature(25.0));
        assertTrue(CubicTemperature.mcTemperature(25.0) < CubicTemperature.mcTemperature(35.0));
    }

    @Test void homeostaticScaleInvertsTempHelperExactly() {
        // Homeostatic TempHelper.convertMcTemp(mc, false): °C = ((25.27027027 + 44.86486486 * mc) - 32) * 0.5556
        for (double c : new double[]{-30.0, -12.2, 0.0, 10.5, 11.0, 20.0, 23.89, 25.0, 35.0, 43.3}) {
            float mc = CubicTemperature.homeostatic(c);
            double roundTrip = ((25.27027027 + 44.86486486 * mc) - 32.0) * 0.5556;
            assertEquals(c, roundTrip, 1e-3, "Homeostatic round-trip at " + c + " °C");
        }
        // Freezing line matches Minecraft 0.15, neutral parity (~23.9 °C) matches 1.108, Antarctica < EXTREME_COLD (-0.340).
        assertEquals(0.150f, CubicTemperature.homeostatic(0.0), 1e-3f);
        assertEquals(1.108f, CubicTemperature.homeostatic(23.89), 5e-3f);
        assertTrue(CubicTemperature.homeostatic(-30.0) < -0.340f, "Antarctica below EXTREME_COLD");
        assertTrue(CubicTemperature.homeostatic(10.5) > 0.15f && CubicTemperature.homeostatic(10.5) < 1.108f, "Denver moderate/cool");
        assertTrue(CubicTemperature.homeostatic(35.0) > 1.50f, "Sahara hot");
    }

    @Test void coldSweatScaleAndDiurnalSwing() {
        assertEquals(0.0, CubicTemperature.coldSweat(0.0), 1e-9);
        assertEquals(1.0, CubicTemperature.coldSweat(25.0), 1e-9);
        assertEquals(-1.2, CubicTemperature.coldSweat(-30.0), 1e-9);

        // Dry desert has wider day/night swing than humid temperate climate.
        double saharaNoon = CubicTemperature.coldSweatDiurnal(30.0, 6000L, false);
        double saharaMidnight = CubicTemperature.coldSweatDiurnal(30.0, 18000L, false);
        double englandNoon = CubicTemperature.coldSweatDiurnal(11.0, 6000L, true);
        double englandMidnight = CubicTemperature.coldSweatDiurnal(11.0, 18000L, true);
        assertTrue(saharaNoon > 1.51, "Sahara afternoon exceeds Cold Sweat normal max habitable (100 °F)");
        assertTrue(saharaMidnight < 1.0, "Sahara midnight cools into comfortable desert night");
        assertTrue((saharaNoon - saharaMidnight) > (englandNoon - englandMidnight), "Dry biome swings wider than humid biome");
        assertTrue(CubicTemperature.coldSweat(-30.0) < 0.40, "Antarctica well below Cold Sweat normal min habitable (50 °F)");
        assertTrue(CubicTemperature.coldSweat(25.0) > CubicTemperature.coldSweat(10.5), "Dead Sea warmer than Denver");
    }

    @Test void toughAsNailsTiersMatchEarthClimates() {
        assertEquals(CubicTemperature.TAN_ICY, CubicTemperature.toughAsNailsOrdinal(-30.0), "Antarctica is ICY");
        assertEquals(CubicTemperature.TAN_ICY, CubicTemperature.toughAsNailsOrdinal(-0.1), "Sub-zero is ICY");
        assertEquals(CubicTemperature.TAN_COLD, CubicTemperature.toughAsNailsOrdinal(0.0), "0 °C is COLD");
        assertEquals(CubicTemperature.TAN_COLD, CubicTemperature.toughAsNailsOrdinal(5.0), "Cool subarctic is COLD");
        assertEquals(CubicTemperature.TAN_NEUTRAL, CubicTemperature.toughAsNailsOrdinal(10.5), "Denver (Y 1660) is NEUTRAL");
        assertEquals(CubicTemperature.TAN_NEUTRAL, CubicTemperature.toughAsNailsOrdinal(11.0), "England is NEUTRAL");
        assertEquals(CubicTemperature.TAN_NEUTRAL, CubicTemperature.toughAsNailsOrdinal(11.5), "Cusco (Y 3460) is NEUTRAL");
        assertEquals(CubicTemperature.TAN_WARM, CubicTemperature.toughAsNailsOrdinal(25.0), "Dead Sea (Y -368) is WARM");
        assertEquals(CubicTemperature.TAN_HOT, CubicTemperature.toughAsNailsOrdinal(32.0), "Sahara is HOT");
    }

    @Test void nullLevelFallsBackSafely() {
        assertFalse(CubicTemperature.hasEarth(null));
        assertTrue(Double.isNaN(CubicTemperature.celsius(null, 0, 64, 0)));
        assertEquals(0, CubicTemperature.depthBelowSurface(null, 0, 64, 0));
    }

    @Test void temperatureMixinsRegisteredAndPseudo() throws Exception {
        ClassLoader loader = getClass().getClassLoader();
        Set<String> registered = new HashSet<>();
        try (var in = loader.getResourceAsStream("chunks3.mixins.json")) {
            assertNotNull(in, "chunks3.mixins.json missing");
            var root = JsonParser.parseString(new String(in.readAllBytes(), StandardCharsets.UTF_8)).getAsJsonObject();
            for (JsonElement el : root.getAsJsonArray("mixins")) registered.add(el.getAsString());
        }
        for (String mixin : TEMPERATURE_MIXINS) {
            assertTrue(registered.contains(mixin), "Missing mixin registration: " + mixin);
            String resource = "io/github/pirut/chunks3/mixin/" + mixin.replace('.', '/') + ".class";
            try (var in = loader.getResourceAsStream(resource)) {
                assertNotNull(in, "Compiled class missing: " + resource);
                ClassNode node = new ClassNode();
                new ClassReader(in.readAllBytes()).accept(node, ClassReader.SKIP_CODE | ClassReader.SKIP_DEBUG);
                boolean hasPseudo = false, hasRemapFalse = false;
                if (node.invisibleAnnotations != null) {
                    for (AnnotationNode ann : node.invisibleAnnotations) {
                        if ("Lorg/spongepowered/asm/mixin/Pseudo;".equals(ann.desc)) hasPseudo = true;
                        if ("Lorg/spongepowered/asm/mixin/Mixin;".equals(ann.desc) && ann.values != null) {
                            for (int i = 0; i + 1 < ann.values.size(); i += 2) {
                                if ("remap".equals(ann.values.get(i)) && Boolean.FALSE.equals(ann.values.get(i + 1))) {
                                    hasRemapFalse = true;
                                }
                            }
                        }
                    }
                }
                assertTrue(hasPseudo, mixin + " must carry @Pseudo");
                assertTrue(hasRemapFalse, mixin + " must set remap = false");
            }
        }
    }
}

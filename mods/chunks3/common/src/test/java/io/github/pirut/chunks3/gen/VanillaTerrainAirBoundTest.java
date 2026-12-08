package io.github.pirut.chunks3.gen;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.Random;
import net.minecraft.data.registries.VanillaRegistries;
import org.junit.jupiter.api.Test;

/** Height reads that skip proven air give the heights reading every cell from the top gives. */
class VanillaTerrainAirBoundTest {
    @Test void vanillaTerrainIsGroundPlusNoise() {
        assertTrue(new VanillaTerrain(VanillaRegistries.createLookup(), SurfacePacketFixtures.biomes(), 7L, true).airBound());
        assertTrue(new VanillaTerrain(VanillaRegistries.createLookup(), SurfacePacketFixtures.biomes(), 7L, true).octaveBound());
        assertFalse(new VanillaTerrain(VanillaRegistries.createLookup(), SurfacePacketFixtures.biomes(), 7L, false).airBound());
    }

    @Test void heightsAreTheSameWithAndWithoutTheBound() {
        for (long seed : new long[] {12345L, -99L}) {
            var bound = new VanillaTerrain(VanillaRegistries.createLookup(), SurfacePacketFixtures.biomes(), seed, true);
            var plain = new VanillaTerrain(VanillaRegistries.createLookup(), SurfacePacketFixtures.biomes(), seed, false);
            Random random = new Random(seed);
            // Patches across lowlands, seas and mountains: single columns scattered wide, and whole squares so corners are shared.
            for (int patch = 0; patch < 160; patch++) {
                int x0 = random.nextInt(-60000, 60000), z0 = random.nextInt(-60000, 60000);
                for (int i = 0; i < 100; i++) {
                    int x = x0 + random.nextInt(48), z = z0 + random.nextInt(48);
                    assertEquals(plain.height(x, z), bound.height(x, z), "height at " + x + ", " + z + " seed " + seed);
                }
            }
        }
    }

    @Test void theNoiseStaysUnderItsBound() {
        var noise = net.minecraft.world.level.levelgen.synth.BlendedNoise.createUnseeded(0.25, 0.125, 80.0, 160.0, 8.0);
        double most = 2 + 1.01e-7 * 684.412 * 0.125 * 8;
        most = most * 65535 / 512 / 128 * (1 + 1e-9) + 1e-9;
        Random random = new Random(5);
        double seen = 0;
        for (int i = 0; i < 400000; i++) {
            int x = random.nextInt(-3000000, 3000000), y = random.nextInt(-64, 320), z = random.nextInt(-3000000, 3000000);
            seen = Math.max(seen, Math.abs(noise.compute(new net.minecraft.world.level.levelgen.DensityFunction.SinglePointContext(x, y, z))));
        }
        assertTrue(seen <= most, seen + " over " + most);
        System.out.println("AIR_BOUND noise seen " + seen + " bound " + most);
    }

    @Test void theNoiseStaysUnderItsLargestOctavesBound() {
        var terrain = new VanillaTerrain(VanillaRegistries.createLookup(), SurfacePacketFixtures.biomes(), 4242L, true);
        Random random = new Random(6);
        double closest = Double.POSITIVE_INFINITY, slack = 0;
        for (int i = 0; i < 400000; i++) {
            int x = random.nextInt(-3000000, 3000000), y = random.nextInt(-64, 320), z = random.nextInt(-3000000, 3000000);
            double[] both = terrain.noiseAndBound(x, y, z);
            assertTrue(both[0] <= both[1], both[0] + " over " + both[1] + " at " + x + ", " + y + ", " + z);
            closest = Math.min(closest, both[1] - both[0]);
            slack += both[1] - both[0];
        }
        System.out.println("AIR_BOUND octaves closest " + closest + " mean slack " + slack / 400000);
    }
}

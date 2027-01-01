package io.github.pirut.chunks3.gen;

import static org.junit.jupiter.api.Assertions.*;

import java.util.ArrayList;
import java.util.Map;
import java.util.TreeMap;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.BooleanSupplier;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.biome.Biomes;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.chunk.LevelChunkSection;
import org.junit.jupiter.api.Test;

/**
 * Land whose east is worked out without its data at first. Once that has come, all that is still to be made is what it is in
 * a world that never lacked it: heights and cubes, and in those the caves, what lies in them, and the reefs.
 */
class LateGroundTest {
    /** West of block 0 nothing is ever lacking: what is told there from the ground farther east still is. */
    private static final class Land extends SurfaceGenerator {
        volatile boolean come;
        final AtomicInteger read = new AtomicInteger();
        private final ThreadLocal<long[]> lacked = ThreadLocal.withInitial(() -> new long[1]);

        Land(boolean come) {
            super(77L, SurfacePacketFixtures.biomes(), RandomSource.create(77L));
            this.come = come;
        }

        @Override protected void ground(int x, int z, int[] out) {
            read.incrementAndGet();
            boolean missing = x >= 0 && !come;
            if (missing) lacked.get()[0]++;
            // The land falls off a cliff to the east, where a warm shallow sea begins; without its data all of the east is high and dry.
            out[0] = x < 0 || missing ? 150 + Math.floorMod(x >> 3, 5) : x < 96 ? 90 : 50;
            out[1] = missing || x < 96 ? DRY : 62;
        }
        @Override protected Surface surface(int x, int z, int ground, int water, int slope) {
            return new Surface(holder(SurfacePacketFixtures.biomes(), water == DRY ? Biomes.PLAINS : Biomes.WARM_OCEAN), water == DRY ? GRASS : SAND, DIRT, 0, 0, 0, 0, 0, false);
        }
        @Override protected long lackMark() { return lacked.get()[0]; }
        @Override protected BooleanSupplier lackedSince(long mark) {
            if (lacked.get()[0] == mark) return null;
            return () -> {
                if (come) return false;
                lacked.get()[0]++;
                return true;
            };
        }
        @Override public String id() { return "late_land"; }
        @Override public int seaLevel() { return 62; }
        @Override protected int shoreLevel() { return 62; }
        @Override protected boolean emeralds(int maxGround) { return false; }
    }

    /** The cubes of some chunks, with what stands in them, by place. */
    private static Map<String, String> cubes(Land land) {
        Map<String, String> out = new TreeMap<>();
        for (int cz = 0; cz < 6; cz++) for (int cx = -3; cx <= 8; cx++) for (int cy = -4; cy <= 9; cy++) {
            ArrayList<CompoundTag> things = new ArrayList<>();
            LevelChunkSection cube = land.generate(cx, cy, cz, things, new ArrayList<>(), new ArrayList<>(), new ArrayList<>());
            StringBuilder blocks = new StringBuilder();
            for (int i = 0; i < 4096; i++) blocks.append((char) Block.getId(cube.getBlockState(i & 15, i >> 8, i >> 4 & 15)));
            out.put(cx + " " + cy + " " + cz, Integer.toHexString(blocks.toString().hashCode()) + " " + things.size());
        }
        return out;
    }

    private static Map<String, Integer> heights(Land land) {
        Map<String, Integer> out = new TreeMap<>();
        for (int cx = -3; cx <= 8; cx++) {
            out.put("highest " + cx, land.maxGround(cx, 0));
            for (int x = cx << 4; x < cx + 1 << 4; x += 3) {
                out.put("surfaceY " + x, land.surfaceY(x, 7));
                out.put("waterY " + x, land.waterY(x, 7));
            }
        }
        return out;
    }

    private static <V> Map<String, V> others(Map<String, V> than, Map<String, V> is) {
        Map<String, V> out = new TreeMap<>(is);
        out.entrySet().removeAll(than.entrySet());
        return out;
    }

    @Test void nothingToldFromLackingGroundOutlivesItsData() {
        SurfacePacketFixtures.biomes();
        assertTrue(BuiltInRegistries.BLOCK.size() > 0);
        Land clean = new Land(true), late = new Land(false);
        var heights = heights(clean);
        var cubes = cubes(clean);
        assertNotEquals(heights, heights(late));
        var without = cubes(late);
        assertFalse(others(cubes, without).isEmpty());
        // What is kept serves for as long as the data is lacking.
        int read = late.read.get();
        assertEquals(without, cubes(late));
        assertEquals(read, late.read.get(), "ground read again while nothing has changed");
        late.come = true;
        assertEquals(Map.of(), others(heights, heights(late)));
        assertEquals(Map.of(), others(cubes, cubes(late)));
        read = late.read.get();
        heights(late);
        cubes(late);
        assertEquals(read, late.read.get(), "and what is complete is kept");
    }
}

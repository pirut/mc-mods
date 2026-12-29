package io.github.pirut.chunks3.client;

import static org.junit.jupiter.api.Assertions.*;

import it.unimi.dsi.fastutil.objects.Object2IntOpenHashMap;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.Map;
import net.minecraft.SharedConstants;
import net.minecraft.core.Direction;
import net.minecraft.server.Bootstrap;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

/** Regression tests for 14-bit {@link FarMesher#VOXEL_LOOK_MASK} quantization and overflow protection in {@link FarLooks}. */
class FarLooksTest {
    @BeforeAll static void bootstrap() {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
    }

    @Test void lookIdsNeverWrapPast14BitMaskAndFallBackToMatchingBlockFace() {
        FarLooks looks = new FarLooks();
        FarFaces.Face face = new FarFaces.Face(0, 0, 1, 1, 0xFF44AA33, 0);
        BlockState grass = Blocks.GRASS_BLOCK.defaultBlockState();
        BlockState stone = Blocks.STONE.defaultBlockState();
        BlockState oak = Blocks.OAK_LEAVES.defaultBlockState();

        int untintedGrassUp = looks.id(grass, Direction.UP, face, 0xFFFFFF, 0xFFFFFF, true);
        int stoneNorth = looks.id(stone, Direction.NORTH, face, 0x808080, 0xFFFFFF, true);
        assertTrue(untintedGrassUp >= 0 && untintedGrassUp < FarLooks.MAX_LOOKS);
        assertTrue(stoneNorth >= 0 && stoneNorth < FarLooks.MAX_LOOKS);

        // Fill table up to QUANTIZE_FROM with unique 24-bit tints on oak leaves.
        for (int i = 0; looks.count() < FarLooks.QUANTIZE_FROM; i++) {
            int id = looks.id(oak, Direction.UP, face, i & 0xFFFFFF, 0xFFFFFF, true);
            assertEquals(id, id & FarMesher.VOXEL_LOOK_MASK);
        }
        // Past QUANTIZE_FROM, nearby tints differing only in low 3 bits coalesce to the same quantized look id.
        int q1 = looks.id(oak, Direction.UP, face, 0x8090A1, 0xFFFFFF, true);
        int q2 = looks.id(oak, Direction.UP, face, 0x8090A7, 0xFFFFFF, true);
        assertEquals(q1, q2, "5-bit/channel quantization coalesces nearby tints past QUANTIZE_FROM");

        // Drive the table all the way to the MAX_LOOKS ceiling with distinct 5-bit quantized tints.
        int step = 0;
        while (looks.count() < FarLooks.MAX_LOOKS) {
            int r = (step & 31) << 3;
            int g = ((step >> 5) & 31) << 3;
            int b = ((step >> 10) & 31) << 3;
            int id = looks.id(oak, Direction.UP, face, (r << 16) | (g << 8) | b, 0xFFFFFF, true);
            assertTrue(id >= 0 && id < FarLooks.MAX_LOOKS);
            step++;
        }
        assertEquals(FarLooks.MAX_LOOKS, looks.count());

        // At ceiling, requesting brand new tints never overflows or wraps to a wrong block;
        // it falls back to untinted / existing (state, face, textured) looks!
        int grassFallback = looks.id(grass, Direction.UP, face, 0x123456, 0x654321, true);
        assertEquals(untintedGrassUp, grassFallback, "prefers untinted look for the exact same (state, face, textured)");
        int stoneFallback = looks.id(stone, Direction.NORTH, face, 0x112233, 0xFFFFFF, true);
        assertEquals(stoneNorth, stoneFallback, "falls back to existing look for (state, face, textured)");
        int neverSeenFallback = looks.id(Blocks.DIRT.defaultBlockState(), Direction.DOWN, face, 0x445566, 0xFFFFFF, true);
        assertEquals(0, neverSeenFallback, "unseen block at ceiling cleanly falls back to look 0 without wrapping");
        assertEquals(FarLooks.MAX_LOOKS, looks.count(), "count never exceeds VOXEL_LOOK_MASK");
    }

    @Test void renderReadsDoNotWaitForWriterMonitorAndSeeIdsBeforeWriterUnlocks() throws Exception {
        FarLooks looks = new FarLooks();
        FarFaces.Face face = new FarFaces.Face(0, 0, 1, 1, 0xFF44AA33, 0);
        var executor = Executors.newSingleThreadExecutor();
        try {
            synchronized (looks) {
                var empty = executor.submit(() -> looks.read().count());
                assertEquals(0, empty.get(2, TimeUnit.SECONDS));
                int id = looks.id(Blocks.STONE.defaultBlockState(), Direction.UP, face, 0x123456, 0x654321, true);
                var read = executor.submit(() -> {
                    assertEquals(1, looks.count());
                    assertEquals(0, looks.rebinds());
                    assertEquals(0x123456, looks.copy(id, id + 1)[5]);
                    return looks.read();
                }).get(2, TimeUnit.SECONDS);
                assertEquals(id + 1, read.count());
                assertEquals(0x654321, read.copy(id, id + 1)[9]);
            }
        } finally {
            executor.shutdownNow();
        }
    }

    @Test void snapshotsKeepTheirBoundsAndBytesAcrossGrowthRebindAndReload() throws Exception {
        FarLooks looks = new FarLooks();
        BlockState stone = Blocks.STONE.defaultBlockState();
        FarFaces.Face original = new FarFaces.Face(0, 0, 1, 1, 0xFF44AA33, 0);
        looks.id(stone, Direction.UP, original, 0x123456, 0x654321, true);
        FarLooks.Read first = looks.read();
        int[] expected = first.copy(0, 1);
        for (int i = 1; i < 1030; i++) looks.id(stone, Direction.UP, original, i, 0xFFFFFF, true);
        assertEquals(1030, looks.read().count());
        assertEquals(1, first.count());
        assertThrows(IndexOutOfBoundsException.class, () -> first.copy(0, 2));
        var ids = new Object2IntOpenHashMap<BlockState>();
        ids.put(stone, 71);
        FarLooks.Read grown = looks.read();
        looks.rebind(ids);
        FarLooks.Read rebound = looks.read();
        assertEquals(grown.rebinds() + 1, rebound.rebinds());
        assertEquals(0, grown.copy(0, 1)[6]);
        assertEquals(71, rebound.copy(0, 1)[6]);

        // Seed the face cache so reload exercises the production rewrite without a GL atlas.
        FarFaces faces = new FarFaces();
        var cache = FarFaces.class.getDeclaredField("faces");
        cache.setAccessible(true);
        @SuppressWarnings("unchecked")
        Map<BlockState, FarFaces.Face[]> cached = (Map<BlockState, FarFaces.Face[]>) cache.get(faces);
        FarFaces.Face changed = new FarFaces.Face(.25F, .5F, .75F, 1, 0xFFABCDEF, 0, true, 8, 9, 0, 0xFF112233);
        FarFaces.Face[] sides = new FarFaces.Face[6];
        java.util.Arrays.fill(sides, changed);
        cached.put(stone, sides);
        looks.reload(faces);
        FarLooks.Read reloaded = looks.read();
        assertEquals(rebound.rebinds() + 1, reloaded.rebinds());
        int[] row = reloaded.copy(0, 1);
        assertEquals(Float.floatToIntBits(.25F), row[0]);
        assertEquals(0xABCDEF, row[4]);
        assertEquals(0x123456, row[5]); // Existing mesh tint keeps its id until remeshed.
        assertEquals(71, row[6]);
        assertEquals(0, row[7] & FarLooks.TEXTURED);
        assertEquals(8 | 9 << 16, row[8]);
        assertEquals(0x654321, row[9]);
        assertEquals(0xFF112233, row[10]);
        assertEquals(Float.floatToIntBits(0), rebound.copy(0, 1)[0]);
        assertArrayEquals(expected, first.copy(0, 1));
        int fresh = looks.id(stone, Direction.UP, changed, 0xABC123, 0xDEF456, true);
        assertEquals(1030, fresh);
        assertEquals(fresh + 1, looks.read().count());
        assertEquals(0xABC123, looks.read().copy(fresh, fresh + 1)[5]);
        looks.rebind(null);
        assertEquals(0, looks.read().copy(fresh, fresh + 1)[6]);
        assertEquals(71, reloaded.copy(0, 1)[6]);
    }
}

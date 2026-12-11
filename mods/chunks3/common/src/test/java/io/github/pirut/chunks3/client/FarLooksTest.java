package io.github.pirut.chunks3.client;

import static org.junit.jupiter.api.Assertions.*;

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
}

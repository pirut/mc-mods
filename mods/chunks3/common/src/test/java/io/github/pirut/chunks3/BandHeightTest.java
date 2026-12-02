package io.github.pirut.chunks3;

import static org.junit.jupiter.api.Assertions.assertEquals;

import net.minecraft.SharedConstants;
import net.minecraft.server.Bootstrap;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.levelgen.Heightmap;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

/** {@link CubeWorld#heightTop(Heightmap.Types, int, int, int, int)} reads only its band, whatever stands above it. */
class BandHeightTest {
    @BeforeAll static void boot() {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
        SkylightPolicyTest.registries();
    }

    @Test void eachBandFindsItsOwnGround() {
        SkylightPolicyTest.TestWorld world = new SkylightPolicyTest.TestWorld(new SkylightPolicy(-272, 639, 639));
        for (int cy = -26; cy <= 56; cy++) world.put(0, cy, 0);
        world.set(5, -330, 5, Blocks.NETHERRACK.defaultBlockState());
        world.set(5, 64, 5, Blocks.GRASS_BLOCK.defaultBlockState());
        world.set(5, 70, 5, Blocks.OAK_LEAVES.defaultBlockState());
        world.set(5, 700, 5, Blocks.END_STONE.defaultBlockState());
        world.set(5, 720, 5, Blocks.END_STONE.defaultBlockState());

        assertEquals(720, world.heightTop(Heightmap.Types.MOTION_BLOCKING, 5, 5, 640, 895), "the End's top");
        assertEquals(70, world.heightTop(Heightmap.Types.MOTION_BLOCKING, 5, 5, -64, 319), "the Overworld's top, End above it ignored");
        assertEquals(64, world.heightTop(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, 5, 5, -64, 319), "under the canopy");
        assertEquals(-330, world.heightTop(Heightmap.Types.WORLD_SURFACE, 5, 5, -400, -273), "the Nether's");
        assertEquals(700, world.heightTop(Heightmap.Types.WORLD_SURFACE, 5, 5, 640, 710), "an upper bound inside the band");
        assertEquals(319, world.heightTop(Heightmap.Types.WORLD_SURFACE, 5, 5, 320, 639), "an empty band answers minY - 1");
        assertEquals(639, world.heightTop(Heightmap.Types.WORLD_SURFACE, 6, 6, 640, 895), "an empty column");

        // The unbounded query still follows the sky top, which the ceiling keeps at the Overworld.
        assertEquals(70, world.skyTop(5, 5));
        assertEquals(64, world.heightTop(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, 5, 5));
    }

    @Test void unloadedCubesReadAsEmpty() {
        SkylightPolicyTest.TestWorld world = new SkylightPolicyTest.TestWorld(SkylightPolicy.DEFAULT);
        world.put(0, 40, 0);
        world.put(0, 43, 0);
        world.set(1, 645, 1, Blocks.END_STONE.defaultBlockState());
        world.set(1, 690, 1, Blocks.OBSIDIAN.defaultBlockState());
        // Cubes 41 and 42 are not loaded: skipped, not taken for ground.
        assertEquals(690, world.heightTop(Heightmap.Types.MOTION_BLOCKING, 1, 1, 640, 895));
        world.set(1, 690, 1, Blocks.AIR.defaultBlockState());
        assertEquals(645, world.heightTop(Heightmap.Types.MOTION_BLOCKING, 1, 1, 640, 895));
    }
}

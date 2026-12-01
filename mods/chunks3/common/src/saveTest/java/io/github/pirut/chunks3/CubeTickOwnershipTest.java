package io.github.pirut.chunks3;

import io.github.pirut.chunks3.gen.CubeExtras;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.chunk.LevelChunkSection;
import net.minecraft.world.ticks.SavedTick;
import net.minecraft.world.ticks.TickPriority;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class CubeTickOwnershipTest {
    @Test void carrierKeepsExtrasAndCubeSerializesBothCopiesOfGeneratedDeepWork() {
        var section = new LevelChunkSection(SaveTestRegistries.biomes());
        Cube cube = new Cube(0, -400, 0, section);
        CubeExtras extras = new CubeExtras();
        var tick = new SavedTick<>(Blocks.SAND, new BlockPos(0, -6400, 0), 4, TickPriority.HIGH);
        extras.blockTicks().add(tick);
        extras.blockTicks().add(tick);
        var original = extras.save();
        CubeOwnedTicks ticks = new CubeOwnedTicks();
        ticks.adopt(cube, extras, false);
        assertNull(ticks.get(cube.key));
        assertEquals(original, CubeOwnedTicks.owedTag(extras, null));
        cube.tickOwnership = CubicDimension.TickOwnership.CUBE;
        ticks.adopt(cube, extras, false);
        assertTrue(cube.dirty);
        assertTrue(extras.blockTicks().isEmpty());
        assertEquals(original, CubeOwnedTicks.owedTag(extras, ticks.get(cube.key)));
    }
}

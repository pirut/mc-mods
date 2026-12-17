package io.github.pirut.microcosm.client;

import static org.junit.jupiter.api.Assertions.*;

import io.github.pirut.microcosm.Builds;
import io.github.pirut.microcosm.InPlace;
import io.github.pirut.microcosm.gen.Cells;
import io.github.pirut.microcosm.gen.MicroTerrain;
import java.util.HashMap;
import java.util.Map;
import net.minecraft.SharedConstants;
import net.minecraft.core.BlockPos;
import net.minecraft.server.Bootstrap;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

class MiniWorldsTest {
    @BeforeAll static void registries() {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
    }

    @Test void flatPreviewsAndRisingGroundNeverShareAMesh() {
        assertTrue(MiniWorlds.canReuse(0, 0));
        for (int step : new int[]{1, 2, 4, 8}) {
            assertFalse(MiniWorlds.canReuse(step, 0));
            assertFalse(MiniWorlds.canReuse(0, step));
            assertTrue(MiniWorlds.canReuse(step, step));
            assertTrue(MiniWorlds.canReuse(1, step));
        }
        assertFalse(MiniWorlds.canReuse(8, 1));
    }

    private static MicroTerrain meadow() {
        Cells cells = new Cells((x, y, z) -> (y == 103 ? (2 * (x - 8) > z - 7 ? Blocks.SAND : Blocks.GRASS_BLOCK)
                : y == 102 ? Blocks.STONE : Blocks.AIR).defaultBlockState());
        return new MicroTerrain(cells, MicroTerrain.seedOf("microcosm".hashCode()));
    }

    private static Map<BlockPos, BlockState> trees(MicroTerrain terrain, BlockPos block, boolean flat) {
        Map<BlockPos, BlockState> blocks = new HashMap<>();
        MiniWorlds.treesOn(terrain, block, flat, (x, y, z, state) -> blocks.put(new BlockPos(x, y, z), state));
        return blocks;
    }

    @Test void oakCrossesIntoDeeperGroundWithoutBendingItsCrown() {
        MicroTerrain terrain = meadow();
        BlockPos block = new BlockPos(6, 103, 8);
        // The oak's root is 13 down. Its western leaves overhang a column 14 down.
        var flat = trees(terrain, block, true);
        for (int y = 0; y < 4; y++) assertTrue(flat.get(new BlockPos(1, y, 49)).is(Blocks.OAK_LOG));
        var west = trees(terrain, block.west(), true);
        for (int y = 1; y <= 2; y++) assertTrue(west.get(new BlockPos(127, y, 50)).is(Blocks.OAK_LEAVES));

        for (BlockPos cell : new BlockPos[] {block, block.west()}) {
            Map<BlockPos, BlockState> real = new HashMap<>();
            terrain.trees(cell.getX(), cell.getY(), cell.getZ(), (x, up, z, state) -> real.put(new BlockPos(x, up, z), state));
            assertEquals(real, trees(terrain, cell, false));
            var visible = trees(terrain, cell, true);
            assertEquals(real.size(), visible.size());
            assertTrue(visible.keySet().stream().allMatch(pos -> pos.getY() >= 0));
        }
    }

    @Test void editsRemoveOnlyTheOriginalMicroBlockAtBothScales() {
        MicroTerrain terrain = meadow();
        BlockPos block = new BlockPos(5, 103, 8);
        long space = block.above().asLong();
        int leaf = Builds.local(127, InPlace.RELIEF - 12, 50);
        try {
            for (var edit : new BlockState[] {Blocks.AIR.defaultBlockState(), Blocks.STONE.defaultBlockState()}) {
                TinyBuilds.predict(null, space, leaf, edit);
                var flat = trees(terrain, block, true);
                assertFalse(flat.containsKey(new BlockPos(127, 1, 50)));
                assertTrue(flat.get(new BlockPos(127, 2, 50)).is(Blocks.OAK_LEAVES));
                var near = trees(terrain, block, false);
                assertFalse(near.containsKey(new BlockPos(127, -12, 50)));
                assertTrue(near.get(new BlockPos(127, -11, 50)).is(Blocks.OAK_LEAVES));
            }
        } finally {
            TinyBuilds.predict(null, space, leaf, null);
        }
    }
}

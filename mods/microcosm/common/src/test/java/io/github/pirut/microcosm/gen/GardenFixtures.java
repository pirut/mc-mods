package io.github.pirut.microcosm.gen;

import io.github.pirut.microcosm.BellStalkBlock.Part;
import net.minecraft.core.Direction;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;

/** Both loaders exercise the same garden geometry, including when only vanilla blocks are registered. */
public final class GardenFixtures {
    private GardenFixtures() {}

    static Gardens.Heads heads() {
        return new Gardens.Heads(Blocks.SEA_LANTERN.defaultBlockState(), Blocks.SHROOMLIGHT.defaultBlockState(),
                GardenFixtures::stalk, GardenFixtures::stalk);
    }

    static BlockState stalk(Part part, Direction facing) {
        var block = switch (part) {
            case ROOT -> Blocks.GREEN_GLAZED_TERRACOTTA;
            case LEAF -> Blocks.LIME_GLAZED_TERRACOTTA;
            case SHAFT -> Blocks.CYAN_GLAZED_TERRACOTTA;
            case BEND -> Blocks.BLUE_GLAZED_TERRACOTTA;
            case NECK -> Blocks.LIGHT_BLUE_GLAZED_TERRACOTTA;
        };
        return block.defaultBlockState().setValue(BlockStateProperties.HORIZONTAL_FACING, facing);
    }

    public static MicroTerrain planted(Cells cells, long seed) {
        return new MicroTerrain(cells, seed, heads());
    }
}

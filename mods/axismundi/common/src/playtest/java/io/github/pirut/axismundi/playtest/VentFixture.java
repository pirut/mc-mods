package io.github.pirut.axismundi.playtest;

import io.github.pirut.axismundi.gen.AxisTransitions;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.Blocks;

/** Two dry source mouths in the disposable world, for seeds whose natural source layers are sealed. */
final class VentFixture {
    private VentFixture() {}

    static void generate(ServerLevel level, long seed, BlockPos anchor) {
        int x = anchor.getX(), z = anchor.getZ();
        for (int dx = -2; dx <= 5; dx++) for (int dz = -2; dz <= 5; dz++) {
            for (int y = -64; y <= -61; y++) level.setBlock(new BlockPos(x+dx, y, z+dz), Blocks.AIR.defaultBlockState(), 18);
            for (int y = -276; y <= -273; y++) level.setBlock(new BlockPos(x+dx, y, z+dz), Blocks.AIR.defaultBlockState(), 18);
            level.setBlock(new BlockPos(x+dx, -277, z+dz), Blocks.NETHERRACK.defaultBlockState(), 18);
        }
        var open = new AxisTransitions(seed, (vx, vz) -> new AxisTransitions.VentMouths(-276, -64));
        for (int dx = -2; dx <= 5; dx++) for (int dz = -2; dz <= 5; dz++) {
            for (int y = -272; y <= -65; y++) {
                var pos = new BlockPos(x+dx, y, z+dz);
                level.setBlock(pos, open.sampleLowerBlock(pos.getX(), y, pos.getZ()), 18);
            }
        }
        for (int y = -276; y <= -273; y++) {
            level.setBlock(new BlockPos(x + 1, y, z), Blocks.TWISTING_VINES_PLANT.defaultBlockState(), 18);
        }
        level.setBlock(new BlockPos(x + 1, -64, z), Blocks.TWISTING_VINES.defaultBlockState(), 18);
    }
}

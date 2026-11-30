package io.github.pirut.axismundi.playtest;

import io.github.pirut.axismundi.AxisBands;
import io.github.pirut.axismundi.gen.AxisTransitions;
import io.github.pirut.axismundi.gen.SourceColumnSnapshot;
import io.github.pirut.chunks3.CubicLevel;
import io.github.pirut.chunks3.ServerCubeWorld;
import java.util.List;
import java.util.Map;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.chunk.LevelChunkSection;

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
        // Use the same two mouth checks as world generation, including its dry floor and footprint requirements.
        var cubes = (ServerCubeWorld) CubicLevel.of(level);
        var open = new AxisTransitions(seed, (vx, vz) ->
                AxisTransitions.isOverworldMouthOpen((cx, cz) -> mouth(cubes, AxisBands.Band.OVERWORLD, cx, cz, -64), vx, vz)
                && AxisTransitions.isNetherMouthOpen((cx, cz) -> mouth(cubes, AxisBands.Band.NETHER, cx, cz, -273), vx, vz));
        for (int dx = -2; dx <= 5; dx++) for (int dz = -2; dz <= 5; dz++) {
            for (int y = -272; y <= -65; y++) {
                var pos = new BlockPos(x+dx, y, z+dz);
                level.setBlock(pos, open.sampleLowerBlock(pos.getX(), y, pos.getZ()), 18);
            }
        }
        // Generate the Nether-side rooted vine with the same decorator used on a real source section.
        int vineX = x + 1;
        var section = new LevelChunkSection(level.registryAccess().registryOrThrow(Registries.BIOME));
        for (int y = -288; y <= -273; y++) {
            section.setBlockState(vineX & 15, y & 15, z & 15, level.getBlockState(new BlockPos(vineX, y, z)), false);
        }
        open.decorateOpenVentNetherMouth(section, vineX >> 4, -18, z >> 4);
        for (int y = -276; y <= -273; y++) {
            level.setBlock(new BlockPos(vineX, y, z), section.getBlockState(vineX & 15, y & 15, z & 15), 18);
        }
    }

    private static SourceColumnSnapshot mouth(ServerCubeWorld cubes, AxisBands.Band band, int cx, int cz, int worldY) {
        var cube = cubes.cubeAtBlock(cx << 4, worldY, cz << 4);
        var sections = new SourceColumnSnapshot.SectionCopy[]{new SourceColumnSnapshot.SectionCopy(cube.section.getStates(), null)};
        return new SourceColumnSnapshot(band, cx, cz, (worldY - band.offsetY()) >> 4, sections,
                List.of(), List.of(), List.of(), List.of(), new short[1][], Map.of(), Map.of(), null, null);
    }
}

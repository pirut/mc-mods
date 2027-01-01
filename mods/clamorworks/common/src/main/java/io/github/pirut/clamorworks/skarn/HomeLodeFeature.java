package io.github.pirut.clamorworks.skarn;

import io.github.pirut.clamorworks.core.HomeLodes;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.WorldGenLevel;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.feature.Feature;
import net.minecraft.world.level.levelgen.feature.FeaturePlaceContext;
import net.minecraft.world.level.levelgen.feature.configurations.NoneFeatureConfiguration;

/** The lodes near the start of a world: runs once in every chunk and lays what falls into that chunk, and nothing outside it. */
public class HomeLodeFeature extends Feature<NoneFeatureConfiguration> {
    public HomeLodeFeature() {
        super(NoneFeatureConfiguration.CODEC);
    }

    @Override
    public boolean place(FeaturePlaceContext<NoneFeatureConfiguration> context) {
        WorldGenLevel level = context.level();
        Home home = Home.of(level.getLevel());
        ChunkPos chunk = new ChunkPos(context.origin());
        if (!home.near(chunk.getMiddleBlockX(), chunk.getMiddleBlockZ(), 12)) return false;
        int placed = 0;
        for (HomeLodes.Spot s : home.spots()) {
            int x0 = Math.max(chunk.getMinBlockX(), s.x() - s.radius()), x1 = Math.min(chunk.getMaxBlockX(), s.x() + s.radius());
            int z0 = Math.max(chunk.getMinBlockZ(), s.z() - s.radius()), z1 = Math.min(chunk.getMaxBlockZ(), s.z() + s.radius());
            for (int x = x0; x <= x1; x++) {
                for (int z = z0; z <= z1; z++) {
                    int rich = HomeLodes.rich(home.seed, s, x, z);
                    int y = rich < 0 ? Ground.NONE : s.dry() ? Ground.find(level, x, z) : Ground.bed(level, x, z);
                    if (y == Ground.NONE) continue;
                    BlockPos pos = new BlockPos(x, y, z);
                    BlockState lode = Home.block(s.kind()).defaultBlockState().setValue(LodeBlock.RICHNESS, Math.min(rich, LodeBlock.MAX_RICHNESS));
                    Ground.surface(level, pos, lode);
                    if (Ground.isGround(level.getBlockState(pos.below()))) level.setBlock(pos.below(), Blocks.STONE.defaultBlockState(), Block.UPDATE_CLIENTS);
                    placed++;
                }
            }
        }
        return placed > 0;
    }
}

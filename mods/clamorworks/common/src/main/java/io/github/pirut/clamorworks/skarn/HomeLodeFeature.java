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

/**
 * The lodes near the start of a world: runs once in every chunk and lays what falls into that chunk, and nothing outside it. They are whole
 * whatever has become of the land since they were planned: see {@link HomeLodes#lay}.
 */
public class HomeLodeFeature extends Feature<NoneFeatureConfiguration> {
    public HomeLodeFeature() {
        super(NoneFeatureConfiguration.CODEC);
    }

    @Override
    public boolean place(FeaturePlaceContext<NoneFeatureConfiguration> context) {
        WorldGenLevel level = context.level();
        // Some generators try out the features of other mods without a level; those have to be sown
        if (level.getLevel() == null) return false;
        ChunkPos chunk = new ChunkPos(context.origin());
        Home home = Home.of(level.getLevel(), chunk.getMiddleBlockX(), chunk.getMiddleBlockZ());
        if (!home.near(chunk.getMiddleBlockX(), chunk.getMiddleBlockZ(), 12)) return false;
        int placed = 0;
        for (HomeLodes.Spot s : home.spots()) {
            int x0 = Math.max(chunk.getMinBlockX(), s.x() - s.radius()), x1 = Math.min(chunk.getMaxBlockX(), s.x() + s.radius());
            int z0 = Math.max(chunk.getMinBlockZ(), s.z() - s.radius()), z1 = Math.min(chunk.getMaxBlockZ(), s.z() + s.radius());
            for (int x = x0; x <= x1; x++) {
                for (int z = z0; z <= z1; z++) {
                    int rich = HomeLodes.rich(home.seed, s, x, z);
                    if (rich < 0) continue;
                    int y = home.lay(s, x, z, s.dry() ? Ground.find(level, x, z) : Ground.bed(level, x, z));
                    if (y == HomeLodes.NONE) continue;
                    BlockPos pos = new BlockPos(x, y, z);
                    BlockState there = level.getBlockState(pos);
                    // Only a building may keep its place
                    if (!Ground.isOpen(there) && !Ground.isLand(there)) continue;
                    BlockState lode = Home.block(s.kind()).defaultBlockState().setValue(LodeBlock.RICHNESS, Math.min(rich, LodeBlock.MAX_RICHNESS));
                    Ground.surface(level, pos, lode);
                    if (Ground.isGround(level.getBlockState(pos.below()))) level.setBlock(pos.below(), Blocks.STONE.defaultBlockState(), Block.UPDATE_CLIENTS);
                    else Ground.prop(level, pos);
                    placed++;
                }
            }
        }
        return placed > 0;
    }
}

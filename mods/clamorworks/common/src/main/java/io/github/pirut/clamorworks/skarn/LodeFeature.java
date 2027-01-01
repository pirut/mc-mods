package io.github.pirut.clamorworks.skarn;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.util.Mth;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.WorldGenLevel;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.feature.Feature;
import net.minecraft.world.level.levelgen.feature.FeaturePlaceContext;
import net.minecraft.world.level.levelgen.feature.configurations.FeatureConfiguration;

/** A rounded patch of one lode laid over the ground, rich in the middle and thin at the rim. Farther from spawn, richer. */
public class LodeFeature extends Feature<LodeFeature.Config> {
    public record Config(Block lode, int minRadius, int maxRadius, int richness) implements FeatureConfiguration {
        // At most 15: a feature may only write into the chunks next to its own
        public static final Codec<Config> CODEC = RecordCodecBuilder.create(i -> i.group(
                BuiltInRegistries.BLOCK.byNameCodec().fieldOf("lode").forGetter(Config::lode),
                Codec.intRange(2, 12).fieldOf("min_radius").forGetter(Config::minRadius),
                Codec.intRange(2, 12).fieldOf("max_radius").forGetter(Config::maxRadius),
                Codec.intRange(0, LodeBlock.MAX_RICHNESS).fieldOf("richness").forGetter(Config::richness)
        ).apply(i, Config::new));
    }

    public LodeFeature() {
        super(Config.CODEC);
    }

    @Override
    public boolean place(FeaturePlaceContext<Config> context) {
        Config c = context.config();
        RandomSource random = context.random();
        WorldGenLevel level = context.level();
        if (level.getLevel() == null) return false;
        BlockPos at = context.origin();
        Home home = Home.of(level.getLevel(), at.getX(), at.getZ());
        // The lodes every world has near its start come first
        if (home.near(at.getX(), at.getZ(), c.maxRadius)) return false;
        double far = Math.sqrt(Mth.square((double) at.getX() - home.start.getX()) + Mth.square((double) at.getZ() - home.start.getZ()));
        int richness = c.richness + (far > 500 ? 1 : 0) + (far > 1300 ? 1 : 0);
        return grow(level, at, c.lode, Mth.nextInt(random, Math.min(c.minRadius, c.maxRadius), c.maxRadius), richness, random) > 0;
    }

    /** Lays a patch round a column and returns how many blocks it covers. Also for a live level. */
    public static int grow(WorldGenLevel level, BlockPos centre, Block lode, int radius, int richness, RandomSource random) {
        int middle = Ground.find(level, centre.getX(), centre.getZ());
        if (middle == Ground.NONE || !lode.defaultBlockState().hasProperty(LodeBlock.RICHNESS)) return 0;
        // Two slow waves round the rim, so no patch is a plain circle
        float a = random.nextFloat() * Mth.TWO_PI, b = random.nextFloat() * Mth.TWO_PI;
        int placed = 0;
        for (int x = -radius; x <= radius; x++) {
            for (int z = -radius; z <= radius; z++) {
                double angle = Mth.atan2(z, x), rim = radius * (0.86 + 0.09 * Math.sin(2 * angle + a) + 0.05 * Math.sin(5 * angle + b));
                double d = Math.sqrt(x * x + z * z) / Math.max(1, rim);
                // The last ring is ragged
                if (d > 1 || d > 0.82 && random.nextInt(3) == 0) continue;
                int y = Ground.find(level, centre.getX() + x, centre.getZ() + z);
                if (y == Ground.NONE || Math.abs(y - middle) > 4) continue;
                int rich = Mth.clamp((int) Math.round(richness * (1.05 - 0.85 * d) + random.nextFloat() * 1.6 - 0.8), 0, LodeBlock.MAX_RICHNESS);
                BlockState state = lode.defaultBlockState().setValue(LodeBlock.RICHNESS, rich);
                BlockPos pos = new BlockPos(centre.getX() + x, y, centre.getZ() + z);
                Ground.surface(level, pos, state);
                // Firm ground under it, so nothing falls or washes out once it is dug
                BlockState under = level.getBlockState(pos.below());
                if (Ground.isGround(under)) level.setBlock(pos.below(), Blocks.STONE.defaultBlockState(), Block.UPDATE_CLIENTS);
                placed++;
            }
        }
        return placed;
    }
}

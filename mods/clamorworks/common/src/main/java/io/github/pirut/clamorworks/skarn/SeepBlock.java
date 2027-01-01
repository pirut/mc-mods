package io.github.pirut.clamorworks.skarn;

import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.BlockParticleOption;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.minecraft.world.level.block.state.BlockState;

/** Ground that crude wells up through. Never runs dry; a seep jack stands on it. */
public class SeepBlock extends Block {
    public SeepBlock(BlockBehaviour.Properties properties) {
        super(properties);
    }

    /** A slow bubble now and then. */
    @Override
    public void animateTick(BlockState state, Level level, BlockPos pos, RandomSource random) {
        if (random.nextInt(5) != 0 || !level.getBlockState(pos.above()).isAir()) return;
        double x = pos.getX() + 0.3 + random.nextDouble() * 0.4, z = pos.getZ() + 0.3 + random.nextDouble() * 0.4;
        for (int i = 0; i < 4; i++) {
            level.addParticle(new BlockParticleOption(ParticleTypes.BLOCK, Blocks.BLACK_CONCRETE.defaultBlockState()), x, pos.getY() + 1.02, z, 0, 0.06, 0);
        }
        if (random.nextInt(3) == 0) level.playLocalSound(x, pos.getY() + 1, z, SoundEvents.LAVA_POP, SoundSource.BLOCKS, 0.25f, 0.4f + random.nextFloat() * 0.2f, false);
    }
}

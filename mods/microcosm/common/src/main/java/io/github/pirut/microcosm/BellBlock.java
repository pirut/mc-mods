package io.github.pirut.microcosm;

import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.DustParticleOptions;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.SoundType;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.material.MapColor;
import net.minecraft.world.level.material.PushReaction;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;
import org.joml.Vector3f;

/** One harvestable flower head. Its stalk is ordinary terrain and can be mined separately. */
public final class BellBlock extends Block {
    private static final VoxelShape HEAD = Shapes.or(box(5, 0, 5, 11, 4, 11), box(1, 4, 1, 15, 14, 15));
    private final DustParticleOptions pollen;

    public BellBlock(boolean sun) {
        super(Properties.of().mapColor(sun ? MapColor.COLOR_ORANGE : MapColor.COLOR_LIGHT_BLUE)
                .strength(0.2F).sound(SoundType.FLOWERING_AZALEA).noOcclusion()
                .pushReaction(PushReaction.DESTROY).lightLevel(state -> 10));
        pollen = new DustParticleOptions(sun ? new Vector3f(1F, 0.68F, 0.2F) : new Vector3f(0.38F, 0.94F, 1F), 0.65F);
    }

    @Override
    protected VoxelShape getShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext context) {
        return HEAD;
    }

    @Override
    public void animateTick(BlockState state, Level level, BlockPos pos, RandomSource random) {
        if (!Extras.DUST_MOTES.on() || random.nextInt(4) != 0) return;
        level.addParticle(pollen, pos.getX() + random.nextDouble(), pos.getY() + 0.9 + random.nextDouble() * 0.4,
                pos.getZ() + random.nextDouble(), 0, 0.015, 0);
    }
}

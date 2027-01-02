package io.github.pirut.clamorworks.heat;

import io.github.pirut.clamorworks.core.Ways;
import io.github.pirut.clamorworks.machine.Txt;
import io.github.pirut.clamorworks.skarn.LodeBlock;
import java.util.List;
import java.util.function.Supplier;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.network.chat.Component;
import net.minecraft.util.RandomSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.TooltipFlag;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.storage.loot.LootParams;

/** Ground that never cooled. Only a powered drill with acid gets anything out of it; a pick only breaks it up. */
public final class EmberLodeBlock extends LodeBlock {
    /** Acid for one piece. */
    public static final int ACID = Ways.EMBER_ACID;

    public EmberLodeBlock(Supplier<? extends Item> unit, Properties properties) {
        super(unit, properties);
    }

    @Override
    public void appendHoverText(ItemStack stack, Item.TooltipContext context, List<Component> lines, TooltipFlag flag) {
        Txt.tip(getDescriptionId(), lines);
    }

    @Override
    public List<ItemStack> getDrops(BlockState state, LootParams.Builder params) {
        return List.of();
    }

    @Override
    public void stepOn(Level level, BlockPos pos, BlockState state, Entity entity) {
        if (!entity.isSteppingCarefully() && entity instanceof LivingEntity) entity.hurt(level.damageSources().hotFloor(), 1);
        super.stepOn(level, pos, state, entity);
    }

    @Override
    public void animateTick(BlockState state, Level level, BlockPos pos, RandomSource random) {
        if (random.nextInt(9) != 0 || !level.getBlockState(pos.above()).isAir()) return;
        level.addParticle(ParticleTypes.LAVA, pos.getX() + random.nextDouble(), pos.getY() + 1.02, pos.getZ() + random.nextDouble(), 0, 0, 0);
    }
}

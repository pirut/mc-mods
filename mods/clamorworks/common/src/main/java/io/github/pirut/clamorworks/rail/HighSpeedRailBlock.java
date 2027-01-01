package io.github.pirut.clamorworks.rail;

import io.github.pirut.clamorworks.machine.BigBlockItem;
import net.minecraft.core.BlockPos;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.context.UseOnContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.BaseRailBlock;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.RailBlock;
import net.minecraft.world.level.block.SoundType;
import net.minecraft.world.level.block.state.BlockState;

/** A rail in every way, only that trains may go much faster on it. What makes it fast is in {@link RailWorld}, which tells the railway what it is made of. */
public final class HighSpeedRailBlock extends RailBlock {
    public HighSpeedRailBlock(Properties properties) {
        super(properties);
    }

    /** Put in the place of another rail it keeps lying as that one did; anywhere else it looks for its neighbours. */
    @Override
    protected void onPlace(BlockState state, Level level, BlockPos pos, BlockState old, boolean moved) {
        if (!(old.getBlock() instanceof BaseRailBlock)) super.onPlace(state, level, pos, old, moved);
    }

    /** Used on a plain rail it takes its place, and the old one goes into the bag. */
    static final class Laid extends BigBlockItem {
        Laid(Block block, Properties properties) {
            super(block, properties);
        }

        @Override
        public InteractionResult useOn(UseOnContext context) {
            Level level = context.getLevel();
            BlockPos pos = context.getClickedPos();
            BlockState old = level.getBlockState(pos);
            Player player = context.getPlayer();
            if (!old.is(Blocks.RAIL) || player == null) return super.useOn(context);
            if (!RailWorld.may(player, pos)) return InteractionResult.FAIL;
            if (level.isClientSide) return InteractionResult.SUCCESS;
            // One block goes and another comes
            if (!RailWorld.mayTake(player, pos) || !RailWorld.mayPut(player, pos)) return InteractionResult.FAIL;
            if (!level.setBlock(pos, getBlock().withPropertiesOf(old), Block.UPDATE_ALL)) return InteractionResult.FAIL;
            SoundType sound = old.getSoundType();
            level.playSound(null, pos, sound.getPlaceSound(), SoundSource.BLOCKS, (sound.getVolume() + 1) / 2, sound.getPitch() * 0.8f);
            if (!player.hasInfiniteMaterials()) {
                context.getItemInHand().shrink(1);
                player.getInventory().placeItemBackInInventory(new ItemStack(Blocks.RAIL));
            }
            return InteractionResult.CONSUME;
        }
    }
}

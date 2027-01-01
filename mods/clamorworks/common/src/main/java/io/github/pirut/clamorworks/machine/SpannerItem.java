package io.github.pirut.clamorworks.machine;

import io.github.pirut.clamorworks.Clamorworks;
import io.github.pirut.clamorworks.skarn.GeodeBlock;
import io.github.pirut.clamorworks.skarn.LodeBlock;
import io.github.pirut.clamorworks.skarn.SeepBlock;
import io.github.pirut.clamorworks.world.Packs;
import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.context.UseOnContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;

/** Turns the works' blocks a quarter; used while sneaking it picks them up, contents and all, straight into the inventory. */
public final class SpannerItem extends TipItem {
    public SpannerItem(Properties properties) {
        super(properties);
    }

    /** Blocks the spanner works on: everything of this mod but the ground and the nests. */
    public static boolean fits(BlockState state) {
        Block b = state.getBlock();
        return BuiltInRegistries.BLOCK.getKey(b).getNamespace().equals(Clamorworks.MOD_ID)
                && !(b instanceof LodeBlock) && !(b instanceof SeepBlock) && !(b instanceof GeodeBlock);
    }

    @Override
    public InteractionResult useOn(UseOnContext context) {
        Level level = context.getLevel();
        Player player = context.getPlayer();
        BlockPos pos = BigBlock.resolve(level, context.getClickedPos());
        BlockState state = level.getBlockState(pos);
        if (player == null || !fits(state) || !player.mayBuild() || !level.mayInteract(player, pos)) return InteractionResult.PASS;
        if (player.isSecondaryUseActive()) {
            if (level instanceof ServerLevel server) pickUp(server, pos, state, player, context.getItemInHand());
            return InteractionResult.sidedSuccess(level.isClientSide);
        }
        // What goes by its neighbours, like the sides of a pipe, still does: a pipe stays as it is
        BlockState turned = Block.updateFromNeighbourShapes(state.rotate(Rotation.CLOCKWISE_90), level, pos);
        if (turned == state) return InteractionResult.PASS;
        if (!level.isClientSide) {
            level.setBlock(pos, turned, Block.UPDATE_ALL);
            level.playSound(null, pos, SoundEvents.COPPER_BULB_TURN_ON, SoundSource.BLOCKS, 0.7f, 0.9f);
        }
        return InteractionResult.sidedSuccess(level.isClientSide);
    }

    private static void pickUp(ServerLevel level, BlockPos pos, BlockState state, Player player, ItemStack tool) {
        BlockEntity be = level.getBlockEntity(pos);
        List<ItemStack> drops = Block.getDrops(state, level, pos, be, player, tool);
        // Fluid, charge and a begun cell stay on the item; things go to the player
        if (be instanceof Packs inside) {
            for (ItemStack s : drops) {
                if (!s.is(state.getBlock().asItem())) continue;
                inside.pack(s);
                break;
            }
        }
        if (be instanceof MachineBlockEntity machine) machine.emptyInto(player);
        level.levelEvent(null, 2001, pos, Block.getId(state));
        level.removeBlock(pos, false);
        for (ItemStack s : drops) {
            if (!player.hasInfiniteMaterials() || s.has(DataComponents.BLOCK_ENTITY_DATA)) player.getInventory().placeItemBackInInventory(s);
        }
    }
}

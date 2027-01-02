package io.github.pirut.clamorworks.neoforge;

import com.mojang.authlib.GameProfile;
import io.github.pirut.clamorworks.Platform;
import io.github.pirut.clamorworks.access.PipedFluid;
import io.github.pirut.clamorworks.core.Fluid;
import java.util.Collection;
import java.util.function.BiFunction;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.flag.FeatureFlags;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.MenuType;
import net.minecraft.world.item.CreativeModeTab;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockState;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.common.util.BlockSnapshot;
import net.neoforged.neoforge.common.util.FakePlayerFactory;
import net.neoforged.neoforge.common.world.chunk.ForcedChunkManager;
import net.neoforged.neoforge.event.level.BlockEvent;

final class NeoForgePlatform implements Platform {
    @Override
    public <T extends BlockEntity> BlockEntityType<T> blockEntityType(BiFunction<BlockPos, BlockState, T> factory, Collection<? extends Block> blocks) {
        return BlockEntityType.Builder.<T>of(factory::apply, blocks.toArray(new Block[0])).build(null);
    }

    @Override
    public <T extends AbstractContainerMenu> MenuType<T> menuType(BiFunction<Integer, Inventory, T> factory) {
        return new MenuType<>(factory::apply, FeatureFlags.DEFAULT_FLAGS);
    }

    @Override
    public CreativeModeTab.Builder creativeTab() {
        return CreativeModeTab.builder();
    }

    @Override
    public PipedFluid fluid(Fluid ours) {
        return NeoForgePipes.fluid(ours);
    }

    /** The game's own list has no mod's fuels here: they are in a data map, or the item says so itself. */
    @Override
    public int burnTicks(ItemStack stack) {
        return stack.getBurnTime(null);
    }

    @Override
    public boolean mayPlace(ServerLevel level, BlockPos pos, ServerPlayer player) {
        BlockEvent.EntityPlaceEvent e = new BlockEvent.EntityPlaceEvent(BlockSnapshot.create(level.dimension(), level, pos), level.getBlockState(pos.below()), player);
        return !NeoForge.EVENT_BUS.post(e).isCanceled();
    }

    @Override
    public boolean mayBreak(ServerLevel level, BlockPos pos, ServerPlayer player) {
        return !NeoForge.EVENT_BUS.post(new BlockEvent.BreakEvent(level, pos, level.getBlockState(pos), player)).isCanceled();
    }

    @Override
    public ServerPlayer standIn(ServerLevel level, GameProfile player) {
        return FakePlayerFactory.get(level, player);
    }

    @Override
    public void accessChanged(ServerLevel level, BlockPos pos) {
        level.invalidateCapabilities(pos);
    }

    /** What the game itself asks here: its own list knows nothing of the land that mods keep loaded. */
    @Override
    public boolean keptRunning(ServerLevel level) {
        return ForcedChunkManager.hasForcedChunks(level);
    }
}

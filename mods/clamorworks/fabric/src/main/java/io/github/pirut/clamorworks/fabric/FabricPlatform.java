package io.github.pirut.clamorworks.fabric;

import com.mojang.authlib.GameProfile;
import io.github.pirut.clamorworks.Platform;
import io.github.pirut.clamorworks.access.PipedFluid;
import io.github.pirut.clamorworks.core.Fluid;
import io.github.pirut.clamorworks.world.BlockUse;
import java.util.Collection;
import java.util.function.BiFunction;
import net.fabricmc.fabric.api.entity.FakePlayer;
import net.fabricmc.fabric.api.event.player.PlayerBlockBreakEvents;
import net.fabricmc.fabric.api.event.player.UseBlockCallback;
import net.fabricmc.fabric.api.itemgroup.v1.FabricItemGroup;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.flag.FeatureFlags;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.MenuType;
import net.minecraft.world.item.CreativeModeTab;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.entity.AbstractFurnaceBlockEntity;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;

/** The constructors used here are opened by Fabric API's transitive access wideners. */
final class FabricPlatform implements Platform {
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
        return FabricItemGroup.builder();
    }

    @Override
    public PipedFluid fluid(Fluid ours) {
        return new PipedFluid(ours);
    }

    /** Fabric's fuel registry, where mods (and we) put theirs, adds to the game's own list. */
    @Override
    public int burnTicks(ItemStack stack) {
        return AbstractFurnaceBlockEntity.getFuel().getOrDefault(stack.getItem(), 0);
    }

    /** There is no event for placing. Guards listen to clicks on blocks instead, so they get to see one on the place itself, and only a plain no counts. */
    @Override
    public boolean mayPlace(ServerLevel level, BlockPos pos, ServerPlayer player) {
        BlockHitResult hit = new BlockHitResult(Vec3.atCenterOf(pos), Direction.UP, pos, true);
        return BlockUse.quietly(() -> UseBlockCallback.EVENT.invoker().interact(player, level, InteractionHand.MAIN_HAND, hit)) != InteractionResult.FAIL;
    }

    @Override
    public boolean mayBreak(ServerLevel level, BlockPos pos, ServerPlayer player) {
        return PlayerBlockBreakEvents.BEFORE.invoker().beforeBlockBreak(level, player, pos, level.getBlockState(pos), level.getBlockEntity(pos));
    }

    @Override
    public ServerPlayer standIn(ServerLevel level, GameProfile player) {
        return FakePlayer.get(level, player);
    }

    /** Nobody has to be told: what is remembered here is only who to ask, and that is asked each time. */
    @Override
    public void accessChanged(ServerLevel level, BlockPos pos) {}

    @Override
    public boolean keptRunning(ServerLevel level) {
        return !level.getForcedChunks().isEmpty();
    }
}

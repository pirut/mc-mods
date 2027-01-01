package io.github.pirut.clamorworks;

import java.util.Collection;
import java.util.function.BiFunction;
import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.MenuType;
import net.minecraft.world.item.CreativeModeTab;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockState;

/** What the loaders do differently. Each entry point sets {@link Holder#instance} before {@link Clamorworks#init()}. */
public interface Platform {
    <T extends BlockEntity> BlockEntityType<T> blockEntityType(BiFunction<BlockPos, BlockState, T> factory, Collection<? extends Block> blocks);

    <T extends AbstractContainerMenu> MenuType<T> menuType(BiFunction<Integer, Inventory, T> factory);

    CreativeModeTab.Builder creativeTab();

    static Platform get() {
        return Holder.instance;
    }

    final class Holder {
        public static Platform instance;

        private Holder() {}
    }
}

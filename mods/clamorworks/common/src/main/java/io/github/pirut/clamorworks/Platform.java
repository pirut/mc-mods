package io.github.pirut.clamorworks;

import com.mojang.authlib.GameProfile;
import io.github.pirut.clamorworks.access.PipedFluid;
import io.github.pirut.clamorworks.core.Fluid;
import java.util.Collection;
import java.util.function.BiFunction;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.MenuType;
import net.minecraft.world.item.CreativeModeTab;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockState;

/** What the loaders do differently. Each entry point sets {@link Holder#instance} before {@link Clamorworks#init()}. */
public interface Platform {
    <T extends BlockEntity> BlockEntityType<T> blockEntityType(BiFunction<BlockPos, BlockState, T> factory, Collection<? extends Block> blocks);

    <T extends AbstractContainerMenu> MenuType<T> menuType(BiFunction<Integer, Inventory, T> factory);

    CreativeModeTab.Builder creativeTab();

    /** One of our fluids, for the registry; some loaders want to know more about it. */
    PipedFluid fluid(Fluid ours);

    /** Ticks an item burns in a furnace, 0 if it doesn't. Ask {@link io.github.pirut.clamorworks.machine.Fuel} instead. */
    int burnTicks(ItemStack stack);

    /** Asks the mods that guard land whether a player may put something at a place, before it is there. */
    boolean mayPlace(ServerLevel level, BlockPos pos, ServerPlayer player);

    /** The same for breaking, or changing, what stands there. */
    boolean mayBreak(ServerLevel level, BlockPos pos, ServerPlayer player);

    /** Somebody to ask those mods about in place of a player who isn't here: the same id, and no one behind it. */
    ServerPlayer standIn(ServerLevel level, GameProfile player);

    /** Pipes and cables of other mods may find something else at a place than before. Some loaders let them remember what they found until they are told. */
    void accessChanged(ServerLevel level, BlockPos pos);

    /** Whether the game goes on in a level with nobody in it, as land there is kept loaded on purpose: by command, or by another mod. */
    boolean keptRunning(ServerLevel level);

    static Platform get() {
        return Holder.instance;
    }

    final class Holder {
        public static Platform instance;

        private Holder() {}
    }
}

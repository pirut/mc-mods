package io.github.pirut.clamorworks.gear;

import io.github.pirut.clamorworks.world.Chunks;
import java.util.function.Predicate;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.tags.BlockTags;
import net.minecraft.tags.FluidTags;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;

/** Whether somebody's cinder lining carries them just now. Asked by two mixins, on both sides, since a client walks by itself. */
public final class Lining {
    /** Set by the client: whether its own player wears one that is on and has charge. */
    public static Predicate<Player> client = p -> false;

    public static boolean holds(Player player) {
        return player instanceof ServerPlayer p ? p.connection != null && Kits.of(p).lined : client.test(player);
    }

    /** Lava, fire or something as hot under or round their feet. */
    static boolean hot(ServerLevel level, ServerPlayer player) {
        BlockPos at = player.blockPosition();
        BlockState in = Chunks.state(level, at), under = Chunks.state(level, BlockPos.containing(player.getX(), player.getY() - 0.2, player.getZ()));
        return in != null && (in.is(BlockTags.FIRE) || in.is(BlockTags.CAMPFIRES)) || under != null && (under.getFluidState().is(FluidTags.LAVA) || under.is(Blocks.MAGMA_BLOCK)
                || under.is(BlockTags.CAMPFIRES));
    }

    private Lining() {}
}

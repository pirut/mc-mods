package io.github.pirut.clamorworks.skarn;

import io.github.pirut.clamorworks.world.Works;
import javax.annotation.Nullable;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;

/** Loudness. Machines call {@link #emit}; the tuning fork and the Din map read it. Server thread only. */
public final class Din {
    /**
     * Adds noise to the chunk at {@code pos}. Amounts simply add up, so a machine may call this every tick with a tick's
     * worth or every second with a second's worth. The loudest recent caller in a chunk is what a wave heads for.
     */
    public static void emit(ServerLevel level, BlockPos pos, double amount) {
        if (amount <= 0) return;
        DinData.of(level).emit(pos, amount);
        Works.noise(level, amount);
    }

    /** How loud it is in the chunk at {@code pos} right now. */
    public static double at(ServerLevel level, BlockPos pos) {
        return DinData.of(level).at(pos.getX() >> 4, pos.getZ() >> 4);
    }

    /** How loud it is for a nest at {@code pos}: what reaches it over land, or through the ground from all the works there are, whichever is more. */
    public static double heard(ServerLevel level, BlockPos pos) {
        return Math.max(at(level, pos), DinData.of(level).field.rumble(pos.getX() >> 4, pos.getZ() >> 4));
    }

    /** The closest known geode (its bottom middle block), or null if none has been found yet in this level. */
    @Nullable
    public static BlockPos nearestGeode(ServerLevel level, BlockPos pos) {
        return SkarnWorld.of(level).nearestGeode(pos);
    }

    private Din() {}
}

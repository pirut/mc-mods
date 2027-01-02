package io.github.pirut.clamorworks.skarn;

import io.github.pirut.clamorworks.core.DinField;
import io.github.pirut.clamorworks.world.Lands;
import io.github.pirut.clamorworks.world.Nether;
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
        DinData.of(level).emit(column(level, pos), pos, amount, Nether.at(level, pos));
        Works.noise(level, pos, amount);
    }

    /**
     * The x of a place's chunk in {@link DinData}'s fields. In a world that has it all in one, the End lies over the Overworld: what is loud up there
     * counts as far aside, or nests on the ground would hear it. Nether land has a field of its own.
     */
    static int column(ServerLevel level, BlockPos pos) {
        int cx = pos.getX() >> 4;
        return Lands.at(level, pos) == Lands.ABOVE ? Lands.chunkX(cx, Lands.ABOVE) : cx;
    }

    /** How loud it is in the chunk at {@code pos} right now. */
    public static double at(ServerLevel level, BlockPos pos) {
        return DinData.of(level).at(column(level, pos), pos.getZ() >> 4, Nether.at(level, pos));
    }

    /** How loud it is for a nest at {@code pos}: what reaches it over land, or through the ground from all the works there are, whichever is more. */
    public static double heard(ServerLevel level, BlockPos pos) {
        return Math.max(at(level, pos), DinData.of(level).in(Nether.at(level, pos)).rumble(column(level, pos), pos.getZ() >> 4));
    }

    /**
     * Takes up to {@code most} noise out of the land around a place, the chunk it is in and {@code reach} more to each side, from the loudest ones
     * first, and returns how much that was. For what swallows noise.
     */
    public static double swallow(ServerLevel level, BlockPos pos, int reach, double most) {
        DinField field = DinData.of(level).in(Nether.at(level, pos));
        int cx = column(level, pos), cz = pos.getZ() >> 4;
        double all = 0;
        for (int x = -reach; x <= reach; x++) for (int z = -reach; z <= reach; z++) all += field.at(cx + x, cz + z);
        if (all <= 0 || most <= 0) return 0;
        // The same part of each: what is louder gives more
        double part = Math.min(1, most / all), took = 0;
        for (int x = -reach; x <= reach; x++) for (int z = -reach; z <= reach; z++) took += field.absorb(cx + x, cz + z, field.at(cx + x, cz + z) * part);
        return took;
    }

    /** The closest known geode (its bottom middle block), or null if none has been found yet in this level. */
    @Nullable
    public static BlockPos nearestGeode(ServerLevel level, BlockPos pos) {
        return SkarnWorld.at(level, pos).nearestGeode(pos);
    }

    private Din() {}
}

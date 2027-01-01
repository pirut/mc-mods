package io.github.pirut.clamorworks.skarn;

import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.state.BlockState;

/** What those who repair things need to know about the damage done to blocks. */
public final class Mending {
    public interface Lost {
        /** A block is about to be broken by the Skarn. It is still there. */
        void lost(ServerLevel level, BlockPos pos, BlockState state);
    }

    /** Filled in by the builders. */
    public static Lost lost = (level, pos, state) -> {};

    /** Blocks (controllers, for big ones) that are damaged now. */
    public static List<BlockPos> hurt(ServerLevel level) {
        return BlockWounds.hurt(level);
    }

    public static void heal(ServerLevel level, BlockPos pos) {
        BlockWounds.heal(level, pos);
    }

    private Mending() {}
}

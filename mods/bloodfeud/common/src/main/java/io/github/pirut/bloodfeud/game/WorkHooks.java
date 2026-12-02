package io.github.pirut.bloodfeud.game;

import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.block.state.BlockState;

/** What the game's hooks (mixins) tell the worksites (WORKSITES.md, W4). Outside the mixin package, as mixins need. */
public final class WorkHooks {
    private WorkHooks() {
    }

    /** A player broke the block {@code was} at {@code pos}. */
    public static void broke(ServerPlayer player, ServerLevel level, BlockPos pos, BlockState was) {
        Live live = Live.current();
        if (live == null || player == null || player.isSpectator()) return;
        try {
            live.works.playerBroke(player, level, pos, was);
        } catch (RuntimeException e) {
            io.github.pirut.bloodfeud.BloodFeud.LOG.debug("Blood Feud: couldn't note a broken block at {}: {}", pos, e.toString());
        }
    }
}

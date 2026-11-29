package io.github.pirut.axismundi;

import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.phys.Vec3;

/**
 * The safe wait for a player whose real landing is not known yet: a first join, a rejoin before the
 * first arrival, or a respawn whose world-spawn column is not loaded.
 *
 * <p>Axis Mundi's surface only exists once the source Overworld column behind it has been extracted, which
 * takes seconds on a cold world. Until {@code CubicEvents.arriveWhenReady} can land the player, they wait
 * <em>above</em> the Overworld band (see {@link AxisWorlds#skyHoldPosition}), where no terrain can exist, with
 * no gravity (so they never fall the 250 blocks to the ground) and invulnerable (so nothing can hurt them).
 * The state is a tag plus those two entity flags, set together by {@link #begin} and removed together by
 * {@link #release}; {@link AxisWorlds#onCubicArrival} releases it when the arrival completes and
 * {@link AxisRespawn#pruneCancelledHandoffs} when a respawn handoff is cancelled.
 *
 * <p>The tag is saved with the player, so a player who leaves mid-wait is held again on the next login (and a
 * stale hold on an arrived player is released), and the flags never outlive the wait.
 */
public final class AxisHold {
    /** Player tag present for exactly as long as the hold flags are set. */
    public static final String TAG = "axismundi.hold";

    private AxisHold() {}

    /** Whether {@code player} is in the safe wait. */
    public static boolean isHeld(ServerPlayer player) {
        return player.getTags().contains(TAG);
    }

    /** Starts (or keeps) the safe wait: no gravity, invulnerable, still, no fall in progress. Idempotent. */
    public static void begin(ServerPlayer player) {
        player.addTag(TAG);
        player.setNoGravity(true);
        player.setInvulnerable(true);
        player.setDeltaMovement(Vec3.ZERO);
        player.resetFallDistance();
    }

    /** Ends the safe wait, restoring gravity and vulnerability. A no-op for a player who is not held. */
    public static void release(ServerPlayer player) {
        if (!player.removeTag(TAG)) {
            return;
        }
        player.setNoGravity(false);
        player.setInvulnerable(false);
        player.setDeltaMovement(Vec3.ZERO);
        player.resetFallDistance();
    }
}

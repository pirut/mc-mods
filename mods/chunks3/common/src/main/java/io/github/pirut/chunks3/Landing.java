package io.github.pirut.chunks3;

import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.phys.Vec3;

/**
 * One arrival request's own say in how it lands and its one answer when it ends. A mod that charges for a trip, or
 * keeps a token for it, passes one with {@link CubicEvents#arriveWhenReady(net.minecraft.commands.CommandSourceStack,
 * ServerPlayer, ServerLevel, int, int, int[], Landing)}; a request without one lands as it always did.
 *
 * <p>Both methods run on the server thread. {@link #finished} runs exactly once for each request that is passed
 * in, whichever way it ends (see {@link Outcome}), after the engine has let go of the cubes it held for it, and
 * never from inside a pass over the queue of waiting arrivals, so it may ask for another arrival or cancel one.
 */
public interface Landing {
    /** How an arrival request ended. */
    enum Outcome {
        /** The player stands at the landing. */
        LANDED,
        /** {@link #move} declined: nothing was moved (a fare the player can no longer pay, say). */
        VETOED,
        /** The move was made, or tried, and the player is not there: a mod stopped the teleport, or {@link #move} threw. */
        MOVE_FAILED,
        /** The cubes at the landing could not be had in time (see {@link ArrivalWait}); the player was told. */
        TIMED_OUT,
        /** A newer request for the same player took its place. */
        REPLACED,
        /** {@link CubicEvents#cancelArrival} dropped it. */
        CANCELLED,
        /** The player died, or went to another dimension, while it waited; they were told. */
        CALLED_OFF,
        /** The player left the server. */
        LOGGED_OUT,
        /** The level it waited in unloaded or closed. */
        UNLOADED,
        /** A cube it needs is held back after saved data failed to read (the engine's quarantine); the player was told why and nothing moved. */
        SAVED_DATA_FAILED,
        /** It was never queued: the level is not cubic, the player is already gone, or another mod took the request over. */
        REJECTED;

        /** How a request ends when {@link Trips#whyCalledOff} calls it off: a player who left, or one who died or changed dimension. */
        public static Outcome calledOff(boolean playerRemoved) { return playerRemoved ? LOGGED_OUT : CALLED_OFF; }
    }

    /**
     * How a request ended and the clock of its wait, which a new try of the same place can start from
     * ({@link ArrivalWait.Wait#carried}, {@link #startWait}).
     */
    record Result(Outcome outcome, ArrivalWait.Wait waited) {
        public boolean landed() { return outcome == Outcome.LANDED; }
    }

    /** The wait this request starts from: a new one, or what an earlier try of the same place had waited. */
    default ArrivalWait.Wait startWait() { return ArrivalWait.Wait.NEW; }

    /**
     * Makes the move, once the cubes at the landing are in: {@code stand} is a spot on loaded ground and {@code yaw} the
     * way to face. Return false to veto it, having moved nothing (then the request ends as {@link Outcome#VETOED}). The
     * engine checks afterwards that the player is at {@code stand} (see {@link CubicEvents#arrivedAt}). The default is
     * {@link #teleport}.
     */
    default boolean move(ServerPlayer player, ServerLevel level, Vec3 stand, float yaw) {
        teleport(player, level, stand, yaw);
        return true;
    }

    /** The engine's own move, for a {@link #move} that wraps it: the player to {@code stand} in {@code level}, facing {@code yaw}, level with the horizon. */
    static void teleport(ServerPlayer player, ServerLevel level, Vec3 stand, float yaw) {
        player.teleportTo(level, stand.x, stand.y, stand.z, yaw, 0.0F);
    }

    /** The request is over; see {@link Outcome}. A throw from here is logged and does not change how the arrival ended. */
    void finished(Result result);

    /** A request that does nothing but hear how it ended. */
    static Landing hearing(java.util.function.Consumer<Result> then) { return then::accept; }
}

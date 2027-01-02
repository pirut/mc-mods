package io.github.pirut.clamorworks.world;

import io.github.pirut.clamorworks.Platform;
import java.util.Map;
import java.util.WeakHashMap;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;

/**
 * Whether a level runs at all. With nobody in it the game stops all its machines and creatures after {@link #REST} ticks, though its land may be loaded.
 * So whoever keeps land loaded for work in such a place has to {@link #keep} the level running too, and whatever works on behalf of machines has to
 * ask here whether those do. Server thread only.
 */
public final class Awake {
    /** How long the game lets a level run on after the last reason to, in ticks. */
    public static final int REST = 300;

    private static final class State {
        /** Until when it was asked for, and the last moment there was a reason. */
        long until, last;
        /** As it was when this tick began. */
        boolean awake;
    }

    private static final Map<ServerLevel, State> LEVELS = new WeakHashMap<>();

    /**
     * There is work in a level: it runs for so many ticks more, whoever is there. Call it again in time for as long as that is so; the land has to be kept
     * loaded besides. {@link #awake} says so from the next tick on.
     *
     * @param ticks at most {@link #REST}
     */
    public static void keep(ServerLevel level, int ticks) {
        State s = state(level);
        s.last = level.getGameTime();
        s.until = Math.max(s.until, s.last + Math.min(ticks, REST));
        level.resetEmptyTime();
    }

    /**
     * Whether there is a reason for it to run right now: a player, work, or land kept loaded on purpose. For what should not go on without one. The same for
     * a whole tick, and as cheap as a look into a map.
     */
    public static boolean awake(ServerLevel level) {
        return state(level).awake;
    }

    /** Whether its machines and creatures run: also for a while after the last reason is gone. For what has to stand still when they do, such as power. */
    public static boolean running(ServerLevel level) {
        return level.getGameTime() - state(level).last <= REST;
    }

    private static State state(ServerLevel level) {
        return LEVELS.computeIfAbsent(level, l -> {
            State s = new State();
            // The game starts to count when a level is new as well
            s.last = l.getGameTime();
            look(l, s);
            return s;
        });
    }

    private static void look(ServerLevel level, State s) {
        boolean kept = !level.players().isEmpty() || Platform.get().keptRunning(level);
        if (kept) s.last = level.getGameTime();
        s.awake = kept || s.until > level.getGameTime();
    }

    /** Every tick, before anybody asks. */
    public static void tick(MinecraftServer server) {
        for (ServerLevel l : server.getAllLevels()) look(l, state(l));
    }

    private Awake() {}
}

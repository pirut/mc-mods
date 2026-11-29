package io.github.pirut.axismundi.portal;

import io.github.pirut.axismundi.AxisBands;
import io.github.pirut.axismundi.AxisWorlds;
import java.util.Collections;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicLong;
import javax.annotation.Nullable;
import net.minecraft.advancements.CriteriaTriggers;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;

/**
 * Vanilla's dimension-change criteria for band crossings (S8). Every trip in {@code axismundi:world} stays in one
 * level, so vanilla's {@code ServerPlayer.triggerDimensionChangeTriggers} never runs; instead, each server tick after
 * movement, a player's band is compared with the last full band they were in, and a change fires
 * {@code minecraft:changed_dimension} with the logical keys (Overworld band {@code minecraft:overworld}, Nether band
 * {@code minecraft:the_nether}, End band {@code minecraft:the_end}). The transition bands count as the last full band,
 * so portal, digging and flying arrivals all count once, when the player reaches the next layer. Nether travel
 * ({@code minecraft:nether_travel}, "Subspace Bubble") is tracked from the last Overworld-band position, as vanilla
 * tracks {@code enteredNetherPosition}. A respawn moves the player without a trigger, as in vanilla.
 */
public final class AxisBandTracker {
    private static final Map<MinecraftServer, Map<UUID, State>> STATES = Collections.synchronizedMap(new IdentityHashMap<>());
    private static final AtomicLong FIRED = new AtomicLong();

    private AxisBandTracker() {}

    private static final class State {
        AxisBands.Band last;
        @Nullable Vec3 lastOverworld;
        @Nullable Vec3 enteredNether;

        State(AxisBands.Band last) { this.last = last; }
    }

    /** Band crossings that fired {@code changed_dimension} (for the tests). */
    public static long fired() { return FIRED.get(); }

    /** Where a player's current Nether visit started, in the Overworld band, or null (for the tests). */
    @Nullable
    public static Vec3 enteredNether(ServerPlayer player) {
        Map<UUID, State> states = STATES.get(player.getServer());
        State state = states == null ? null : states.get(player.getUUID());
        return state == null ? null : state.enteredNether;
    }

    /** The logical dimension of a full band, or null for the transition bands and beyond. */
    @Nullable
    public static ResourceKey<Level> dimension(AxisBands.Band band) {
        return switch (band) {
            case OVERWORLD -> Level.OVERWORLD;
            case NETHER -> Level.NETHER;
            case END -> Level.END;
            default -> null;
        };
    }

    /** The logical dimension a player counts as being in: their band, or the last full band they were in. */
    public static ResourceKey<Level> dimension(ServerPlayer player) {
        ResourceKey<Level> now = dimension(AxisBands.ofY(player.getBlockY()));
        if (now != null) return now;
        Map<UUID, State> states = STATES.get(player.getServer());
        State state = states == null ? null : states.get(player.getUUID());
        return state == null ? Level.OVERWORLD : dimension(state.last);
    }

    public static void tick(MinecraftServer server) {
        ServerLevel axis = AxisWorlds.world(server);
        if (axis == null) return;
        Map<UUID, State> states = STATES.computeIfAbsent(server, s -> new HashMap<>());
        for (ServerPlayer player : axis.players()) {
            AxisBands.Band band = AxisBands.ofY(player.getBlockY());
            State state = states.get(player.getUUID());
            if (state == null) {
                // First sight (login): where they are, no trigger.
                if (dimension(band) == null) band = AxisBands.Band.OVERWORLD;
                states.put(player.getUUID(), state = new State(band));
            }
            if (dimension(band) == null || band == state.last) {
                if (band == AxisBands.Band.OVERWORLD) state.lastOverworld = player.position();
                continue;
            }
            AxisBands.Band from = state.last;
            state.last = band;
            FIRED.incrementAndGet();
            CriteriaTriggers.CHANGED_DIMENSION.trigger(player, dimension(from), dimension(band));
            if (from == AxisBands.Band.OVERWORLD && band == AxisBands.Band.NETHER) {
                state.enteredNether = state.lastOverworld != null ? state.lastOverworld : player.position();
            }
            if (from == AxisBands.Band.NETHER && band == AxisBands.Band.OVERWORLD && state.enteredNether != null) {
                CriteriaTriggers.NETHER_TRAVEL.trigger(player, state.enteredNether);
            }
            if (band != AxisBands.Band.NETHER) state.enteredNether = null;
            if (band == AxisBands.Band.OVERWORLD) state.lastOverworld = player.position();
        }
        states.keySet().removeIf(id -> server.getPlayerList().getPlayer(id) == null);
    }

    /** A respawn (death or after the credits) puts a player in a band without a crossing, as in vanilla. */
    public static void respawned(ServerPlayer player) {
        if (!AxisWorlds.isAxisWorld(player.level())) return;
        AxisBands.Band band = AxisBands.ofY(player.getBlockY());
        if (dimension(band) == null) band = AxisBands.Band.OVERWORLD;
        State state = new State(band);
        if (band == AxisBands.Band.OVERWORLD) state.lastOverworld = player.position();
        STATES.computeIfAbsent(player.getServer(), s -> new HashMap<>()).put(player.getUUID(), state);
    }

    public static void clear(MinecraftServer server) {
        STATES.remove(server);
    }
}

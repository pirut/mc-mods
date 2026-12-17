package io.github.pirut.microcosm;

import io.github.pirut.microcosm.gen.MicroGenerator;
import io.github.pirut.microcosm.net.TinyBuildPayload;
import it.unimi.dsi.fastutil.ints.Int2ObjectMap;
import it.unimi.dsi.fastutil.longs.Long2IntOpenHashMap;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import java.util.function.BiConsumer;
import javax.annotation.Nullable;
import net.minecraft.core.BlockPos;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;

/**
 * The micro-world seen from the normal one: what small players build is kept (see {@link Builds}) and sent to the
 * full-size players near it, who see a tiny model standing on the block. Server thread.
 */
public final class TinyWorld {
    private TinyWorld() {}

    /** How far, in normal blocks, a full-size player is sent builds from: past that they could not make them out. */
    private static final double REACH = 12;
    /** Ticks between looks for something new to send a player, and the most block spaces sent in one look. */
    private static final int EVERY = 10, AT_ONCE = 4;

    /** How a build reaches a player's game: set by the loader. */
    public static BiConsumer<ServerPlayer, TinyBuildPayload> sender = (player, payload) -> {};

    /**
     * Per player: the version of each block space they were last sent. Kept by the player as the server has them now: one
     * who died or left and came back is a new one, whose game has forgotten what it was sent, and is sent it all again.
     */
    private static final Map<UUID, Sent> SENT = new HashMap<>();

    /** What one player was sent, and the player it was sent to (told apart by being the same object: a respawned player has the old one's id). */
    private record Sent(java.lang.ref.WeakReference<ServerPlayer> to, Long2IntOpenHashMap versions) {}

    /** What a player was sent, started afresh for a player the server has made anew; null with {@code make} off where there is none. */
    private static Long2IntOpenHashMap sent(ServerPlayer player, boolean make) {
        Sent sent = SENT.get(player.getUUID());
        if (sent != null && sent.to.get() == player) return sent.versions;
        if (!make) {
            SENT.remove(player.getUUID());
            return null;
        }
        Long2IntOpenHashMap map = new Long2IntOpenHashMap();
        map.defaultReturnValue(-1);
        SENT.put(player.getUUID(), new Sent(new java.lang.ref.WeakReference<>(player), map));
        return map;
    }

    /** A player placed or broke a block: where it is in the micro-world, it is noted for the normal world to show. */
    public static void built(ServerLevel level, BlockPos pos) { built(level, pos, null); }

    /** Only a successful placement carries a builder. Breaking a block may also leave a non-air state. */
    public static void built(ServerLevel level, BlockPos pos, @Nullable Player builder) {
        MicroGenerator generator = Microcosm.generator(level);
        if (generator == null || !MicroSpace.inZone(pos.getX(), pos.getZ())) return;
        Slots.Slot slot = generator.slots().atReal(pos.getX(), pos.getZ());
        if (slot == null) return;
        int ix = slot.ix(pos.getX()), iy = slot.iy(pos.getY()), iz = slot.iz(pos.getZ());
        // The small block's numbers wrap far from X 0 and Z 0: the slot says which normal block it is in.
        int nx = slot.normalX(pos.getX()), ny = iy >> MicroSpace.SHIFT, nz = slot.normalZ(pos.getZ());
        if (!MicroSpace.covers(nx, ny, nz)) return;
        BlockState state = level.getBlockState(pos);
        long space = Builds.at(nx, ny, nz);
        int local = Builds.local(MicroSpace.local(ix), MicroSpace.local(iy), MicroSpace.local(iz));
        // What was built is kept for the normal world to show; what was dug is kept only where the ground itself was.
        if (!state.isAir()) {
            generator.builds().set(space, local, state);
            if (builder instanceof ServerPlayer player) Discovery.placed(player, generator, pos, state);
        } else if (generator.builds().full(space, local)) return;
        else generator.builds().set(space, local, InPlace.made(generator.terrain().near(nx, nz), ix, iy, iz).isAir() ? null : state);
    }

    /**
     * A small block was placed or dug in place. Players near by who are up to date are told of just that block at once;
     * the one who did it is told what is there now whatever came of it, so their game shows what is true.
     */
    static void changed(ServerLevel level, MicroGenerator generator, long pos, int local, boolean done, ServerPlayer by) {
        Builds.Space space = generator.builds().space(pos);
        BlockState state = space == null ? null : space.blocks.get(local);
        TinyBuildPayload change = new TinyBuildPayload(pos, new int[] {local}, new int[] {state == null ? -1 : Block.getId(state)}, false);
        if (!done || space == null) {
            sender.accept(by, change);
            return;
        }
        for (ServerPlayer player : level.players()) {
            double dx = BlockPos.getX(pos) + 0.5 - player.getX(), dy = BlockPos.getY(pos) + 0.5 - player.getY(), dz = BlockPos.getZ(pos) + 0.5 - player.getZ();
            if (dx * dx + dy * dy + dz * dz > REACH * REACH) continue;
            Long2IntOpenHashMap sent = sent(player, false);
            boolean current = sent != null && sent.get(pos) == space.version - 1;
            // Anyone behind is sent the whole block space on their next turn instead.
            if (current) sent.put(pos, space.version);
            if (current || player == by) sender.accept(player, change);
        }
    }

    /** How the terrain's seed reaches a player's game, and whether it could be sent yet: set by the loader. */
    public static java.util.function.BiPredicate<ServerPlayer, io.github.pirut.microcosm.net.SeedPayload> seedSender = (player, payload) -> false;
    /** The players told the terrain's seed since they joined. */
    private static final Map<ServerPlayer, Integer> GREETED = new java.util.WeakHashMap<>();

    static void tick(MinecraftServer server, ServerLevel level, MicroGenerator generator) {
        for (ServerPlayer player : server.getPlayerList().getPlayers()) {
            // Told again whenever a slot was given out since: a game must know where the small world of a place is kept.
            Integer told = GREETED.get(player);
            int version = generator.slots().version();
            if ((told == null || told != version) && seedSender.test(player, new io.github.pirut.microcosm.net.SeedPayload(generator.terrain().seed(), Extras.flags(), generator.slots().all(), Slots.zoneStart()))) GREETED.put(player, version);
        }
        if (!SENT.isEmpty() && server.getTickCount() % 200 == 0) SENT.keySet().removeIf(id -> server.getPlayerList().getPlayer(id) == null);
        Builds builds = generator.builds();
        if (server.getTickCount() % 6000 == 0) builds.save();
        if (builds.spaces().isEmpty()) return;
        for (ServerPlayer player : server.getPlayerList().getPlayers()) {
            if (player.level() != level) {
                // Gone to another dimension: their game dropped what it had of this one.
                SENT.remove(player.getUUID());
                continue;
            }
            if ((player.tickCount + player.getId()) % EVERY != 0) continue;
            Long2IntOpenHashMap sent = sent(player, true);
            int left = AT_ONCE;
            for (var entry : builds.spaces().long2ObjectEntrySet()) {
                long pos = entry.getLongKey();
                double dx = BlockPos.getX(pos) + 0.5 - player.getX(), dy = BlockPos.getY(pos) + 0.5 - player.getY(), dz = BlockPos.getZ(pos) + 0.5 - player.getZ();
                if (dx * dx + dy * dy + dz * dz > REACH * REACH) {
                    // Out of sight: their game lets it go, and it is sent afresh when they come back.
                    sent.remove(pos);
                    continue;
                }
                Builds.Space space = entry.getValue();
                if (sent.get(pos) == space.version) continue;
                sent.put(pos, space.version);
                int[] places = new int[space.blocks.size()], states = new int[places.length];
                int i = 0;
                for (Int2ObjectMap.Entry<BlockState> block : space.blocks.int2ObjectEntrySet()) {
                    places[i] = block.getIntKey();
                    states[i++] = Block.getId(block.getValue());
                }
                sender.accept(player, new TinyBuildPayload(pos, places, states, true));
                if (--left == 0) break;
            }
        }
    }
}

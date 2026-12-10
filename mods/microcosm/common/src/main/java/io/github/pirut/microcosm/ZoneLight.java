package io.github.pirut.microcosm;

import io.github.pirut.chunks3.AmbientLight;
import io.github.pirut.chunks3.CubeKey;
import io.github.pirut.chunks3.CubeWorld;
import io.github.pirut.chunks3.CubicLevel;
import io.github.pirut.chunks3.ServerCubeWorld;
import io.github.pirut.microcosm.net.ZoneLightPayload;
import it.unimi.dsi.fastutil.longs.Long2IntOpenHashMap;
import it.unimi.dsi.fastutil.longs.Long2LongOpenHashMap;
import it.unimi.dsi.fastutil.longs.LongArrayList;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import java.util.function.BiConsumer;
import javax.annotation.Nullable;
import net.minecraft.core.BlockPos;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.LightLayer;

/**
 * The normal world's light, let into the small world of real blocks. Light travels 15 blocks, and a block of the
 * normal world is 128 small blocks across: left to itself the small world under a porch roof one block deep is pitch
 * black 15 small blocks in, where the porch is in all but full daylight, and a torch of the normal world that lights
 * a room lights a ninth of a block. So the open air of every block space of the small world is given the light the
 * normal world has there (Chunks3's {@link AmbientLight}), run evenly from the light at the space's eight corners as
 * the game's smooth lighting runs it over a block. The engine lets it fall to the small ground and spread from there
 * as light does: under a small tree, down a small tunnel and in a small house it is as dark as it should be.
 *
 * <p>Sky light is let in only where the normal world's own sky does not reach, under cover; in the open the small
 * world has the sky itself. Lamp light is let in everywhere.
 *
 * <p>The server looks the light up in the normal world and sends it to the clients of small players, who are far off
 * in the small world with no normal world loaded to look at; both then light the same. It is looked at again every
 * second round each small player, and the small cubes of a block space whose light changed are lit again.
 */
public final class ZoneLight {
    private ZoneLight() {}

    /** How many block spaces from a small player's own the light is kept up to date in, each way. */
    private static final int REACH = 2;
    /**
     * How much of the normal world's sky light is let in under cover ({@link Extras#DEEP_SHADE}). The game takes one off
     * the sky's light for each block in under a roof, so under a porch it is 14 of 15, which the eye cannot tell from
     * the open: right for a player who sees the whole porch at once, but a small player stands under a roof as wide
     * as a hall, and a hall is in shade.
     */
    private static final float SHADE = 0.72F;
    /** Not known: the normal world is not loaded there. */
    private static final long UNKNOWN = Long.MIN_VALUE;

    /** The light of block spaces as the server knows it and as this client was told, each on its own thread. */
    private static final Long2LongOpenHashMap SERVER = new Long2LongOpenHashMap(), CLIENT = new Long2LongOpenHashMap();
    private static final Map<UUID, Long2LongOpenHashMap> SENT = new HashMap<>();
    @Nullable private static MinecraftServer server;
    @Nullable private static Level clientLevel;
    private static int ticks;
    /** Sends a payload to a player, where they can take it: set by each loader. */
    public static BiConsumer<ServerPlayer, ZoneLightPayload> sender = (player, payload) -> {};

    // Where things are ---------------------------------------------------------------------------
    // All that is known here of how the small world's real blocks map to the normal world: through its slots.

    /** The slots of the world a level is of, on its own side; null where there is no small world. */
    private static @Nullable Slots slots(Level level) {
        if (level.dimension() != Level.OVERWORLD) return null;
        if (level.isClientSide()) return Slots.CLIENT;
        io.github.pirut.microcosm.gen.MicroGenerator generator = Microcosm.generator((ServerLevel) level);
        return generator == null ? null : generator.slots();
    }

    /** The normal block space a real small block lies in, or {@link #UNKNOWN} for none. */
    private static long space(Slots slots, int realX, int realY, int realZ) {
        Slots.Slot slot = slots.atReal(realX, realZ);
        if (slot == null) return UNKNOWN;
        int y = slot.normalY(realY);
        return y < MicroSpace.PLACE_MIN_Y || y > MicroSpace.PLACE_MAX_Y ? UNKNOWN : BlockPos.asLong(slot.normalX(realX), y, slot.normalZ(realZ));
    }

    /**
     * Every small cube a block space's light reaches: its own and those next to them, in the slot of its sector. (Where
     * the small world runs on into the next slot, that slot lies next to this one, and the cubes beside are its own.)
     */
    public static void cubes(Slots slots, long space, CubeTaker each) {
        int x = BlockPos.getX(space), y = BlockPos.getY(space), z = BlockPos.getZ(space), cubes = MicroSpace.SCALE >> 4;
        Slots.Slot slot = slots.of(x, y, z);
        if (slot == null) return;
        int cx = slot.realX(x * MicroSpace.SCALE) >> 4, cy = slot.realY(y * MicroSpace.SCALE) >> 4, cz = slot.realZ(z * MicroSpace.SCALE) >> 4;
        for (int dy = -1; dy <= cubes; dy++) for (int dz = -1; dz <= cubes; dz++) for (int dx = -1; dx <= cubes; dx++) each.cube(cx + dx, cy + dy, cz + dz);
    }

    @FunctionalInterface
    public interface CubeTaker {
        void cube(int cx, int cy, int cz);
    }

    // The engine's side --------------------------------------------------------------------------

    /** Chunks3 asks, for every cube it lights on either side. */
    public static @Nullable AmbientLight.Seeds seeds(Level level, int cx, int cy, int cz) {
        int x0 = (cx - 1) << 4, y0 = (cy - 1) << 4, z0 = (cz - 1) << 4;
        // Asked for every cube of the world: the normal world's are turned away at once.
        if (Slots.indexAt(x0, z0) < 0 && Slots.indexAt(x0 + 47, z0 + 47) < 0) return null;
        Slots slots = slots(level);
        if (slots == null) return null;
        long[] lights = new long[8];
        boolean any = false;
        // 48 blocks span two block spaces each way at the most: those at the neighbourhood's eight corners.
        for (int i = 0; i < 8; i++) {
            long space = space(slots, x0 + (i & 1) * 47, y0 + (i >> 1 & 1) * 47, z0 + (i >> 2 & 1) * 47);
            if (space == UNKNOWN) continue;
            lights[i] = level.isClientSide() ? client(level, space) : known((ServerLevel) level, space);
            any |= lights[i] != 0;
        }
        return any ? new Lit(x0, y0, z0, lights) : null;
    }

    /** The light let into the 48 blocks round one cube: worked out once, on the worker that first asks. */
    private static final class Lit implements AmbientLight.Seeds {
        private final int x0, y0, z0;
        private final long[] lights;
        private volatile byte[] table;

        Lit(int x0, int y0, int z0, long[] lights) {
            this.x0 = x0;
            this.y0 = y0;
            this.z0 = z0;
            this.lights = lights;
        }

        @Override public int at(int x, int y, int z) {
            byte[] table = this.table;
            if (table == null) this.table = table = ZoneLightTable.of(x0, y0, z0, lights);
            return table[(y * 48 + z) * 48 + x] & 0xFF;
        }
    }

    // The client's side --------------------------------------------------------------------------

    private static long client(Level level, long space) {
        if (level != clientLevel) {
            CLIENT.clear();
            clientLevel = level;
        }
        return CLIENT.get(space);
    }

    /** Client thread: takes in what the server sent; true where the light of a space is not what it was. */
    public static boolean told(Level level, long space, long light) {
        client(level, space);
        return (light == 0 ? CLIENT.remove(space) : CLIENT.put(space, light)) != light;
    }

    // The server's side --------------------------------------------------------------------------

    /** The light of a block space as last looked up, looked up now if never before. Server thread. */
    private static long known(ServerLevel level, long space) {
        fresh(level.getServer());
        if (SERVER.containsKey(space)) return SERVER.get(space);
        SPACES.clear();
        long light = light(level, BlockPos.getX(space), BlockPos.getY(space), BlockPos.getZ(space));
        if (light == UNKNOWN) return 0;
        SERVER.put(space, light);
        return light;
    }

    private static void fresh(MinecraftServer now) {
        if (now == server) return;
        server = now;
        SERVER.clear();
        COVERED.clear();
        SENT.clear();
    }

    /** Until when the light is looked at every tick, in {@link #ticks}. */
    private static int hurried;

    /**
     * Server thread. A block of the normal world changed: for the next two seconds the light round small players is
     * looked at every tick, not once a second, so the small world follows as soon as the normal world's light is
     * worked out (which the looking also asks for).
     */
    public static void hurry() { hurried = ticks + 40; }

    /** The block spaces last seen under cover in the normal world. Server thread. */
    private static final it.unimi.dsi.fastutil.longs.LongOpenHashSet COVERED = new it.unimi.dsi.fastutil.longs.LongOpenHashSet();

    /**
     * Server thread. Whether a block space of the normal world is known to be under cover, so that its shade is let
     * into the small world already. The sky over the small world is shut only then (see {@code MicroGenerator.tick}):
     * shut before, the small world under a roof just laid was black until the normal world's light was worked out.
     */
    public static boolean shaded(int x, int y, int z) { return COVERED.contains(BlockPos.asLong(x, y, z)); }

    /** The light of single block spaces, looked up in one round: each is asked for by many corners. */
    private static final Long2IntOpenHashMap SPACES = new Long2IntOpenHashMap();
    private static final BlockPos.MutableBlockPos POS = new BlockPos.MutableBlockPos();
    /** A space light does not enter (a full block), and one that is not loaded. */
    private static final int SOLID = -1, UNLOADED = -2;

    static {
        SPACES.defaultReturnValue(Integer.MIN_VALUE);
    }

    private static int single(ServerLevel level, int x, int y, int z) {
        long key = BlockPos.asLong(x, y, z);
        int light = SPACES.get(key);
        if (light != Integer.MIN_VALUE) return light;
        POS.set(x, y, z);
        if (!level.hasChunk(x >> 4, z >> 4) || CubicLevel.at(level, x, z) instanceof CubeWorld cubes && cubes.cube(CubeKey.pack(x >> 4, y >> 4, z >> 4)) == null) light = UNLOADED;
        else if (level.getBlockState(POS).isSolidRender(level, POS)) light = SOLID;
        else light = level.getBrightness(LightLayer.SKY, POS) << 4 | level.getBrightness(LightLayer.BLOCK, POS);
        SPACES.put(key, light);
        return light;
    }

    /**
     * The light the normal world has in a block space, at its eight corners: at each the mean of the eight spaces
     * round the corner that light enters, as the game's smooth lighting has it, sky light in the low 32 bits and lamp
     * light in the high, four bits a corner. No sky light where the space is under the open sky, and nothing at all
     * for a full block. {@link #UNKNOWN} where the normal world is not loaded.
     */
    private static long light(ServerLevel level, int x, int y, int z) {
        int own = single(level, x, y, z);
        if (own == UNLOADED) return UNKNOWN;
        if (own == SOLID) return 0;
        // Water counts as cover whatever light it has: a block of it is a sea 128 deep in the small world, and the sky's
        // own light is gone 15 small blocks down. Its light is let in as it is, the shade is for roofs.
        boolean water = !level.getFluidState(POS.set(x, y, z)).isEmpty();
        boolean covered = own >> 4 < 15 || water;
        float share = Extras.DEEP_SHADE.on() && !(water && own >> 4 >= 14) ? SHADE : 1;
        if (covered) COVERED.add(BlockPos.asLong(x, y, z));
        else COVERED.remove(BlockPos.asLong(x, y, z));
        long packed = 0;
        for (int corner = 0; corner < 8; corner++) {
            int sky = 0, lamp = 0, count = 0;
            for (int i = 0; i < 8; i++) {
                int light = single(level, x + (corner & 1) - (i & 1), y + (corner >> 1 & 1) - (i >> 1 & 1), z + (corner >> 2 & 1) - (i >> 2 & 1));
                if (light < 0) continue;
                sky += light >> 4;
                lamp += light & 15;
                count++;
            }
            if (covered) packed |= (long) Math.round((float) sky / count * share) << corner * 4;
            packed |= (long) Math.round((float) lamp / count) << 32 + corner * 4;
        }
        return packed;
    }

    /**
     * Server thread, every tick: once a second the light round each small player is looked at again. What changed is
     * lit again in the small world, and each player's client is told what it does not know yet.
     */
    public static void tick(MinecraftServer running) {
        fresh(running);
        if (++ticks % 20 != 0 && ticks > hurried) return;
        ServerLevel level = running.overworld();
        SPACES.clear();
        SENT.keySet().removeIf(id -> running.getPlayerList().getPlayer(id) == null);
        if (SERVER.size() > 1 << 16) {
            SERVER.clear();
            COVERED.clear();
            SENT.clear();
        }
        Slots slots = slots(level);
        if (slots == null) return;
        for (ServerPlayer player : level.players()) {
            long own = Shrinking.inside(player) ? space(slots, player.getBlockX(), player.getBlockY(), player.getBlockZ()) : UNKNOWN;
            if (own == UNKNOWN) {
                SENT.remove(player.getUUID());
                continue;
            }
            Long2LongOpenHashMap sent = SENT.computeIfAbsent(player.getUUID(), id -> new Long2LongOpenHashMap());
            LongArrayList spaces = new LongArrayList(), lights = new LongArrayList();
            for (int dy = -REACH; dy <= REACH; dy++) for (int dz = -REACH; dz <= REACH; dz++) for (int dx = -REACH; dx <= REACH; dx++) {
                int x = BlockPos.getX(own) + dx, y = BlockPos.getY(own) + dy, z = BlockPos.getZ(own) + dz;
                long space = BlockPos.asLong(x, y, z), light = light(level, x, y, z);
                if (light == UNKNOWN) continue;
                boolean had = SERVER.containsKey(space);
                if (SERVER.put(space, light) != light && (had || light != 0) && CubicLevel.at(level, player.getBlockX(), player.getBlockZ()) instanceof ServerCubeWorld world) {
                    cubes(slots, space, world::relight);
                }
                if (sent.get(space) != light && spaces.size() < ZoneLightPayload.MOST) {
                    if (light == 0) sent.remove(space);
                    else sent.put(space, light);
                    spaces.add(space);
                    lights.add(light);
                }
            }
            // A changed space is a thousand cubes to light again, sixteen a tick: the ones the player stands among go
            // to the head of the line, or what the game makes of the light where they are (what grows, what spawns)
            // lags the picture by many seconds. Asked every time round, not only when a space changed: a cube that
            // was being lit as its light changed comes back out of date, and nothing else would ask for it again.
            if (CubicLevel.at(level, player.getBlockX(), player.getBlockZ()) instanceof ServerCubeWorld world) {
                int cx = player.getBlockX() >> 4, cy = player.getBlockY() >> 4, cz = player.getBlockZ() >> 4;
                for (int r = 2; r >= 0; r--) for (int dy = -r; dy <= r; dy++) for (int dz = -r; dz <= r; dz++) for (int dx = -r; dx <= r; dx++) {
                    if (Math.max(Math.abs(dx), Math.max(Math.abs(dy), Math.abs(dz))) == r) world.lightFirst(cx + dx, cy + dy, cz + dz);
                }
            }
            if (!spaces.isEmpty()) sender.accept(player, new ZoneLightPayload(spaces.toLongArray(), lights.toLongArray()));
        }
    }
}

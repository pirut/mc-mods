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

    /** How far up from the floor of a block space its open air is taken to begin: the small ground and all its hollows lie under this. */
    static final int OPEN_FROM = InPlace.RELIEF;
    /** How many block spaces from a small player's own the light is kept up to date in, each way. */
    private static final int REACH = 2;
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
     * Every small cube a block space's light reaches: its own and those next to them, in the slot of its sector and in
     * each slot beside that has it in its margin.
     */
    public static void cubes(Slots slots, long space, CubeTaker each) {
        int x = BlockPos.getX(space), y = BlockPos.getY(space), z = BlockPos.getZ(space), cubes = MicroSpace.SCALE >> 4;
        Slots.Slot seen = null;
        for (int sy = -1; sy <= 1; sy++) for (int sz = -1; sz <= 1; sz++) for (int sx = -1; sx <= 1; sx++) {
            Slots.Slot slot = slots.of(x + sx * Slots.MARGIN, y + sy * Slots.MARGIN_Y, z + sz * Slots.MARGIN);
            if (slot == null || slot == seen || !slot.holds(x, y, z)) continue;
            // The same slot comes up for most of the 27: only a change of slot is worked through again.
            if (seen != null && sx == 0 && sy == 0 && sz == 0) continue;
            seen = slot;
            int cx = slot.realX(x * MicroSpace.SCALE) >> 4, cy = slot.realY(y * MicroSpace.SCALE) >> 4, cz = slot.realZ(z * MicroSpace.SCALE) >> 4;
            for (int dy = -1; dy <= cubes; dy++) for (int dz = -1; dz <= cubes; dz++) for (int dx = -1; dx <= cubes; dx++) each.cube(cx + dx, cy + dy, cz + dz);
        }
    }

    @FunctionalInterface
    public interface CubeTaker {
        void cube(int cx, int cy, int cz);
    }

    // The engine's side --------------------------------------------------------------------------

    /** Chunks3 asks, for every cube it lights on either side. */
    public static @Nullable AmbientLight.Seeds seeds(Level level, int cx, int cy, int cz) {
        int x0 = (cx - 1) << 4, y0 = (cy - 1) << 4, z0 = (cz - 1) << 4;
        if (!MicroSpace.inZone(x0)) return null;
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

    /** For tests: the light let into the 48 blocks from a small block up, given that of the block spaces at their eight corners. */
    static AmbientLight.Seeds lit(int x0, int y0, int z0, long[] lights) { return new Lit(x0, y0, z0, lights); }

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
            if (table == null) this.table = table = table();
            return table[(y * 48 + z) * 48 + x] & 0xFF;
        }

        private byte[] table() {
            byte[] table = new byte[48 * 48 * 48];
            float[][] sky = new float[8][], lamp = new float[8][];
            for (int i = 0; i < 8; i++) {
                if (lights[i] == 0) continue;
                sky[i] = new float[8];
                lamp[i] = new float[8];
                for (int c = 0; c < 8; c++) {
                    sky[i][c] = lights[i] >>> c * 4 & 15;
                    lamp[i][c] = lights[i] >>> 32 + c * 4 & 15;
                }
            }
            int scale = MicroSpace.SCALE;
            // Which of the two spaces each way a row of the neighbourhood lies in: the first until its last small block.
            int splitX = scale - MicroSpace.local(x0), splitY = scale - MicroSpace.local(y0), splitZ = scale - MicroSpace.local(z0);
            for (int y = 0; y < 48; y++) {
                int ly = MicroSpace.local(y0 + y);
                // The small ground's own band is left to the light that falls into it.
                if (ly < OPEN_FROM) continue;
                float v = (ly + 0.5F) / scale;
                for (int z = 0; z < 48; z++) {
                    float w = (MicroSpace.local(z0 + z) + 0.5F) / scale;
                    int row = (y < splitY ? 0 : 2) | (z < splitZ ? 0 : 4);
                    for (int x = 0; x < 48; x++) {
                        int i = row | (x < splitX ? 0 : 1);
                        if (sky[i] == null) continue;
                        float u = (MicroSpace.local(x0 + x) + 0.5F) / scale;
                        table[(y * 48 + z) * 48 + x] = (byte) (Math.round(mix(sky[i], u, v, w)) << 4 | Math.round(mix(lamp[i], u, v, w)));
                    }
                }
            }
            return table;
        }
    }

    /** A value between those at a space's eight corners (x, then y, then z in the corner's number). */
    static float mix(float[] at, float u, float v, float w) {
        float low = (at[0] * (1 - u) + at[1] * u) * (1 - v) + (at[2] * (1 - u) + at[3] * u) * v;
        float high = (at[4] * (1 - u) + at[5] * u) * (1 - v) + (at[6] * (1 - u) + at[7] * u) * v;
        return low * (1 - w) + high * w;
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
        SENT.clear();
    }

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
        boolean covered = own >> 4 < 15;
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
            if (covered) packed |= (long) Math.round((float) sky / count) << corner * 4;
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
        if (++ticks % 20 != 0) return;
        ServerLevel level = running.overworld();
        SPACES.clear();
        SENT.keySet().removeIf(id -> running.getPlayerList().getPlayer(id) == null);
        if (SERVER.size() > 1 << 16) {
            SERVER.clear();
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
            if (!spaces.isEmpty()) sender.accept(player, new ZoneLightPayload(spaces.toLongArray(), lights.toLongArray()));
        }
    }
}

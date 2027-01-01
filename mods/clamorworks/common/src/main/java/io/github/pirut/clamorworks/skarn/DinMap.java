package io.github.pirut.clamorworks.skarn;

import io.github.pirut.clamorworks.Clamorworks;
import io.github.pirut.clamorworks.ModItems;
import io.github.pirut.clamorworks.logic.Finds;
import io.github.pirut.clamorworks.world.Spot;
import io.github.pirut.lib.Net;
import io.github.pirut.clamorworks.world.Nether;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.WeakHashMap;
import javax.annotation.Nullable;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.block.state.BlockState;

/**
 * A window of Din round one player, as the client gets it: {@link #SIZE} x {@link #SIZE} chunks with the player's in the
 * middle. Sent only when the client asks. Index a chunk with {@link #index(int, int)}.
 *
 * @param din      loudness of each chunk
 * @param ground   per chunk, a sum of {@link #WORKS}, {@link #SOFT} and {@link #WATER}
 * @param waking   how awake the Skarn are, 0..1
 * @param grade    their grade, 0..3
 * @param wakesAt  a geode starts to stir when its chunk is this loud
 * @param hush     ticks for which the Skarn sleep whatever happens, 0 if they don't
 */
public record DinMap(int centreX, int centreZ, float[] din, byte[] ground, List<Nest> geodes, float waking, int grade, float wakesAt, int hush) {
    public static final int RADIUS = 16, SIZE = RADIUS * 2 + 1;
    /** Something made noise here lately; the blocks soak up sound; mostly water. */
    public static final int WORKS = 1, SOFT = 2, WATER = 4;

    public static final ResourceLocation ASK = Clamorworks.id("din_map"), DATA = Clamorworks.id("din_map_data"), WAVE = Clamorworks.id("skarn_wave");

    /** A known geode. {@code fill}: 0..1, at 1 a wave musters. */
    public record Nest(BlockPos pos, int grade, float fill) {}

    /** Offsets from the middle chunk, -RADIUS..RADIUS; x east, z south. */
    public static int index(int dx, int dz) {
        return (dz + RADIUS) * SIZE + dx + RADIUS;
    }

    public float at(int dx, int dz) {
        return Math.abs(dx) > RADIUS || Math.abs(dz) > RADIUS ? 0 : din[index(dx, dz)];
    }

    public boolean is(int dx, int dz, int what) {
        return Math.abs(dx) <= RADIUS && Math.abs(dz) <= RADIUS && (ground[index(dx, dz)] & what) != 0;
    }

    // ------------------------------------------------------------------ client side data (no client classes needed)

    @Nullable
    private static volatile DinMap latest;
    @Nullable
    private static volatile Wave wave;

    /** A wave that was announced near this player. {@code nanos}: System.nanoTime() when the news came. */
    public record Wave(BlockPos at, int grade, long nanos) {}

    /** A lode or a seep. {@code kind}: its place in {@link Finds#KINDS}. */
    public record Found(int kind, int x, int z) {}

    private static volatile List<Found> found = List.of();

    /** Client: the nearest of each kind of lode, and of oil, that is known. Only kept up to date while a fork is in hand. */
    public static List<Found> found() {
        return found;
    }

    /** Client: the last answer, or null. */
    @Nullable
    public static DinMap latest() {
        return latest;
    }

    @Nullable
    public static Wave wave() {
        return wave;
    }

    /** Client: forgets everything (another world). */
    public static void forget() {
        latest = null;
        wave = null;
        found = List.of();
    }

    static void receiveWave(CompoundTag tag) {
        wave = new Wave(Spot.get(tag, "at"), tag.getInt("grade"), System.nanoTime());
    }

    static void receive(CompoundTag tag) {
        int[] raw = tag.getIntArray("din");
        byte[] ground = tag.getByteArray("ground");
        if (raw.length != SIZE * SIZE || ground.length != SIZE * SIZE) return;
        float[] din = new float[raw.length];
        for (int i = 0; i < raw.length; i++) din[i] = raw[i] / 10f;
        List<Nest> geodes = new ArrayList<>();
        ListTag list = tag.getList("geodes", Tag.TAG_COMPOUND);
        for (int i = 0; i < list.size(); i++) {
            CompoundTag g = list.getCompound(i);
            geodes.add(new Nest(Spot.get(g, "pos"), g.getInt("grade"), g.getFloat("fill")));
        }
        if (tag.contains("found")) {
            int[] f = tag.getIntArray("found");
            List<Found> all = new ArrayList<>();
            for (int i = 0; i + 2 < f.length; i += 3) all.add(new Found(f[i], f[i + 1], f[i + 2]));
            found = List.copyOf(all);
        }
        latest = new DinMap(tag.getInt("x"), tag.getInt("z"), din, ground, List.copyOf(geodes), tag.getFloat("waking"), tag.getInt("grade"),
                tag.getFloat("wakesAt"), tag.getInt("hush"));
    }

    // ------------------------------------------------------------------ server

    /** Ticks between two answers, and between two looks for lodes: the client asks every 20. */
    private static final int ANSWER_EVERY = 10, FIND_EVERY = 60, LOOKS = 16;
    private static final Map<ServerPlayer, Long> ANSWERED = new WeakHashMap<>();

    static void answer(ServerPlayer player, CompoundTag ask) {
        ServerLevel level = player.serverLevel();
        long now = level.getGameTime();
        Long last = ANSWERED.get(player);
        if (last != null && Math.abs(now - last) < ANSWER_EVERY) return;
        ANSWERED.put(player, now);

        DinData data = DinData.of(level);
        boolean nether = Nether.at(level, player.blockPosition());
        SkarnWorld world = SkarnWorld.of(level, nether);
        int cx = player.chunkPosition().x, cz = player.chunkPosition().z, looks = LOOKS, aside = Din.column(level, player.blockPosition()) - cx;
        int[] din = new int[SIZE * SIZE];
        byte[] ground = new byte[SIZE * SIZE];
        for (int dz = -RADIUS; dz <= RADIUS; dz++) {
            for (int dx = -RADIUS; dx <= RADIUS; dx++) {
                int i = index(dx, dz), x = cx + dx + aside, z = cz + dz;
                din[i] = (int) Math.min(1e8, Math.round(data.at(x, z, nether) * 10));
                DinData.Look look = data.known(x, z, nether);
                // Chunks nobody has looked at yet: a few per answer, so a map that is kept open fills in quickly
                if (look == null && looks > 0) {
                    looks--;
                    look = data.look(level, x, z, nether);
                }
                ground[i] = (byte) ((data.works(x, z, nether) ? WORKS : 0) | (data.soft(x, z, nether) ? SOFT : 0) | (look != null && look.water() ? WATER : 0));
            }
        }
        ListTag geodes = new ListTag();
        world.forEachGeode((pos, fill) -> {
            if (Math.abs((pos.getX() >> 4) - cx) > RADIUS || Math.abs((pos.getZ() >> 4) - cz) > RADIUS) return;
            CompoundTag g = new CompoundTag();
            Spot.put(g, "pos", pos);
            g.putFloat("fill", (float) fill);
            BlockState s = level.isLoaded(pos) ? level.getBlockState(pos) : null;
            g.putInt("grade", s != null && s.hasProperty(GeodeBlock.GRADE) ? s.getValue(GeodeBlock.GRADE) : world.cinder() ? SkarnEntity.CINDERS : world.grade());
            geodes.add(g);
        });
        CompoundTag tag = new CompoundTag();
        tag.putInt("x", cx);
        tag.putInt("z", cz);
        tag.putIntArray("din", din);
        tag.putByteArray("ground", ground);
        tag.put("geodes", geodes);
        tag.putFloat("waking", (float) world.waking());
        tag.putInt("grade", world.grade());
        tag.putFloat("wakesAt", (float) world.stirsAt());
        tag.putInt("hush", world.hushLeft(level));
        if (player.isHolding(ModItems.TUNING_FORK.get()) && now % FIND_EVERY < ANSWER_EVERY * 2) {
            Finds.Find[] near = Finds.nearest(level, player.blockPosition());
            int[] f = new int[near.length * 3];
            int n = 0;
            for (int i = 0; i < near.length; i++) {
                if (near[i] == null) continue;
                f[n++] = i;
                f[n++] = near[i].at().getX();
                f[n++] = near[i].at().getZ();
            }
            tag.putIntArray("found", Arrays.copyOf(f, n));
        }
        Net.send(player, DATA, tag);
    }

    /** Tells the players near a mustering wave (or the works it is heading for). */
    static void announce(ServerLevel level, BlockPos at, BlockPos target, int grade) {
        CompoundTag tag = new CompoundTag();
        Spot.put(tag, "at", at);
        tag.putInt("grade", grade);
        for (ServerPlayer p : level.players()) {
            if (p.blockPosition().closerThan(at, 160) || p.blockPosition().closerThan(target, 96)) Net.send(p, WAVE, tag);
        }
    }
}

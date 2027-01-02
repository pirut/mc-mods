package io.github.pirut.clamorworks.skarn;

import io.github.pirut.clamorworks.core.DinField;
import io.github.pirut.clamorworks.core.TechTree;
import io.github.pirut.clamorworks.team.Teams;
import io.github.pirut.clamorworks.world.Chunks;
import io.github.pirut.clamorworks.world.Lands;
import it.unimi.dsi.fastutil.ints.IntArrayList;
import it.unimi.dsi.fastutil.longs.Long2ObjectMap;
import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import it.unimi.dsi.fastutil.longs.LongArrayFIFOQueue;
import it.unimi.dsi.fastutil.longs.LongArrayList;
import it.unimi.dsi.fastutil.objects.ObjectIterator;
import it.unimi.dsi.fastutil.objects.Reference2FloatOpenHashMap;
import javax.annotation.Nullable;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.BiomeTags;
import net.minecraft.tags.BlockTags;
import net.minecraft.util.datafix.DataFixTypes;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunkSection;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.saveddata.SavedData;

/**
 * One level's {@link DinField}s, one for open land and one for nether land, which echoes, saved with it, and what feeds them: who made the noise, and how much each chunk's blocks soak
 * up. The field is stepped once a second; looking at the blocks is spread over the ticks between, a chunk at a time.
 */
final class DinData extends SavedData {
    private static final String NAME = "clamorworks_din";
    /** Ticks between two looks at a chunk's blocks; an unloaded chunk is guessed from its biome and looked at sooner. */
    private static final int LOOK_AGAIN = 6000, GUESS_AGAIN = 1200;
    /** Where something makes noise, people are building: looked at more often. */
    private static final int LOOK_AT_WORKS = 400;
    /** Din a block takes out of its chunk each second, and the most that wool and carpets, and all that grows or falls, take together. */
    private static final float WOOL = 0.3f, CARPET = 0.12f, MOSS = 0.03f, SNOW = 0.008f, LEAF = 0.003f, WOOL_MOST = 30, LAND_MOST = 5;

    final DinField field = new DinField();
    /** For places in nether land ({@link io.github.pirut.clamorworks.world.Nether}): all of a level of the game's own Nether, or what lies under an Overworld. */
    final DinField echo = new DinField(true);

    /** What a look at a chunk found: what wool and carpets soak up, what the land does, and whether it is mostly water. */
    record Look(float wool, float land, boolean water, boolean guessed, long at) {}

    /** The noise made in a chunk lately, and the loudest spot of it. Not saved: machines make it again at once. */
    private static final class Source {
        BlockPos pos = BlockPos.ZERO;
        double loud, best;
        boolean nether;
        /** Whether anything of ours stands there, and when that was last looked at. */
        boolean built;
        long looked = Long.MIN_VALUE / 2;
    }

    private final Long2ObjectOpenHashMap<Look> looks = new Long2ObjectOpenHashMap<>();
    private final Long2ObjectOpenHashMap<Source> sources = new Long2ObjectOpenHashMap<>();
    private final LongArrayFIFOQueue due = new LongArrayFIFOQueue();

    static DinData of(ServerLevel level) {
        return level.getDataStorage().computeIfAbsent(new SavedData.Factory<>(DinData::new, DinData::load, DataFixTypes.LEVEL), NAME);
    }

    /** The field of nether land, or the other. */
    DinField in(boolean nether) {
        return nether ? echo : field;
    }

    void emit(BlockPos pos, double amount) {
        emit(pos, amount, false);
    }

    void emit(BlockPos pos, double amount, boolean nether) {
        emit(pos.getX() >> 4, pos, amount, nether);
    }

    /** @param cx see {@link Din#column} */
    void emit(int cx, BlockPos pos, double amount, boolean nether) {
        int cz = pos.getZ() >> 4;
        in(nether).add(cx, cz, amount);
        long key = key(cx, cz, nether);
        Source s = sources.get(key);
        if (s == null) sources.put(key, s = new Source());
        s.loud += amount;
        if (amount >= s.best) {
            s.best = amount;
            s.nether = nether;
            if (!s.pos.equals(pos)) s.pos = pos.immutable();
        }
    }

    double at(int cx, int cz, boolean nether) {
        return in(nether).at(cx, cz);
    }

    /** The loudest works near a place, nearer ones counting for more; null if all is quiet. Those of nether land, or the others. */
    @Nullable
    BlockPos loudest(BlockPos near, int blocks, boolean nether) {
        return loudest(near, blocks, nether, null);
    }

    /** The same of those where somebody has built something: no guns, no buggies, no train out in the land. */
    @Nullable
    BlockPos works(ServerLevel level, BlockPos near, int blocks, boolean nether) {
        return loudest(near, blocks, nether, level);
    }

    /** Whether a block entity of ours stands in the chunk of a noise or beside it; nests are none. */
    private static boolean built(ServerLevel level, Source s) {
        long now = level.getGameTime();
        if (now - s.looked < 200) return s.built;
        s.looked = now;
        for (int x = -1; x <= 1; x++) {
            for (int z = -1; z <= 1; z++) {
                for (BlockEntity be : Chunks.things(level, (s.pos.getX() >> 4) + x, (s.pos.getZ() >> 4) + z, s.pos.getY(), 48)) {
                    if (!(be instanceof GeodeBlockEntity) && Solid.of(be.getBlockState()).works) return s.built = true;
                }
            }
        }
        return s.built = false;
    }

    @Nullable
    private BlockPos loudest(BlockPos near, int blocks, boolean nether, @Nullable ServerLevel built) {
        BlockPos best = null;
        double bestScore = 0.2;
        for (Source s : sources.values()) {
            if (s.nether != nether) continue;
            double d = Math.sqrt(near.distSqr(s.pos));
            double score = s.loud / (1 + d / 80);
            if (d > blocks || score <= bestScore || built != null && !built(built, s)) continue;
            bestScore = score;
            best = s.pos;
        }
        return best;
    }

    /** A chunk of nether land and one of open land over it, in the same level, are two things: see {@link Lands#chunkX}. */
    private static long key(int cx, int cz, boolean nether) {
        return ChunkPos.asLong(nether ? Lands.chunkX(cx, Lands.BELOW) : cx, cz);
    }

    private static boolean nether(long key) {
        return Lands.landOf(ChunkPos.getX(key)) == Lands.BELOW;
    }

    /** True if something in this chunk has made noise in the last few seconds. */
    boolean works(int cx, int cz) {
        return works(cx, cz, false) || works(cx, cz, true);
    }

    boolean works(int cx, int cz, boolean nether) {
        return sources.containsKey(key(cx, cz, nether));
    }

    private void soak(ServerLevel level, long key, Look look) {
        // Research makes wool work better
        boolean nether = nether(key);
        int cx = Lands.realX(ChunkPos.getX(key)), cz = ChunkPos.getZ(key);
        double better = 1 + Math.max(0, Teams.near(level, cx, cz).bonus(TechTree.FELT));
        in(nether).soak(nether ? cx : ChunkPos.getX(key), cz, look.wool * better + look.land);
    }

    /** Every server tick. */
    void tick(ServerLevel level) {
        long now = level.getGameTime();
        if (now % 20 == 0 && (!sources.isEmpty() || field.size() > 0 || echo.size() > 0)) second();
        if (due.isEmpty()) {
            if (now % 100 != 50) return;
            for (boolean nether : new boolean[] {false, true}) {
                in(nether).forEach((cx, cz, din) -> {
                    long key = key(cx, cz, nether);
                    Look l = looks.get(key);
                    if (l == null || now - l.at > (l.guessed ? GUESS_AGAIN : sources.containsKey(key) ? LOOK_AT_WORKS : LOOK_AGAIN)) due.enqueue(key);
                });
            }
        }
        // One chunk a tick: a loaded one is counted through in a fraction of a millisecond
        if (!due.isEmpty()) look(level, due.dequeueLong());
    }

    /** The noise spreads and fades. */
    private void second() {
        field.step();
        echo.step();
        setDirty();
        for (ObjectIterator<Long2ObjectMap.Entry<Source>> i = sources.long2ObjectEntrySet().fastIterator(); i.hasNext(); ) {
            Source s = i.next().getValue();
            s.loud *= 0.85;
            s.best *= 0.85;
            if (s.loud < 0.02) i.remove();
        }
    }

    /** A second in one go, in a store that is thrown away afterwards: see {@link SkarnWorld#forecast}. The land is looked at as soon as it is reached. */
    void forward(ServerLevel level, BlockPos works, double noise, boolean nether) {
        emit(works, noise, nether);
        second();
        LongArrayList fresh = new LongArrayList();
        in(nether).forEach((cx, cz, din) -> {
            long key = key(cx, cz, nether);
            if (!looks.containsKey(key)) fresh.add(key);
        });
        for (int i = 0; i < fresh.size(); i++) look(level, fresh.getLong(i));
    }

    /** The last look at a chunk, or null if nobody has looked yet. */
    @Nullable
    Look known(int cx, int cz, boolean nether) {
        return looks.get(key(cx, cz, nether));
    }

    /** Whether a chunk soaks up a good deal of sound. */
    boolean soft(int cx, int cz, boolean nether) {
        return in(nether).soakAt(cx, cz) >= 1.5;
    }

    /** Looks at a chunk's blocks now. */
    Look look(ServerLevel level, int cx, int cz, boolean nether) {
        return look(level, key(cx, cz, nether));
    }

    private Look look(ServerLevel level, long key) {
        int cx = Lands.realX(ChunkPos.getX(key)), cz = ChunkPos.getZ(key), land = Lands.landOf(ChunkPos.getX(key));
        Look l = there(level, cx, cz, land) ? sample(level, cx, cz, land) : guess(level, cx, cz);
        looks.put(key, l);
        soak(level, key, l);
        return l;
    }

    /** About where the ground of a chunk is, in tall worlds. In others that makes no difference: a whole chunk is there or it isn't. */
    private static int ground(ServerLevel level, int cx, int cz, int land) {
        return Lands.cubic(level) ? Lands.surface(level, Heightmap.Types.MOTION_BLOCKING, cx * 16 + 8, cz * 16 + 8, Lands.height(level, land)) - 1 : level.getSeaLevel();
    }

    private static boolean there(ServerLevel level, int cx, int cz, int land) {
        return Chunks.there(level, new BlockPos(cx * 16 + 8, ground(level, cx, cz, land), cz * 16 + 8));
    }

    /**
     * Counts what soaks up sound in the whole chunk, walls and cellars too. A section says from its palette alone whether it holds any, so
     * most are passed over.
     */
    private static Look sample(ServerLevel level, int cx, int cz, int land) {
        float[] sum = new float[2];
        for (LevelChunkSection section : Chunks.sections(level, cx, cz, ground(level, cx, cz, land), Chunks.ALL)) {
            if (section.hasOnlyAir() || !section.maybeHas(s -> softness(s) > 0)) continue;
            section.getStates().count((state, n) -> {
                float soft = softness(state);
                if (soft > 0) sum[soft >= CARPET ? 0 : 1] += soft * n;
            });
        }
        int water = 0;
        BlockPos.MutableBlockPos at = new BlockPos.MutableBlockPos();
        for (int i = 0; i < 16; i++) {
            int x = cx * 16 + 2 + (i & 3) * 4, z = cz * 16 + 2 + (i >> 2) * 4;
            BlockState top = Chunks.state(level, at.set(x, Lands.cubic(level) ? Lands.surface(level, Heightmap.Types.MOTION_BLOCKING, x, z, Lands.height(level, land)) - 1
                    : level.getHeight(Heightmap.Types.MOTION_BLOCKING, x, z) - 1, z));
            if (top != null && !top.getFluidState().isEmpty()) water++;
        }
        return new Look(Math.min(WOOL_MOST, sum[0]), Math.min(LAND_MOST, sum[1]), water > 8, false, level.getGameTime());
    }

    private static final Reference2FloatOpenHashMap<BlockState> SOFTNESS = new Reference2FloatOpenHashMap<>();

    /** How much one block of this kind soaks up; 0 for most. */
    private static float softness(BlockState s) {
        float known = SOFTNESS.getOrDefault(s, -1f);
        if (known >= 0) return known;
        float soft = s.is(BlockTags.WOOL) ? WOOL : s.is(BlockTags.WOOL_CARPETS) ? CARPET : s.is(BlockTags.LEAVES) ? LEAF
                : s.is(Blocks.MOSS_BLOCK) || s.is(Blocks.MOSS_CARPET) ? MOSS
                : s.is(Blocks.SNOW) || s.is(Blocks.SNOW_BLOCK) || s.is(Blocks.POWDER_SNOW) ? SNOW : 0;
        SOFTNESS.put(s, soft);
        return soft;
    }

    private static Look guess(ServerLevel level, int cx, int cz) {
        BlockPos middle = new BlockPos(cx * 16 + 8, level.getSeaLevel(), cz * 16 + 8);
        Holder<Biome> biome = level.getBiome(middle);
        float soak = 0;
        if (biome.is(BiomeTags.IS_FOREST) || biome.is(BiomeTags.IS_JUNGLE) || biome.is(BiomeTags.IS_TAIGA)) soak += 3;
        if (biome.value().coldEnoughToSnow(middle)) soak += 2;
        return new Look(0, soak, biome.is(BiomeTags.IS_OCEAN) || biome.is(BiomeTags.IS_RIVER), true, level.getGameTime());
    }

    // ------------------------------------------------------------------ saving

    @Override
    public CompoundTag save(CompoundTag tag, HolderLookup.Provider registries) {
        save(tag, field, "");
        save(tag, echo, "echo_");
        return tag;
    }

    private static void save(CompoundTag tag, DinField field, String name) {
        LongArrayList at = new LongArrayList();
        IntArrayList din = new IntArrayList();
        field.forEach((cx, cz, v) -> {
            if (v < 0.05) return;
            at.add(ChunkPos.asLong(cx, cz));
            din.add(Float.floatToIntBits((float) v));
        });
        tag.putLongArray(name + "at", at.toLongArray());
        tag.putIntArray(name + "din", din.toIntArray());
    }

    private static DinData load(CompoundTag tag, HolderLookup.Provider registries) {
        DinData d = new DinData();
        for (boolean nether : new boolean[] {false, true}) {
            String name = nether ? "echo_" : "";
            long[] at = tag.getLongArray(name + "at");
            int[] din = tag.getIntArray(name + "din");
            for (int i = 0; i < Math.min(at.length, din.length); i++) {
                d.in(nether).set(ChunkPos.getX(at[i]), ChunkPos.getZ(at[i]), Float.intBitsToFloat(din[i]));
            }
        }
        return d;
    }
}

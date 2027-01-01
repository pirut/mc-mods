package io.github.pirut.clamorworks.skarn;

import io.github.pirut.clamorworks.core.DinField;
import it.unimi.dsi.fastutil.ints.IntArrayList;
import it.unimi.dsi.fastutil.longs.Long2IntMap;
import it.unimi.dsi.fastutil.longs.Long2IntOpenHashMap;
import it.unimi.dsi.fastutil.longs.Long2ObjectMap;
import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import it.unimi.dsi.fastutil.longs.LongArrayFIFOQueue;
import it.unimi.dsi.fastutil.longs.LongArrayList;
import it.unimi.dsi.fastutil.objects.ObjectIterator;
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
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.saveddata.SavedData;

/**
 * One level's {@link DinField}, saved with it, and what feeds it: who made the noise, and how much each chunk's blocks soak
 * up. The field is stepped once a second; looking at the blocks is spread over the ticks between, a chunk at a time.
 */
final class DinData extends SavedData {
    private static final String NAME = "clamorworks_din";
    /** Ticks between two looks at a chunk's blocks; an unloaded chunk is guessed from its biome and looked at sooner. */
    private static final int LOOK_AGAIN = 6000, GUESS_AGAIN = 1200;
    private static final double PER_PANEL = 0.4, PANELS_AT_MOST = 60;

    final DinField field = new DinField();

    /** What a look at a chunk found. */
    record Look(float soak, boolean water, boolean guessed, long at) {}

    /** The noise made in a chunk lately, and the loudest spot of it. Not saved: machines make it again at once. */
    private static final class Source {
        BlockPos pos = BlockPos.ZERO;
        double loud, best;
    }

    private final Long2IntOpenHashMap panels = new Long2IntOpenHashMap();
    private final Long2ObjectOpenHashMap<Look> looks = new Long2ObjectOpenHashMap<>();
    private final Long2ObjectOpenHashMap<Source> sources = new Long2ObjectOpenHashMap<>();
    private final LongArrayFIFOQueue due = new LongArrayFIFOQueue();

    static DinData of(ServerLevel level) {
        return level.getDataStorage().computeIfAbsent(new SavedData.Factory<>(DinData::new, DinData::load, DataFixTypes.LEVEL), NAME);
    }

    void emit(BlockPos pos, double amount) {
        int cx = pos.getX() >> 4, cz = pos.getZ() >> 4;
        field.add(cx, cz, amount);
        long key = ChunkPos.asLong(cx, cz);
        Source s = sources.get(key);
        if (s == null) sources.put(key, s = new Source());
        s.loud += amount;
        if (amount >= s.best) {
            s.best = amount;
            if (!s.pos.equals(pos)) s.pos = pos.immutable();
        }
    }

    double at(int cx, int cz) {
        return field.at(cx, cz);
    }

    /** The loudest works near a place, nearer ones counting for more; null if all is quiet. */
    @Nullable
    BlockPos loudest(BlockPos near, int blocks) {
        BlockPos best = null;
        double bestScore = 0.2;
        for (Source s : sources.values()) {
            double d = Math.sqrt(near.distSqr(s.pos));
            double score = s.loud / (1 + d / 80);
            if (d > blocks || score <= bestScore) continue;
            bestScore = score;
            best = s.pos;
        }
        return best;
    }

    /** True if something in this chunk has made noise in the last few seconds. */
    boolean works(int cx, int cz) {
        return sources.containsKey(ChunkPos.asLong(cx, cz));
    }

    /** A felt panel was put up (1) or taken down (-1). */
    void panel(BlockPos pos, int change) {
        long key = ChunkPos.asLong(pos.getX() >> 4, pos.getZ() >> 4);
        int n = Math.max(0, panels.get(key) + change);
        if (n == 0) panels.remove(key);
        else panels.put(key, n);
        Look look = looks.get(key);
        if (look != null) soak(key, look);
        setDirty();
    }

    private void soak(long key, Look look) {
        field.soak(ChunkPos.getX(key), ChunkPos.getZ(key), look.soak + Math.min(PANELS_AT_MOST, panels.get(key)) * PER_PANEL);
    }

    /** Every server tick. */
    void tick(ServerLevel level) {
        long now = level.getGameTime();
        if (now % 20 == 0 && (!sources.isEmpty() || field.size() > 0)) {
            field.step();
            setDirty();
            for (ObjectIterator<Long2ObjectMap.Entry<Source>> i = sources.long2ObjectEntrySet().fastIterator(); i.hasNext(); ) {
                Source s = i.next().getValue();
                s.loud *= 0.85;
                s.best *= 0.85;
                if (s.loud < 0.02) i.remove();
            }
        }
        if (due.isEmpty()) {
            if (now % 100 != 50) return;
            field.forEach((cx, cz, din) -> {
                long key = ChunkPos.asLong(cx, cz);
                Look l = looks.get(key);
                if (l == null || now - l.at > (l.guessed ? GUESS_AGAIN : LOOK_AGAIN)) due.enqueue(key);
            });
        }
        for (int i = 0; i < 4 && !due.isEmpty(); i++) look(level, due.dequeueLong());
    }

    /** The last look at a chunk, or null if nobody has looked yet. */
    @Nullable
    Look known(int cx, int cz) {
        return looks.get(ChunkPos.asLong(cx, cz));
    }

    /** Whether a chunk soaks up a good deal of sound. */
    boolean soft(int cx, int cz) {
        return field.soakAt(cx, cz) >= 1;
    }

    /** Looks at a chunk's blocks now. */
    Look look(ServerLevel level, int cx, int cz) {
        return look(level, ChunkPos.asLong(cx, cz));
    }

    private Look look(ServerLevel level, long key) {
        int cx = ChunkPos.getX(key), cz = ChunkPos.getZ(key);
        LevelChunk chunk = level.getChunkSource().getChunkNow(cx, cz);
        Look l = chunk == null ? guess(level, cx, cz) : sample(level, chunk);
        looks.put(key, l);
        soak(key, l);
        return l;
    }

    /** 16 columns out of 256: what is on top, and what lies on that. */
    private static Look sample(ServerLevel level, LevelChunk chunk) {
        BlockPos.MutableBlockPos at = new BlockPos.MutableBlockPos();
        int x0 = chunk.getPos().getMinBlockX(), z0 = chunk.getPos().getMinBlockZ(), water = 0;
        float soak = 0;
        for (int i = 0; i < 16; i++) {
            int x = x0 + 1 + (i & 3) * 4 + (i >> 2 & 1), z = z0 + 1 + (i >> 2) * 4 + (i & 1);
            int y = chunk.getHeight(Heightmap.Types.MOTION_BLOCKING, x, z);
            BlockState top = chunk.getBlockState(at.set(x, y, z)), over = chunk.getBlockState(at.set(x, y + 1, z));
            if (top.is(BlockTags.LEAVES)) soak += 0.17f;
            else if (top.is(BlockTags.WOOL)) soak += 1.1f;
            else if (top.is(Blocks.MOSS_BLOCK) || top.is(Blocks.SNOW_BLOCK) || top.is(Blocks.POWDER_SNOW)) soak += 0.13f;
            else if (!top.getFluidState().isEmpty()) water++;
            if (over.is(Blocks.SNOW) || over.is(Blocks.MOSS_CARPET)) soak += 0.09f;
            else if (over.is(BlockTags.WOOL_CARPETS)) soak += 0.4f;
        }
        return new Look(soak, water > 8, false, level.getGameTime());
    }

    private static Look guess(ServerLevel level, int cx, int cz) {
        BlockPos middle = new BlockPos(cx * 16 + 8, level.getSeaLevel(), cz * 16 + 8);
        Holder<Biome> biome = level.getBiome(middle);
        float soak = 0;
        if (biome.is(BiomeTags.IS_FOREST) || biome.is(BiomeTags.IS_JUNGLE) || biome.is(BiomeTags.IS_TAIGA)) soak += 1.6f;
        if (biome.value().coldEnoughToSnow(middle)) soak += 1;
        return new Look(soak, biome.is(BiomeTags.IS_OCEAN) || biome.is(BiomeTags.IS_RIVER), true, level.getGameTime());
    }

    // ------------------------------------------------------------------ saving

    @Override
    public CompoundTag save(CompoundTag tag, HolderLookup.Provider registries) {
        LongArrayList at = new LongArrayList(), walls = new LongArrayList();
        IntArrayList din = new IntArrayList(), counts = new IntArrayList();
        field.forEach((cx, cz, v) -> {
            if (v < 0.05) return;
            at.add(ChunkPos.asLong(cx, cz));
            din.add(Float.floatToIntBits((float) v));
        });
        for (Long2IntMap.Entry e : panels.long2IntEntrySet()) {
            walls.add(e.getLongKey());
            counts.add(e.getIntValue());
        }
        tag.putLongArray("at", at.toLongArray());
        tag.putIntArray("din", din.toIntArray());
        tag.putLongArray("panelsAt", walls.toLongArray());
        tag.putIntArray("panels", counts.toIntArray());
        return tag;
    }

    private static DinData load(CompoundTag tag, HolderLookup.Provider registries) {
        DinData d = new DinData();
        long[] at = tag.getLongArray("at"), walls = tag.getLongArray("panelsAt");
        int[] din = tag.getIntArray("din"), counts = tag.getIntArray("panels");
        for (int i = 0; i < Math.min(at.length, din.length); i++) {
            d.field.set(ChunkPos.getX(at[i]), ChunkPos.getZ(at[i]), Float.intBitsToFloat(din[i]));
        }
        for (int i = 0; i < Math.min(walls.length, counts.length); i++) d.panels.put(walls[i], counts[i]);
        return d;
    }
}

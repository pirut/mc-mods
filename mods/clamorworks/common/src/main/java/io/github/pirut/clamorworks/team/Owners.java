package io.github.pirut.clamorworks.team;

import io.github.pirut.clamorworks.Clamorworks;
import io.github.pirut.clamorworks.core.team.OwnerMap;
import io.github.pirut.clamorworks.gear.ChargeBlock;
import io.github.pirut.clamorworks.logistics.FlowBlock;
import io.github.pirut.clamorworks.logistics.PipeBlock;
import io.github.pirut.clamorworks.world.Chunks;
import java.util.IdentityHashMap;
import java.util.Map;
import java.util.UUID;
import javax.annotation.Nullable;
import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.datafix.DataFixTypes;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.saveddata.SavedData;

/**
 * Who has put what where in one dimension: machines, arms, turrets, towers, whatever works. Not belts and pipes, of which there are too many and for which
 * it makes no difference. Saved with the dimension; the blocks themselves know nothing of it, so what is picked up, copied or planned belongs to nobody until
 * somebody places it. Server thread only.
 */
public final class Owners extends SavedData {
    private static final String NAME = "clamorworks_owners";
    /** Ticks between two looks for what is no longer there; each goes through one chunk. */
    private static final int TIDY_EVERY = 20;

    private static final Map<ServerLevel, Owners> ALL = new IdentityHashMap<>();
    private static ServerLevel lastLevel;
    private static Owners last;

    private final OwnerMap map = new OwnerMap();
    /** Chunks still to be looked through in this round. */
    private long[] round = {};
    private int at;

    static Owners of(ServerLevel level) {
        if (level == lastLevel) return last;
        last = ALL.computeIfAbsent(level, l -> l.getDataStorage().computeIfAbsent(new SavedData.Factory<>(Owners::new, (tag, registries) -> load(tag), DataFixTypes.LEVEL), NAME));
        lastLevel = level;
        return last;
    }

    /** The number of whoever built the thing at a place, 0 if nobody is known. */
    int who(BlockPos pos) {
        return map.get(pos.getX(), pos.getY(), pos.getZ());
    }

    int near(int chunkX, int chunkZ, int reach) {
        return map.near(chunkX, chunkZ, reach);
    }

    /** Whether it is worth knowing whose a block is. */
    private static boolean counts(BlockState state) {
        Block b = state.getBlock();
        return (state.hasBlockEntity() || b instanceof ChargeBlock) && !(b instanceof FlowBlock) && !(b instanceof PipeBlock)
                && BuiltInRegistries.BLOCK.getKey(b).getNamespace().equals(Clamorworks.MOD_ID);
    }

    /** A player has placed a block. Either side may call this, for any block. */
    public static void placed(Level level, BlockPos pos, @Nullable Player by) {
        if (level instanceof ServerLevel server && by != null) set(server, pos, by.getUUID(), by.getGameProfile().getName());
    }

    /** What stands at a place is somebody's, as if they had put it there themselves; with null it is nobody's. */
    public static void set(ServerLevel level, BlockPos pos, @Nullable UUID who) {
        set(level, pos, who, null);
    }

    private static void set(ServerLevel level, BlockPos pos, @Nullable UUID who, @Nullable String name) {
        if (!counts(level.getBlockState(pos))) return;
        Owners o = of(level);
        int n = who == null ? 0 : TeamData.of(level.getServer()).book.player(who, name);
        if (o.map.put(pos.getX(), pos.getY(), pos.getZ(), n)) o.setDirty();
    }

    static void tick(MinecraftServer server) {
        if (server.getTickCount() % TIDY_EVERY != 0) return;
        for (ServerLevel level : server.getAllLevels()) of(level).tidy(level);
    }

    private void tidy(ServerLevel level) {
        if (at >= round.length) {
            if (map.size() == 0) return;
            round = map.chunks();
            at = 0;
        }
        int cx = (int) (round[at] >> 32), cz = (int) round[at];
        at++;
        BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
        if (map.tidy(cx, cz, place -> {
            BlockState s = Chunks.state(level, pos.set((cx << 4) + OwnerMap.x(place), OwnerMap.y(place), (cz << 4) + OwnerMap.z(place)));
            return s != null && !counts(s);
        })) setDirty();
    }

    static void stopped() {
        ALL.clear();
        lastLevel = null;
        last = null;
    }

    // ------------------------------------------------------------------ saving

    @Override
    public CompoundTag save(CompoundTag tag, HolderLookup.Provider registries) {
        long[] chunks = map.chunks();
        tag.putLongArray("chunks", chunks);
        tag.putIntArray("things", map.save(chunks));
        return tag;
    }

    private static Owners load(CompoundTag tag) {
        Owners o = new Owners();
        o.map.load(tag.getLongArray("chunks"), tag.getIntArray("things"));
        return o;
    }
}

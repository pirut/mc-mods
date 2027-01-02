package io.github.pirut.clamorworks.plan;

import io.github.pirut.clamorworks.core.plan.Hoard;
import io.github.pirut.clamorworks.core.plan.PlanShape;
import io.github.pirut.clamorworks.core.plan.PlanText;
import io.github.pirut.lib.Stores;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.level.saveddata.SavedData;
import org.jetbrains.annotations.Nullable;

/**
 * Every plan made in this world, packed. Items only carry a plan's number, or a big one would weigh down every inventory it is in. The
 * number comes from what is in the plan, so the same build is kept once however often it is copied.
 */
final class PlanStore extends SavedData {
    private static final String NAME = "clamorworks_plan_store";
    /** Bytes of all plans together, which are in memory and in every save; and of those that one player brought. */
    private static final long MOST = 64L << 20, SHARE = 16L << 20;
    /** One plan, packed: has to fit into one message to a client. */
    static final int MAX_BYTES = 700_000;

    private final Map<Long, PlanShape> open = new LinkedHashMap<>(16, 0.75f, true) {
        private static final long serialVersionUID = 1;

        @Override
        protected boolean removeEldestEntry(Map.Entry<Long, PlanShape> e) {
            return size() > 24;
        }
    };
    private final Hoard plans = new Hoard(MOST, SHARE, open::remove);

    static PlanStore get(MinecraftServer server) {
        return Stores.get(server, NAME, PlanStore::new, PlanStore::load);
    }

    /** A plan ready to be kept: its number, which is never 0, and its bytes. */
    record Packed(long id, byte[] bytes) {}

    /** The slow part of keeping a plan; on any thread. Null if it is too big to keep. */
    @Nullable
    static Packed pack(PlanShape shape) {
        byte[] packed = PlanText.pack(List.of(new PlanText.Named("", "", shape)));
        return packed.length > MAX_BYTES ? null : new Packed(number(packed), packed);
    }

    /** Keeps a plan and returns its number. 0 if it is too big to keep. */
    long put(PlanShape shape, UUID owner) {
        Packed p = pack(shape);
        return p == null ? 0 : put(p, owner);
    }

    long put(Packed p, UUID owner) {
        if (plans.put(p.id, p.bytes, owner)) setDirty();
        return p.id;
    }

    private static long number(byte[] packed) {
        try {
            byte[] h = MessageDigest.getInstance("SHA-256").digest(packed);
            long id = 0;
            for (int i = 0; i < 8; i++) id = id << 8 | h[i] & 0xFF;
            return id == 0 ? 1 : id;
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    @Nullable
    byte[] packed(long id) {
        return plans.get(id);
    }

    @Nullable
    PlanShape shape(long id) {
        // Asked every time, so that it counts as used however long it has been open
        byte[] packed = plans.get(id);
        PlanShape s = packed == null ? null : open.get(id);
        if (packed == null || s != null) return s;
        try {
            open.put(id, s = PlanText.unpack(packed).get(0).shape());
            return s;
        } catch (PlanText.Bad e) {
            plans.remove(id);
            return null;
        }
    }

    @Override
    public CompoundTag save(CompoundTag tag, HolderLookup.Provider registries) {
        ListTag list = new ListTag();
        plans.each((id, bytes, who) -> {
            CompoundTag c = new CompoundTag();
            c.putLong("id", id);
            c.putByteArray("plan", bytes);
            if (who != null) c.putUUID("who", who);
            list.add(c);
        });
        tag.put("plans", list);
        return tag;
    }

    private static PlanStore load(CompoundTag tag, HolderLookup.Provider registries) {
        PlanStore s = new PlanStore();
        ListTag list = tag.getList("plans", Tag.TAG_COMPOUND);
        for (int i = 0; i < list.size(); i++) {
            CompoundTag c = list.getCompound(i);
            s.plans.put(c.getLong("id"), c.getByteArray("plan"), c.hasUUID("who") ? c.getUUID("who") : null);
        }
        return s;
    }
}

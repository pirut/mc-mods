package io.github.pirut.clamorworks.plan;

import io.github.pirut.clamorworks.core.plan.PlanShape;
import io.github.pirut.clamorworks.core.plan.PlanText;
import io.github.pirut.lib.Stores;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HashMap;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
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
    /** Past this many one goes: see {@link #forget}. */
    private static final int MOST = 3000;
    /** One plan, packed: has to fit into one message to a client. */
    static final int MAX_BYTES = 700_000;

    private final LinkedHashMap<Long, byte[]> plans = new LinkedHashMap<>(64, 0.75f, true);
    /** Who brought it. */
    private final Map<Long, UUID> owners = new HashMap<>();
    private final Map<Long, PlanShape> open = new LinkedHashMap<>(16, 0.75f, true) {
        private static final long serialVersionUID = 1;

        @Override
        protected boolean removeEldestEntry(Map.Entry<Long, PlanShape> e) {
            return size() > 24;
        }
    };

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
        if (plans.put(p.id, p.bytes) == null) {
            owners.put(p.id, owner);
            if (plans.size() > MOST) forget();
            setDirty();
        }
        return p.id;
    }

    /** Whoever keeps the most loses the one that wasn't used for the longest time: nobody can push out what belongs to others. */
    private void forget() {
        Map<UUID, Integer> has = new HashMap<>();
        UUID most = null;
        int n = 0;
        for (long id : plans.keySet()) {
            UUID who = owners.get(id);
            int k = has.merge(who, 1, Integer::sum);
            if (k <= n) continue;
            n = k;
            most = who;
        }
        for (Iterator<Long> i = plans.keySet().iterator(); i.hasNext(); ) {
            long id = i.next();
            if (!Objects.equals(owners.get(id), most)) continue;
            i.remove();
            owners.remove(id);
            return;
        }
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
        PlanShape s = open.get(id);
        byte[] packed = s == null ? plans.get(id) : null;
        if (packed == null) return s;
        try {
            open.put(id, s = PlanText.unpack(packed).get(0).shape());
            return s;
        } catch (PlanText.Bad e) {
            plans.remove(id);
            owners.remove(id);
            return null;
        }
    }

    @Override
    public CompoundTag save(CompoundTag tag, HolderLookup.Provider registries) {
        ListTag list = new ListTag();
        for (Map.Entry<Long, byte[]> e : plans.entrySet()) {
            CompoundTag c = new CompoundTag();
            c.putLong("id", e.getKey());
            c.putByteArray("plan", e.getValue());
            UUID who = owners.get(e.getKey());
            if (who != null) c.putUUID("who", who);
            list.add(c);
        }
        tag.put("plans", list);
        return tag;
    }

    private static PlanStore load(CompoundTag tag, HolderLookup.Provider registries) {
        PlanStore s = new PlanStore();
        ListTag list = tag.getList("plans", Tag.TAG_COMPOUND);
        for (int i = 0; i < list.size(); i++) {
            CompoundTag c = list.getCompound(i);
            s.plans.put(c.getLong("id"), c.getByteArray("plan"));
            if (c.hasUUID("who")) s.owners.put(c.getLong("id"), c.getUUID("who"));
        }
        return s;
    }
}

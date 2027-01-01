package io.github.pirut.clamorworks.plan;

import io.github.pirut.clamorworks.core.plan.PlanShape;
import io.github.pirut.clamorworks.core.plan.PlanText;
import io.github.pirut.lib.Stores;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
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
    /** Past this many the one that wasn't used for the longest time goes. */
    private static final int MOST = 3000;
    /** One plan, packed: has to fit into one message to a client. */
    static final int MAX_BYTES = 700_000;

    private final LinkedHashMap<Long, byte[]> plans = new LinkedHashMap<>(64, 0.75f, true);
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

    /** Keeps a plan and returns its number, which is never 0. 0 if it is too big to keep. */
    long put(PlanShape shape) {
        byte[] packed = PlanText.pack(List.of(new PlanText.Named("", "", shape)));
        if (packed.length > MAX_BYTES) return 0;
        long id = number(packed);
        if (plans.put(id, packed) == null) {
            if (plans.size() > MOST) plans.remove(plans.keySet().iterator().next());
            setDirty();
        }
        return id;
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
            list.add(c);
        }
        tag.put("plans", list);
        return tag;
    }

    private static PlanStore load(CompoundTag tag, HolderLookup.Provider registries) {
        PlanStore s = new PlanStore();
        ListTag list = tag.getList("plans", Tag.TAG_COMPOUND);
        for (int i = 0; i < list.size(); i++) s.plans.put(list.getCompound(i).getLong("id"), list.getCompound(i).getByteArray("plan"));
        return s;
    }
}

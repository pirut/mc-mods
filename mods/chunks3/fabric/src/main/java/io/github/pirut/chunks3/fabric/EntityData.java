package io.github.pirut.chunks3.fabric;

import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;

/** Fabric's entity-owned equivalent of NeoForge persistent data. No historical values are invented. */
public final class EntityData {
    private static final String KEY = "chunks3:persistent_data";
    private CompoundTag data = new CompoundTag();
    public CompoundTag get() { return data; }
    public void load(CompoundTag root) {
        data = root.contains(KEY, Tag.TAG_COMPOUND) ? root.getCompound(KEY).copy() : new CompoundTag();
    }
    public void save(CompoundTag root) {
        if (!data.isEmpty()) root.put(KEY, data.copy());
        else root.remove(KEY);
    }
    public interface Owner { EntityData chunks3$entityData(); }
}

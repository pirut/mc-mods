package io.github.pirut.chunks3;

import io.github.pirut.chunks3.gen.CubeExtras;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicLong;
import java.util.stream.Collectors;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Registry;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.material.Fluids;
import net.minecraft.world.ticks.SavedTick;
import net.minecraft.world.ticks.TickPriority;

/** Saved tick validation and per-world certification counts. */
final class SavedCubeTicks {
    private final Map<String, AtomicLong> drops = new ConcurrentHashMap<>();

    Map<String, Long> counts() {
        return drops.entrySet().stream().collect(Collectors.toUnmodifiableMap(Map.Entry::getKey, e -> e.getValue().get()));
    }

    CubeExtras read(long key, CompoundTag cube) { return read(key, cube, true); }

    void validate(long key, CompoundTag cube) { read(key, cube, false); }

    private CubeExtras read(long key, CompoundTag cube, boolean countDrops) {
        if (cube.contains("extras") && !(cube.get("extras") instanceof CompoundTag))
            throw new IllegalArgumentException("Invalid extras container");
        CompoundTag nested = cube.getCompound("extras");
        if (nested.contains("post_process") && !nested.contains("post_process", Tag.TAG_INT_ARRAY))
            throw new IllegalArgumentException("Invalid post_process container");
        CubeExtras extras = new CubeExtras();
        for (int pos : nested.getIntArray("post_process")) extras.postProcess().add((short) pos);
        extras.blockTicks().addAll(merge(key, "block_ticks", cube, nested, BuiltInRegistries.BLOCK, countDrops));
        extras.fluidTicks().addAll(merge(key, "fluid_ticks", cube, nested, BuiltInRegistries.FLUID, countDrops));
        return extras.isEmpty() ? null : extras;
    }

    private <T> List<SavedTick<T>> merge(long key, String lane, CompoundTag cube, CompoundTag nested, Registry<T> registry, boolean countDrops) {
        var legacy = entries(key, lane, cube, registry, true, countDrops);
        var nativeTicks = entries(key, lane, nested, registry, false, countDrops);
        if (legacy.isEmpty()) return nativeTicks;
        if (!nativeTicks.isEmpty() && !legacy.equals(nativeTicks)) throw new IllegalArgumentException("Conflicting " + lane);
        return legacy;
    }

    private <T> List<SavedTick<T>> entries(long key, String lane, CompoundTag parent, Registry<T> registry, boolean legacy, boolean countDrops) {
        if (!parent.contains(lane)) return List.of();
        if (!(parent.get(lane) instanceof ListTag list)) throw new IllegalArgumentException("Invalid " + lane + " container");
        List<SavedTick<T>> valid = new ArrayList<>();
        String idField = legacy ? "id" : "i", delay = legacy ? "delay" : "t", priority = legacy ? "priority" : "p";
        for (int i = 0; i < list.size(); i++) {
            String reason = "non-compound entry", id = "";
            if (list.get(i) instanceof CompoundTag entry) {
                id = entry.getString(idField);
                if (!entry.contains(idField, Tag.TAG_STRING) || !entry.contains("x", Tag.TAG_INT)
                        || !entry.contains("y", Tag.TAG_INT) || !entry.contains("z", Tag.TAG_INT)
                        || !entry.contains(delay, Tag.TAG_INT) || !entry.contains(priority, Tag.TAG_INT)) {
                    reason = "missing or wrong-typed field";
                } else {
                    ResourceLocation name = ResourceLocation.tryParse(id);
                    T type = name == null ? null : registry.getOptional(name).orElse(null);
                    BlockPos pos = new BlockPos(entry.getInt("x"), entry.getInt("y"), entry.getInt("z"));
                    if (name == null) reason = "invalid registry ID";
                    else if (type == null || type == Fluids.EMPTY) reason = "unknown or empty type";
                    else if ((pos.getX() >> 4) != CubeKey.x(key) || (pos.getY() >> 4) != CubeKey.y(key)
                            || (pos.getZ() >> 4) != CubeKey.z(key) || pos.getY() < CubeWorld.MIN_Y || pos.getY() > CubeWorld.MAX_Y)
                        reason = "outside owning cube";
                    else if (TickPriority.byValue(entry.getInt(priority)).getValue() != entry.getInt(priority))
                        reason = "invalid priority";
                    else {
                        int ticks = entry.getInt(delay);
                        valid.add(new SavedTick<>(type, pos, Math.max(0, ticks), TickPriority.byValue(entry.getInt(priority))));
                        continue;
                    }
                }
            }
            if (!countDrops) continue;
            long count = drops.computeIfAbsent(reason, ignored -> new AtomicLong()).incrementAndGet();
            if ((count & (count - 1)) == 0) Cubic.LOGGER.warn("Cube {} {} {}[{}] ID '{}': {} ({} drops for this reason)",
                    CubeKey.toString(key), legacy ? "legacy" : "native", lane, i, id, reason, count);
        }
        return valid;
    }
}

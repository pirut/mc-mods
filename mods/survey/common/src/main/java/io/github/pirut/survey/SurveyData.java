package io.github.pirut.survey;

import io.github.pirut.lib.Stores;
import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.StringTag;
import net.minecraft.nbt.Tag;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.level.saveddata.SavedData;

import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * What this world remembers: where each point was placed (once per world, shared by every player), and which points
 * each player has logged (per player, so everyone on a server gets their own find and code).
 */
public final class SurveyData extends SavedData {
    /** Points placed in this world: id to dimension and position. */
    private final Map<String, Placed> placed = new HashMap<>();
    private final Map<UUID, Set<String>> finds = new HashMap<>();
    /** Sites being built: id to where, and how many of its steps are done. */
    private final Map<String, Building> building = new HashMap<>();

    public record Building(String dimension, BlockPos base, int stepsDone) {
    }

    public Building building(String id) {
        return building.get(id);
    }

    public void build(String id, Building b) {
        if (b == null) building.remove(id);
        else building.put(id, b);
        setDirty();
    }

    public record Placed(String dimension, BlockPos pos) {
    }

    public static SurveyData of(MinecraftServer server) {
        return Stores.get(server, Survey.MOD_ID, SurveyData::new, SurveyData::load);
    }

    public Placed placed(String id) {
        return placed.get(id);
    }

    public void place(String id, String dimension, BlockPos pos) {
        placed.put(id, new Placed(dimension, pos));
        setDirty();
    }

    /** Forgets that a point was placed (operators, for testing). Blocks already in the world stay. */
    public boolean unplace(String id) {
        boolean had = placed.remove(id) != null | building.remove(id) != null;
        if (had) setDirty();
        return had;
    }

    public Set<String> finds(UUID player) {
        return Collections.unmodifiableSet(finds.getOrDefault(player, Set.of()));
    }

    /** Records a find, and says whether it is new. */
    public boolean find(UUID player, String id) {
        boolean added = finds.computeIfAbsent(player, k -> new LinkedHashSet<>()).add(id);
        if (added) setDirty();
        return added;
    }

    public boolean forget(UUID player, String id) {
        Set<String> s = finds.get(player);
        boolean removed = s != null && s.remove(id);
        if (removed) setDirty();
        return removed;
    }

    @Override
    public CompoundTag save(CompoundTag tag, HolderLookup.Provider registries) {
        CompoundTag p = new CompoundTag();
        placed.forEach((id, at) -> {
            CompoundTag t = new CompoundTag();
            t.putString("dim", at.dimension());
            t.putLong("pos", at.pos().asLong());
            p.put(id, t);
        });
        tag.put("placed", p);
        CompoundTag f = new CompoundTag();
        finds.forEach((uuid, ids) -> {
            ListTag list = new ListTag();
            ids.forEach(id -> list.add(StringTag.valueOf(id)));
            f.put(uuid.toString(), list);
        });
        tag.put("finds", f);
        CompoundTag b = new CompoundTag();
        building.forEach((id, at) -> {
            CompoundTag t = new CompoundTag();
            t.putString("dim", at.dimension());
            t.putLong("pos", at.base().asLong());
            t.putInt("done", at.stepsDone());
            b.put(id, t);
        });
        tag.put("building", b);
        return tag;
    }

    private static SurveyData load(CompoundTag tag, HolderLookup.Provider registries) {
        SurveyData d = new SurveyData();
        CompoundTag p = tag.getCompound("placed");
        for (String id : p.getAllKeys()) {
            CompoundTag t = p.getCompound(id);
            d.placed.put(id, new Placed(t.getString("dim"), BlockPos.of(t.getLong("pos"))));
        }
        CompoundTag b = tag.getCompound("building");
        for (String id : b.getAllKeys()) {
            CompoundTag t = b.getCompound(id);
            d.building.put(id, new Building(t.getString("dim"), BlockPos.of(t.getLong("pos")), t.getInt("done")));
        }
        CompoundTag f = tag.getCompound("finds");
        for (String key : f.getAllKeys()) {
            try {
                UUID uuid = UUID.fromString(key);
                Set<String> ids = new LinkedHashSet<>();
                for (Tag t : f.getList(key, Tag.TAG_STRING)) ids.add(t.getAsString());
                d.finds.put(uuid, ids);
            } catch (IllegalArgumentException ignored) {
                // Not a UUID: skip it.
            }
        }
        return d;
    }
}

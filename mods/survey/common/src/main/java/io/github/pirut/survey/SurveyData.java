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

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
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
    /** Sites being built: id to where, how many of its steps are done, and the parts left for later. */
    private final Map<String, Building> building = new HashMap<>();

    /**
     * A site in progress. {@code stepsDone} counts the steps laid wherever the world was loaded. {@code debts} holds,
     * for each 16-block cube that was not loaded (or was waiting on an earlier step), the steps still to lay there, in
     * order. The site counts as placed once every step is through; its debts are paid as players bring those cubes in.
     */
    public record Building(String dimension, BlockPos base, int stepsDone, Map<Long, List<Integer>> debts) {
        public Building(String dimension, BlockPos base, int stepsDone) {
            this(dimension, base, stepsDone, new LinkedHashMap<>());
        }
    }

    /** Marks this world's data as changed after a building's debts were changed in place. */
    public void touched() {
        setDirty();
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
            putPos(t, at.pos());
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
            putPos(t, at.base());
            t.putInt("done", at.stepsDone());
            ListTag debts = new ListTag();
            at.debts().forEach((cell, steps) -> {
                CompoundTag dt = new CompoundTag();
                dt.putLong("cube", cell);
                dt.putIntArray("steps", steps.stream().mapToInt(Integer::intValue).toArray());
                debts.add(dt);
            });
            t.put("debts", debts);
            b.put(id, t);
        });
        tag.put("building", b);
        return tag;
    }

    /**
     * Saves a position as three ints. {@link BlockPos#asLong} keeps only 12 bits of Y (-2048 to 2047), and Earth
     * worlds go far past that (the highest ground is near Y 8900), so a packed long came back thousands of blocks off.
     */
    static void putPos(CompoundTag t, BlockPos pos) {
        t.putIntArray("xyz", new int[]{pos.getX(), pos.getY(), pos.getZ()});
    }

    /** Reads {@link #putPos}; falls back to the packed long older saves wrote. */
    static BlockPos getPos(CompoundTag t) {
        int[] xyz = t.getIntArray("xyz");
        if (xyz.length == 3) return new BlockPos(xyz[0], xyz[1], xyz[2]);
        return BlockPos.of(t.getLong("pos"));
    }

    private static SurveyData load(CompoundTag tag, HolderLookup.Provider registries) {
        SurveyData d = new SurveyData();
        CompoundTag p = tag.getCompound("placed");
        for (String id : p.getAllKeys()) {
            CompoundTag t = p.getCompound(id);
            d.placed.put(id, new Placed(t.getString("dim"), getPos(t)));
        }
        CompoundTag b = tag.getCompound("building");
        for (String id : b.getAllKeys()) {
            CompoundTag t = b.getCompound(id);
            Map<Long, List<Integer>> debts = new LinkedHashMap<>();
            for (Tag e : t.getList("debts", Tag.TAG_COMPOUND)) {
                CompoundTag dt = (CompoundTag) e;
                List<Integer> steps = new ArrayList<>();
                for (int k : dt.getIntArray("steps")) steps.add(k);
                if (!steps.isEmpty()) debts.put(dt.getLong("cube"), steps);
            }
            d.building.put(id, new Building(t.getString("dim"), getPos(t), t.getInt("done"), debts));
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

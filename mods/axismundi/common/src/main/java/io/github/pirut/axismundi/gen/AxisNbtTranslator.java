package io.github.pirut.axismundi.gen;

import io.github.pirut.axismundi.AxisBands;
import io.github.pirut.axismundi.AxisWorlds;
import javax.annotation.Nullable;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.DoubleTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.Level;
import net.minecraft.world.ticks.SavedTick;

/**
 * Typed vertical (+dy) position and source-dimension {@code GlobalPos} translation for extracted
 * source-layer payloads (S2 / S4 / N6).
 *
 * <p>Every method operates on a fresh copy and never mutates the caller's input tag.
 */
public final class AxisNbtTranslator {
    private static final String AXIS_WORLD_ID = AxisWorlds.WORLD.location().toString();

    private AxisNbtTranslator() {}

    /**
     * Copies and translates a block entity tag vertically by {@code dy}, and translates any
     * source-local {@code GlobalPos} values to {@code axismundi:world}.
     * Handles {@code DUMMY} tags as well as typed inner coordinates ({@code exit_portal},
     * {@code flower_pos}, and {@code SpawnData} / {@code SpawnPotentials} entity positions).
     */
    public static CompoundTag translateBlockEntity(CompoundTag source, int dy) {
        CompoundTag copy = source.copy();
        if (dy != 0) {
            if (copy.contains("y", Tag.TAG_ANY_NUMERIC)) {
                copy.putInt("y", copy.getInt("y") + dy);
            }
            shiftIntArrayBlockPos(copy, "exit_portal", dy);
            shiftIntArrayBlockPos(copy, "flower_pos", dy);
        }

        // Mob spawner / trial spawner SpawnData & SpawnPotentials
        if (copy.contains("SpawnData", Tag.TAG_COMPOUND)) {
            translateSpawnDataEntry(copy.getCompound("SpawnData"), dy);
        }
        if (copy.contains("SpawnPotentials", Tag.TAG_LIST)) {
            ListTag potentials = copy.getList("SpawnPotentials", Tag.TAG_COMPOUND);
            for (int i = 0; i < potentials.size(); i++) {
                CompoundTag entry = potentials.getCompound(i);
                if (entry.contains("data", Tag.TAG_COMPOUND)) {
                    translateSpawnDataEntry(entry.getCompound("data"), dy);
                }
            }
        }
        // Trial spawner spawn_data / normal_config / ominous_config
        if (copy.contains("spawn_data", Tag.TAG_COMPOUND)) {
            translateSpawnDataEntry(copy.getCompound("spawn_data"), dy);
        }
        translateGlobalPosRecursive(copy);
        return copy;
    }

    private static void translateSpawnDataEntry(CompoundTag spawnData, int dy) {
        if (spawnData.contains("entity", Tag.TAG_COMPOUND)) {
            CompoundTag entity = spawnData.getCompound("entity");
            if (dy != 0 && entity.contains("Pos", Tag.TAG_LIST)) {
                translateEntityPositionsInPlace(entity, dy);
            }
        }
    }

    /**
     * Copies and recursively translates an entity tag (including {@code Passengers} and source-local
     * {@code GlobalPos} values such as {@code Brain.memories.*.value}) vertically by {@code dy}.
     */
    public static CompoundTag translateEntity(CompoundTag source, int dy) {
        CompoundTag copy = source.copy();
        if (dy != 0) {
            translateEntityPositionsInPlace(copy, dy);
        }
        // S2: Always rewrite source-local GlobalPos values (even when dy == 0 for Overworld) and shift Y once.
        translateGlobalPosRecursive(copy);
        return copy;
    }

    private static void translateEntityPositionsInPlace(CompoundTag tag, int dy) {
        // Core Pos [x, y, z]
        if (tag.contains("Pos", Tag.TAG_LIST)) {
            ListTag pos = tag.getList("Pos", Tag.TAG_DOUBLE);
            if (pos.size() >= 2) {
                pos.set(1, DoubleTag.valueOf(pos.getDouble(1) + dy));
            }
        }

        // BlockAttachedEntity (ItemFrame, GlowItemFrame, Painting, LeashFenceKnotEntity)
        if (tag.contains("TileY", Tag.TAG_ANY_NUMERIC)) {
            tag.putInt("TileY", tag.getInt("TileY") + dy);
        }

        // Leashable: 1.21.1 writes either CompoundTag {UUID} or IntArrayTag [x, y, z]
        shiftIntArrayBlockPos(tag, "leash", dy);

        // EndCrystal beam_target
        shiftIntArrayBlockPos(tag, "beam_target", dy);

        // Bee hive_pos & flower_pos
        shiftIntArrayBlockPos(tag, "hive_pos", dy);
        shiftIntArrayBlockPos(tag, "flower_pos", dy);

        // PatrollingMonster patrol_target
        shiftIntArrayBlockPos(tag, "patrol_target", dy);

        // Vex BoundY
        if (tag.contains("BoundY", Tag.TAG_ANY_NUMERIC)) {
            tag.putInt("BoundY", tag.getInt("BoundY") + dy);
        }

        // LivingEntity SleepingY
        if (tag.contains("SleepingY", Tag.TAG_ANY_NUMERIC)) {
            tag.putInt("SleepingY", tag.getInt("SleepingY") + dy);
        }

        // Recursively translate passengers
        if (tag.contains("Passengers", Tag.TAG_LIST)) {
            ListTag passengers = tag.getList("Passengers", Tag.TAG_COMPOUND);
            for (int i = 0; i < passengers.size(); i++) {
                translateEntityPositionsInPlace(passengers.getCompound(i), dy);
            }
        }
    }

    /**
     * Translates any vanilla source-dimension {@code GlobalPos} compound ({@code {dimension, pos: [I; x, y, z]}})
     * to {@code axismundi:world} and shifts its Y once by the corresponding band offset.
     * Already-translated ({@code axismundi:world}) and custom-dimension {@code GlobalPos} entries are untouched.
     */
    private static void translateGlobalPosRecursive(Tag tag) {
        if (tag instanceof CompoundTag compound) {
            if (compound.contains("dimension", Tag.TAG_STRING) && compound.contains("pos", Tag.TAG_INT_ARRAY)) {
                int[] arr = compound.getIntArray("pos");
                if (arr.length == 3) {
                    Integer offset = sourceDimensionOffset(compound.getString("dimension"));
                    if (offset != null) {
                        compound.putString("dimension", AXIS_WORLD_ID);
                        compound.putIntArray("pos", new int[]{arr[0], arr[1] + offset, arr[2]});
                    }
                }
            }
            for (String key : compound.getAllKeys()) {
                Tag child = compound.get(key);
                if (child instanceof CompoundTag || child instanceof ListTag) {
                    translateGlobalPosRecursive(child);
                }
            }
        } else if (tag instanceof ListTag list) {
            byte elemType = list.getElementType();
            if (elemType == Tag.TAG_COMPOUND || elemType == Tag.TAG_LIST) {
                for (int i = 0; i < list.size(); i++) {
                    translateGlobalPosRecursive(list.get(i));
                }
            }
        }
    }

    @Nullable
    private static Integer sourceDimensionOffset(String dimensionId) {
        ResourceLocation loc = ResourceLocation.tryParse(dimensionId);
        if (loc == null) return null;
        if (Level.NETHER.location().equals(loc)) return AxisBands.NETHER_OFFSET;
        if (Level.OVERWORLD.location().equals(loc)) return AxisBands.OVERWORLD_OFFSET;
        if (Level.END.location().equals(loc)) return AxisBands.END_OFFSET;
        return null;
    }

    /** Returns the native block Y of an entity tag (from {@code Pos[1]} or {@code TileY}), or {@code Integer.MIN_VALUE} if absent. */
    public static int entityNativeY(CompoundTag tag) {
        if (tag.contains("Pos", Tag.TAG_LIST)) {
            ListTag pos = tag.getList("Pos", Tag.TAG_DOUBLE);
            if (pos.size() >= 2) {
                return (int) Math.floor(pos.getDouble(1));
            }
        }
        if (tag.contains("TileY", Tag.TAG_ANY_NUMERIC)) {
            return tag.getInt("TileY");
        }
        return Integer.MIN_VALUE;
    }

    /** Returns the native block Y of a block entity tag, or {@code Integer.MIN_VALUE} if absent. */
    public static int blockEntityNativeY(CompoundTag tag) {
        return tag.contains("y", Tag.TAG_ANY_NUMERIC) ? tag.getInt("y") : Integer.MIN_VALUE;
    }

    public static <T> SavedTick<T> translateTick(SavedTick<T> tick, int dy) {
        if (dy == 0) return tick;
        BlockPos shifted = tick.pos().above(dy);
        return new SavedTick<>(tick.type(), shifted, tick.delay(), tick.priority());
    }

    private static void shiftIntArrayBlockPos(CompoundTag tag, String key, int dy) {
        if (tag.contains(key, Tag.TAG_INT_ARRAY)) {
            int[] arr = tag.getIntArray(key);
            if (arr.length == 3) {
                tag.putIntArray(key, new int[]{arr[0], arr[1] + dy, arr[2]});
            }
        }
    }
}

package io.github.pirut.clamorworks.world;

import io.github.pirut.clamorworks.core.Spots;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;

/**
 * Block positions as one number, and in tags: in place of {@link BlockPos#asLong()} and {@link BlockPos#of}, which mix up heights that are 4096
 * blocks apart. The same numbers as the game's wherever those will do. See {@link Spots}; whole arrays go through {@link Spots#out} and {@link Spots#in}.
 */
public final class Spot {
    /** For a map or a set. Not to be saved or sent as it is. */
    public static long key(BlockPos pos) {
        return Spots.key(pos.getX(), pos.getY(), pos.getZ());
    }

    public static BlockPos of(long key) {
        return new BlockPos(Spots.x(key), Spots.y(key), Spots.z(key));
    }

    /** Writes a position into a tag, to be saved or sent. */
    public static void put(CompoundTag tag, String name, BlockPos pos) {
        long key = key(pos);
        if (Spots.tall(key)) tag.putLongArray(name, Spots.out(new long[] {key}));
        else tag.putLong(name, key);
    }

    /** What {@link #put} wrote; 0, 0, 0 if there is nothing. */
    public static BlockPos get(CompoundTag tag, String name) {
        if (!tag.contains(name, Tag.TAG_LONG_ARRAY)) return BlockPos.of(tag.getLong(name));
        long[] keys = Spots.in(tag.getLongArray(name));
        return keys.length == 1 ? of(keys[0]) : BlockPos.ZERO;
    }

    private Spot() {}
}

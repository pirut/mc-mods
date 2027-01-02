package io.github.pirut.clamorworks.world;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.Mirror;
import net.minecraft.world.level.block.Rotation;

/**
 * A block entity whose settings go along when a player copies it with a Plan: its recipe, filter, route, name, condition. A block
 * without this is copied as its block state alone, which already covers facing, slab halves, repeater delays and the like.
 *
 * <p>Settings are what a player chose, never what is inside or happening: no items, fluids, fuel, power, progress or owners. They are
 * kept in saved worlds and in plans that players pass around as text, so {@link #pasteSettings} must take any tag at all: check every
 * value, skip what is missing or makes no sense, and never let it make items or grant anything.
 *
 * <p>Also used when a block is upgraded to another tier and when the builders put back one that was destroyed. Server thread only.
 */
public interface Builder {
    /** Writes the settings, each under a short key. Leave out what is at its default: an empty tag isn't kept. */
    void copySettings(CompoundTag out);

    /**
     * Sets them, on a block that was just placed or is there already. Keys that aren't there mean the default.
     *
     * <p>The plan may have been mirrored (across its north-south or east-west axis) and then turned since. That matters only to settings
     * with a side or a place in them: save places as steps from the block itself, and put them through {@link #turn}. The block state has
     * been turned already.
     */
    void pasteSettings(CompoundTag in, Mirror mirror, Rotation rotation);

    /** A step from the block ({@code dx, dz}), mirrored and then turned like the plan it came in. Returns the new {dx, dz}. */
    static int[] turn(int dx, int dz, Mirror mirror, Rotation rotation) {
        int x = mirror == Mirror.FRONT_BACK ? -dx : dx, z = mirror == Mirror.LEFT_RIGHT ? -dz : dz;
        return switch (rotation) {
            case NONE -> new int[] {x, z};
            case CLOCKWISE_90 -> new int[] {-z, x};
            case CLOCKWISE_180 -> new int[] {-x, -z};
            case COUNTERCLOCKWISE_90 -> new int[] {z, -x};
        };
    }

    // ------------------------------------------------------------------ settings kept elsewhere

    /** Settings a system keeps for blocks that aren't its own, vanilla ones too: a condition on a door, say. Add one with {@link #extra}. */
    interface Extra {
        /** As {@link #copySettings}, for the block at this place, whatever it is. */
        void copy(ServerLevel level, BlockPos pos, CompoundTag out);

        /** As {@link #pasteSettings}. Only called with what {@link #copy} once wrote, or what somebody made up instead. */
        void paste(ServerLevel level, BlockPos pos, CompoundTag in, Mirror mirror, Rotation rotation);
    }

    /** By name. Read only. */
    Map<String, Extra> EXTRAS = new ConcurrentHashMap<>();

    /** While the mod starts up. {@code name} is where the settings are kept in the saved tag. */
    static void extra(String name, Extra e) {
        EXTRAS.put(name, e);
    }
}

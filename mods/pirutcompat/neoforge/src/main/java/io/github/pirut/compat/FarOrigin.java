package io.github.pirut.compat;

import net.minecraft.client.Minecraft;
import net.minecraft.world.entity.player.Player;

/**
 * Client-side rebasing origin for code that squeezes a world coordinate into a 32-bit float.
 *
 * <p>A float holds 24 bits of mantissa. At 11.7 million blocks its step is a whole block (1.0), at 4 million it
 * is a half block, so an animation that reads {@code pos_x} or {@code pos_z} sees the position in steps. Rebasing
 * subtracts a multiple of {@link #STEP} taken from the local player's position before the cast, so the values the
 * animation sees stay small and fine. The same origin is used for every entity and for the player, so differences
 * between them (the Fresh Animations eyes follow the player) are exact.
 *
 * <p>Within {@link #THRESHOLD} blocks of the world origin the origin stays 0, which leaves ordinary worlds and the
 * Earth world's start areas unchanged. The origin moves only when the player has crossed a {@link #STEP}-block line,
 * which is a one-frame phase change for a swimming fish, not a visible jump.
 */
public final class FarOrigin {
    /** Power of two, so the rebased double values are exact. */
    public static final double STEP = 1024.0;
    /** Below this distance from the origin the float step is 0.125 or finer and nothing is rebased. */
    public static final double THRESHOLD = 1_048_576.0;

    private FarOrigin() {}

    public static double axis(double playerCoordinate) {
        return Math.abs(playerCoordinate) < THRESHOLD ? 0.0 : Math.floor(playerCoordinate / STEP) * STEP;
    }

    public static double x() {
        Player player = Minecraft.getInstance().player;
        return player == null ? 0.0 : axis(player.getX());
    }

    public static double z() {
        Player player = Minecraft.getInstance().player;
        return player == null ? 0.0 : axis(player.getZ());
    }
}

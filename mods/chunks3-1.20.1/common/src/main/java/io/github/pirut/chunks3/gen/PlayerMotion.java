package io.github.pirut.chunks3.gen;

import java.util.UUID;

/**
 * Where a player is and where they are heading, for {@link CubeGenerator#prepareAround}: what the generator may fetch
 * ahead of them.
 *
 * @param player the player's id
 * @param cubeX the cube the player's feet are in (block coordinate {@code >> 4})
 * @param x the player's block position (for a rider, the vehicle's)
 * @param velocityX blocks per tick, measured from where the player was at the last call (zero on the first call)
 * @param lookX the unit vector the player looks along
 * @param horizontalRadius cubes across round the player that are made, as the view distance sets it
 * @param verticalRadius cubes up and down round the player that are made
 */
public record PlayerMotion(UUID player, int cubeX, int cubeY, int cubeZ, double x, double y, double z,
                           double velocityX, double velocityY, double velocityZ, double lookX, double lookY, double lookZ,
                           int horizontalRadius, int verticalRadius) {
    /** Blocks per tick, in any direction. */
    public double speed() { return Math.sqrt(velocityX * velocityX + velocityY * velocityY + velocityZ * velocityZ); }

    /** The cube the player will be in after {@code ticks} more ticks at this velocity, as {x, y, z}. */
    public int[] cubeAhead(int ticks) {
        return new int[]{(int) Math.floor(x + velocityX * ticks) >> 4, (int) Math.floor(y + velocityY * ticks) >> 4, (int) Math.floor(z + velocityZ * ticks) >> 4};
    }
}

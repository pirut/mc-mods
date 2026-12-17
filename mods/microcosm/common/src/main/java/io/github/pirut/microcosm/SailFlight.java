package io.github.pirut.microcosm;

import io.github.pirut.chunks3.CubeWorld;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

/** Velocities are in real blocks per tick in the mapped slot. Vanilla applies gravity and drag after moving. */
final class SailFlight {
    private static final double EPS = 1.0E-6;
    private static final double SPEED = 0.39, SINK = 0.16, TURN = 0.30;

    private SailFlight() {}

    static double lift(int rank) {
        return switch (rank) {
            case 0 -> 0.78;
            case 1 -> 1.07;
            default -> 1.34;
        };
    }

    static Vec3 steer(Vec3 motion, float yaw) {
        // Yaw stays defined even when looking straight up. Leave room for vanilla's movement input.
        double angle = Math.toRadians(yaw);
        double x = motion.x * (1 - TURN) - Math.sin(angle) * SPEED * TURN;
        double z = motion.z * (1 - TURN) + Math.cos(angle) * SPEED * TURN;
        double scale = SPEED / Math.max(SPEED, Math.hypot(x, z));
        return new Vec3(x * scale, Math.max(motion.y, -SINK), z * scale);
    }

    static boolean mapped(Slots slots, int x, int y, int z) {
        return CubeWorld.inRange(y) && DiscoveryTrail.slotAt(slots, x, y, z) != null;
    }

    /** Check the shape below the feet independently of the ground flag in the movement packet. */
    static boolean supported(BlockGetter level, Vec3 feet) {
        BlockPos pos = BlockPos.containing(feet.x, feet.y - EPS, feet.z);
        if (!CubeWorld.inRange(pos.getY())) return false;
        BlockState state = level.getBlockState(pos);
        if (unsafe(state)) return false;
        if (supports(level, pos, state, feet)) return true;

        // A fence or wall can reach half a block into the space above its origin.
        BlockPos below = pos.below();
        if (!CubeWorld.inRange(below.getY())) return false;
        BlockState base = level.getBlockState(below);
        return !unsafe(base) && supports(level, below, base, feet);
    }

    private static boolean supports(BlockGetter level, BlockPos pos, BlockState state, Vec3 feet) {
        double x = feet.x - pos.getX(), z = feet.z - pos.getZ();
        for (AABB part : state.getCollisionShape(level, pos).toAabbs()) {
            if (x >= part.minX && x < part.maxX && z >= part.minZ && z < part.maxZ
                    && Math.abs(pos.getY() + part.maxY - feet.y) < EPS) return true;
        }
        return false;
    }

    static boolean unsafe(BlockState state) {
        return !state.getFluidState().isEmpty() || state.is(Blocks.POWDER_SNOW) || state.is(Blocks.FIRE)
                || state.is(Blocks.SOUL_FIRE) || state.is(Blocks.CACTUS) || state.is(Blocks.MAGMA_BLOCK)
                || state.is(Blocks.CAMPFIRE) || state.is(Blocks.SOUL_CAMPFIRE) || state.is(Blocks.SWEET_BERRY_BUSH)
                || state.is(Blocks.WITHER_ROSE) || state.is(Blocks.COBWEB);
    }
}

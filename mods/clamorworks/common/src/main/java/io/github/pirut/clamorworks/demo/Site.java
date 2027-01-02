package io.github.pirut.clamorworks.demo;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.phys.Vec3;

/** Where a part of the demo stands. It has its own axes: x to the right of the way the player looked, z away from them, y up from the floor. */
public record Site(ServerLevel level, BlockPos origin, Direction ahead) {
    public BlockPos at(int x, int y, int z) {
        return origin.relative(ahead, z).relative(ahead.getClockWise(), x).above(y);
    }

    /** The same for any point; whole numbers are the middle of a block's floor. */
    public Vec3 point(double x, double y, double z) {
        Direction right = ahead.getClockWise();
        return Vec3.atBottomCenterOf(origin).add(right.getStepX() * x + ahead.getStepX() * z, y, right.getStepZ() * x + ahead.getStepZ() * z);
    }

    /** From the demo's own directions (north is ahead) to the world's. */
    public Direction turn(Direction own) {
        return own.getAxis().isVertical() ? own : Direction.from2DDataValue(own.get2DDataValue() + ahead.get2DDataValue() + 2);
    }

    /** The same turn for a block state made as if ahead were north. */
    public Rotation rotation() {
        return switch (ahead) {
            case EAST -> Rotation.CLOCKWISE_90;
            case SOUTH -> Rotation.CLOCKWISE_180;
            case WEST -> Rotation.COUNTERCLOCKWISE_90;
            default -> Rotation.NONE;
        };
    }

    /** A step in the demo's axes as one in the world's. */
    public BlockPos step(int x, int y, int z) {
        return at(x, y, z).subtract(origin);
    }

    /** Another place on the same axes. */
    public Site shifted(int x, int z) {
        return new Site(level, at(x, 0, z), ahead);
    }
}

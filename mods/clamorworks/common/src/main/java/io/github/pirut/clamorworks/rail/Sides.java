package io.github.pirut.clamorworks.rail;

import io.github.pirut.clamorworks.core.rail.RailGraph;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.block.BaseRailBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.RailShape;

/** Between the game's directions and rail shapes and the plain numbers of {@link RailGraph}. */
final class Sides {
    private static final RailShape[] SHAPES = RailShape.values();

    /** 0 north, 1 east, 2 south, 3 west. */
    static int side(Direction d) {
        return d.get2DDataValue() + 2 & 3;
    }

    static Direction direction(int side) {
        return Direction.from2DDataValue(side + 2 & 3);
    }

    /** The shape of a rail by {@link RailGraph}'s number, which is the game's own order; -1 if this is no rail. */
    static int shape(BlockState state) {
        return state.getBlock() instanceof BaseRailBlock rail ? state.getValue(rail.getShapeProperty()).ordinal() : -1;
    }

    static RailShape shape(int number) {
        return SHAPES[number];
    }

    /** Plain rails can be curves. */
    static boolean bendy(BlockState state) {
        return state.getBlock() instanceof BaseRailBlock rail && !rail.isStraight();
    }

    /** Rails that trains may go fast on. */
    static boolean fast(BlockState state) {
        return state.getBlock() instanceof HighSpeedRailBlock;
    }

    /** Whether a rail with this shape runs along a direction on at least one of its ends. */
    private static boolean runs(int shape, Direction d) {
        return switch (shape) {
            case RailGraph.NS, RailGraph.UP_N, RailGraph.UP_S -> d.getAxis() == Direction.Axis.Z;
            case RailGraph.EW, RailGraph.UP_E, RailGraph.UP_W -> d.getAxis() == Direction.Axis.X;
            case RailGraph.SE -> d == Direction.SOUTH || d == Direction.EAST;
            case RailGraph.SW -> d == Direction.SOUTH || d == Direction.WEST;
            case RailGraph.NW -> d == Direction.NORTH || d == Direction.WEST;
            case RailGraph.NE -> d == Direction.NORTH || d == Direction.EAST;
            default -> false;
        };
    }

    /** Whether a post here has a rail at its left or right hand that runs the way {@code travel} says. */
    static boolean beside(BlockGetter level, BlockPos post, Direction travel) {
        for (Direction hand : new Direction[] {travel.getCounterClockWise(), travel.getClockWise()}) {
            for (int dy : new int[] {0, -1, 1}) {
                int shape = shape(level.getBlockState(post.relative(hand).offset(0, dy, 0)));
                if (shape >= 0 && (runs(shape, travel) || runs(shape, travel.getOpposite()))) return true;
            }
        }
        return false;
    }

    /**
     * Which way trains go that a new post here is for: the way the player looks if a rail runs that way beside it, else the way
     * along the rail that is nearest to it.
     */
    static Direction travel(BlockGetter level, BlockPos post, Direction look, float yaw) {
        if (beside(level, post, look)) return look;
        Direction right = look.getClockWise(), left = look.getCounterClockWise();
        // Between the two, the one the player is turned towards
        float off = net.minecraft.util.Mth.wrapDegrees(yaw - look.toYRot());
        Direction first = off >= 0 ? right : left;
        if (beside(level, post, first)) return first;
        return beside(level, post, first.getOpposite()) ? first.getOpposite() : look;
    }

    private Sides() {}
}

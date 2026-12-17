package io.github.pirut.microcosm;

import java.util.Locale;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.util.StringRepresentable;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Mirror;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.level.block.SoundType;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.properties.DirectionProperty;
import net.minecraft.world.level.block.state.properties.EnumProperty;
import net.minecraft.world.level.material.MapColor;
import net.minecraft.world.level.material.PushReaction;
import net.minecraft.world.phys.shapes.BooleanOp;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;

/** Inert garden geometry. Only the separate flower head has a harvest. */
public final class BellStalkBlock extends Block {
    public enum Part implements StringRepresentable {
        ROOT, LEAF, SHAFT, BEND, NECK;

        @Override public String getSerializedName() { return name().toLowerCase(Locale.ROOT); }
    }

    private static final EnumProperty<Part> PART = EnumProperty.create("part", Part.class);
    private static final DirectionProperty FACING = BlockStateProperties.HORIZONTAL_FACING;
    private final VoxelShape[][] shapes;

    public BellStalkBlock(boolean sun) {
        super(Properties.of().mapColor(sun ? MapColor.COLOR_GREEN : MapColor.COLOR_CYAN)
                .strength(0.2F).sound(SoundType.AZALEA).noOcclusion().noLootTable().pushReaction(PushReaction.DESTROY));
        shapes = shapes(sun);
        registerDefaultState(state(Part.ROOT, Direction.NORTH));
    }

    public BlockState state(Part part, Direction facing) {
        return defaultBlockState().setValue(PART, part).setValue(FACING, facing);
    }

    @Override
    protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
        builder.add(PART, FACING);
    }

    @Override
    protected BlockState rotate(BlockState state, Rotation rotation) {
        return state.setValue(FACING, rotation.rotate(state.getValue(FACING)));
    }

    @Override
    protected BlockState mirror(BlockState state, Mirror mirror) {
        return state.setValue(FACING, mirror.mirror(state.getValue(FACING)));
    }

    @Override
    protected VoxelShape getShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext context) {
        return shapes[state.getValue(PART).ordinal()][state.getValue(FACING).get2DDataValue()];
    }

    // Rotate once at registration. Viewed from above, north to east maps (x,z) to (16-z,x).
    static VoxelShape[][] shapes(boolean sun) {
        VoxelShape[][] result = new VoxelShape[Part.values().length][4];
        for (Part part : Part.values()) {
            VoxelShape[] turns = result[part.ordinal()];
            Direction facing = Direction.NORTH;
            turns[facing.get2DDataValue()] = north(part, sun);
            for (int i = 1; i < 4; i++) {
                Direction next = facing.getClockWise();
                turns[next.get2DDataValue()] = clockwise(turns[facing.get2DDataValue()]);
                facing = next;
            }
        }
        return result;
    }

    private static VoxelShape clockwise(VoxelShape shape) {
        VoxelShape turned = Shapes.empty();
        for (var b : shape.toAabbs()) {
            var box = Shapes.box(1 - b.maxZ, b.minY, b.minX, 1 - b.minZ, b.maxY, b.maxX);
            turned = Shapes.joinUnoptimized(turned, box, BooleanOp.OR);
        }
        return turned.optimize();
    }

    // Stepped approximations of the inclined blades and stems. The flat leaf centre is a landing,
    // and both ends of every joint have exactly the same section in the neighbouring block.
    private static VoxelShape north(Part part, boolean sun) {
        return switch (part) {
            case ROOT -> Shapes.or(
                    box(6.25, 0, 6.25, 9.75, 16, 9.75), box(5.5, 0, 5.5, 10.5, 5, 10.5),
                    box(1.5, 0, 7, 6, 2, 10.5), box(10, 0, 5.5, 14.5, 2, 8.5), box(6.5, 0, 10, 9.5, 2, 14.5),
                    box(4, 2, 6, 12, 4, 10), box(7, 2, 10, 9, 4, 12),
                    box(6.5, 5, 3, 9.5, 9, 7), box(6, 8, 0, 10, 10, 3.5),
                    box(6, 6, 9, 11, 9, 12), box(6.5, 9, 12, 10.5, 11, 14), box(7, 11, 13, 10, 14, 15.5),
                    box(4, 8, 6, 7, 10.5, 10), box(2, 10, 6, 4.5, 13, 10));
            case LEAF -> Shapes.or(
                    box(6, 8, 12, 10, 10, 16), box(5, 8.5, 11, 11, 10.5, 14), box(3, 9, 5, 13, 11, 12),
                    box(1, 9.5, 6, 3, 11, 10), box(13, 9.5, 5, 15, 11, 9),
                    box(5, 10, 2, 12, 11.5, 5), box(7, 11, 0.5, 11, 14, 3),
                    sun ? box(0.5, 10.5, 6.5, 3.5, 13, 8.5) : Shapes.empty(),
                    sun ? box(13, 10.5, 5.5, 15.5, 13, 7.5) : Shapes.empty());
            case SHAFT -> Shapes.or(
                    box(6.25, 0, 6.25, 9.75, 16, 9.75),
                    box(5, 5, 5, 11, 8.5, 8), box(5, 8, 2.5, 11, 11, 5.5), box(6.5, 10, 1, 10.5, 15, 3.5),
                    box(9, 9, 6, 12, 12, 10.5), box(12, 11.5, 6, 15, 14.5, 10.5),
                    box(4.5, 3, 7, 7, 5.5, 11), box(2.5, 5, 7, 5, 7, 11));
            case BEND -> Shapes.or(
                    box(6.25, 0, 6.25, 9.75, 4, 9.75), box(6.25, 2, 4, 9.75, 6, 8),
                    box(6.25, 4, 2, 9.75, 8, 6), box(6.25, 6.25, 0, 9.75, 9.75, 4),
                    box(4.5, 3, 8, 11.5, 6, 11), box(4.5, 5.5, 11, 11.5, 9, 13.5), box(6.5, 8, 13, 11, 14, 15.5),
                    box(4, 4.5, 4.5, 7, 7.5, 9), box(1.5, 7, 4.5, 4.5, 10, 9),
                    sun ? box(9, 4, 4.5, 11, 7, 7.5) : Shapes.empty(),
                    sun ? box(11, 6, 4.5, 13.5, 9, 7.5) : Shapes.empty());
            case NECK -> Shapes.or(
                    box(6.25, 6.25, 12, 9.75, 9.75, 16), box(6.25, 8, 10, 9.75, 12, 14),
                    box(6.25, 10, 8, 9.75, 14, 12), box(6.25, 12, 6.25, 9.75, 16, 9.75),
                    box(9, 9, 10, 12, 12, 14), box(11.5, 11.5, 10, 14, 14.5, 14),
                    box(5, 12, 5, 10, 14, 8), box(5, 13.5, 2, 10, 15, 5));
        };
    }
}

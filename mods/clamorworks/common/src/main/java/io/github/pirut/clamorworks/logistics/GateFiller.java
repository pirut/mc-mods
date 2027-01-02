package io.github.pirut.clamorworks.logistics;

import io.github.pirut.clamorworks.core.gate.GateRules;
import io.github.pirut.clamorworks.machine.FillerBlock;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Mirror;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.level.block.SoundType;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.properties.EnumProperty;
import net.minecraft.world.level.material.MapColor;
import net.minecraft.world.level.material.PushReaction;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;

/** The cells of an Echo Gate: its low platform, and the ring with nothing in the middle. Those in the opening hold the place free and let everybody through. */
public final class GateFiller extends FillerBlock {
    /** The line the ring stands along. */
    public static final EnumProperty<Direction.Axis> ACROSS = BlockStateProperties.HORIZONTAL_AXIS;
    /** Of the ring, in pixels from the middle of the gate: its outside, its inside, half its thickness, and its heights. */
    private static final double OUT = 40, IN = GateRules.HALF * 16, THICK = 5, TOP = 84, BEAM = GateRules.HIGH * 16, FLOOR = GateRules.FLOOR * 16;
    private static final VoxelShape[] SHAPES = new VoxelShape[5 * 6 * 5 * 2];

    static {
        for (int i = 0; i < SHAPES.length; i++) SHAPES[i] = make(i / 60 - 2, i / 10 % 6, i / 2 % 5 - 2, i % 2 == 0);
    }

    public GateFiller() {
        // Solid also where nothing is: or a bucket, or lava that runs by, would wash the whole gate away through its opening
        super(BlockBehaviour.Properties.of().mapColor(MapColor.COLOR_BLACK).strength(5, 30).sound(SoundType.POLISHED_DEEPSLATE).noOcclusion().noLootTable().forceSolidOn()
                .pushReaction(PushReaction.BLOCK).isValidSpawn((s, l, p, t) -> false).isRedstoneConductor((s, l, p) -> false).isSuffocating((s, l, p) -> false)
                .isViewBlocking((s, l, p) -> false));
        registerDefaultState(defaultBlockState().setValue(ACROSS, Direction.Axis.X));
    }

    @Override
    protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
        super.createBlockStateDefinition(builder);
        builder.add(ACROSS);
    }

    /** The platform, and the ring over its middle line. All else stays what it is: air, as a rule. */
    static void fill(Level level, BlockPos gate, Direction front) {
        if (level.isClientSide) return;
        Direction.Axis across = front.getClockWise().getAxis();
        for (int y = 0; y < GateBlock.HEIGHT; y++) {
            for (int a = -GateBlock.RADIUS; a <= GateBlock.RADIUS; a++) {
                for (int b = -GateBlock.RADIUS; b <= GateBlock.RADIUS; b++) {
                    if (y == 0 && a == 0 && b == 0 || y > 0 && b != 0) continue;
                    int x = across == Direction.Axis.X ? a : b, z = across == Direction.Axis.X ? b : a;
                    BlockState s = LogisticsContent.GATE_FILLER.get().defaultBlockState().setValue(DX, x + 2).setValue(DY, y).setValue(DZ, z + 2).setValue(ACROSS, across);
                    BlockPos at = gate.offset(x, y, z);
                    // A gate that is turned may find something of the player's in its way: that falls off
                    if (!level.getBlockState(at).canBeReplaced()) level.destroyBlock(at, true);
                    level.setBlock(at, s, Block.UPDATE_ALL);
                }
            }
        }
    }

    private static VoxelShape make(int dx, int dy, int dz, boolean alongX) {
        VoxelShape out = dy == 0 ? Block.box(0, 0, 0, 16, FLOOR, 16) : Shapes.empty();
        if ((alongX ? dz : dx) != 0) return out;
        int a = alongX ? dx : dz;
        // The two uprights and the beam, as far as they reach into this cell
        for (double[] p : new double[][] {{-OUT, -IN, FLOOR, TOP}, {IN, OUT, FLOOR, TOP}, {-IN, IN, BEAM, TOP}}) {
            double from = Math.max(0, p[0] + 8 - 16 * a), to = Math.min(16, p[1] + 8 - 16 * a), low = Math.max(0, p[2] - 16 * dy), high = Math.min(16, p[3] - 16 * dy);
            if (from >= to || low >= high) continue;
            out = Shapes.or(out, alongX ? Block.box(from, low, 8 - THICK, to, high, 8 + THICK) : Block.box(8 - THICK, low, from, 8 + THICK, high, to));
        }
        return out;
    }

    @Override
    public VoxelShape getShape(BlockState s, BlockGetter level, BlockPos pos, CollisionContext context) {
        return SHAPES[((s.getValue(DX) * 6 + s.getValue(DY)) * 5 + s.getValue(DZ)) * 2 + (s.getValue(ACROSS) == Direction.Axis.X ? 0 : 1)];
    }

    @Override
    public BlockState rotate(BlockState state, Rotation rotation) {
        BlockState out = super.rotate(state, rotation);
        if (rotation == Rotation.NONE || rotation == Rotation.CLOCKWISE_180) return out;
        return out.setValue(ACROSS, state.getValue(ACROSS) == Direction.Axis.X ? Direction.Axis.Z : Direction.Axis.X);
    }

    @Override
    public BlockState mirror(BlockState state, Mirror mirror) {
        return super.mirror(state, mirror);
    }
}

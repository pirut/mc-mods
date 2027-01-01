package io.github.pirut.clamorworks.machine;

import io.github.pirut.clamorworks.core.Category;
import io.github.pirut.clamorworks.core.Fluid;
import io.github.pirut.clamorworks.core.echo.Echo;
import io.github.pirut.clamorworks.skarn.SeepBlock;
import io.github.pirut.clamorworks.world.Chunks;
import io.github.pirut.clamorworks.world.Nether;
import io.github.pirut.clamorworks.world.Works;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.FluidTags;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.material.FluidState;

/**
 * The intake pump (water or a lake of lava beside it) and the seep jack (a seep under it). Both only fill their tank; the pipes empty it. Water never
 * runs short, and nor does lava where there is enough of it to call it a lake.
 */
final class PumpWork extends Work {
    private final Tank[] tanks;
    private Fluid fluid;
    /** Blocks beside the pump that lava is looked for in, to each side, and down. */
    private static final int AROUND = 4, DOWN = 2;
    private int look;
    /** Lava next to it, but too little. */
    private boolean puddle;
    /** Out of a tick, before plates and power: lava is thicker than water. */
    private double flows;
    private boolean found, ready;
    private double part;

    PumpWork(MachineBlockEntity m) {
        super(m);
        fluid = spec.category() == Category.PUMP ? Fluid.WATER : Fluid.CRUDE;
        tanks = new Tank[] {new Tank(spec.tank(), true)};
        tanks[0].use(fluid);
    }

    @Override
    void tick(ServerLevel level) {
        ready = false;
        if (--look <= 0) {
            look = 20;
            found = spec.category() == Category.PUMP ? lake(level, m.getBlockPos()) : seep(level, m.getBlockPos(), spec.radius());
        }
        if (!found) {
            m.halt(spec.category() != Category.PUMP ? Status.NO_SEEP : puddle ? Status.NO_LAKE : Status.NO_WATER, puddle ? Echo.LAKE : 0);
            return;
        }
        if (tanks[0].room() < 1) {
            m.halt(Status.FLUID_FULL, arg(fluid));
            return;
        }
        ready = true;
        double power = m.power();
        if (power <= 0) {
            m.haltForPower();
            return;
        }
        double pace = m.speed() * (1 + m.extra()) * (fluid == Fluid.LAVA ? flows / spec.speed() : 1);
        part += pace * power;
        int n = Math.min((int) part, tanks[0].room());
        part = Math.min(1, part - n);
        tanks[0].amount += n;
        Works.made(level, fluid, n);
        // A tank that only just gets emptied in time is not a pump at full pace
        m.run(power * Math.min(1, (n + 1) / pace));
    }

    /** Still water beside it, or a lake of lava: takes what there is, and says so to its pipes. */
    private boolean lake(ServerLevel level, BlockPos pos) {
        boolean lava = false;
        puddle = false;
        for (Direction d : Direction.values()) {
            if (d == Direction.UP) continue;
            FluidState f = level.getFluidState(pos.relative(d));
            if (!f.isSource()) continue;
            if (f.is(FluidTags.WATER)) {
                fill(Fluid.WATER);
                return true;
            }
            lava |= f.is(FluidTags.LAVA);
        }
        if (!lava) return false;
        int still = 0;
        for (BlockPos at : BlockPos.betweenClosed(pos.offset(-AROUND, -DOWN, -AROUND), pos.offset(AROUND, 0, AROUND))) {
            BlockState s = Chunks.state(level, at);
            if (s != null && s.getFluidState().is(FluidTags.LAVA) && s.getFluidState().isSource() && ++still >= Echo.LAKE) break;
        }
        puddle = still < Echo.LAKE;
        if (puddle) return false;
        fill(Fluid.LAVA);
        flows = Nether.at(level, pos) ? Echo.LAVA_NETHER : Echo.LAVA_ELSEWHERE;
        return true;
    }

    private void fill(Fluid f) {
        fluid = f;
        tanks[0].use(f);
    }

    /** What it pumps, for the words. */
    @Override
    int dial(int i) {
        return i == 0 ? fluid.ordinal() : 0;
    }

    @Override
    void load(CompoundTag tag) {
        Fluid f = Fluid.byId(tag.getString("pumps"));
        if (f != null && spec.category() == Category.PUMP) fill(f);
    }

    @Override
    void save(CompoundTag tag) {
        if (fluid == Fluid.LAVA) tag.putString("pumps", fluid.id());
    }

    private static boolean seep(BlockGetter level, BlockPos pos, int r) {
        for (int x = -r; x <= r; x++) {
            for (int z = -r; z <= r; z++) if (level.getBlockState(pos.offset(x, -1, z)).getBlock() instanceof SeepBlock) return true;
        }
        return false;
    }

    @Override
    Tank[] tanks() {
        return tanks;
    }

    @Override
    boolean wantsPower() {
        return ready;
    }

    @Override
    int signal() {
        return (int) (tanks[0].level() * 15);
    }
}

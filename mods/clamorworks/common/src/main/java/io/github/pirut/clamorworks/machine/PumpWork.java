package io.github.pirut.clamorworks.machine;

import io.github.pirut.clamorworks.core.Category;
import io.github.pirut.clamorworks.core.Fluid;
import io.github.pirut.clamorworks.skarn.SeepBlock;
import io.github.pirut.clamorworks.world.Works;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.FluidTags;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.material.FluidState;

/** The intake pump (water beside it) and the seep jack (a seep under it). Both only fill their tank; the pipes empty it. */
final class PumpWork extends Work {
    private final Tank[] tanks;
    private final Fluid fluid;
    private int look;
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
            found = fluid == Fluid.WATER ? water(level, m.getBlockPos()) : seep(level, m.getBlockPos(), spec.radius());
        }
        if (!found) {
            m.halt(fluid == Fluid.WATER ? Status.NO_WATER : Status.NO_SEEP, 0);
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
        double pace = m.speed() * (1 + m.extra());
        part += pace * power;
        int n = Math.min((int) part, tanks[0].room());
        part = Math.min(1, part - n);
        tanks[0].amount += n;
        Works.made(level, fluid, n);
        // A tank that only just gets emptied in time is not a pump at full pace
        m.run(power * Math.min(1, (n + 1) / pace));
    }

    private static boolean water(BlockGetter level, BlockPos pos) {
        for (Direction d : Direction.values()) {
            if (d == Direction.UP) continue;
            FluidState f = level.getFluidState(pos.relative(d));
            if (f.is(FluidTags.WATER) && f.isSource()) return true;
        }
        return false;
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

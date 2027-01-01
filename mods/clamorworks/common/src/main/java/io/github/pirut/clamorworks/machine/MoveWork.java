package io.github.pirut.clamorworks.machine;

import io.github.pirut.clamorworks.logistics.FluidGrid;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import org.jetbrains.annotations.Nullable;

/**
 * The pump: takes fluid from the pipe or tank behind it and presses it into the one in front, however full that is. Without power it is
 * a one-way valve: fluid runs through by itself as long as there is more behind than in front, and never back. Redstone shuts it.
 */
final class MoveWork extends Work {
    /** Ticks between two strokes: the pipes needn't be asked every tick. */
    private static final int STROKE = 4;
    /** What is seen behind the glass; nothing is ever kept in here. */
    private final Tank glass;
    private double part;
    private int wait;
    private boolean ready;
    private FluidGrid.Moved moved;

    MoveWork(MachineBlockEntity m) {
        super(m);
        glass = new Tank(spec.tank(), false);
    }

    @Override
    void tick(ServerLevel level) {
        if (level.hasNeighborSignal(m.getBlockPos())) {
            ready = false;
            part = 0;
            m.halt(Status.SWITCHED_OFF, 0);
            return;
        }
        double power = m.power();
        part += m.speed() * power;
        if (--wait > 0) {
            // As before, until the next stroke
            say(power);
            return;
        }
        wait = STROKE;
        Direction front = m.facing();
        BlockPos at = m.getBlockPos();
        int most = Math.max(1, power > 0 ? (int) part : (int) (spec.speed() * STROKE));
        FluidGrid grid = FluidGrid.of(level);
        moved = grid.move(at, at.relative(front.getOpposite()), at.relative(front), most, power <= 0);
        part = Math.max(0, Math.min(part - moved.amount(), 1));
        // There is something to press on, and somewhere for it to go
        ready = moved.from() && moved.to() && moved.fluid() != null;
        glass.use(moved.fluid());
        glass.amount = moved.fluid() == null ? 0 : Math.max(1, Math.round(moved.fromLevel() * glass.capacity));
        say(power);
    }

    private void say(double power) {
        if (moved == null) m.halt(Status.IDLE, 0);
        else if (!moved.from()) m.halt(Status.NO_PIPE_BEHIND, 0);
        else if (!moved.to()) m.halt(Status.NO_PIPE_AHEAD, 0);
        else if (moved.fluid() == null) m.halt(Status.IDLE, 0);
        else if (moved.amount() > 0) m.run(power > 0 ? Status.WORKING : Status.VALVE, arg(moved.fluid()), power > 0 ? Math.max(0.3, Math.min(1, moved.amount() / (m.speed() * STROKE))) : 0.25);
        else m.halt(power > 0 ? Status.FLUID_FULL : Status.VALVE, arg(moved.fluid()));
    }

    @Override
    boolean wantsPower() {
        return ready;
    }

    /** The fluid (its number and one), and units a second. */
    @Override
    int dial(int i) {
        if (moved == null || moved.fluid() == null) return 0;
        return i == 0 ? moved.fluid().ordinal() + 1 : i == 1 ? moved.amount() * 20 / STROKE : 0;
    }

    @Nullable
    @Override
    Tank window() {
        return glass.fluid == null ? null : glass;
    }

    @Override
    float progress() {
        return glass.level();
    }

    @Override
    int signal() {
        return (int) (glass.level() * 15);
    }
}

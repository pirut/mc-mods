package io.github.pirut.clamorworks.machine;

import io.github.pirut.clamorworks.logistics.FluidGrid;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import org.jetbrains.annotations.Nullable;

/**
 * The pump: takes fluid from the pipe or tank behind it and presses it into the one in front, however full that is. Without power it is
 * a one-way valve: fluid runs through by itself as long as there is more behind than in front, and never back. Redstone shuts it,
 * and so does the switch on its screen.
 */
final class MoveWork extends Work {
    /** Ticks between two strokes: the pipes needn't be asked every tick. */
    private static final int STROKE = 4;
    /** What is seen behind the glass; nothing is ever kept in here. */
    private final Tank glass;
    private static final int OPEN = 0, BY_REDSTONE = 1, BY_HAND = 2;
    private double part;
    /** Shut on its screen, until somebody opens it again. */
    private boolean shut;
    private int off;
    private int wait;
    private boolean ready;
    private FluidGrid.Moved moved;
    private final FluidGrid.Mover mover = new FluidGrid.Mover();

    MoveWork(MachineBlockEntity m) {
        super(m);
        glass = new Tank(spec.tank(), false);
    }

    @Override
    void tick(ServerLevel level) {
        off = shut ? BY_HAND : level.hasNeighborSignal(m.getBlockPos()) ? BY_REDSTONE : OPEN;
        double power = m.power();
        part = off == OPEN ? part + m.speed() * power : 0;
        if (--wait > 0) {
            // As before, until the next stroke
            say(power);
            return;
        }
        wait = STROKE;
        Direction front = m.facing();
        BlockPos at = m.getBlockPos();
        // Shut, it still looks at both pipes, for the screen
        int most = off != OPEN ? 0 : Math.max(1, power > 0 ? (int) part : (int) (spec.speed() * STROKE));
        FluidGrid grid = FluidGrid.of(level);
        moved = grid.move(mover, at, at.relative(front.getOpposite()), at.relative(front), most, power <= 0);
        part = Math.max(0, Math.min(part - most, 1));
        // There is something to press on, and somewhere for it to go
        ready = off == OPEN && moved.from() && moved.to() && moved.fluid() != null;
        glass.use(moved.fluid());
        glass.amount = moved.fluid() == null ? 0 : Math.max(1, Math.round(moved.fromLevel() * glass.capacity));
        say(power);
    }

    private void say(double power) {
        if (off != OPEN) m.halt(off == BY_HAND ? Status.SHUT : Status.SWITCHED_OFF, 0);
        else if (moved == null) m.halt(Status.IDLE, 0);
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

    /** The fluid (its number and one); units a second; how full both pipes are, in percent: the one behind, and 101 times the one in front. */
    @Override
    int dial(int i) {
        if (moved == null) return 0;
        return switch (i) {
            case 0 -> moved.fluid() == null ? 0 : moved.fluid().ordinal() + 1;
            case 1 -> off == OPEN ? moved.amount() * 20 / STROKE : 0;
            default -> Math.round(moved.fromLevel() * 100) + 101 * Math.round(moved.toLevel() * 100);
        };
    }

    /** The switch on its screen: 0 shuts it, anything else opens it. */
    @Override
    void turn(int to) {
        shut = to == 0;
        wait = 0;
        m.setChanged();
    }

    @Override
    void copySettings(CompoundTag out) {
        if (shut) out.putBoolean("shut", true);
    }

    @Override
    void pasteSettings(CompoundTag in) {
        turn(in.getBoolean("shut") ? 0 : 1);
    }

    @Override
    void save(CompoundTag tag) {
        tag.putBoolean("shut", shut);
    }

    @Override
    void load(CompoundTag tag) {
        shut = tag.getBoolean("shut");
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

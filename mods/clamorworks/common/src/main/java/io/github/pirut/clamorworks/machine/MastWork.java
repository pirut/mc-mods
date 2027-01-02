package io.github.pirut.clamorworks.machine;

import io.github.pirut.clamorworks.core.plate.Plate;
import io.github.pirut.clamorworks.heat.Masts;
import io.github.pirut.clamorworks.heat.Plates;
import java.util.List;
import net.minecraft.server.level.ServerLevel;

/** The tuning mast: shares the plates in it, at part strength, with every machine near it that takes plates. Hums for as long as it has power. */
final class MastWork extends Work {
    /** Below this part of its power it falls silent. */
    private static final double ENOUGH = 0.5;
    private int next, tuned;
    private boolean any;

    MastWork(MachineBlockEntity m) {
        super(m);
    }

    @Override
    void tick(ServerLevel level) {
        List<Plate> plates = Plates.of(m.plateItems());
        any = !plates.isEmpty();
        if (!any) {
            m.halt(Status.NO_PLATES, 0);
            return;
        }
        double power = m.power();
        if (power < ENOUGH) {
            m.haltForPower();
            return;
        }
        m.run(power);
        if (--next > 0) return;
        next = 20;
        tuned = Masts.say(level, m.getBlockPos(), plates);
    }

    @Override
    boolean wantsPower() {
        return any;
    }

    /** How many machines it reaches. */
    @Override
    int count() {
        return tuned;
    }

    @Override
    int signal() {
        return Math.min(15, tuned);
    }
}

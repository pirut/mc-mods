package io.github.pirut.clamorworks.machine;

import io.github.pirut.clamorworks.core.Fluid;
import io.github.pirut.clamorworks.world.Works;
import net.minecraft.server.level.ServerLevel;

/** The steam engine: makes what the network draws, and uses steam for that much. */
final class EngineWork extends Work {
    private final Tank steam;
    private final Tank[] tanks;
    private double part;

    EngineWork(MachineBlockEntity m) {
        super(m);
        steam = new Tank(spec.tank(), false);
        steam.use(Fluid.STEAM);
        tanks = new Tank[] {steam};
    }

    @Override
    void tick(ServerLevel level) {
        if (steam.amount < 1) {
            m.halt(Status.NEEDS_FLUID, arg(Fluid.STEAM));
            return;
        }
        double load = m.used();
        if (load <= 0) {
            m.halt(Status.IDLE, 0);
            return;
        }
        part += spec.speed() * load;
        int n = Math.min((int) part, steam.amount);
        part = Math.min(1, part - n);
        steam.amount -= n;
        Works.used(level, Fluid.STEAM, n);
        m.run(load);
    }

    @Override
    double supply() {
        return spec.powerMake() * Math.min(1, steam.amount / spec.speed());
    }

    @Override
    Tank[] tanks() {
        return tanks;
    }

    @Override
    float progress() {
        return steam.amount < 1 ? 0 : (float) m.used();
    }

    @Override
    int signal() {
        return (int) (steam.level() * 15);
    }
}

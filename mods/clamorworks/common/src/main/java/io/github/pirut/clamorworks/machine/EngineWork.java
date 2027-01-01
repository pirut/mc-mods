package io.github.pirut.clamorworks.machine;

import io.github.pirut.clamorworks.core.Category;
import io.github.pirut.clamorworks.core.Fluid;
import io.github.pirut.clamorworks.core.PowerNet;
import io.github.pirut.clamorworks.world.Works;
import net.minecraft.server.level.ServerLevel;

/** The steam engine, and the one that runs on lava: makes what the network draws, and uses steam or lava for that much. */
final class EngineWork extends Work {
    private final Tank steam;
    private final Fluid eats;
    private final Tank[] tanks;
    private double part;
    /** The part of its full output it offered the network last. */
    private double offered;

    EngineWork(MachineBlockEntity m) {
        super(m);
        steam = new Tank(spec.tank(), false);
        eats = spec.category() == Category.LAVA ? Fluid.LAVA : Fluid.STEAM;
        steam.use(eats);
        tanks = new Tank[] {steam};
    }

    @Override
    void tick(ServerLevel level) {
        if (steam.amount < 1) {
            m.halt(Status.NEEDS_FLUID, arg(eats));
            return;
        }
        double load = m.used() * offered;
        if (load <= 0) {
            m.halt(Status.IDLE, 0);
            return;
        }
        part += spec.speed() * load;
        int n = Math.min((int) part, steam.amount);
        part = Math.min(1, part - n);
        steam.amount -= n;
        Works.used(level, eats, n);
        m.run(Status.WORKING, offered < 0.99 && m.used() > 0.99 ? SHORT : 0, load);
    }

    @Override
    double supply() {
        offered = PowerNet.ease(steam.amount, spec.speed());
        return spec.powerMake() * offered;
    }

    @Override
    Tank[] tanks() {
        return tanks;
    }

    @Override
    float progress() {
        return steam.amount < 1 ? 0 : (float) (m.used() * offered);
    }

    @Override
    int signal() {
        return (int) (steam.level() * 15);
    }
}

package io.github.pirut.clamorworks.machine;

import io.github.pirut.clamorworks.core.TechTree;
import io.github.pirut.clamorworks.team.Teams;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;

/** The sunplate: power by daylight, less in rain, none under a roof or where there is no sky. */
final class SunWork extends Work {
    private double sun, more;
    private int look;

    SunWork(MachineBlockEntity m) {
        super(m);
    }

    @Override
    void tick(ServerLevel level) {
        if (--look <= 0) {
            look = 20;
            more = Teams.research(m).bonus(TechTree.SUN);
            sun = light(level, m.getBlockPos().above());
        }
        if (sun <= 0) m.halt(Status.DARK, 0);
        else m.run(sun);
    }

    private static double light(ServerLevel level, BlockPos at) {
        if (!level.dimensionType().hasSkyLight() || !level.canSeeSky(at)) return 0;
        // 0 at noon, 11 at night, a little more in rain and thunder
        double s = 1 - level.getSkyDarken() / 11.0;
        return s < 0.1 ? 0 : s;
    }

    @Override
    double supply() {
        return spec.powerMake() * sun * (1 + more);
    }

    /** For the screen: what it makes at noon. */
    @Override
    int dial(int i) {
        return i == 0 ? (int) Math.round(spec.powerMake() * (1 + more) * 10) : 0;
    }

    @Override
    float progress() {
        return (float) sun;
    }

    @Override
    int signal() {
        return (int) (sun * 15);
    }
}

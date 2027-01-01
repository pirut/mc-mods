package io.github.pirut.clamorworks.machine;

import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;

/** The sunplate: power by daylight, less in rain, none under a roof or where there is no sky. */
final class SunWork extends Work {
    private double sun;
    private int look;

    SunWork(MachineBlockEntity m) {
        super(m);
    }

    @Override
    void tick(ServerLevel level) {
        if (--look <= 0) {
            look = 20;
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
        return spec.powerMake() * sun;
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

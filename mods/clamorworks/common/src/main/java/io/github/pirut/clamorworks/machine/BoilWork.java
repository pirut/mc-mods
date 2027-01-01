package io.github.pirut.clamorworks.machine;

import io.github.pirut.clamorworks.core.Fluid;
import io.github.pirut.clamorworks.world.Works;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;

/** The boiler: fuel and water in, as much steam out. */
final class BoilWork extends Work {
    private final Tank water, steam;
    private final Tank[] tanks;
    private double part;

    BoilWork(MachineBlockEntity m) {
        super(m);
        water = new Tank(spec.tank(), false);
        steam = new Tank(spec.tank(), true);
        water.use(Fluid.WATER);
        steam.use(Fluid.STEAM);
        tanks = new Tank[] {water, steam};
    }

    @Override
    void tick(ServerLevel level) {
        if (water.amount < 1) {
            m.halt(Status.NEEDS_FLUID, arg(Fluid.WATER));
            return;
        }
        if (steam.room() < 1) {
            m.halt(Status.FLUID_FULL, arg(Fluid.STEAM));
            return;
        }
        if (!m.hasFuel()) {
            m.halt(Status.NO_FUEL, 0);
            return;
        }
        part += spec.speed();
        int n = Math.min((int) part, Math.min(water.amount, steam.room()));
        part = Math.min(1, part - n);
        water.amount -= n;
        steam.amount += n;
        Works.used(level, Fluid.WATER, n);
        Works.made(level, Fluid.STEAM, n);
        // Fuel burns by the steam made, so a boiler nobody draws from hardly uses any
        burnt += n / spec.speed();
        while (burnt >= 1) {
            burnt -= 1;
            m.burn();
        }
        m.run(n / spec.speed());
    }

    private double burnt;

    @Override
    Tank[] tanks() {
        return tanks;
    }

    @Override
    float progress() {
        return steam.level();
    }

    @Override
    int signal() {
        return (int) (steam.level() * 15);
    }

    @Override
    void save(CompoundTag tag) {
        tag.putDouble("burnt", burnt);
    }

    @Override
    void load(CompoundTag tag) {
        burnt = tag.getDouble("burnt");
    }
}

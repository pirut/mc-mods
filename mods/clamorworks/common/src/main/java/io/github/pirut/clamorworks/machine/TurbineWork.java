package io.github.pirut.clamorworks.machine;

import io.github.pirut.clamorworks.core.Fluid;
import io.github.pirut.clamorworks.core.PowerNet;
import io.github.pirut.clamorworks.core.heat.Exchange;
import io.github.pirut.clamorworks.world.Works;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;

/**
 * The turbine: makes what the network draws, uses dry steam for that much, and gives most of it back as hot water for the exchangers.
 * Hot water nobody takes is let go: a turbine never stops for it.
 */
final class TurbineWork extends Work {
    private final Tank steam, hot;
    private final Tank[] tanks;
    private double part, back;
    /** The part of its full output it offered the network last. */
    private double offered;

    TurbineWork(MachineBlockEntity m) {
        super(m);
        steam = new Tank(spec.tank(), false);
        hot = new Tank(spec.tank(), true);
        steam.use(Fluid.DRY_STEAM);
        hot.use(Fluid.HOT_WATER);
        tanks = new Tank[] {steam, hot};
    }

    @Override
    void tick(ServerLevel level) {
        if (steam.amount < 1) {
            m.halt(Status.NEEDS_FLUID, arg(Fluid.DRY_STEAM));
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
        Works.used(level, Fluid.DRY_STEAM, n);
        back += n * Exchange.BACK;
        int water = (int) back;
        back -= water;
        water = Math.min(water, hot.room());
        hot.amount += water;
        Works.made(level, Fluid.HOT_WATER, water);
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

    @Override
    void save(CompoundTag tag) {
        tag.putDouble("back", back);
    }

    @Override
    void load(CompoundTag tag) {
        back = Math.min(1, Math.max(0, tag.getDouble("back")));
    }
}

package io.github.pirut.clamorworks.machine;

import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.Mth;

/** The flywheel: takes what power is left over, gives it back when there is too little. The fuller, the faster. */
final class FlywheelWork extends Work {
    private double stored;

    FlywheelWork(MachineBlockEntity m) {
        super(m);
    }

    @Override
    void tick(ServerLevel level) {
        double full = stored / spec.store();
        if (full < 0.005) m.halt(Status.IDLE, 0);
        else m.run(full);
    }

    @Override
    double stored() {
        return stored;
    }

    @Override
    void addStored(double delta) {
        stored = Mth.clamp(stored + delta, 0, spec.store());
    }

    @Override
    float progress() {
        return (float) (stored / spec.store());
    }

    @Override
    int signal() {
        return (int) (15 * stored / spec.store());
    }

    @Override
    void save(CompoundTag tag) {
        tag.putDouble("stored", stored);
    }

    @Override
    void load(CompoundTag tag) {
        stored = Mth.clamp(tag.getDouble("stored"), 0, spec.store());
    }
}

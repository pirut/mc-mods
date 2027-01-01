package io.github.pirut.clamorworks.machine;

import io.github.pirut.clamorworks.access.Give;
import io.github.pirut.clamorworks.core.TechTree;
import io.github.pirut.clamorworks.team.Teams;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.Mth;

/** The flywheel: takes what power is left over, gives it back when there is too little. The fuller, the faster. */
final class FlywheelWork extends Work {
    private double stored;
    /** Research puts more into the same jars. */
    private double more;
    private int look;
    private final Give give = new Give();

    FlywheelWork(MachineBlockEntity m) {
        super(m);
    }

    @Override
    void tick(ServerLevel level) {
        if (--look <= 0) {
            look = 40;
            more = Teams.research(m).bonus(TechTree.BATTERY);
        }
        give.around(level, m.getBlockPos(), m);
        double full = stored / capacity();
        if (full < 0.005) m.halt(Status.IDLE, 0);
        else m.run(full);
    }

    @Override
    double capacity() {
        return spec.store() * (1 + more);
    }

    /** For the screen, which only knows what it holds as built. */
    @Override
    int dial(int i) {
        return i == 0 ? (int) capacity() : 0;
    }

    @Override
    double stored() {
        return stored;
    }

    @Override
    void addStored(double delta) {
        stored = Mth.clamp(stored + delta, 0, capacity());
    }

    @Override
    float progress() {
        return (float) (stored / capacity());
    }

    @Override
    int signal() {
        return (int) (15 * stored / capacity());
    }

    @Override
    void keep(CompoundTag out, boolean whole) {
        if (whole && stored >= 1) save(out);
    }

    @Override
    void save(CompoundTag tag) {
        tag.putDouble("stored", stored);
        tag.putDouble("more", more);
    }

    @Override
    void load(CompoundTag tag) {
        more = Math.max(0, tag.getDouble("more"));
        stored = Mth.clamp(tag.getDouble("stored"), 0, capacity());
    }
}

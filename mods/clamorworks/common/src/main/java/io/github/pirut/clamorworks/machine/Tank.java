package io.github.pirut.clamorworks.machine;

import io.github.pirut.clamorworks.core.Fluid;
import io.github.pirut.clamorworks.logistics.FluidGrid;
import net.minecraft.nbt.CompoundTag;

/** Room for one fluid inside a machine. The fluid is set by what the machine is doing; {@code out} tanks are emptied into the pipes, others filled. */
final class Tank implements FluidGrid.Taker {
    /** Most that goes in or out in one round of the pipes. */
    static final int FLOW = 200;
    final int capacity;
    final boolean out;
    /** What it is for right now, or null for nothing. */
    Fluid fluid;
    int amount;

    Tank(int capacity, boolean out) {
        this.capacity = capacity;
        this.out = out;
    }

    /** Keeps its contents only if they are of the same kind. */
    void use(Fluid f) {
        if (f != fluid) amount = 0;
        fluid = f;
    }

    int room() {
        return capacity - amount;
    }

    @Override
    public int wants(Fluid f) {
        return out || f != fluid ? 0 : Math.min(FLOW, room());
    }

    @Override
    public int take(Fluid f, int n) {
        int in = Math.min(n, wants(f));
        amount += in;
        return in;
    }

    float level() {
        return capacity == 0 ? 0 : amount / (float) capacity;
    }

    CompoundTag save() {
        CompoundTag t = new CompoundTag();
        if (fluid != null) t.putString("fluid", fluid.id());
        t.putInt("amount", amount);
        return t;
    }

    void load(CompoundTag t) {
        fluid = Fluid.byId(t.getString("fluid"));
        amount = fluid == null ? 0 : Math.min(capacity, t.getInt("amount"));
    }
}

package io.github.pirut.clamorworks.demo;

import io.github.pirut.clamorworks.core.heat.Reactor;
import io.github.pirut.clamorworks.heat.HeatConfig;
import io.github.pirut.clamorworks.machine.MachineBlockEntity;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.DoubleTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;

/**
 * For tests, and not among the parts of {@code demo all}: an ember reactor at full drive that nothing cools, a few degrees before it
 * cracks. Where {@code reactor_blast} is on, it is gone a moment later.
 */
final class CrackPart extends Part {
    private boolean cracked;

    CrackPart(Site site) {
        super(site);
    }

    @Override
    public String id() {
        return "crack";
    }

    @Override
    protected void build() {
        floor(-8, 8, -2, 18, 10);
        machine("ember_reactor", "reactor", 0, 8, BACK);
        CompoundTag work = new CompoundTag();
        ListTag state = new ListTag();
        // Drive, pace, song, what is left of the cell, how it sang, bright, heat to come, cracked, mending: see Reactor.save
        for (double d : new double[] {Reactor.DRIVES, Reactor.DRIVES, 0, 1, 0, 0, 0, 0, 0}) state.add(DoubleTag.valueOf(d));
        work.put("reactor", state);
        work.putDouble("temp", Reactor.CRACK - 20);
        loadWork(machines.get("reactor"), work);
    }

    @Override
    protected void watch() {
        if (cracked || level.getGameTime() % 5 != 0) return;
        // The eighth of its numbers: whether it has cracked
        cracked = !(level.getBlockEntity(machines.get("reactor")) instanceof MachineBlockEntity m)
                || m.saveWithoutMetadata(level.registryAccess()).getCompound("work").getList("reactor", Tag.TAG_DOUBLE).getDouble(7) > 0;
    }

    @Override
    protected void facts(Facts f) {
        boolean gone = !level.getBlockState(machines.get("reactor")).is(block("ember_reactor"));
        f.put("blast", HeatConfig.blast()).put("gone", gone).need("cracked", cracked).need("gone_as_set", HeatConfig.blast() == gone);
    }
}

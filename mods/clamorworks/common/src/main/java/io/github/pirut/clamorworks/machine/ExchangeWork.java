package io.github.pirut.clamorworks.machine;

import io.github.pirut.clamorworks.core.Fluid;
import io.github.pirut.clamorworks.core.heat.Exchange;
import io.github.pirut.clamorworks.core.heat.HeatNet;
import io.github.pirut.clamorworks.heat.HeatGrid;
import io.github.pirut.clamorworks.world.Works;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.Mth;

/** The heat exchanger: water in, dry steam out, for heat from the pipes. Takes the hot water that turbines give back first: it needs less heat. */
final class ExchangeWork extends Work {
    private final Tank water, hot, steam;
    private final Tank[] tanks;
    private HeatNet.Node<BlockPos> node;
    private double temp = HeatNet.AIR, part;
    private int saved;

    ExchangeWork(MachineBlockEntity m) {
        super(m);
        water = new Tank(spec.tank(), false);
        hot = new Tank(spec.tank(), false);
        steam = new Tank(spec.tank(), true);
        water.use(Fluid.WATER);
        hot.use(Fluid.HOT_WATER);
        steam.use(Fluid.DRY_STEAM);
        tanks = new Tank[] {water, hot, steam};
    }

    /** A saved temperature, whatever is in the tag. */
    static double sane(CompoundTag tag) {
        double t = tag.contains("temp") ? tag.getDouble("temp") : HeatNet.AIR;
        return Double.isNaN(t) ? HeatNet.AIR : Mth.clamp(t, 0, 5000);
    }

    private double temp() {
        return node == null ? temp : node.temp();
    }

    double heat() {
        return temp();
    }

    @Override
    void tick(ServerLevel level) {
        HeatGrid grid = HeatGrid.of(level);
        if (node == null) node = grid.add(m.getBlockPos(), Exchange.MASS, temp);
        if (Math.abs(node.temp() - saved) > 8) {
            saved = (int) node.temp();
            m.setChanged();
        }
        double pace = Exchange.pace(node.temp());
        if (steam.room() < 1) {
            m.halt(Status.FLUID_FULL, arg(Fluid.DRY_STEAM));
            return;
        }
        if (water.amount + hot.amount < 1) {
            m.halt(Status.NEEDS_FLUID, arg(Fluid.WATER));
            return;
        }
        if (pace <= 0) {
            m.halt(Status.TOO_COLD, (int) node.temp());
            return;
        }
        part += spec.speed() * pace;
        int n = Math.min((int) part, Math.min(water.amount + hot.amount, steam.room()));
        part = Math.min(1, part - n);
        int warm = Math.min(n, hot.amount);
        hot.amount -= warm;
        water.amount -= n - warm;
        steam.amount += n;
        Works.used(level, Fluid.HOT_WATER, warm);
        Works.used(level, Fluid.WATER, n - warm);
        Works.made(level, Fluid.DRY_STEAM, n);
        grid.heat(node, -(warm * Exchange.FROM_HOT + (n - warm) * Exchange.FROM_COLD));
        m.run(Status.WORKING, (int) node.temp(), Math.max(0.1, pace));
    }

    @Override
    Tank[] tanks() {
        return tanks;
    }

    @Override
    int count() {
        return (int) temp();
    }

    @Override
    float progress() {
        return (float) Exchange.pace(temp());
    }

    @Override
    int signal() {
        return (int) (steam.level() * 15);
    }

    @Override
    void removed() {
        if (node == null || !(m.getLevel() instanceof ServerLevel level)) return;
        temp = node.temp();
        HeatGrid.of(level).remove(node);
        node = null;
    }

    @Override
    void save(CompoundTag tag) {
        tag.putDouble("temp", temp());
    }

    @Override
    void load(CompoundTag tag) {
        temp = sane(tag);
    }
}

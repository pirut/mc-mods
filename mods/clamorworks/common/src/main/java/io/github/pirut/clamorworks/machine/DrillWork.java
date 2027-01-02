package io.github.pirut.clamorworks.machine;

import io.github.pirut.clamorworks.core.Fluid;
import io.github.pirut.clamorworks.core.MachineSpec;
import io.github.pirut.clamorworks.core.TechTree;
import io.github.pirut.clamorworks.heat.EmberLodeBlock;
import io.github.pirut.clamorworks.logistics.Ports;
import io.github.pirut.clamorworks.skarn.LodeBlock;
import io.github.pirut.clamorworks.team.Teams;
import io.github.pirut.clamorworks.world.ItemPort;
import io.github.pirut.clamorworks.world.Works;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.block.state.BlockState;

/** Burner drill and bore: dig the lodes and the game's own ores under them, one unit at a time, and hand it out in front. */
final class DrillWork extends Work {
    /** How far under its base a burner drill reaches, and a bore: ore lies deeper than a lode. */
    private static final int DEPTH = 4, DEEP = 8;
    private static final int LOOK_EVERY = 40, HAND_OUT_EVERY = 4;

    private List<BlockPos> lodes = List.of();
    private int look, next, handOut;
    private double progress, extra;
    private boolean ready;
    /** Server: one of what comes up next. */
    private ItemStack digging = ItemStack.EMPTY;
    /** Ember only comes loose with acid: a bore has a tank for it, a burner drill can't dig it at all. */
    private final Tank[] tanks;
    private boolean dry;

    DrillWork(MachineBlockEntity m) {
        super(m);
        tanks = spec.tank() > 0 ? new Tank[] {new Tank(spec.tank(), false)} : NO_TANKS;
        for (Tank t : tanks) t.use(Fluid.ACID);
    }

    @Override
    Tank[] tanks() {
        return tanks;
    }

    @Override
    double bonus() {
        return extra;
    }

    /** The topmost lode of every column a drill at this place would dig. Works on the client too. */
    static List<BlockPos> under(BlockGetter level, BlockPos base, MachineSpec spec) {
        List<BlockPos> out = new ArrayList<>();
        int r = spec.radius() + 1, depth = spec.fuel() ? DEPTH : DEEP;
        for (int x = -r; x <= r; x++) {
            for (int z = -r; z <= r; z++) {
                for (int y = 1; y <= depth; y++) {
                    BlockPos at = base.offset(x, -y, z);
                    BlockState s = level.getBlockState(at);
                    if (!LodeBlock.isLode(s) || s.getBlock() instanceof EmberLodeBlock && spec.tank() == 0) continue;
                    // What sits that fast is nothing for a burner drill
                    if (spec.fuel() && s.getBlock() instanceof LodeBlock l && l.toil() > 1) continue;
                    out.add(at);
                    break;
                }
            }
        }
        return out;
    }

    @Override
    void tick(ServerLevel level) {
        handOut(level);
        ready = false;
        if (--look <= 0) {
            look = LOOK_EVERY;
            lodes = under(level, m.getBlockPos(), spec);
        }
        if (lodes.isEmpty()) {
            m.halt(Status.NO_LODE, 0);
            return;
        }
        int at = pick(level);
        if (at < 0) {
            if (dry) m.halt(Status.NEEDS_FLUID, arg(Fluid.ACID));
            else m.halt(Status.FULL, 0);
            return;
        }
        ready = true;
        if (spec.fuel() && !m.burn()) {
            m.halt(Status.NO_FUEL, 0);
            return;
        }
        double power = m.power();
        if (power <= 0) {
            m.haltForPower();
            return;
        }
        m.run(power);
        BlockState under = level.getBlockState(lodes.get(at));
        progress += m.speed() * power / MachineSpec.DRILL_TICKS / (under.getBlock() instanceof LodeBlock l ? l.toil() : 1);
        if (progress < 1) return;
        progress -= 1;
        next = at + 1;
        if (under.getBlock() instanceof EmberLodeBlock) {
            tanks[0].amount -= EmberLodeBlock.ACID;
            Works.used(level, Fluid.ACID, EmberLodeBlock.ACID);
        }
        ItemStack got = LodeBlock.mine(level, lodes.get(at), level.random);
        if (got.isEmpty()) {
            look = 0;
            return;
        }
        // Better crowns: now and then a unit more that the lode doesn't feel
        extra = Math.min(2, extra + Teams.research(m).bonus(TechTree.BORE_YIELD) + m.extra());
        if (extra >= 1 && got.getCount() < got.getMaxStackSize()) {
            extra -= 1;
            got.grow(1);
        }
        if (!m.fits(0, got)) got.setCount(1);
        if (m.fits(0, got)) m.put(0, got);
    }

    /** The next lode whose ore fits in the output, going round so mixed ground comes up mixed; -1 if none fits. */
    private int pick(ServerLevel level) {
        dry = false;
        for (int i = 0; i < lodes.size(); i++) {
            int at = Math.floorMod(next + i, lodes.size());
            BlockState lode = level.getBlockState(lodes.get(at));
            if (lode.getBlock() instanceof EmberLodeBlock && (tanks.length == 0 || tanks[0].amount < EmberLodeBlock.ACID)) {
                dry = true;
                continue;
            }
            Item item = LodeBlock.digs(lode);
            if (item == null) {
                look = 0;
                continue;
            }
            if (!m.fits(0, item, 1)) continue;
            if (!digging.is(item)) digging = new ItemStack(item);
            return at;
        }
        return -1;
    }

    private void handOut(ServerLevel level) {
        if (++handOut < HAND_OUT_EVERY || m.output(0).isEmpty()) return;
        handOut = 0;
        Direction d = m.facing();
        ItemPort port = Ports.at(level, m.getBlockPos().relative(d, spec.radius() + 1), d.getOpposite());
        if (port == null) return;
        ItemStack one = m.output(0).copyWithCount(1);
        if (port.insert(one, d.getStepX(), d.getStepZ(), false).isEmpty()) {
            m.output(0).shrink(1);
            m.setChanged();
        }
    }

    @Override
    ItemStack product() {
        return digging;
    }

    @Override
    boolean wantsPower() {
        return ready;
    }

    @Override
    float progress() {
        return (float) progress;
    }

    @Override
    void save(CompoundTag tag) {
        tag.putDouble("progress", progress);
        tag.putDouble("extra", extra);
    }

    @Override
    void load(CompoundTag tag) {
        progress = tag.getDouble("progress");
        extra = tag.getDouble("extra");
    }
}

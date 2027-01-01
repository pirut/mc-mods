package io.github.pirut.clamorworks.machine;

import io.github.pirut.clamorworks.core.MachineSpec;
import io.github.pirut.clamorworks.core.TechTree;
import io.github.pirut.clamorworks.logistics.Ports;
import io.github.pirut.clamorworks.skarn.LodeBlock;
import io.github.pirut.clamorworks.world.ItemPort;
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

/** Burner drill and bore: dig the lodes under them, one unit at a time, and hand it out in front. */
final class DrillWork extends Work {
    /** How far under its base a drill reaches. */
    private static final int DEPTH = 4;
    private static final int LOOK_EVERY = 40, HAND_OUT_EVERY = 4;

    private List<BlockPos> lodes = List.of();
    private int look, next, handOut;
    private double progress, extra;
    private boolean ready;
    /** Server: one of what comes up next. */
    private ItemStack digging = ItemStack.EMPTY;

    DrillWork(MachineBlockEntity m) {
        super(m);
    }

    /** The topmost lode of every column a drill at this place would dig. Works on the client too. */
    static List<BlockPos> under(BlockGetter level, BlockPos base, MachineSpec spec) {
        List<BlockPos> out = new ArrayList<>();
        int r = spec.radius() + 1;
        for (int x = -r; x <= r; x++) {
            for (int z = -r; z <= r; z++) {
                for (int y = 1; y <= DEPTH; y++) {
                    BlockPos at = base.offset(x, -y, z);
                    if (!LodeBlock.isLode(level.getBlockState(at))) continue;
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
            m.halt(Status.FULL, 0);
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
        progress += spec.speed() * power / MachineSpec.DRILL_TICKS;
        if (progress < 1) return;
        progress -= 1;
        next = at + 1;
        ItemStack got = LodeBlock.mine(level, lodes.get(at), level.random);
        if (got.isEmpty()) {
            look = 0;
            return;
        }
        // Better crowns: now and then a unit more that the lode doesn't feel
        extra += TechState.get(level.getServer()).research().bonus(TechTree.BORE_YIELD);
        if (extra >= 1 && got.getCount() < got.getMaxStackSize()) {
            extra -= 1;
            got.grow(1);
        }
        if (!m.fits(0, got)) got.setCount(1);
        if (m.fits(0, got)) m.put(0, got);
    }

    /** The next lode whose ore fits in the output, going round so mixed ground comes up mixed; -1 if none fits. */
    private int pick(ServerLevel level) {
        for (int i = 0; i < lodes.size(); i++) {
            int at = Math.floorMod(next + i, lodes.size());
            BlockState s = level.getBlockState(lodes.get(at));
            if (!(s.getBlock() instanceof LodeBlock lode)) {
                look = 0;
                continue;
            }
            Item item = lode.item();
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

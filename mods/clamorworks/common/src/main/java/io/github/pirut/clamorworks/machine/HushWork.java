package io.github.pirut.clamorworks.machine;

import io.github.pirut.clamorworks.core.echo.Echo;
import io.github.pirut.clamorworks.nether.NetherContent;
import io.github.pirut.clamorworks.skarn.Din;
import io.github.pirut.clamorworks.world.Works;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;

/**
 * The hush post: once a second it swallows noise out of its own chunk and the ones around it, up to so much, and a crystal goes cloudy by it. What
 * machines don't make in the first place, thanks to quiet plates, it needn't swallow: so the two go well together.
 */
final class HushWork extends Work {
    /** What is left in the crystal at work, 0..1. */
    private double left;
    /** Swallowed in the last second. */
    private double took;
    private boolean ready;
    private int wait;

    HushWork(MachineBlockEntity m) {
        super(m);
    }

    @Override
    void tick(ServerLevel level) {
        if (left <= 0) {
            ItemStack crystals = m.input(0);
            if (crystals.isEmpty()) {
                ready = false;
                took = 0;
                m.halt(Status.NEEDS_ITEM, Item.getId(crystal()));
                return;
            }
            Works.used(level, crystals.getItem(), 1);
            crystals.shrink(1);
            left = 1;
            m.setChanged();
        }
        ready = true;
        double power = m.power();
        if (power <= 0) {
            took = 0;
            m.haltForPower();
            return;
        }
        if (--wait <= 0) {
            wait = 20;
            took = Din.swallow(level, m.getBlockPos(), Echo.HUSH_REACH, spec.speed() * power);
            left = Math.max(0, left - took / Echo.DIN_PER_CRYSTAL);
        }
        if (took < 1) m.run(Status.QUIET, 0, 0);
        else m.run(Status.WORKING, 0, Math.max(0.1, took / spec.speed()));
    }

    private static Item crystal() {
        return NetherContent.ECHO_CRYSTAL.get();
    }

    @Override
    boolean takes(int input, ItemStack stack) {
        return stack.is(crystal());
    }

    @Override
    int wants(int input, ItemStack stack) {
        return 4;
    }

    /** Draws power also while all is quiet: it has to listen. */
    @Override
    boolean wantsPower() {
        return ready;
    }

    /** What is left of the crystal. */
    @Override
    float progress() {
        return (float) left;
    }

    /** Noise swallowed a second. */
    @Override
    int count() {
        return (int) Math.round(took);
    }

    @Override
    int signal() {
        return (int) Math.ceil(15 * took / spec.speed());
    }

    @Override
    void save(CompoundTag tag) {
        tag.putDouble("left", left);
    }

    @Override
    void load(CompoundTag tag) {
        double l = tag.getDouble("left");
        left = l >= 0 && l <= 1 ? l : 0;
    }
}

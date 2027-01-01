package io.github.pirut.clamorworks.machine;

import io.github.pirut.clamorworks.ModItems;
import io.github.pirut.clamorworks.core.MachineSpec;
import io.github.pirut.clamorworks.core.TechTree;
import io.github.pirut.clamorworks.skarn.SkarnWorld;
import io.github.pirut.clamorworks.world.Step;
import io.github.pirut.lib.Titles;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.item.ItemStack;

/**
 * The great bell, the end of the road: sixty castings, a while of a lot of power to tune it, and then it can be rung. And again: each ring
 * cracks some castings, more every time, and gives more star cards and a little more pace to every machine in the world, for good.
 */
final class BellWork extends Work {
    private static final int TUNE_TICKS = 600, RING_TICKS = 130;
    /** How long the Skarn sleep after it: three days. */
    private static final int HUSH = 72_000;
    /** Star cards for the first ring, and for the second, third and so on: more each time, up to a stack. */
    private static final int CARDS_FIRST = 24, CARDS_AGAIN = 12, CARDS_MORE = 4, CARDS_MOST = 64;
    /** Every ring cracks some of the castings, which have to be made anew before the next: more each time. */
    private static final int CRACKS = 12, CRACKS_MORE = 6;

    private int casts, ringing, rung;
    private double tuned;
    private boolean ready;

    BellWork(MachineBlockEntity m) {
        super(m);
    }

    @Override
    void tick(ServerLevel level) {
        ready = false;
        ItemStack in = m.input(0);
        if (casts < MachineSpec.BELL_CASTS && !in.isEmpty()) {
            int n = Math.min(in.getCount(), MachineSpec.BELL_CASTS - casts);
            in.shrink(n);
            casts += n;
            m.setChanged();
            level.playSound(null, m.getBlockPos(), SoundEvents.ANVIL_PLACE, SoundSource.BLOCKS, 0.4f, 0.6f);
        }
        if (ringing > 0) {
            ringing--;
            // Three strikes, each softer than the last
            int t = RING_TICKS - ringing;
            if (t == 40 || t == 80) strike(level, t == 40 ? 3 : 1.5f);
            m.run(Status.BELL_RINGING, 0, 1);
            if (ringing == 0) m.changed();
            return;
        }
        if (casts < MachineSpec.BELL_CASTS) {
            m.halt(Status.BELL_CASTS, MachineSpec.BELL_CASTS - casts);
            return;
        }
        if (tuned >= 1) {
            m.halt(Status.BELL_READY, 0);
            return;
        }
        ready = true;
        double power = m.power();
        if (power <= 0) {
            m.haltForPower();
            return;
        }
        tuned = Math.min(1, tuned + power / TUNE_TICKS);
        m.run(Status.BELL_TUNING, 0, power);
    }

    /** Castings put in by hand; returns how many it took. */
    int add(int count) {
        int n = Math.min(count, MachineSpec.BELL_CASTS - casts);
        if (n <= 0) return 0;
        casts += n;
        m.setChanged();
        return n;
    }

    boolean canRing() {
        return casts >= MachineSpec.BELL_CASTS && tuned >= 1 && ringing <= 0;
    }

    /** One clear note: the Skarn lie down, everyone hears of it, and the ringer gets star cards. */
    void ring(ServerLevel level, ServerPlayer player) {
        if (!canRing()) return;
        tuned = 0;
        ringing = RING_TICKS;
        rung++;
        casts = Math.max(0, MachineSpec.BELL_CASTS - CRACKS - CRACKS_MORE * (rung - 1));
        int all = TechState.get(level.getServer()).rang();
        m.setChanged();
        m.changed();
        strike(level, 6);
        SkarnWorld.hush(level, HUSH);
        Step.BELL.all(level.getServer());
        for (ServerPlayer p : level.getServer().getPlayerList().getPlayers()) {
            Titles.show(p, Txt.of("bell.title", "The Great Bell"), all == 1 ? Txt.of("bell.subtitle", "One note, and the whole land rests")
                    : Txt.of("bell.subtitle_again", "Rung %s times. Every machine works %s%% faster for it", all, Math.round(all * 100 * TechTree.ring(TechTree.WORK_SPEED))), 10, 100, 40);
            if (p.level() != level || p.distanceToSqr(m.getBlockPos().getCenter()) > 96 * 96) p.playNotifySound(SoundEvents.BELL_BLOCK, SoundSource.BLOCKS, 0.6f, 0.5f);
        }
        player.getInventory().placeItemBackInInventory(ModItems.stack("star_card",
                rung == 1 ? CARDS_FIRST : Math.min(CARDS_MOST, CARDS_AGAIN + CARDS_MORE * (rung - 2))));
    }

    private void strike(ServerLevel level, float volume) {
        BlockPos p = m.getBlockPos().above(3);
        level.playSound(null, p, SoundEvents.BELL_BLOCK, SoundSource.BLOCKS, volume, 0.5f);
        level.playSound(null, p, SoundEvents.BELL_RESONATE, SoundSource.BLOCKS, volume, 0.6f);
        level.sendParticles(ParticleTypes.END_ROD, p.getX() + 0.5, p.getY() + 0.5, p.getZ() + 0.5, 24, 1.5, 1, 1.5, 0.12);
    }

    @Override
    boolean takes(int input, ItemStack stack) {
        return stack.is(ModItems.BELL_CAST.get());
    }

    @Override
    int wants(int input, ItemStack stack) {
        return Math.min(4, MachineSpec.BELL_CASTS - casts);
    }

    @Override
    boolean wantsPower() {
        return ready;
    }

    @Override
    float progress() {
        return casts < MachineSpec.BELL_CASTS ? casts / (float) MachineSpec.BELL_CASTS : (float) tuned;
    }

    @Override
    int count() {
        return casts;
    }

    @Override
    int signal() {
        return (int) (progress() * 15);
    }

    @Override
    List<ItemStack> spill(boolean broken) {
        List<ItemStack> out = new ArrayList<>(1);
        while (casts > 0) {
            ItemStack s = new ItemStack(ModItems.BELL_CAST.get());
            s.setCount(Math.min(casts, s.getMaxStackSize()));
            casts -= s.getCount();
            out.add(s);
        }
        return out;
    }

    /** However it is taken down it stays as old as it is: a bell that forgot its rings would give the first one's cards every time. */
    @Override
    void keep(CompoundTag out, boolean whole) {
        if (rung > 0) out.putInt("rung", rung);
        if (whole && tuned > 0) out.putDouble("tuned", tuned);
    }

    @Override
    void save(CompoundTag tag) {
        tag.putInt("casts", casts);
        tag.putDouble("tuned", tuned);
        tag.putInt("ringing", ringing);
        tag.putInt("rung", rung);
    }

    @Override
    void load(CompoundTag tag) {
        casts = Math.min(MachineSpec.BELL_CASTS, tag.getInt("casts"));
        tuned = tag.getDouble("tuned");
        ringing = tag.getInt("ringing");
        rung = tag.getInt("rung");
    }

    @Override
    void writeSync(CompoundTag tag) {
        if (ringing > 0) tag.putInt("ring", RING_TICKS - ringing);
    }

    @Override
    void readSync(CompoundTag tag) {
        if (tag.contains("ring")) m.client().ringing(tag.getInt("ring"));
        else m.client().quiet();
    }
}

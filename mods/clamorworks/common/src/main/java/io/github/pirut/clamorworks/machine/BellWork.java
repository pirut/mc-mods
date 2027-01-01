package io.github.pirut.clamorworks.machine;

import io.github.pirut.clamorworks.ModItems;
import io.github.pirut.clamorworks.core.MachineSpec;
import io.github.pirut.clamorworks.core.TechTree;
import io.github.pirut.clamorworks.nether.NetherContent;
import io.github.pirut.clamorworks.skarn.SkarnWorld;
import io.github.pirut.clamorworks.team.Teams;
import io.github.pirut.clamorworks.world.Sounds;
import io.github.pirut.clamorworks.world.Step;
import io.github.pirut.lib.Titles;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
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
    /** An echo crystal hangs in it: then it is heard in every world. */
    private boolean crystal;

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
            Sounds.BELL_CAST.at(level, m.getBlockPos());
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

    /** Hangs a crystal clapper in it. False if there is one already. */
    boolean hang() {
        if (crystal) return false;
        crystal = true;
        m.setChanged();
        return true;
    }

    /** For the screen: whether it is heard in every world. */
    @Override
    int dial(int i) {
        return i == 0 && crystal ? 1 : 0;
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
        int all = Teams.research(m).rang();
        m.setChanged();
        m.changed();
        strike(level, 6);
        if (crystal) for (ServerLevel l : level.getServer().getAllLevels()) SkarnWorld.hush(l, HUSH);
        else SkarnWorld.hush(level, m.getBlockPos(), HUSH);
        // Everybody hears it; who gets faster machines for it is the team whose bell it is
        int team = Teams.team(m);
        for (ServerPlayer p : Teams.online(level.getServer(), team)) Step.BELL.to(p);
        for (ServerPlayer p : level.getServer().getPlayerList().getPlayers()) {
            Titles.show(p, Txt.of("bell.title", "The Great Bell"), all == 1 || crystal || Teams.team(p) != team ? crystal ? Txt.of("bell.subtitle_both", "One note, and both worlds rest") : Txt.of("bell.subtitle", "One note, and the whole land rests")
                    : Txt.of("bell.subtitle_again", "Rung %s times. Every machine works %s%% faster for it", all, Math.round(all * 100 * TechTree.ring(TechTree.WORK_SPEED))), 10, 100, 40);
            // In another world they hear the crystal answer; far off in this one, the bell itself over the hills
            if (p.level() != level) (crystal ? Sounds.BELL_ECHO : Sounds.BELL_FAR).to(p);
            else if (p.distanceToSqr(m.getBlockPos().getCenter()) > 150 * 150) Sounds.BELL_FAR.to(p);
        }
        player.getInventory().placeItemBackInInventory(ModItems.stack("star_card",
                rung == 1 ? CARDS_FIRST : Math.min(CARDS_MOST, CARDS_AGAIN + CARDS_MORE * (rung - 2))));
    }

    private void strike(ServerLevel level, float volume) {
        BlockPos p = m.getBlockPos().above(3);
        Sounds.BELL_RING.at(level, p, Math.min(1, 0.2f + volume / 7.5f), 1);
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
        List<ItemStack> out = new ArrayList<>(2);
        if (crystal) out.add(new ItemStack(NetherContent.CRYSTAL_CLAPPER.get()));
        crystal = false;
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
        if (crystal) tag.putBoolean("crystal", true);
    }

    @Override
    void load(CompoundTag tag) {
        casts = Math.min(MachineSpec.BELL_CASTS, tag.getInt("casts"));
        tuned = tag.getDouble("tuned");
        ringing = tag.getInt("ringing");
        rung = tag.getInt("rung");
        crystal = tag.getBoolean("crystal");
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

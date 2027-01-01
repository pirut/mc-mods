package io.github.pirut.clamorworks.machine;

import io.github.pirut.clamorworks.core.heat.HeatNet;
import io.github.pirut.clamorworks.core.heat.Reactor;
import io.github.pirut.clamorworks.heat.HeatConfig;
import io.github.pirut.clamorworks.heat.HeatContent;
import io.github.pirut.clamorworks.heat.HeatGrid;
import io.github.pirut.clamorworks.skarn.Din;
import io.github.pirut.clamorworks.world.Step;
import io.github.pirut.clamorworks.world.Works;
import io.github.pirut.clamorworks.ModItems;
import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.DoubleTag;
import net.minecraft.nbt.Tag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;

/**
 * The ember reactor in the world: {@link Reactor} has the rules, {@link HeatGrid} takes the heat away. Slot 0 holds cells, slot 1 a frame to
 * mend it with. Redstone cuts it off; a comparator tells how hot it is.
 */
final class ReactorWork extends Work {
    private static final int CELLS = 0, MENDING = 1;
    /** Noise of a crack: heard far and wide. */
    private static final double CRACK_DIN = 2500;
    private static final double BURNS = 6;
    /** As {@link Reactor} starts out. */
    private static final int NEW_DRIVE = 1;

    private final Reactor reactor = new Reactor();
    private HeatNet.Node<BlockPos> node;
    private double temp = HeatNet.AIR;
    private boolean cut, mending;
    /** The pace last given to {@link MachineBlockEntity#run}. */
    private double pace;
    /** What the client was last told, in steps of a fortieth. */
    private int sentHeat = -1;

    ReactorWork(MachineBlockEntity m) {
        super(m);
    }

    private double temp() {
        return node == null ? temp : node.temp();
    }

    @Override
    void tick(ServerLevel level) {
        HeatGrid grid = HeatGrid.of(level);
        if (node == null) node = grid.add(m.getBlockPos(), Reactor.MASS, temp);
        if (level.getGameTime() % 5 == 0) cut = !m.allowed() || powered(level);
        ItemStack cells = m.input(CELLS);
        if (reactor.empty() && !cut && reactor.drive() > 0 && !cells.isEmpty() && roomForSpent()) {
            Packed.load(reactor, cells);
            Works.used(level, cells.getItem(), 1);
            cells.shrink(1);
            m.setChanged();
        }
        Reactor.Event event = reactor.tick(node.temp(), cut);
        grid.heat(node, reactor.made());
        switch (event) {
            case SPENT -> give(level, new ItemStack(HeatContent.SPENT_CELL.get()));
            case GLOWING -> {
                give(level, new ItemStack(HeatContent.GLOWING_CELL.get()));
                Step.REACTOR.near(level, m.getBlockPos());
            }
            case CRACKED -> crack(level, grid);
            default -> {
            }
        }
        // Whatever came of that may have taken the reactor itself away
        if (node == null) return;
        mend(level);
        say(level);
        int heat = (int) (40 * Mth.clamp(node.temp() / Reactor.CRACK, 0, 1));
        if (heat != sentHeat && level.getGameTime() % 10 == 0) {
            sentHeat = heat;
            m.changed();
        }
    }

    /** Redstone at any block of it. */
    private boolean powered(ServerLevel level) {
        BlockPos p = m.getBlockPos();
        for (BlockPos at : BlockPos.betweenClosed(p.offset(-1, 0, -1), p.offset(1, spec.height() - 1, 1))) if (level.hasNeighborSignal(at)) return true;
        return false;
    }

    /** A new cell is only begun when both kinds of ash would find a place: one that is stuck can't be taken out. */
    private boolean roomForSpent() {
        ItemStack have = m.output(0);
        return have.isEmpty() || have.getCount() < have.getMaxStackSize();
    }

    /** Ash goes to the slot; if the other kind lies there it drops in front, rather than being lost. */
    private void give(ServerLevel level, ItemStack ash) {
        if (m.fits(0, ash)) {
            m.put(0, ash);
            return;
        }
        Works.made(level, ash);
        BlockPos at = m.getBlockPos().relative(m.facing(), spec.radius() + 1);
        net.minecraft.world.Containers.dropItemStack(level, at.getX(), at.getY(), at.getZ(), ash);
    }

    private void crack(ServerLevel level, HeatGrid grid) {
        BlockPos p = m.getBlockPos();
        grid.heat(node, (Reactor.VENTED - node.temp()) * Reactor.MASS);
        Din.emit(level, p, CRACK_DIN);
        Works.alert(level, p, Works.Alert.DESTROYED, m.getDisplayName());
        level.playSound(null, p, SoundEvents.GENERIC_EXPLODE.value(), SoundSource.BLOCKS, 4, 0.6f);
        level.playSound(null, p, SoundEvents.ANVIL_DESTROY, SoundSource.BLOCKS, 3, 0.5f);
        level.sendParticles(ParticleTypes.EXPLOSION, p.getX() + 0.5, p.getY() + 2, p.getZ() + 0.5, 6, 1.5, 1, 1.5, 0);
        level.sendParticles(ParticleTypes.LAVA, p.getX() + 0.5, p.getY() + 3, p.getZ() + 0.5, 40, 1, 0.5, 1, 0);
        for (LivingEntity e : level.getEntitiesOfClass(LivingEntity.class, BigBlock.box(p, spec.radius(), spec.height()).inflate(BURNS))) {
            e.igniteForSeconds(6);
            e.hurt(level.damageSources().onFire(), 8);
        }
        m.setChanged();
        m.changed();
        // Not in the middle of its own tick: the blast takes the reactor along
        if (HeatConfig.blast()) grid.later(() -> level.explode(null, p.getX() + 0.5, p.getY() + 1.5, p.getZ() + 0.5, 7, true, Level.ExplosionInteraction.BLOCK));
    }

    private void mend(ServerLevel level) {
        if (!reactor.cracked()) return;
        if (!mending) {
            if (node.temp() > Reactor.COOL || m.input(MENDING).isEmpty()) return;
            m.input(MENDING).shrink(1);
            mending = true;
            m.setChanged();
        }
        if (reactor.mend() != Reactor.Event.MENDED) {
            if (level.getGameTime() % 30 == 0) level.playSound(null, m.getBlockPos(), SoundEvents.ANVIL_USE, SoundSource.BLOCKS, 0.4f, 0.8f);
            return;
        }
        mending = false;
        m.changed();
    }

    private void say(ServerLevel level) {
        double t = node.temp();
        if (reactor.cracked()) {
            if (mending) m.halt(Status.MENDING, (int) (100 * reactor.mended()));
            else if (t > Reactor.COOL) m.halt(Status.CRACKED_HOT, (int) t);
            else m.halt(Status.CRACKED, 0);
        } else if (t >= Reactor.ALARM) {
            m.run(Status.TOO_HOT, (int) t, pace = Math.max(0.3, reactor.level() / Reactor.DRIVES));
            if (level.getGameTime() % 16 == 0) {
                level.playSound(null, m.getBlockPos().above(2), SoundEvents.BELL_BLOCK, SoundSource.BLOCKS, 3, 1.6f);
                level.sendParticles(ParticleTypes.LARGE_SMOKE, m.getBlockPos().getX() + 0.5, m.getBlockPos().getY() + spec.height(), m.getBlockPos().getZ() + 0.5, 8, 0.8, 0.1, 0.8, 0.05);
            }
        } else if (reactor.level() > 0.05 && t > Reactor.SONG_HIGH && reactor.held() > 0) {
            m.run(Status.HOLDING_BACK, (int) t, pace = Math.max(0.05, reactor.level() * (1 - reactor.held()) / Reactor.DRIVES));
        } else if (reactor.level() > 0.05) {
            m.run(reactor.song() > 0.95 ? Status.SINGING : Status.WORKING, (int) t, pace = reactor.level() / Reactor.DRIVES);
        } else if (cut) {
            m.halt(Status.SWITCHED_OFF, 0);
        } else if (reactor.drive() == 0) {
            m.halt(Status.IDLE, 0);
        } else if (reactor.empty() && !roomForSpent()) {
            m.halt(Status.FULL, 0);
        } else if (reactor.empty()) {
            m.halt(Status.NEEDS_ITEM, net.minecraft.world.item.Item.getId(HeatContent.EMBER_CELL.get()));
        } else {
            m.run(Status.WORKING, (int) t, pace = 0.05);
        }
    }

    /** The reactor knows its noise by itself; the machine multiplies by the pace, so that is taken out first. */
    @Override
    double din() {
        return pace < 0.001 ? 0 : reactor.noise(temp()) / pace;
    }

    @Override
    boolean takes(int input, ItemStack stack) {
        return input == CELLS ? stack.is(HeatContent.EMBER_CELL.get()) || stack.is(HeatContent.BRIGHT_CELL.get()) : stack.is(ModItems.FRAME.get());
    }

    @Override
    int wants(int input, ItemStack stack) {
        return input == CELLS ? 4 : 1;
    }

    /** What is left of the cell. */
    @Override
    float progress() {
        return (float) reactor.left();
    }

    @Override
    int count() {
        return (int) temp();
    }

    /** Drive (and {@link Reactor#CUT}), song in percent, heat made a tick. */
    @Override
    int dial(int i) {
        return switch (i) {
            case 0 -> reactor.drive() + (cut ? Reactor.CUT : 0);
            case 1 -> (int) Math.round(100 * reactor.song());
            default -> (int) Math.max(0, reactor.made());
        };
    }

    @Override
    void turn(int to) {
        reactor.drive(to);
        m.setChanged();
    }

    int drive() {
        return reactor.drive();
    }

    @Override
    void copySettings(CompoundTag out) {
        if (reactor.drive() != NEW_DRIVE) out.putByte("drive", (byte) reactor.drive());
    }

    /** Never above the drive at which it looks after itself: plans come from anywhere, and nobody should build a reactor that is out to crack. */
    @Override
    void pasteSettings(CompoundTag in) {
        turn(in.contains("drive") ? Math.min(Reactor.GENTLE, in.getByte("drive")) : NEW_DRIVE);
    }

    double heat() {
        return temp();
    }

    double song() {
        return reactor.song();
    }

    /** How hot: 15 is about to crack, 12 is the alarm. */
    @Override
    int signal() {
        return Mth.clamp((int) (15 * temp() / Reactor.CRACK), 0, 15);
    }

    @Override
    void removed() {
        if (node == null || !(m.getLevel() instanceof ServerLevel level)) return;
        temp = node.temp();
        HeatGrid.of(level).remove(node);
        node = null;
    }

    @Override
    List<ItemStack> spill(boolean broken) {
        if (!broken || reactor.left() <= 0) return List.of();
        ItemStack cell = Packed.cell(reactor);
        reactor.unload();
        return List.of(cell);
    }

    /** With its cell, as hot as it is; and a crack is there until somebody mends it. */
    @Override
    void keep(CompoundTag out, boolean whole) {
        if (reactor.cracked() || whole && reactor.left() > 0) save(out);
    }

    @Override
    void save(CompoundTag tag) {
        ListTag list = new ListTag();
        for (double d : reactor.save()) list.add(DoubleTag.valueOf(d));
        tag.put("reactor", list);
        tag.putDouble("temp", temp());
        tag.putBoolean("mending", mending);
    }

    @Override
    void load(CompoundTag tag) {
        reactor.restore(numbers(tag));
        temp = ExchangeWork.sane(tag);
        mending = tag.getBoolean("mending");
    }

    /** {@link Reactor#save()}, from where {@link #save} put it. */
    static double[] numbers(CompoundTag tag) {
        ListTag list = tag.getList("reactor", Tag.TAG_DOUBLE);
        double[] s = new double[list.size()];
        for (int i = 0; i < s.length; i++) s[i] = list.getDouble(i);
        return s;
    }

    @Override
    void writeSync(CompoundTag tag) {
        tag.putFloat("gauge", (float) Mth.clamp(temp() / Reactor.CRACK, 0, 1));
    }

    @Override
    void readSync(CompoundTag tag) {
        m.client().gauge(tag.getFloat("gauge"));
    }
}

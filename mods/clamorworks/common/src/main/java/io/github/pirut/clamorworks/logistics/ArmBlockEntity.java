package io.github.pirut.clamorworks.logistics;

import io.github.pirut.clamorworks.core.TechTree;
import io.github.pirut.clamorworks.machine.TechState;
import io.github.pirut.clamorworks.machine.Txt;
import io.github.pirut.clamorworks.skarn.Din;
import io.github.pirut.clamorworks.world.Builder;
import io.github.pirut.clamorworks.world.ItemPort;
import io.github.pirut.clamorworks.world.PowerNode;
import io.github.pirut.clamorworks.world.SignalPort;
import java.util.ArrayDeque;
import java.util.function.Predicate;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.ClientGamePacketListener;
import net.minecraft.network.protocol.game.ClientboundBlockEntityDataPacket;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.Mth;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Mirror;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.level.block.entity.AbstractFurnaceBlockEntity;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;

/**
 * A loader arm at work: waits over the pickup, picks, swings over, drops, swings back. Only the two swings are sent to
 * clients (with how long they take), which is all the animation needs: between them the arm stands still at one end.
 */
public final class ArmBlockEntity extends BlockEntity implements PowerNode, Builder, SignalPort {
    public enum Phase { WAIT, OVER, DROP, BACK }

    /** Burner arms refuel themselves from what they carry once less than this is left. */
    private static final int LOW_FUEL = 200;
    /** Below this share of the power it needs, an arm doesn't start a swing. */
    private static final double MIN_POWER = 0.1;
    private static final Phase[] PHASES = Phase.values();

    private Phase phase = Phase.WAIT;
    private ItemStack carried = ItemStack.EMPTY;
    private ItemStack filter = ItemStack.EMPTY;
    /** How long the current swing takes, and how much of it is left. */
    private int length = 1, left;
    /** The tick of {@link BeltWorld#ticks} the swing started at; -1 after loading, when only {@link #left} is known. */
    private long start = -1;
    private int fuel;
    private double satisfaction;
    /** Ticks until an idle arm looks again. */
    private int rest;
    private boolean checkSignal = true, stopped;
    /** By its condition on a signal cable. */
    private boolean allowed = true;

    /** Client: a swing and the server tick it starts at. Shown when the belts here get to that tick, so hand and belt agree. */
    private record Swing(Phase phase, long start, int length, ItemStack carried) {}

    private static final Swing IDLE = new Swing(Phase.WAIT, Long.MIN_VALUE, 1, ItemStack.EMPTY);
    private Swing shown = IDLE;
    private final ArrayDeque<Swing> coming = new ArrayDeque<>(2);

    public ArmBlockEntity(BlockPos pos, BlockState state) {
        super(LogisticsContent.ARM.get(), pos, state);
    }

    public ArmKind kind() {
        return getBlockState().getBlock() instanceof ArmBlock arm ? arm.kind : ArmKind.SWING;
    }

    private Direction facing() {
        return getBlockState().getValue(ArmBlock.FACING);
    }

    // ------------------------------------------------------------------ working

    static void serverTick(Level level, BlockPos pos, BlockState state, ArmBlockEntity arm) {
        if (level instanceof ServerLevel server && state.getBlock() instanceof ArmBlock block) arm.tick(server, pos, block.kind);
    }

    private void tick(ServerLevel level, BlockPos pos, ArmKind kind) {
        switch (phase) {
            case WAIT -> {
                if (rest > 0) rest--;
                else if (ready(level, pos, kind) && !pick(level, pos, kind)) rest = kind == ArmKind.QUICK ? 0 : 1;
            }
            case OVER -> {
                burn(kind);
                if (--left > 0) return;
                phase = Phase.DROP;
                drop(level, pos, kind);
            }
            case DROP -> {
                if (!signalled(level, pos)) drop(level, pos, kind);
            }
            case BACK -> {
                burn(kind);
                if (--left > 0) return;
                phase = Phase.WAIT;
                rest = 0;
                // Straight on with the next one, or a full belt would only ever see half the arm's speed
                if (ready(level, pos, kind)) pick(level, pos, kind);
            }
        }
    }

    private boolean ready(ServerLevel level, BlockPos pos, ArmKind kind) {
        return !signalled(level, pos) && (kind.burns() || satisfaction >= MIN_POWER);
    }

    private boolean pick(ServerLevel level, BlockPos pos, ArmKind kind) {
        Direction facing = facing(), back = facing.getOpposite();
        ItemPort from = Ports.at(level, pos.relative(back, kind.reach), facing);
        if (from == null) return false;
        if (kind.burns() && fuel <= 0) {
            // Out of fuel it can still scrape together enough to feed itself
            ItemStack coal = from.extract(s -> burnTicks(s) > 0, 1, false);
            if (coal.isEmpty()) return false;
            fuel += burnTicks(coal);
            setChanged();
        }
        ItemPort to = Ports.at(level, pos.relative(facing, kind.reach), back);
        if (to == null) return false;
        int dx = facing.getStepX(), dz = facing.getStepZ();
        Predicate<ItemStack> want = s -> (filter.isEmpty() || ItemStack.isSameItem(filter, s)) && to.insert(s.copyWithCount(1), dx, dz, true).isEmpty();
        ItemStack got = from.extract(want, 1, false);
        if (got.isEmpty()) return false;
        if (kind.burns() && fuel < LOW_FUEL && burnTicks(got) > 0) {
            fuel += burnTicks(got);
            setChanged();
            return true;
        }
        carried = got;
        swing(level, kind, Phase.OVER);
        Din.emit(level, pos, kind.din);
        return true;
    }

    private void drop(ServerLevel level, BlockPos pos, ArmKind kind) {
        if (!carried.isEmpty()) {
            Direction facing = facing();
            ItemPort to = Ports.at(level, pos.relative(facing, kind.reach), facing.getOpposite());
            if (to == null) return;
            carried = to.insert(carried, facing.getStepX(), facing.getStepZ(), false);
            if (!carried.isEmpty()) return;
        }
        swing(level, kind, Phase.BACK);
    }

    private void swing(ServerLevel level, ArmKind kind, Phase next) {
        double bonus = Math.max(0, TechState.get(level.getServer()).research().bonus(TechTree.ARM_SPEED));
        double speed = (1 + bonus) * (kind.burns() ? 1 : Mth.clamp(satisfaction, MIN_POWER, 1));
        phase = next;
        length = left = Math.max(1, (int) Math.round(kind.cycle / 2.0 / speed));
        start = BeltWorld.of(level).ticks();
        setChanged();
        Sync.send(this);
    }

    private void burn(ArmKind kind) {
        if (kind.burns() && fuel > 0) fuel--;
    }

    private boolean signalled(Level level, BlockPos pos) {
        if (checkSignal) {
            checkSignal = false;
            stopped = level.hasNeighborSignal(pos);
        }
        return stopped || !allowed;
    }

    void signalChanged() {
        checkSignal = true;
    }

    // ------------------------------------------------------------------ signal cables

    @Override
    public boolean takesCondition() {
        return true;
    }

    @Override
    public void conditionChanged(boolean met) {
        allowed = met;
    }

    /** False while its condition keeps it from moving. */
    public boolean allowed() {
        return allowed;
    }

    /** Every swing counts. */
    @Override
    public int signalsEvery() {
        return 1;
    }

    /** What is in its hand. */
    @Override
    public void writeSignals(Out out) {
        out.item(carried);
    }

    // ------------------------------------------------------------------ power

    @Override
    public double demand() {
        ArmKind kind = kind();
        return phase == Phase.OVER || phase == Phase.BACK ? kind.power : kind.power * 0.05;
    }

    @Override
    public void powerTick(double satisfaction, double used) {
        this.satisfaction = satisfaction;
    }

    // ------------------------------------------------------------------ hands on

    public ItemStack filter() {
        return filter;
    }

    void setFilter(ItemStack stack) {
        filter = stack.isEmpty() ? ItemStack.EMPTY : stack.copyWithCount(1);
        setChanged();
        Sync.send(this);
    }

    /** For plans: the filter. */
    @Override
    public void copySettings(CompoundTag out) {
        if (level != null && !filter.isEmpty()) out.put("filter", filter.save(level.registryAccess()));
    }

    @Override
    public void pasteSettings(CompoundTag in, Mirror mirror, Rotation rotation) {
        if (level != null) setFilter(ItemStack.parseOptional(level.registryAccess(), in.getCompound("filter")));
    }

    /** Takes one piece of fuel, unless it has plenty. */
    boolean feed(ItemStack stack) {
        int ticks = burnTicks(stack);
        if (ticks <= 0 || fuel > 4 * Math.max(ticks, 1600)) return false;
        fuel += ticks;
        setChanged();
        return true;
    }

    /** What it holds, which it no longer does. */
    ItemStack takeCarried() {
        ItemStack out = carried;
        carried = ItemStack.EMPTY;
        return out;
    }

    Component status() {
        ArmKind kind = kind();
        if (stopped) return Txt.of("arm.stopped", "Stopped by a redstone signal");
        if (!allowed) return Txt.of("arm.held", "Held by its signal cable");
        if (kind.burns()) {
            return fuel <= 0 ? Txt.of("arm.no_fuel", "Out of fuel") : Txt.of("arm.fuel", "Fuel for %s more swings", Math.max(1, fuel / kind.cycle));
        }
        if (satisfaction < MIN_POWER) return Txt.of("arm.no_power", "No power here");
        if (phase == Phase.DROP) return Txt.of("arm.blocked", "Waiting for room to put down %s", carried.getHoverName());
        return Txt.of("arm.power", "Running at %s%% power", Math.round(satisfaction * 100));
    }

    static int burnTicks(ItemStack stack) {
        return stack.isEmpty() ? 0 : AbstractFurnaceBlockEntity.getFuel().getOrDefault(stack.getItem(), 0);
    }

    // ------------------------------------------------------------------ for the renderer

    /** Where in the `swing` animation the arm is: 0 over the pickup, 0.5 over the drop, 1 back again. */
    public float swing(float partialTick) {
        if (level == null) return 0;
        double now = BeltWorld.of(level).clock(partialTick);
        while (!coming.isEmpty() && coming.peek().start <= now) shown = coming.poll();
        float t = (float) Mth.clamp((now - shown.start) / shown.length, 0, 1);
        return switch (shown.phase) {
            case WAIT -> 0;
            case OVER -> t * 0.5f;
            case DROP -> 0.5f;
            case BACK -> 0.5f + t * 0.5f;
        };
    }

    /** 1 while it swings, then down to 0 in half a second: how brightly its lamp or fire burns. */
    public float activity(float partialTick) {
        if (level == null || shown == IDLE) return 0;
        double still = BeltWorld.of(level).clock(partialTick) - shown.start - shown.length;
        return (float) Mth.clamp(1 - still / 10, 0, 1);
    }

    /** What hangs on the hand in the pose {@link #swing} gave last. */
    public ItemStack shownItem() {
        return shown.carried;
    }

    private void show(Swing s) {
        Swing last = coming.isEmpty() ? shown : coming.peekLast();
        if (last.phase == s.phase && last.start == s.start) return;
        if (shown == IDLE || s.phase == Phase.WAIT || s.phase == Phase.DROP) {
            coming.clear();
            shown = s;
        } else {
            coming.add(s);
        }
    }

    // ------------------------------------------------------------------ saving

    @Override
    protected void saveAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.saveAdditional(tag, registries);
        tag.putByte("phase", (byte) phase.ordinal());
        tag.putShort("len", (short) length);
        tag.putShort("left", (short) left);
        if (!carried.isEmpty()) tag.put("item", carried.save(registries));
        if (!filter.isEmpty()) tag.put("filter", filter.save(registries));
        if (fuel > 0) tag.putInt("fuel", fuel);
    }

    @Override
    protected void loadAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.loadAdditional(tag, registries);
        phase = PHASES[Mth.clamp(tag.getByte("phase"), 0, PHASES.length - 1)];
        length = Math.max(1, tag.getShort("len"));
        left = tag.getShort("left");
        carried = ItemStack.parseOptional(registries, tag.getCompound("item"));
        filter = ItemStack.parseOptional(registries, tag.getCompound("filter"));
        fuel = tag.getInt("fuel");
        if (level != null && level.isClientSide && tag.contains("start")) {
            BeltWorld.of(level).hear(tag.getLong("tick"));
            show(new Swing(phase, tag.getLong("start"), length, carried));
        }
    }

    @Override
    public CompoundTag getUpdateTag(HolderLookup.Provider registries) {
        CompoundTag tag = saveCustomOnly(registries);
        tag.remove("fuel");
        if (level != null) {
            long now = BeltWorld.of(level).ticks();
            tag.putLong("tick", now);
            tag.putLong("start", start >= 0 ? start : now - (length - left));
        }
        return tag;
    }

    @Override
    public Packet<ClientGamePacketListener> getUpdatePacket() {
        return ClientboundBlockEntityDataPacket.create(this);
    }
}

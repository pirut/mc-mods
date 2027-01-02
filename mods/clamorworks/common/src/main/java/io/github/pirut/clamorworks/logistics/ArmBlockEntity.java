package io.github.pirut.clamorworks.logistics;

import io.github.pirut.clamorworks.core.Hand;
import io.github.pirut.clamorworks.core.TechTree;
import io.github.pirut.clamorworks.machine.Fuel;
import io.github.pirut.clamorworks.machine.Txt;
import io.github.pirut.clamorworks.skarn.Din;
import io.github.pirut.clamorworks.team.Teams;
import io.github.pirut.clamorworks.world.Builder;
import io.github.pirut.clamorworks.world.Chunks;
import io.github.pirut.clamorworks.world.Hum;
import io.github.pirut.clamorworks.world.ItemPort;
import io.github.pirut.clamorworks.world.PowerNode;
import io.github.pirut.clamorworks.world.SignalPort;
import io.github.pirut.clamorworks.world.Sounds;
import io.github.pirut.clamorworks.world.Stacks;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Predicate;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.ClientGamePacketListener;
import net.minecraft.network.protocol.game.ClientboundBlockEntityDataPacket;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.Mth;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.BaseRailBlock;
import net.minecraft.world.level.block.Mirror;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;

/**
 * A loader arm at work: waits over the pickup, picks, swings over, drops, swings back. Only the two swings are sent to
 * clients (with how long they take), which is all the animation needs: between them the arm stands still at one end.
 * What it holds while it stands is sent too, now and then, when it fills its hand or puts a pile down bit by bit.
 */
public final class ArmBlockEntity extends BlockEntity implements PowerNode, Builder, SignalPort {
    public enum Phase { WAIT, OVER, DROP, BACK }

    /** Burner arms refuel themselves from what they carry once less than this is left. */
    private static final int LOW_FUEL = 200;
    /** Below this share of the power it needs, an arm doesn't start a swing. */
    private static final double MIN_POWER = 0.1;
    /** An arm that waits looks ever more seldom, but never later than this. In ticks. */
    private static final int LONGEST_REST = 8;
    /** Ticks between two messages about a hand that fills or empties while the arm stands still. */
    private static final int TELL_EVERY = 4;
    /** More swings than that are never waiting to be shown, except for an arm that nobody looks at. */
    private static final int MOST_COMING = 6;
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
    /** What it last took from or put down on was a belt. */
    private boolean atBelt;
    /** Ticks until an arm that found nothing to do looks again, and how long it has found nothing. */
    private int rest, idle;
    /** Filling its hand: ticks since the first piece, and since the last one. */
    private int waited, quiet;
    /** What the clients were last told it holds, and when. */
    private int toldCount;
    private long toldAt;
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
                if (!carried.isEmpty()) {
                    if (ready(level, pos, kind)) gather(level, pos, kind);
                    return;
                }
                idle++;
                if (rest > 0) rest--;
                else if (ready(level, pos, kind) && !pick(level, pos, kind)) pause(kind == ArmKind.QUICK ? 0 : 1);
            }
            case OVER -> {
                burn(kind);
                if (--left > 0) return;
                phase = Phase.DROP;
                rest = idle = 0;
                drop(level, pos, kind);
            }
            case DROP -> {
                idle++;
                if (rest > 0) rest--;
                else if (!signalled(level, pos)) drop(level, pos, kind);
            }
            case BACK -> {
                burn(kind);
                if (--left > 0) return;
                phase = Phase.WAIT;
                rest = idle = 0;
                // Straight on with the next one, or a full belt would only ever see half the arm's speed
                if (ready(level, pos, kind)) pick(level, pos, kind);
            }
        }
    }

    /**
     * Found nothing to do. What lies on a belt is gone again in a moment, so there it goes on looking; anything else can wait a quarter as
     * long as it has waited already, which nobody notices, and saves most of the work of an arm between two full chests.
     */
    private void pause(int least) {
        rest = atBelt ? least : Math.min(LONGEST_REST, Math.max(least, idle / 4));
    }

    private boolean ready(ServerLevel level, BlockPos pos, ArmKind kind) {
        return !signalled(level, pos) && (kind.burns() || satisfaction >= MIN_POWER);
    }

    /** The most it takes of a kind at a swing. */
    private int hand(ServerLevel level, ArmKind kind, ItemStack of) {
        return Math.min(kind.hand(Teams.research(this).bonus(TechTree.ARM_LOAD)), of.getMaxStackSize());
    }

    private boolean pick(ServerLevel level, BlockPos pos, ArmKind kind) {
        Direction facing = facing(), back = facing.getOpposite();
        ItemPort from = Ports.at(level, pos.relative(back, kind.reach), facing);
        atBelt = from instanceof BeltBlockEntity;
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
        // A chest full of one kind is one question
        List<ItemStack> refused = new ArrayList<>();
        Predicate<ItemStack> want = s -> {
            if (!filter.isEmpty() && !ItemStack.isSameItem(filter, s)) return false;
            for (ItemStack no : refused) if (ItemStack.isSameItemSameComponents(no, s)) return false;
            ItemStack one = s.copyWithCount(1);
            if (to.insert(one, dx, dz, true).isEmpty()) return true;
            refused.add(one);
            return false;
        };
        ItemStack seen = from.extract(want, 1, true);
        if (seen.isEmpty()) return false;
        int goal = Math.max(1, to.room(seen, hand(level, kind, seen), dx, dz));
        ItemStack got = take(from, seen.copyWithCount(1), goal);
        if (got.isEmpty()) return false;
        setChanged();
        if (kind.burns() && fuel < LOW_FUEL && burnTicks(got) > 0) {
            fuel += burnTicks(got);
            got.shrink(1);
            if (got.isEmpty()) return true;
        }
        carried = got;
        waited = quiet = 0;
        if (Hand.full(got.getCount(), goal, 0, kind.patience, 0)) leave(level, pos, kind);
        else tell(level, true);
        return true;
    }

    /** Takes more of what it holds, until its hand is full or it has waited long enough. */
    private void gather(ServerLevel level, BlockPos pos, ArmKind kind) {
        Direction facing = facing(), back = facing.getOpposite();
        ItemPort from = Ports.at(level, pos.relative(back, kind.reach), facing), to = Ports.at(level, pos.relative(facing, kind.reach), back);
        int has = carried.getCount(), goal = hand(level, kind, carried);
        if (to != null) goal = to.room(carried, Math.max(has, goal), facing.getStepX(), facing.getStepZ());
        waited++;
        quiet++;
        if (from != null && has < goal) {
            ItemStack more = take(from, carried.copyWithCount(1), goal - has);
            if (!more.isEmpty()) {
                carried.grow(more.getCount());
                quiet = 0;
                setChanged();
            }
        }
        if (from == null || Hand.full(carried.getCount(), goal, quiet, kind.patience, waited)) leave(level, pos, kind);
        else tell(level, false);
    }

    /** Up to {@code most} pieces of exactly this kind, from as many slots as it takes. */
    private static ItemStack take(ItemPort from, ItemStack kind, int most) {
        int n = 0;
        while (n < most) {
            int got = from.extract(s -> ItemStack.isSameItemSameComponents(kind, s), most - n, false).getCount();
            if (got <= 0) break;
            n += got;
        }
        return n == 0 ? ItemStack.EMPTY : kind.copyWithCount(n);
    }

    private void leave(ServerLevel level, BlockPos pos, ArmKind kind) {
        swing(level, kind, Phase.OVER);
        Din.emit(level, pos, kind.din);
    }

    /** Puts down what there is room for. The rest stays in its hand until there is room for that too. */
    private void drop(ServerLevel level, BlockPos pos, ArmKind kind) {
        if (!carried.isEmpty()) {
            Direction facing = facing();
            ItemPort to = Ports.at(level, pos.relative(facing, kind.reach), facing.getOpposite());
            int had = carried.getCount();
            atBelt = to instanceof BeltBlockEntity;
            if (to != null) carried = to.insert(carried, facing.getStepX(), facing.getStepZ(), false);
            if (carried.getCount() != had) {
                setChanged();
                idle = 0;
            }
            if (!carried.isEmpty()) {
                pause(0);
                tell(level, false);
                return;
            }
        }
        swing(level, kind, Phase.BACK);
    }

    private void swing(ServerLevel level, ArmKind kind, Phase next) {
        double bonus = Math.max(0, Teams.research(this).bonus(TechTree.ARM_SPEED));
        double speed = (1 + bonus) * (kind.burns() ? 1 : Mth.clamp(satisfaction, MIN_POWER, 1));
        phase = next;
        length = left = Math.max(1, (int) Math.round(kind.cycle / 2.0 / speed));
        start = BeltWorld.of(level).ticks();
        setChanged();
        send();
    }

    /** Shows the clients how many it holds while it stands still; not every tick. */
    private void tell(ServerLevel level, boolean now) {
        if (carried.getCount() == toldCount || !now && level.getGameTime() - toldAt < TELL_EVERY) return;
        length = 1;
        left = 0;
        start = BeltWorld.of(level).ticks();
        send();
    }

    private void send() {
        toldCount = carried.getCount();
        toldAt = level == null ? 0 : level.getGameTime();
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
        // One nobody can see or take out again must not be there
        if (level != null) setFilter(kind().filtered() ? Stacks.quietly(level.registryAccess(), in.getCompound("filter")) : ItemStack.EMPTY);
    }

    /** Takes one piece of fuel, unless it has plenty. What is left of it, such as a bucket, is up to whoever gives it. */
    boolean feed(ItemStack stack) {
        int ticks = fuelTicks(stack);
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

    /** What it does or waits for, while nothing keeps it from working. Yellow if somebody should see to it. */
    public Component doing(ServerLevel level) {
        Direction facing = facing(), back = facing.getOpposite();
        int reach = kind().reach;
        BlockPos behind = worldPosition.relative(back, reach), ahead = worldPosition.relative(facing, reach);
        ItemPort from = Ports.at(level, behind, facing), to = Ports.at(level, ahead, back);
        if (!carried.isEmpty()) {
            if (to == null) return nothing(level, ahead, Txt.of("look.now.arm_no_target", "Nothing in front of it to put things into"));
            if (phase == Phase.DROP && idle > 20) return Txt.of("look.now.arm_stuck", "No room in front of it for %s", carried.getHoverName()).withStyle(ChatFormatting.YELLOW);
            return carried.getCount() == 1 ? Txt.of("look.now.arm_moving", "Moving %s", carried.getHoverName())
                    : Txt.of("look.now.arm_moving_many", "Moving %s %s", carried.getCount(), carried.getHoverName());
        }
        if (from == null) return nothing(level, behind, Txt.of("look.now.arm_no_source", "Nothing behind it to take from"));
        if (to == null) return nothing(level, ahead, Txt.of("look.now.arm_no_target", "Nothing in front of it to put things into"));
        if (idle > 20 && !from.extract(s -> filter.isEmpty() || ItemStack.isSameItem(filter, s), 1, true).isEmpty()) {
            return Txt.of("look.now.arm_full", "No room in front of it for what is behind it");
        }
        return filter.isEmpty() ? Txt.of("look.now.arm_waiting", "Waiting for items behind it") : Txt.of("look.now.arm_filter", "Waiting for %s", filter.getHoverName());
    }

    /** No container there. On rails that is only a matter of time. */
    private static Component nothing(ServerLevel level, BlockPos pos, MutableComponent line) {
        BlockState there = Chunks.state(level, pos);
        return there != null && there.getBlock() instanceof BaseRailBlock ? Txt.of("look.now.arm_train", "Waiting for a train") : line.withStyle(ChatFormatting.YELLOW);
    }

    /** How long it runs on this. */
    static int fuelTicks(ItemStack stack) {
        return Fuel.ticks(stack);
    }

    /** The same, for what it takes by itself: nothing that leaves something behind, for which it has no place. */
    private static int burnTicks(ItemStack stack) {
        return stack.getItem().hasCraftingRemainingItem() ? 0 : fuelTicks(stack);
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

    /** Each way is a sound: over, and lighter back. */
    private void heard(Swing s) {
        if (s.phase != Phase.OVER && s.phase != Phase.BACK) return;
        Sounds.Sound sound = switch (kind()) {
            case BURNER -> Sounds.ARM_BURNER;
            case SWING -> Sounds.ARM_SWING;
            case LONG -> Sounds.ARM_LONG;
            case QUICK -> Sounds.ARM_QUICK;
            case BULK -> Sounds.ARM_BULK;
        };
        boolean over = s.phase == Phase.OVER;
        Hum.tap(level, worldPosition, sound, over ? 1 : 0.45f, (over ? 0.95f : 1.05f) + 0.08f * level.random.nextFloat());
    }

    private void show(Swing s) {
        Swing last = coming.isEmpty() ? shown : coming.peekLast();
        if (last.phase == s.phase && last.start == s.start && last.carried.getCount() == s.carried.getCount()) return;
        if (shown != IDLE && last.start != s.start && level != null) heard(s);
        if (shown == IDLE) shown = s;
        else coming.add(s);
        // Nobody asks an arm out of sight how it stands
        while (coming.size() > MOST_COMING) shown = coming.poll();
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

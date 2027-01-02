package io.github.pirut.clamorworks.machine;

import io.github.pirut.clamorworks.core.Category;
import io.github.pirut.clamorworks.core.Fluid;
import io.github.pirut.clamorworks.core.MachineSpec;
import io.github.pirut.clamorworks.core.PowerNet;
import io.github.pirut.clamorworks.core.Recipe;
import io.github.pirut.clamorworks.core.Recipes;
import io.github.pirut.clamorworks.core.TechTree;
import io.github.pirut.clamorworks.core.logic.Sig;
import io.github.pirut.clamorworks.core.plate.Tuning;
import io.github.pirut.clamorworks.heat.Plates;
import io.github.pirut.clamorworks.logistics.FluidGrid;
import io.github.pirut.clamorworks.logistics.PowerGrid;
import io.github.pirut.clamorworks.skarn.Din;
import io.github.pirut.clamorworks.team.Teams;
import io.github.pirut.clamorworks.world.Builder;
import io.github.pirut.clamorworks.world.FluidPort;
import io.github.pirut.clamorworks.world.ItemPort;
import io.github.pirut.clamorworks.world.Packs;
import io.github.pirut.clamorworks.world.PlateHolder;
import io.github.pirut.clamorworks.world.PowerNode;
import io.github.pirut.clamorworks.world.SignalPort;
import io.github.pirut.clamorworks.world.Works;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Predicate;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.NonNullList;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.ClientGamePacketListener;
import net.minecraft.network.protocol.game.ClientboundBlockEntityDataPacket;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.Mth;
import net.minecraft.world.Container;
import net.minecraft.world.ContainerHelper;
import net.minecraft.world.Containers;
import net.minecraft.world.MenuProvider;
import net.minecraft.world.WorldlyContainer;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.ContainerData;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Mirror;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import org.jetbrains.annotations.Nullable;

/**
 * Every machine. The numbers come from its {@link MachineSpec}, what it does from its {@link Work}; this class has what
 * they share: slots, fuel, tanks, power, loudness, saving, and telling clients how it runs.
 *
 * <p>Slots are the inputs, then fuel (if it burns any), then the outputs.
 */
public final class MachineBlockEntity extends BlockEntity implements WorldlyContainer, ItemPort, PowerNode, PlateHolder, MenuProvider, Builder, SignalPort, Packs, FluidPort {
    /** Numbers an open screen is sent; see {@link #data}. Each travels as 16 bits. */
    public static final int D_PROGRESS = 0, D_POWER = 1, D_STATUS = 2, D_ARG = 3, D_BURN = 4, D_TANKS = 5, D_RECIPE = 11, D_COUNT = 12, D_POS = 13,
            D_DEMAND = 18, D_SUPPLY = 19, D_BANK = 20,
            // Heavy industry: the bonus bar, pace, power, extra and noise in percent, and whatever else a machine has a dial for
            D_BONUS = 21, D_PACE = 22, D_USE = 23, D_EXTRA = 24, D_NOISE = 25, D_DIAL = 26, DIALS = 3, DATA_SIZE = 29;
    /** In place of a recipe's number: one of the crafting table's, which the block entity on the client knows by name. */
    public static final int CRAFT_RECIPE = 0xFFFF;
    /** Most tanks a machine has. */
    public static final int MAX_TANKS = 3;
    /** Ticks between two exchanges with the pipes, and how much can go through in one. */
    private static final int FLOW_EVERY = FluidGrid.ROUND;

    private final MachineSpec spec;
    private final int fuelSlot, firstOutput;
    private final NonNullList<ItemStack> items;
    private final int[] allSlots;
    private final Work work;
    private final NonNullList<ItemStack> plates;

    // Server
    private double satisfaction, used, din;
    private int burn, burnFull;
    private Status status = Status.IDLE;
    private int statusArg;
    private double rate;
    /** What plates, masts and research make of it, as of a moment ago. */
    private Tuning tuning = Tuning.NONE;
    private double speed, hush = 1, hunger;
    /** The network it hangs on, as of a moment ago. */
    private PowerGrid.Stats grid = PowerGrid.Stats.NONE;
    private boolean changed = true;
    /** By its condition on a signal cable. */
    private boolean allowed = true;
    /** Seconds without fuel or wire since it last ran; -1 if it never did, or that has been told. */
    private int idle = -1;
    private long lastSent = -100;
    private int sentRate = -1, sentWindow = -1, lastSignal = -1;

    // Client
    private final MachineClientState client;

    public MachineBlockEntity(BlockPos pos, BlockState state) {
        super(MachineContent.ENTITY.get(), pos, state);
        spec = state.getBlock() instanceof MachineBlock b ? b.spec() : MachineSpec.SUNPLATE;
        fuelSlot = spec.fuel() ? spec.inputs() : -1;
        firstOutput = spec.inputs() + (spec.fuel() ? 1 : 0);
        items = NonNullList.withSize(firstOutput + spec.outputs(), ItemStack.EMPTY);
        allSlots = new int[items.size()];
        for (int i = 0; i < allSlots.length; i++) allSlots[i] = i;
        plates = NonNullList.withSize(spec.plates(), ItemStack.EMPTY);
        speed = spec.speed();
        work = Work.of(this);
        client = new MachineClientState(this);
    }

    public MachineSpec spec() {
        return spec;
    }

    Work work() {
        return work;
    }

    /** What moves and shines on the client. */
    public MachineClientState client() {
        return client;
    }

    public Direction facing() {
        return getBlockState().getValue(MachineBlock.FACING);
    }

    /** The recipe it is set to or working on, on either side. */
    @Nullable
    public Recipe recipe() {
        return work.recipe();
    }

    /** One of what it makes, or EMPTY: for the sign on its front, on either side. */
    public ItemStack product() {
        return work.product();
    }

    /** One of what it is working on, or EMPTY: to be seen in the machine, on either side. */
    public ItemStack workpiece() {
        return work.workpiece();
    }

    // ------------------------------------------------------------------ ticking

    static void serverTick(Level level, BlockPos pos, BlockState state, MachineBlockEntity m) {
        m.tick((ServerLevel) level, level.getGameTime() + (pos.asLong() * 31 >>> 7 & 63));
    }

    private void tick(ServerLevel level, long time) {
        if (time % 20 == 0) {
            grid = PowerGrid.statsAt(level, worldPosition);
            tune(level);
        }
        if (time % FLOW_EVERY == 0) flow(level);
        rate = 0;
        // A reactor can't just stand still: it sees to being switched off by itself
        if (allowed || spec.category() == Category.REACTOR) {
            Works.from(worldPosition);
            work.tick(level);
            Works.done();
        } else {
            halt(Status.HELD, 0);
        }
        din += work.din() * hush * rate;
        if (time % 20 == 0) {
            if (din > 0) Din.emit(level, worldPosition, din);
            din = 0;
            if (rate > 0) level.blockEntityChanged(worldPosition);
            // Ran a while ago and has stood without fuel or wire since: somebody forgot it. One that never ran is no news
            if (rate > 0) idle = 0;
            else if ((status == Status.NO_FUEL || status == Status.NO_WIRE) && idle >= 0 && ++idle >= 8) {
                idle = -1;
                Works.alert(level, worldPosition, status == Status.NO_FUEL ? Works.Alert.NO_FUEL : Works.Alert.NO_POWER, getBlockState().getBlock().getName());
            }
            switch (spec.category()) {
                // Nothing that could stand still
                case BELL, FLYWHEEL, MAST, HUSH, DYNAMO, NONE -> {
                }
                default -> Works.runs(level, worldPosition, getBlockState().getBlock(), status.ordinal(), statusArg, rate);
            }
        }
        if (time % 8 == 0) signal(level);
        sync(level);
    }

    static void clientTick(Level level, BlockPos pos, BlockState state, MachineBlockEntity m) {
        m.client.tick(level);
    }

    /** From {@link Work}: it ran this tick, at 0..1 of its full pace. */
    void run(double pace) {
        run(Status.WORKING, 0, pace);
    }

    void run(Status as, int arg, double pace) {
        status = as;
        statusArg = arg;
        rate = Mth.clamp(pace, 0, 1);
    }

    /** From {@link Work}: it stood still this tick, and why. */
    void halt(Status why, int arg) {
        status = why;
        statusArg = arg;
        rate = 0;
    }

    /** From {@link Work}: there is work but no power. */
    void haltForPower() {
        halt(grid.connected() ? Status.NO_POWER : Status.NO_WIRE, 0);
    }

    /** 0..1 of its full pace, by the power it gets. Machines that need none always run at 1. */
    double power() {
        return spec.powerUse() <= 0 ? 1 : satisfaction < 0.01 ? 0 : satisfaction;
    }

    /** 0..1 of what it could make that was drawn last tick. */
    double used() {
        return used;
    }

    /** What an engine makes right now, in power. */
    double making() {
        return rate * spec.powerMake();
    }

    Status status() {
        return status;
    }

    int statusArg() {
        return statusArg;
    }

    /** Something the client should know changed. */
    void changed() {
        changed = true;
    }

    // ------------------------------------------------------------------ fuel

    /** Burns one tick of fuel, lighting the next piece if the last is spent. False when there is none. */
    @SuppressWarnings("deprecation")
    boolean burn() {
        if (burn <= 0) {
            ItemStack fuel = items.get(fuelSlot);
            int ticks = Fuel.ticks(fuel);
            if (ticks <= 0) return false;
            burn = burnFull = ticks;
            Item left = fuel.getItem().getCraftingRemainingItem();
            Works.used(level, fuel.getItem(), 1);
            fuel.shrink(1);
            if (fuel.isEmpty() && left != null) items.set(fuelSlot, new ItemStack(left));
            setChanged();
        }
        hunger += tuning.power();
        int ate = (int) hunger;
        hunger -= ate;
        burn = Math.max(0, burn - ate);
        return true;
    }

    boolean hasFuel() {
        return burn > 0 || Fuel.ticks(items.get(fuelSlot)) > 0;
    }

    // ------------------------------------------------------------------ slots, for Work

    ItemStack input(int i) {
        return items.get(i);
    }

    ItemStack output(int i) {
        return items.get(firstOutput + i);
    }

    boolean fits(int output, Item item, int count) {
        ItemStack have = output(output);
        return have.isEmpty() || have.is(item) && have.getCount() + count <= have.getMaxStackSize();
    }

    boolean fits(int output, ItemStack stack) {
        ItemStack have = output(output);
        return have.isEmpty() || ItemStack.isSameItemSameComponents(have, stack) && have.getCount() + stack.getCount() <= have.getMaxStackSize();
    }

    /** Something it made. Call {@link #fits} first. */
    void put(int output, ItemStack stack) {
        Works.made(level, stack);
        ItemStack have = output(output);
        if (have.isEmpty()) items.set(firstOutput + output, stack);
        else have.grow(stack.getCount());
        setChanged();
    }

    /** After a change of recipe: moves every ingredient to the slot it now belongs in, and gives back (or drops) the rest. */
    void sortInputs(@Nullable Player player) {
        for (int i = 0; i < spec.inputs(); i++) {
            ItemStack s = items.get(i);
            if (s.isEmpty() || work.takes(i, s)) continue;
            items.set(i, ItemStack.EMPTY);
            for (int j = 0; j < spec.inputs() && !s.isEmpty(); j++) s = into(j, s, s.getMaxStackSize(), false);
            if (s.isEmpty()) continue;
            if (player != null) player.getInventory().placeItemBackInInventory(s);
            else if (level != null) Containers.dropItemStack(level, worldPosition.getX(), worldPosition.getY() + spec.height(), worldPosition.getZ(), s);
        }
        setChanged();
    }

    /** {@link #pack} was called: what is left in here is on the item already. */
    private boolean packed;

    @Override
    public void pack(ItemStack item) {
        keep(item, true);
        packed = true;
    }

    /** Puts on its item what stays in it: everything but things if it is picked up {@code whole}, otherwise only its wear. */
    void keep(ItemStack item, boolean whole) {
        CompoundTag tag = new CompoundTag(), w = new CompoundTag();
        work.keep(w, whole);
        if (!w.isEmpty()) tag.put("work", w);
        boolean wet = false;
        for (Tank t : work.tanks()) wet |= t.fluid != null && t.amount > 0;
        if (whole && wet) tag.put("tanks", saveTanks());
        BlockItem.setBlockEntityData(item, getType(), tag);
    }

    /** What drops when it is broken, besides what is in its slots. */
    List<ItemStack> spill() {
        return packed ? List.of() : work.spill(true);
    }

    /** All the things inside go to a player: the spanner picked the machine up. The rest stays with it, see {@link #pack}. */
    void emptyInto(Player player) {
        for (ItemStack s : work.spill(false)) player.getInventory().placeItemBackInInventory(s);
        for (int i = 0; i < items.size(); i++) {
            ItemStack s = items.get(i);
            items.set(i, ItemStack.EMPTY);
            if (!s.isEmpty()) player.getInventory().placeItemBackInInventory(s);
        }
        for (int i = 0; i < plates.size(); i++) {
            ItemStack s = plates.get(i);
            plates.set(i, ItemStack.EMPTY);
            if (!s.isEmpty()) player.getInventory().placeItemBackInInventory(s);
        }
    }

    /** Turns what it has to turn, whoever asks (demo world): a reactor's drive, 0 to 5. */
    public void turn(int to) {
        work.turn(to);
    }

    // ------------------------------------------------------------------ tuning

    @Override
    public int plateSlots() {
        return plates.size();
    }

    @Override
    public ItemStack plate(int slot) {
        return plates.get(slot);
    }

    @Override
    public void setPlate(int slot, ItemStack plate) {
        plates.set(slot, plate);
        setChanged();
        changed();
        if (level instanceof ServerLevel server) tune(server);
    }

    @Override
    public Tuning tuning() {
        return tuning;
    }

    /** Its plates, to be dropped when it is broken, and for a mast to share. */
    NonNullList<ItemStack> plateItems() {
        return plates;
    }

    private void tune(ServerLevel level) {
        TechState r = Teams.research(this);
        tuning = Plates.tune(level, worldPosition, spec, plates, r.bonus(TechTree.PLATES));
        // Only what can be tuned gets faster by research too: engines and the like have their own numbers
        speed = spec.speed() * tuning.speed() * (spec.plates() > 0 ? 1 + r.bonus(TechTree.WORK_SPEED) : 1);
        hush = tuning.noise() / (1 + r.bonus(TechTree.HUSH));
    }

    /** {@link MachineSpec#speed()} with plates, masts and research. For {@link Work}. */
    double speed() {
        return speed;
    }

    /** What comes on top of each thing made, as a fraction. */
    double extra() {
        return tuning.extra();
    }

    /** The lode blocks a drill standing at {@code base} digs, on either side. */
    public static List<BlockPos> lodesUnder(BlockGetter level, BlockPos base, MachineSpec spec) {
        return DrillWork.under(level, base, spec);
    }

    // ------------------------------------------------------------------ pipes

    private void flow(ServerLevel level) {
        Tank[] tanks = work.tanks();
        if (tanks.length == 0) return;
        FluidGrid grid = FluidGrid.of(level);
        for (Tank t : tanks) {
            if (t.fluid == null) continue;
            if (!t.out) grid.ask(worldPosition, t.fluid, t);
            else if (t.amount > 0) t.amount -= grid.push(worldPosition, t.fluid, Math.min(Tank.FLOW, t.amount));
            else grid.offer(worldPosition, t.fluid);
        }
    }

    // ------------------------------------------------------------------ signal cables

    @Override
    public boolean takesCondition() {
        return takesCondition(spec);
    }

    /** Everything but the bell, which is rung by hand, and what makes or keeps power by itself. */
    public static boolean takesCondition(MachineSpec spec) {
        return switch (spec.category()) {
            case BELL, SUN, FLYWHEEL, DYNAMO -> false;
            default -> true;
        };
    }

    @Override
    public void conditionChanged(boolean met) {
        allowed = met;
        changed();
    }

    /** False while its condition on a signal cable isn't met. */
    boolean allowed() {
        return allowed;
    }

    /** What is inside: items, fluids, stored power; and how the work goes. */
    @Override
    public void writeSignals(Out out) {
        for (ItemStack s : items) out.item(s);
        for (Tank t : work.tanks()) if (t.fluid != null) out.fluid(t.fluid, t.amount);
        if (capacity() > 0) {
            out.add(Sig.POWER_STORED, Math.round(stored()));
            out.add(Sig.POWER_ROOM, Math.round(capacity()));
        }
        if (rate > 0) out.add(Sig.WORKING, 1);
        out.add(Sig.PROGRESS, Mth.floor(Mth.clamp(work.progress(), 0, 1) * 100));
    }

    // ------------------------------------------------------------------ power

    @Override
    public double demand() {
        return spec.powerUse() > 0 && allowed && work.wantsPower() ? spec.powerUse() * tuning.power() : 0;
    }

    @Override
    public double supply() {
        // Held by its condition it uses no steam, so it makes nothing either
        return allowed ? work.supply() : 0;
    }

    @Override
    public int powerTurn() {
        return switch (spec.category()) {
            case TURBINE -> PowerNet.TURBINES;
            case SUN, LAVA, DYNAMO -> PowerNet.SUN;
            default -> PowerNet.ENGINES;
        };
    }

    @Override
    public double stored() {
        return work.stored();
    }

    @Override
    public double capacity() {
        return work.capacity();
    }

    @Override
    public void addStored(double delta) {
        work.addStored(delta);
    }

    @Override
    public void powerTick(double satisfaction, double used) {
        this.satisfaction = satisfaction;
        this.used = used;
    }

    // ------------------------------------------------------------------ arms

    @Override
    public ItemStack extract(Predicate<ItemStack> want, int max, boolean simulate) {
        for (int i = firstOutput; i < items.size(); i++) {
            ItemStack got = give(i, want, max, simulate);
            if (!got.isEmpty()) return got;
        }
        // And what fuel leaves behind, the bucket of a bucket of lava, or the slot would be stuck for good
        return fuelSlot >= 0 && Fuel.ticks(items.get(fuelSlot)) <= 0 ? give(fuelSlot, want, max, simulate) : ItemStack.EMPTY;
    }

    private ItemStack give(int slot, Predicate<ItemStack> want, int max, boolean simulate) {
        ItemStack have = items.get(slot);
        int n = Math.min(max, have.getCount());
        if (n <= 0 || !want.test(have)) return ItemStack.EMPTY;
        return simulate ? have.copyWithCount(n) : removeItem(slot, n);
    }

    @Override
    public ItemStack insert(ItemStack stack, int stepX, int stepZ, boolean simulate) {
        ItemStack left = stack;
        // Keep a few pieces of fuel before anything else: coal is an ingredient too
        if (fuelSlot >= 0 && Fuel.ticks(stack) > 0) left = into(fuelSlot, left, 5, simulate);
        for (int i = 0; i < spec.inputs() && !left.isEmpty(); i++) left = into(i, left, work.wants(i, left), simulate);
        return left;
    }

    /** Puts as much as fits under {@code cap} into a slot and returns the rest; the given stack is never changed. */
    private ItemStack into(int slot, ItemStack stack, int cap, boolean simulate) {
        if (stack.isEmpty() || !canPlaceItem(slot, stack)) return stack;
        ItemStack have = items.get(slot);
        if (!have.isEmpty() && !ItemStack.isSameItemSameComponents(have, stack)) return stack;
        int n = Math.min(stack.getCount(), Math.min(cap, stack.getMaxStackSize()) - have.getCount());
        if (n <= 0) return stack;
        if (!simulate) {
            if (have.isEmpty()) items.set(slot, stack.copyWithCount(n));
            else have.grow(n);
            setChanged();
        }
        return n == stack.getCount() ? ItemStack.EMPTY : stack.copyWithCount(stack.getCount() - n);
    }

    // ------------------------------------------------------------------ pipes of other mods, which reach into its tanks; ours go by the grid

    @Override
    public List<Content> contents() {
        List<Content> out = new ArrayList<>();
        for (Tank t : work.tanks()) out.add(new Content(t.fluid, t.amount, t.capacity));
        return out;
    }

    /** Into what it uses: only what it is set to, or works on. */
    @Override
    public int fill(Fluid f, int n, boolean simulate) {
        int in = 0;
        for (Tank t : work.tanks()) {
            int part = t.out || t.fluid != f ? 0 : Math.min(n - in, t.room());
            if (part <= 0) continue;
            in += part;
            if (!simulate) t.amount += part;
        }
        if (!simulate && in > 0) setChanged();
        return in;
    }

    /** Out of what it makes. */
    @Override
    public int drain(Fluid f, int n, boolean simulate) {
        int out = 0;
        for (Tank t : work.tanks()) {
            int part = t.out && t.fluid == f ? Math.min(n - out, t.amount) : 0;
            if (part <= 0) continue;
            out += part;
            if (!simulate) t.amount -= part;
        }
        if (!simulate && out > 0) setChanged();
        return out;
    }

    // ------------------------------------------------------------------ container: menus, hoppers, comparators

    /** Slots in the menu and for hoppers, whoever asks. */
    public int inputSlots() {
        return spec.inputs();
    }

    /** -1 if it burns nothing. */
    public int fuelSlot() {
        return fuelSlot;
    }

    public int firstOutputSlot() {
        return firstOutput;
    }

    static int slotCount(MachineSpec spec) {
        return spec.inputs() + (spec.fuel() ? 1 : 0) + spec.outputs();
    }

    @Override
    public int getContainerSize() {
        return items.size();
    }

    @Override
    public boolean isEmpty() {
        for (ItemStack s : items) if (!s.isEmpty()) return false;
        return true;
    }

    @Override
    public ItemStack getItem(int slot) {
        return items.get(slot);
    }

    @Override
    public ItemStack removeItem(int slot, int amount) {
        ItemStack out = ContainerHelper.removeItem(items, slot, amount);
        if (!out.isEmpty()) setChanged();
        return out;
    }

    @Override
    public ItemStack removeItemNoUpdate(int slot) {
        return ContainerHelper.takeItem(items, slot);
    }

    @Override
    public void setItem(int slot, ItemStack stack) {
        items.set(slot, stack);
        stack.limitSize(getMaxStackSize(stack));
        setChanged();
    }

    @Override
    public boolean canPlaceItem(int slot, ItemStack stack) {
        if (slot == fuelSlot) return Fuel.ticks(stack) > 0;
        return slot < spec.inputs() && work.takes(slot, stack);
    }

    @Override
    public int[] getSlotsForFace(Direction side) {
        return allSlots;
    }

    @Override
    public boolean canPlaceItemThroughFace(int slot, ItemStack stack, @Nullable Direction side) {
        return canPlaceItem(slot, stack);
    }

    @Override
    public boolean canTakeItemThroughFace(int slot, ItemStack stack, Direction side) {
        // Outputs, and what is left of fuel (the bucket of a bucket of lava)
        return slot >= firstOutput || slot == fuelSlot && Fuel.ticks(stack) <= 0;
    }

    @Override
    public void clearContent() {
        items.clear();
    }

    @Override
    public boolean stillValid(Player player) {
        if (level == null || level.getBlockEntity(worldPosition) != this) return false;
        double reach = 8 + spec.radius();
        return player.distanceToSqr(worldPosition.getX() + 0.5, worldPosition.getY() + 0.5, worldPosition.getZ() + 0.5) <= reach * reach;
    }

    /** For comparators: how full its outputs (or its tank, its store) are. */
    int comparator() {
        int own = work.signal();
        return own >= 0 ? own : AbstractContainerMenu.getRedstoneSignalFromContainer(this);
    }

    /** Tells comparators round the whole footprint when the signal changed. */
    private void signal(ServerLevel level) {
        int now = comparator();
        if (now == lastSignal) return;
        lastSignal = now;
        int r = spec.radius();
        for (int y = 0; y < spec.height(); y++) {
            for (int x = -r; x <= r; x++) {
                for (int z = -r; z <= r; z++) {
                    if (Math.abs(x) < r && Math.abs(z) < r) continue;
                    BlockPos at = worldPosition.offset(x, y, z);
                    level.updateNeighbourForOutputSignal(at, level.getBlockState(at).getBlock());
                }
            }
        }
    }

    /** How many slots for tuning plates the screen shows: none until this class is a {@link PlateHolder}. */
    static int plateSlots(MachineSpec spec) {
        return PlateHolder.class.isAssignableFrom(MachineBlockEntity.class) ? spec.plates() : 0;
    }

    /** What is in them; null if there are none. */
    @Nullable
    Container plates() {
        return PlateBox.of(this);
    }

    // ------------------------------------------------------------------ menu

    /** What the open screen shows, on the server; the client's menu has a plain copy. */
    final ContainerData data = new ContainerData() {
        @Override
        public int get(int i) {
            if (i >= D_TANKS && i < D_TANKS + 2 * MAX_TANKS) {
                Tank[] tanks = work.tanks();
                int t = (i - D_TANKS) / 2;
                if (t >= tanks.length || tanks[t].fluid == null) return 0;
                return (i - D_TANKS) % 2 == 0 ? tanks[t].fluid.ordinal() + 1 : tanks[t].amount;
            }
            return switch (i) {
                case D_PROGRESS -> Mth.floor(Mth.clamp(work.progress(), 0, 1) * 1000);
                case D_POWER -> dial();
                case D_STATUS -> status.ordinal();
                case D_ARG -> statusArg;
                case D_BURN -> burnFull <= 0 ? 0 : 1000 * burn / burnFull;
                case D_RECIPE -> work.recipe() == null ? 0 : Crafts.isCraft(work.recipe()) ? CRAFT_RECIPE : Recipes.all().indexOf(work.recipe()) + 1;
                case D_COUNT -> work.count();
                case D_POS -> worldPosition.getX() & 0xFFFF;
                case D_POS + 1 -> worldPosition.getX() >> 16;
                case D_POS + 2 -> worldPosition.getY();
                case D_POS + 3 -> worldPosition.getZ() & 0xFFFF;
                case D_POS + 4 -> worldPosition.getZ() >> 16;
                case D_DEMAND -> (int) Math.min(32000, Math.ceil(grid.demand()));
                case D_SUPPLY -> (int) Math.min(32000, grid.supply());
                case D_BANK -> (int) Math.min(32000, grid.stored());
                case D_BONUS -> Mth.floor(Mth.clamp(work.bonus(), 0, 1) * 1000);
                case D_PACE -> (int) Math.round(100 * speed / spec.speed());
                case D_USE -> (int) Math.round(100 * tuning.power());
                case D_EXTRA -> (int) Math.round(100 * tuning.extra());
                case D_NOISE -> (int) Math.round(100 * hush);
                case D_DIAL, D_DIAL + 1, D_DIAL + 2 -> Mth.clamp(work.dial(i - D_DIAL), -32000, 32000);
                default -> 0;
            };
        }

        @Override
        public void set(int i, int value) {}

        @Override
        public int getCount() {
            return DATA_SIZE;
        }
    };

    /** 0..1000 on the power dial, or -1 with no wire: power got, output drawn, or how full. */
    private int dial() {
        if (spec.category() == Category.FLYWHEEL) return (int) (1000 * work.stored() / work.capacity());
        if (!grid.connected()) return -1;
        return (int) (1000 * (spec.powerMake() > 0 ? used : satisfaction));
    }

    @Override
    public Component getDisplayName() {
        return getBlockState().getBlock().getName();
    }

    @Nullable
    @Override
    public AbstractContainerMenu createMenu(int id, Inventory inventory, Player player) {
        return new MachineMenu(id, inventory, this);
    }

    /** From a menu, checked there: sets the recipe, or clears it with null. */
    boolean choose(@Nullable Recipe recipe, @Nullable Player player) {
        if (!work.choose(recipe, player)) return false;
        setChanged();
        changed();
        return true;
    }

    /** Sets the recipe of a fabricator, mixer or still, whoever asks (demo world). False if it can't make that. */
    /** One of the numbers only its kind has ({@link Work#dial}), and what it has counted, as on its screen: for tests and other packages. */
    public int reading(int i) {
        return work.dial(i);
    }

    public int tally() {
        return work.count();
    }

    public boolean choose(String recipeId) {
        return choose(level == null ? Recipes.byId(recipeId) : Crafts.recipe(level, recipeId), null);
    }

    /** Broken or unloaded. */
    @Override
    public void setRemoved() {
        super.setRemoved();
        work.removed();
    }

    // ------------------------------------------------------------------ plans

    /** Whether a player chooses what it makes. */
    public static boolean picks(MachineSpec spec) {
        return switch (spec.category()) {
            case CRAFT, CHEM, REFINE, ECHO, DEEP, TUNE -> true;
            default -> false;
        };
    }

    /** Whether there is anything a player can set on it, conditions aside. */
    public static boolean settable(MachineSpec spec) {
        return picks(spec) || spec.category() == Category.MOVE || spec.category() == Category.REACTOR;
    }

    /** Sets the recipe as somebody copied it from another machine; they get back what no longer fits in. Null if that went well, or why not. */
    @Nullable
    public Component take(String recipeId, Player by) {
        if (!(level instanceof ServerLevel server) || !picks(spec)) return Txt.of("paste.no_recipes", "%s has no recipes", getDisplayName());
        Recipe r = Crafts.recipe(server, recipeId);
        if (r == null) return Txt.of("paste.recipe_gone", "That recipe no longer exists");
        if (!Teams.research(this).unlocked(r)) return Txt.of("paste.not_researched", "That recipe is not researched");
        if (choose(r, by)) return null;
        return r.category() == spec.category() ? Txt.of("paste.too_many", "%s has too few slots for that recipe", getDisplayName())
                : Txt.of("paste.cant_make", "%s can't make that", getDisplayName());
    }

    /** The chosen recipe, and what else can be set. */
    @Override
    public void copySettings(CompoundTag out) {
        if (work.recipe() != null && spec.category() != Category.SMELT) out.putString("recipe", work.recipe().id());
        work.copySettings(out);
    }

    @Override
    public void pasteSettings(CompoundTag in, Mirror mirror, Rotation rotation) {
        work.pasteSettings(in);
        if (!(level instanceof ServerLevel server) || !in.contains("recipe")) return;
        Recipe r = Crafts.recipe(server, in.getString("recipe"));
        if (r != null && r != work.recipe() && Teams.research(this).unlocked(r)) choose(r, null);
    }

    // ------------------------------------------------------------------ telling clients

    private void sync(ServerLevel level) {
        int r = (int) Math.round(rate * 16);
        Tank w = work.window();
        int win = w == null ? 0 : 1 + w.fluid.ordinal() * 16 + Math.round(w.level() * 8);
        boolean flip = (r > 0) != (sentRate > 0);
        if (!changed && !flip && Math.abs(r - sentRate) < 2 && win == sentWindow) return;
        // Machines flicker between "waiting" and "working" as items trickle in: don't tell of every blink
        if (level.getGameTime() - lastSent < (changed ? 2 : 10)) return;
        lastSent = level.getGameTime();
        sentRate = r;
        sentWindow = win;
        changed = false;
        List<ServerPlayer> watching = level.getChunkSource().chunkMap.getPlayers(new ChunkPos(worldPosition), false);
        if (watching.isEmpty()) return;
        Packet<ClientGamePacketListener> packet = getUpdatePacket();
        for (ServerPlayer p : watching) p.connection.send(packet);
    }

    @Override
    public CompoundTag getUpdateTag(HolderLookup.Provider registries) {
        CompoundTag s = new CompoundTag();
        s.putByte("rate", (byte) Math.round(rate * 16));
        if (work.recipe() != null) s.putString("recipe", work.recipe().id());
        Tank w = work.window();
        if (w != null) {
            s.putByte("fluid", (byte) w.fluid.ordinal());
            s.putFloat("level", w.level());
        }
        work.writeSync(s);
        CompoundTag tag = new CompoundTag();
        tag.put("sync", s);
        return tag;
    }

    @Override
    public Packet<ClientGamePacketListener> getUpdatePacket() {
        return ClientboundBlockEntityDataPacket.create(this);
    }

    private void readSync(CompoundTag s) {
        client.target(s.getByte("rate") / 16f);
        Fluid[] all = Fluid.values();
        client.window(s.contains("fluid") ? all[Mth.clamp(s.getByte("fluid"), 0, all.length - 1)] : null, s.getFloat("level"));
        if (work instanceof RecipeWork rw) rw.show(s.getString("recipe"));
        work.readSync(s);
    }

    // ------------------------------------------------------------------ saving

    @Override
    protected void saveAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.saveAdditional(tag, registries);
        ContainerHelper.saveAllItems(tag, items, registries);
        if (!plates.isEmpty()) tag.put("plates", ContainerHelper.saveAllItems(new CompoundTag(), plates, registries));
        tag.putInt("burn", burn);
        tag.putInt("burnFull", burnFull);
        if (work.tanks().length > 0) tag.put("tanks", saveTanks());
        CompoundTag w = new CompoundTag();
        work.save(w);
        tag.put("work", w);
    }

    private ListTag saveTanks() {
        ListTag tanks = new ListTag();
        for (Tank t : work.tanks()) tanks.add(t.save());
        return tanks;
    }

    @Override
    protected void loadAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.loadAdditional(tag, registries);
        if (tag.contains("sync")) {
            readSync(tag.getCompound("sync"));
            return;
        }
        items.clear();
        ContainerHelper.loadAllItems(tag, items, registries);
        plates.clear();
        ContainerHelper.loadAllItems(tag.getCompound("plates"), plates, registries);
        burn = tag.getInt("burn");
        burnFull = tag.getInt("burnFull");
        work.load(tag.getCompound("work"));
        ListTag tanks = tag.getList("tanks", Tag.TAG_COMPOUND);
        Tank[] mine = work.tanks();
        for (int i = 0; i < mine.length && i < tanks.size(); i++) mine[i].load(tanks.getCompound(i));
        changed = true;
    }
}

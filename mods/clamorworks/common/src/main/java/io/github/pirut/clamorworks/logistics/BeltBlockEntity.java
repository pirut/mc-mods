package io.github.pirut.clamorworks.logistics;

import io.github.pirut.clamorworks.core.belt.BeltGraph;
import io.github.pirut.clamorworks.core.belt.BeltPath;
import io.github.pirut.clamorworks.world.Builder;
import io.github.pirut.clamorworks.world.ItemPort;
import io.github.pirut.clamorworks.world.SignalPort;
import io.github.pirut.clamorworks.world.Stacks;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Predicate;
import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.ClientGamePacketListener;
import net.minecraft.network.protocol.game.ClientboundBlockEntityDataPacket;
import net.minecraft.util.Mth;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Mirror;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;

/**
 * Ties one belt, dive or divider to its cell in the level's {@link BeltWorld}, where its items live and move. It puts
 * the cell there when it enters the level, takes it out when it leaves, and saves what is on it; it does not tick.
 */
public final class BeltBlockEntity extends BlockEntity implements ItemPort, Builder, SignalPort {
    /** Where an arm lays a single item, and a handful: the middle first, then ahead of it and behind. */
    private static final int[] MIDDLE = {BeltGraph.UNIT / 2}, ROW = {BeltGraph.UNIT / 2, BeltGraph.UNIT * 3 / 4, BeltGraph.UNIT / 4, BeltGraph.UNIT - 1, 0};

    /** Null while this isn't in a level. */
    private BeltGraph.Cell<ItemStack> cell;
    /** What goes on the cell once there is one. */
    private BeltLoad waiting = BeltLoad.NONE;
    private ItemStack filter = ItemStack.EMPTY;
    /** Dividers: see {@link BeltGraph.Cell#rule}. */
    private int firstOut = -1, filterOut, firstIn = -1;
    /** Held by its condition on a signal cable. */
    private boolean stopped;

    // Kept by BeltWorld
    int slot = -1;
    int sentVersion = -1, sentTick = -100;
    /** A change has not been sent yet, to keep the number of messages down. */
    boolean waited;
    /** Clients have nothing wrong to show: what was last sent is how it still is. */
    boolean settled = true;
    boolean listened, askListeners = true;
    int signal;

    // Client, dividers: how long their works have been turning
    private double workedAt;
    private float worked, glow;

    public BeltBlockEntity(BlockPos pos, BlockState state) {
        super(LogisticsContent.BELT.get(), pos, state);
    }

    @org.jetbrains.annotations.Nullable
    public BeltGraph.Cell<ItemStack> cell() {
        return cell;
    }

    /** The level's belts. Only while {@link #cell} isn't null. */
    public BeltWorld world() {
        return BeltWorld.of(level);
    }

    // ------------------------------------------------------------------ coming and going

    @Override
    public void setLevel(Level level) {
        super.setLevel(level);
        join();
    }

    @Override
    public void clearRemoved() {
        super.clearRemoved();
        join();
    }

    private void join() {
        if (level == null || remove || cell != null || !(getBlockState().getBlock() instanceof FlowBlock block)) return;
        cell = BeltWorld.of(level).add(this, block.spec(getBlockState()));
        applyFilter();
        applyRules();
        BeltLoad load = waiting;
        waiting = BeltLoad.NONE;
        if (!load.isEmpty()) load.into(cell);
    }

    @Override
    public void setRemoved() {
        super.setRemoved();
        if (cell == null) return;
        waiting = BeltLoad.of(cell);
        BeltWorld.of(level).remove(this);
        cell = null;
    }

    /** The block turned, sloped or became the other end of a dive: the cell changes with it and keeps its items. */
    @SuppressWarnings("deprecation")
    @Override
    public void setBlockState(BlockState state) {
        super.setBlockState(state);
        if (cell != null && state.getBlock() instanceof FlowBlock block) BeltWorld.of(level).respec(this, block.spec(state));
    }

    // ------------------------------------------------------------------ contents

    /** Takes everything off. */
    BeltLoad unload() {
        if (cell == null) {
            BeltLoad out = waiting;
            waiting = BeltLoad.NONE;
            return out;
        }
        BeltLoad out = BeltLoad.of(cell);
        for (int lane = 0; lane < 2; lane++) cell.set(lane, new int[0], List.of());
        return out;
    }

    void load(BeltLoad load) {
        if (cell == null) waiting = load;
        else load.into(cell);
    }

    void spill(Level level, BlockPos pos) {
        BeltLoad load = unload();
        List<ItemStack> out = new ArrayList<>();
        for (List<ItemStack> lane : load.items) {
            next:
            for (ItemStack s : lane) {
                for (ItemStack o : out) {
                    if (o.getCount() < o.getMaxStackSize() && ItemStack.isSameItemSameComponents(o, s)) {
                        o.grow(1);
                        continue next;
                    }
                }
                out.add(s.copyWithCount(1));
            }
        }
        for (ItemStack s : out) Block.popResource(level, pos, s);
    }

    /** One item onto a lane, as near to {@code near} (0..255) as it fits; the other lane if that one is full and {@code either}. */
    boolean put(ItemStack stack, int lane, int near, boolean either) {
        if (cell == null || stack.isEmpty()) return false;
        int at = cell.fit(lane, near);
        if (at < 0 && either) at = cell.fit(lane ^= 1, near);
        return at >= 0 && cell.insert(lane, at, stack.copyWithCount(1));
    }

    /** The item that lies closest to a spot, taken off; EMPTY if the belt is. Items underground are out of reach. */
    ItemStack takeNearest(int lane, int near) {
        if (cell == null) return ItemStack.EMPTY;
        int best = Integer.MAX_VALUE, bestLane = 0, bestItem = 0;
        for (int l = 0; l < 2; l++) {
            for (int i = 0; i < cell.count(l); i++) {
                int p = cell.pos(l, i);
                int d = Math.abs(p - near) + (l == lane ? 0 : BeltGraph.SPACING);
                if (p < BeltGraph.UNIT && d < best) {
                    best = d;
                    bestLane = l;
                    bestItem = i;
                }
            }
        }
        return best == Integer.MAX_VALUE ? ItemStack.EMPTY : cell.take(bestLane, bestItem);
    }

    int fullness() {
        if (cell == null) return 0;
        int n = cell.count(0) + cell.count(1);
        return n == 0 ? 0 : 1 + Math.min(14, 14 * n * BeltGraph.SPACING / (2 * cell.length()));
    }

    // ------------------------------------------------------------------ dividers

    public ItemStack filter() {
        return filter;
    }

    void setFilter(ItemStack stack) {
        filter = stack.isEmpty() ? ItemStack.EMPTY : stack.copyWithCount(1);
        applyFilter();
        setChanged();
        Sync.send(this);
    }

    /** The exit served first (0 front, 1 left, 2 right, -1 all in turn), the one for the filter's item, and the side let in first (0 behind ..). */
    public int firstOut() {
        return firstOut;
    }

    public int filterOut() {
        return filterOut;
    }

    public int firstIn() {
        return firstIn;
    }

    /** Everything on a divider's screen at once. Values that make no sense are put right. */
    public void setRules(ItemStack filter, int firstOut, int filterOut, int firstIn) {
        if (!(getBlockState().getBlock() instanceof DividerBlock)) return;
        this.firstOut = Mth.clamp(firstOut, -1, 2);
        this.filterOut = Mth.clamp(filterOut, 0, 2);
        this.firstIn = Mth.clamp(firstIn, -1, 2);
        applyRules();
        setFilter(filter);
    }

    /** Whether its condition on a signal cable keeps it still, on either side. */
    public boolean held() {
        return stopped;
    }

    private void applyRules() {
        if (cell == null) return;
        cell.rule(firstOut, filterOut, firstIn);
        cell.stop(stopped);
    }

    /** All of that in one number, which is never negative. */
    private int rules() {
        return firstOut + 1 | filterOut << 2 | firstIn + 1 << 4 | (stopped ? 64 : 0);
    }

    void rulesArrived(int rules) {
        firstOut = Mth.clamp((rules & 3) - 1, -1, 2);
        filterOut = Mth.clamp(rules >> 2 & 3, 0, 2);
        firstIn = Mth.clamp((rules >> 4 & 3) - 1, -1, 2);
        stopped = (rules & 64) != 0;
        applyRules();
    }

    // ------------------------------------------------------------------ signal cables

    @Override
    public boolean takesCondition() {
        return true;
    }

    @Override
    public void conditionChanged(boolean met) {
        if (stopped != met) return;
        stopped = !met;
        applyRules();
        setChanged();
        Sync.send(this);
    }

    @Override
    public int signalsEvery() {
        return 2;
    }

    @Override
    public void writeSignals(Out out) {
        if (cell == null) return;
        for (int lane = 0; lane < 2; lane++) {
            for (int i = 0; i < cell.count(lane); i++) if (cell.pos(lane, i) < BeltGraph.UNIT) out.item(cell.item(lane, i));
        }
    }

    /** For plans: a divider's filter and which sides come first. */
    @Override
    public void copySettings(CompoundTag out) {
        if (level != null && !filter.isEmpty()) out.put("filter", filter.save(level.registryAccess()));
        if (firstOut >= 0) out.putByte("first_out", (byte) firstOut);
        if (filterOut > 0) out.putByte("filter_out", (byte) filterOut);
        if (firstIn >= 0) out.putByte("first_in", (byte) firstIn);
    }

    @Override
    public void pasteSettings(CompoundTag in, Mirror mirror, Rotation rotation) {
        if (level == null || !(getBlockState().getBlock() instanceof DividerBlock)) return;
        // In a mirror left is right
        boolean swap = mirror != Mirror.NONE;
        setRules(Stacks.quietly(level.registryAccess(), in.getCompound("filter")), side(in, "first_out", -1, swap), side(in, "filter_out", 0, swap),
                side(in, "first_in", -1, swap));
    }

    private static int side(CompoundTag in, String key, int none, boolean swap) {
        int k = in.contains(key) ? in.getByte(key) : none;
        return swap && k > 0 ? 3 - k : k;
    }

    void filterArrived(ItemStack stack) {
        if (ItemStack.isSameItemSameComponents(filter, stack)) return;
        filter = stack;
        applyFilter();
    }

    private void applyFilter() {
        if (cell == null || cell.filter == null && filter.isEmpty()) return;
        ItemStack f = filter;
        cell.filter = f.isEmpty() ? null : s -> ItemStack.isSameItem(f, s);
        cell.touch();
    }

    /** Client: ticks the machinery has run for, which only goes on while something moves. {@code now} is {@link BeltWorld#clock}. */
    public float workTime(double now, boolean moving) {
        double passed = now - workedAt;
        workedAt = now;
        if (moving && passed > 0 && passed < 5) worked = (worked + (float) passed) % 24000;
        if (passed > 0) glow = (float) Math.max(0, Math.min(1, glow + (moving ? passed * 0.5 : passed * -0.1)));
        return worked;
    }

    /** Client, dividers: 1 while something moves through it, then down to 0 in half a second. */
    public float glow() {
        return glow;
    }

    // ------------------------------------------------------------------ arms

    @Override
    public ItemStack extract(Predicate<ItemStack> want, int max, boolean simulate) {
        if (cell == null || max <= 0) return ItemStack.EMPTY;
        ItemStack out = ItemStack.EMPTY;
        while (out.getCount() < max) {
            int best = Integer.MAX_VALUE, lane = 0, item = 0;
            for (int l = 0; l < 2; l++) {
                for (int i = 0; i < cell.count(l); i++) {
                    int p = cell.pos(l, i), d = Math.abs(p - BeltGraph.UNIT / 2);
                    if (p >= BeltGraph.UNIT || d >= best) continue;
                    ItemStack s = cell.item(l, i);
                    if (out.isEmpty() ? !want.test(s) : !ItemStack.isSameItemSameComponents(out, s)) continue;
                    best = d;
                    lane = l;
                    item = i;
                }
            }
            if (best == Integer.MAX_VALUE) break;
            if (simulate) return cell.item(lane, item).copyWithCount(1);
            ItemStack got = cell.take(lane, item);
            if (out.isEmpty()) out = got.copyWithCount(1);
            else out.grow(1);
        }
        return out;
    }

    /**
     * Onto the lane furthest from where the items come from; reached from an end, either lane will do. A handful lies down in a
     * row, as many as there is room for on this block. With simulate it only says whether there is room for one.
     */
    @Override
    public ItemStack insert(ItemStack stack, int stepX, int stepZ, boolean simulate) {
        if (cell == null || stack.isEmpty()) return stack;
        float a = along(BeltGraph.LEFT, stepX, stepZ), b = along(BeltGraph.RIGHT, stepX, stepZ);
        boolean either = Math.abs(a - b) < 0.01f;
        int lane = a > b + 0.01f ? BeltGraph.LEFT : BeltGraph.RIGHT;
        int had = stack.getCount(), left = had;
        for (int near : stack.getCount() == 1 ? MIDDLE : ROW) {
            if (simulate && left < had) break;
            if (simulate) left -= cell.fit(lane, near) >= 0 || either && cell.fit(lane ^ 1, near) >= 0 ? 1 : 0;
            else while (left > 0 && put(stack, lane, near, either)) left--;
        }
        return left == had ? stack : left == 0 ? ItemStack.EMPTY : stack.copyWithCount(left);
    }

    /** A belt carries off what is laid on it, so a full hand is always welcome. */
    @Override
    public int room(ItemStack kind, int most, int stepX, int stepZ) {
        return most;
    }

    /** How far the middle of a lane is in a direction. */
    private float along(int lane, int stepX, int stepZ) {
        float[] p = new float[5];
        BeltPath.sample(cell.shape(), cell.spec.slope(), lane, 0.5, p);
        BeltPath.turn(cell.spec.dir(), p);
        return p[0] * stepX + p[2] * stepZ;
    }

    // ------------------------------------------------------------------ saving

    @Override
    protected void saveAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.saveAdditional(tag, registries);
        BeltLoad load = cell == null ? waiting : BeltLoad.of(cell);
        if (!load.isEmpty()) tag.put("belt", load.save(registries));
        if (!filter.isEmpty()) tag.put("filter", filter.save(registries));
        // Whether it is held is not for the disk: its cable says so again after loading
        if ((rules() & ~64) != 0) tag.putByte("rules", (byte) (rules() & ~64));
    }

    @Override
    protected void loadAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.loadAdditional(tag, registries);
        ItemStack f = ItemStack.parseOptional(registries, tag.getCompound("filter"));
        BeltLoad load = BeltLoad.load(tag.getCompound("belt"), registries);
        if (cell != null && level.isClientSide && tag.contains("tick")) {
            BeltWorld.of(level).arrive(worldPosition, load, f, tag.getByte("rules"), tag.getLong("tick"));
        } else {
            filterArrived(f);
            rulesArrived(tag.getByte("rules"));
            load(load);
        }
    }

    /** With the tick it was taken at, so the client can put it in step with the rest: see {@link BeltWorld}. */
    @Override
    public CompoundTag getUpdateTag(HolderLookup.Provider registries) {
        CompoundTag tag = saveCustomOnly(registries);
        if (stopped) tag.putByte("rules", (byte) rules());
        if (level != null) tag.putLong("tick", BeltWorld.of(level).ticks());
        return tag;
    }

    @Override
    public Packet<ClientGamePacketListener> getUpdatePacket() {
        return ClientboundBlockEntityDataPacket.create(this);
    }
}

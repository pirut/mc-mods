package io.github.pirut.clamorworks.drone;

import io.github.pirut.clamorworks.core.drone.Cost;
import io.github.pirut.clamorworks.core.drone.DroneGrid;
import io.github.pirut.clamorworks.core.drone.DroneGrid.Kind;
import io.github.pirut.clamorworks.core.drone.DroneGrid.Net;
import io.github.pirut.clamorworks.core.drone.DroneGrid.Tower;
import io.github.pirut.clamorworks.core.logic.Sig;
import io.github.pirut.clamorworks.logistics.PowerGrid;
import io.github.pirut.clamorworks.machine.Txt;
import io.github.pirut.clamorworks.plan.Ghosts;
import io.github.pirut.clamorworks.world.PowerNode;
import io.github.pirut.clamorworks.world.SignalPort;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.NonNullList;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.ClientGamePacketListener;
import net.minecraft.network.protocol.game.ClientboundBlockEntityDataPacket;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.Container;
import net.minecraft.world.ContainerHelper;
import net.minecraft.world.MenuProvider;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.ContainerData;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import org.jetbrains.annotations.Nullable;

/** A Drone Tower's drones at rest (items in its slots), and its power. Who flies where is decided in {@link DroneLevel}. */
public final class TowerBlockEntity extends BlockEntity implements Container, PowerNode, MenuProvider, SignalPort {
    public static final int SLOTS = 12;

    /** What an open screen is sent, each as 16 bits. */
    static final int D_POWER = 0, D_REST_C = 1, D_FLY_C = 2, D_REST_B = 3, D_FLY_B = 4, D_WAITING = 5, D_SITES = 6, D_PADS = 7, D_QUEUE = 8, D_TOWERS = 9,
            D_CHESTS = 10, D_NO_STORE = 11, D_DRAW = 12, D_EACH = 13, D_HABIT = 14, D_HABIT_RATE = 15, D_HABIT_POWER = 16, D_HABIT_FAR = 17, D_SHORT = 18, SHORTS = 3, DATA_SIZE = D_SHORT + 2 * SHORTS;

    private final NonNullList<ItemStack> items = NonNullList.withSize(SLOTS, ItemStack.EMPTY);
    private Tower<ItemKey> tower;
    private double satisfaction;
    private boolean recount = true;
    private int sent = -1;
    private Map<ItemKey, Integer> shorts = Map.of();
    /** Client: drones at rest to be seen on the pads, carriers in the low 4 bits; pads in use; whether it has power. */
    private int seen;

    public TowerBlockEntity(BlockPos pos, BlockState state) {
        super(DroneContent.TOWER_ENTITY.get(), pos, state);
    }

    /** Which kind of drone an item is, or null. */
    @Nullable
    static Kind kind(ItemStack stack) {
        return stack.is(DroneContent.CARRIER.get()) ? Kind.CARRIER : stack.is(DroneContent.BUILDER.get()) ? Kind.BUILDER : null;
    }

    // ------------------------------------------------------------------ ticking

    static void serverTick(Level level, BlockPos pos, BlockState state, TowerBlockEntity t) {
        if (level instanceof ServerLevel s) t.tick(s);
    }

    private void tick(ServerLevel level) {
        DroneLevel drones = DroneLevel.of(level);
        if (tower == null || drones.tower(worldPosition) != tower || tower.tag != this) {
            drones.tower(this);
            tower = drones.tower(worldPosition);
            // It may have had power when it was last seen. If it still has, the next powerTick says so
            drones.grid().power(tower, satisfaction);
            recount = true;
        }
        if (recount) {
            recount = false;
            for (Kind k : Kind.values()) drones.grid().resting(tower, k, count(k));
        }
        long now = level.getGameTime() + worldPosition.hashCode();
        if (now % 20 == 0) shorts = tower.net() == null ? Map.of() : tower.net().shortages(SHORTS);
        if (now % 8 == 0) sync(level);
    }

    private int count(Kind kind) {
        int n = 0;
        for (ItemStack s : items) if (kind(s) == kind) n += s.getCount();
        return n;
    }

    /** One drone off. */
    boolean launch(Kind kind) {
        for (int i = SLOTS - 1; i >= 0; i--) {
            if (kind(items.get(i)) != kind) continue;
            items.get(i).shrink(1);
            if (items.get(i).isEmpty()) items.set(i, ItemStack.EMPTY);
            setChanged();
            return true;
        }
        return false;
    }

    /** One drone in, if there is a bed. */
    boolean dock(Kind kind) {
        return add(new ItemStack(DroneContent.drone(kind))).isEmpty();
    }

    /** As many as fit; returns the rest. */
    private ItemStack add(ItemStack stack) {
        ItemStack left = stack.copy();
        for (int pass = 0; pass < 2 && !left.isEmpty(); pass++) {
            for (int i = 0; i < SLOTS && !left.isEmpty(); i++) {
                ItemStack have = items.get(i);
                if (have.isEmpty() != (pass == 1)) continue;
                if (pass == 0 && !ItemStack.isSameItemSameComponents(have, left)) continue;
                int n = Math.min(left.getCount(), left.getMaxStackSize() - have.getCount());
                if (n <= 0) continue;
                if (pass == 0) have.grow(n);
                else items.set(i, left.copyWithCount(n));
                left.shrink(n);
            }
        }
        if (left.getCount() != stack.getCount()) setChanged();
        return left;
    }

    /** From a player's hand. */
    void addFrom(Player player, ItemStack stack) {
        int n = stack.getCount() - add(stack).getCount();
        if (n <= 0) {
            player.displayClientMessage(Txt.of("drone.tower_full", "No room for more drones in this tower"), true);
            return;
        }
        stack.consume(n, player);
        if (level != null) level.playSound(null, worldPosition, SoundEvents.BARREL_CLOSE, SoundSource.BLOCKS, 0.5f, 1.2f);
    }

    @Override
    public void setRemoved() {
        super.setRemoved();
        if (level instanceof ServerLevel s) DroneLevel.asleep(s, this);
        tower = null;
    }

    // ------------------------------------------------------------------ power and signals

    @Override
    public double demand() {
        return tower != null && level instanceof ServerLevel s ? DroneLevel.of(s).grid().demand(tower) : Cost.TOWER;
    }

    @Override
    public void powerTick(double satisfaction, double used) {
        this.satisfaction = satisfaction;
        // What the pads take next is what was just asked for
        if (tower != null && level instanceof ServerLevel s) DroneLevel.of(s).grid().power(tower, satisfaction);
    }

    /** A cable on a tower hears what is in all tagged chests of its net that give, and how many drones there are and are free. */
    @Override
    public void writeSignals(Out out) {
        Net<ItemKey> net = tower == null ? null : tower.net();
        if (net == null) return;
        int free = net.idle(Kind.CARRIER) + net.idle(Kind.BUILDER);
        out.add(Sig.DRONES, free + net.flying(Kind.CARRIER) + net.flying(Kind.BUILDER));
        out.add(Sig.DRONES_FREE, free);
        Map<ItemKey, Integer> stock = new LinkedHashMap<>();
        net.stock(stock);
        for (Map.Entry<ItemKey, Integer> e : stock.entrySet()) out.add(io.github.pirut.clamorworks.ModItems.id(e.getKey().item()), e.getValue());
    }

    @Override
    public int signalsEvery() {
        return 20;
    }

    /** How it is doing, for the label at the crosshair. */
    public Component describe(ServerLevel level) {
        PowerGrid.Stats power = PowerGrid.statsAt(level, worldPosition);
        if (!power.connected()) return Txt.of("look.now.no_wire", "Needs power. Put a power pole near it").withStyle(ChatFormatting.YELLOW);
        if (satisfaction < 0.05) return Txt.of("look.now.no_power", "Needs power. Its wire has none").withStyle(ChatFormatting.YELLOW);
        Net<ItemKey> net = tower == null ? null : tower.net();
        if (net == null) return Component.empty();
        int rest = net.idle(Kind.CARRIER) + net.idle(Kind.BUILDER), fly = net.flying(Kind.CARRIER) + net.flying(Kind.BUILDER);
        if (rest + fly == 0) return Txt.of("look.now.tower_empty", "No drones. Put some in").withStyle(ChatFormatting.YELLOW);
        if (net.noStore()) return Txt.of("look.now.tower_store", "Nothing can be taken down: no Store chest has room").withStyle(ChatFormatting.YELLOW);
        if (!shorts.isEmpty()) {
            Map.Entry<ItemKey, Integer> e = shorts.entrySet().iterator().next();
            return Txt.of("look.now.tower_short", "Short of %s %s", e.getValue(), e.getKey().stack(1).getHoverName()).withStyle(ChatFormatting.YELLOW);
        }
        // While builders are about, what can't be done yet may only be waiting for its turn
        Component stuck = net.flying(Kind.BUILDER) > 0 ? null : Ghosts.of(level).stuck(net.stuck());
        if (stuck != null) return stuck;
        DroneGrid.Habit<ItemKey> h = net.habit();
        if (h != null) {
            List<Component> note = DroneLevel.note(h.item().item(), (int) Math.round(h.perMinute()), (int) Math.round(h.power()), DroneLevel.far(h));
            return Component.empty().append(note.get(0)).append(" ").append(note.get(1)).withStyle(ChatFormatting.YELLOW);
        }
        return Txt.of("look.now.tower_power", "%s drones at rest, %s flying. They take %s power", rest, fly, Math.round(net.draw()));
    }

    // ------------------------------------------------------------------ telling clients

    private void sync(ServerLevel level) {
        int pads = 0;
        for (int i = 0; i < DroneGrid.PADS; i++) if (tower.pad(i) != null) pads |= 1 << i;
        int now = Math.min(4, count(Kind.CARRIER)) | Math.min(4, count(Kind.BUILDER)) << 4 | pads << 8 | (satisfaction > 0.05 ? 1 << 12 : 0);
        if (now == sent) return;
        sent = now;
        seen = now;
        Packet<ClientGamePacketListener> packet = null;
        for (ServerPlayer p : level.getChunkSource().chunkMap.getPlayers(new ChunkPos(worldPosition), false)) {
            if (packet == null) packet = getUpdatePacket();
            p.connection.send(packet);
        }
    }

    /** Client: carriers and builders that could be seen sitting on free pads. */
    public int seenCarriers() {
        return seen & 15;
    }

    public int seenBuilders() {
        return seen >> 4 & 15;
    }

    public boolean padInUse(int i) {
        return (seen >> 8 + i & 1) != 0;
    }

    public boolean powered() {
        return (seen >> 12 & 1) != 0;
    }

    @Override
    public CompoundTag getUpdateTag(HolderLookup.Provider registries) {
        CompoundTag tag = new CompoundTag();
        tag.putInt("seen", seen);
        return tag;
    }

    @Override
    public Packet<ClientGamePacketListener> getUpdatePacket() {
        return ClientboundBlockEntityDataPacket.create(this);
    }

    // ------------------------------------------------------------------ saving

    @Override
    protected void saveAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.saveAdditional(tag, registries);
        ContainerHelper.saveAllItems(tag, items, registries);
    }

    @Override
    protected void loadAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.loadAdditional(tag, registries);
        if (tag.contains("seen")) {
            seen = tag.getInt("seen");
            return;
        }
        items.clear();
        ContainerHelper.loadAllItems(tag, items, registries);
        recount = true;
    }

    // ------------------------------------------------------------------ menu

    final ContainerData data = new ContainerData() {
        @Override
        public int get(int i) {
            Net<ItemKey> net = tower == null ? null : tower.net();
            if (i == D_POWER) return level instanceof ServerLevel s && PowerGrid.statsAt(s, worldPosition).connected() ? (int) (satisfaction * 1000) : -1;
            if (net == null) return 0;
            if (i >= D_SHORT) {
                int k = (i - D_SHORT) / 2, at = 0;
                for (Map.Entry<ItemKey, Integer> e : shorts.entrySet()) {
                    if (at++ == k) return (i - D_SHORT) % 2 == 0 ? Item.getId(e.getKey().item()) : small(e.getValue());
                }
                return 0;
            }
            return small(switch (i) {
                case D_REST_C -> net.idle(Kind.CARRIER);
                case D_FLY_C -> net.flying(Kind.CARRIER);
                case D_REST_B -> net.idle(Kind.BUILDER);
                case D_FLY_B -> net.flying(Kind.BUILDER);
                case D_WAITING -> net.waiting();
                case D_SITES -> net.sites();
                case D_PADS -> tower.charging();
                case D_QUEUE -> tower.queued();
                case D_TOWERS -> net.towers().size();
                case D_CHESTS -> net.spots();
                case D_NO_STORE -> net.noStore() ? 1 : 0;
                case D_DRAW -> (int) Math.round(net.draw());
                case D_EACH -> (int) Math.round(net.perPiece());
                case D_HABIT -> net.habit() == null ? 0 : Item.getId(net.habit().item().item());
                case D_HABIT_RATE -> net.habit() == null ? 0 : (int) Math.round(net.habit().perMinute());
                case D_HABIT_POWER -> net.habit() == null ? 0 : (int) Math.round(net.habit().power());
                case D_HABIT_FAR -> net.habit() != null && DroneLevel.far(net.habit()) ? 1 : 0;
                default -> 0;
            });
        }

        @Override
        public void set(int i, int value) {}

        @Override
        public int getCount() {
            return DATA_SIZE;
        }
    };

    private static int small(int n) {
        return Math.min(32_000, n);
    }

    @Override
    public Component getDisplayName() {
        return getBlockState().getBlock().getName();
    }

    @Nullable
    @Override
    public AbstractContainerMenu createMenu(int id, Inventory inventory, Player player) {
        return new TowerMenu(id, inventory, this);
    }

    // ------------------------------------------------------------------ container

    @Override
    public int getContainerSize() {
        return SLOTS;
    }

    @Override
    public boolean isEmpty() {
        return List.copyOf(items).stream().allMatch(ItemStack::isEmpty);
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
        recount = true;
        return ContainerHelper.takeItem(items, slot);
    }

    @Override
    public void setItem(int slot, ItemStack stack) {
        items.set(slot, stack);
        stack.limitSize(getMaxStackSize(stack));
        setChanged();
    }

    @Override
    public void setChanged() {
        recount = true;
        super.setChanged();
    }

    @Override
    public boolean canPlaceItem(int slot, ItemStack stack) {
        return kind(stack) != null;
    }

    @Override
    public boolean stillValid(Player player) {
        return level != null && level.getBlockEntity(worldPosition) == this
                && player.distanceToSqr(worldPosition.getX() + 0.5, worldPosition.getY() + 0.5, worldPosition.getZ() + 0.5) <= 100;
    }

    @Override
    public void clearContent() {
        items.clear();
        setChanged();
    }
}

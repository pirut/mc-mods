package io.github.pirut.clamorworks.logistics;

import io.github.pirut.clamorworks.core.gate.Foresight;
import io.github.pirut.clamorworks.core.gate.GateRules;
import io.github.pirut.clamorworks.core.logic.Sig;
import io.github.pirut.clamorworks.machine.Txt;
import io.github.pirut.clamorworks.world.Builder;
import io.github.pirut.clamorworks.world.Hum;
import io.github.pirut.clamorworks.world.PowerNode;
import io.github.pirut.clamorworks.world.SignalPort;
import io.github.pirut.clamorworks.world.Sounds;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.ClientGamePacketListener;
import net.minecraft.network.protocol.game.ClientboundBlockEntityDataPacket;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.item.DyeColor;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Mirror;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import org.jetbrains.annotations.Nullable;

/** An Echo Gate at work: fills its battery, puts its veil up when somebody comes near, and lets {@link GateTrip} do the rest. Its name and goal are in the {@link GateBook}. */
public final class GateBlockEntity extends BlockEntity implements PowerNode, Builder, SignalPort {
    /** Crystals in the ring: they light up as the battery fills. */
    public static final int CRYSTALS = 8;
    /** See {@link #send}. */
    public static final Component WAIT = GateTrip.WAIT;
    /** What the battery holds. */
    public static final double HOLDS = GateRules.HOLDS;
    /** The veil goes up for somebody this near, and down when nobody is within a few blocks more. */
    private static final double NEAR = 9, AWAY = 13;
    /** Ticks in which the ring winds up, and in which the veil then spreads: as {@link Sounds#GATE_OPEN} has it. */
    private static final int WIND = 18, SPREAD = 4;

    private int id;
    private double stored;
    /** By its condition on a signal cable. */
    private boolean allowed = true;

    // For GateTrip: who is on the platform, and how far in front of the ring; who came out here and hasn't stepped down yet; who waits to go through, and which way
    final Map<UUID, Double> seen = new HashMap<>();
    final Map<UUID, Long> arrived = new HashMap<>();
    final Map<UUID, Integer> waiting = new HashMap<>();
    /** For how long it may still load the land over there for somebody who only stands near. */
    final Foresight foresight = new Foresight();

    // What clients are told
    private String name = "", goal = "";
    private DyeColor color = DyeColor.CYAN, goalColor = DyeColor.CYAN;
    private boolean open;
    private int lit, price;
    /** Client: when the veil last went up or down. */
    private long since = -1000;

    public GateBlockEntity(BlockPos pos, BlockState state) {
        super(LogisticsContent.GATE.get(), pos, state);
    }

    public Direction front() {
        return getBlockState().getValue(GateBlock.FACING);
    }

    /** Its entry in the book, which is made if it isn't there: after placing, or if this block was moved or copied by something that knows nothing of it. */
    GateBook.Gate entry(ServerLevel level) {
        GateBook book = GateBook.of(level.getServer());
        GateBook.Gate g = id == 0 ? null : book.get(id);
        if (g == null || g.world != level.dimension() || !g.pos.equals(worldPosition)) {
            g = book.add(level, worldPosition, front());
            id = g.id;
            setChanged();
        }
        if (g.front != front()) {
            g.front = front();
            book.setDirty();
        }
        return g;
    }

    /** Broken, not just unloaded. */
    void gone() {
        if (id != 0 && level instanceof ServerLevel server) GateBook.of(server.getServer()).remove(id);
        id = 0;
    }

    int id() {
        return id;
    }

    /** What is in its battery. Not called stored(): the grid must not take it for one of its own. */
    public double charge() {
        return stored;
    }

    boolean allowed() {
        return allowed;
    }

    void pay(double power) {
        stored = Math.max(0, stored - power);
        setChanged();
    }

    // ------------------------------------------------------------------ every tick

    static void serverTick(Level level, BlockPos pos, BlockState state, GateBlockEntity gate) {
        if (level instanceof ServerLevel server) gate.serve(server);
    }

    private void serve(ServerLevel level) {
        double nearest = Double.MAX_VALUE;
        for (ServerPlayer p : level.players()) if (!p.isSpectator() && p.isAlive()) nearest = Math.min(nearest, p.distanceToSqr(worldPosition.getX() + 0.5, worldPosition.getY(), worldPosition.getZ() + 0.5));
        if (nearest > AWAY * AWAY) {
            seen.clear();
            arrived.clear();
            waiting.clear();
            foresight.rest();
            if (open || level.getGameTime() % 20 == 0) look(level, false);
            return;
        }
        if (level.getGameTime() % 5 == 0) look(level, open || nearest < NEAR * NEAR);
        GateTrip.tick(level, this, open && nearest < NEAR * NEAR);
    }

    /** Works out how it stands, and tells the clients if that is news. */
    private void look(ServerLevel level, boolean somebody) {
        GateBook.Gate me = entry(level), to = GateBook.of(level.getServer()).get(me.goal);
        int cost = to == null ? 0 : (int) GateBook.price(level.getServer(), me, to, 0), light = Mth.floor(CRYSTALS * stored / GateRules.HOLDS + 0.02);
        boolean up = somebody && to != null && allowed && stored >= cost;
        String there = to == null ? "" : to.name;
        DyeColor tint = to == null ? me.color : to.color;
        if (up == open && cost == price && light == lit && me.name.equals(name) && me.color == color && there.equals(goal) && tint == goalColor) return;
        if (up != open) (up ? Sounds.GATE_OPEN : Sounds.GATE_CLOSE).at(level, worldPosition);
        open = up;
        price = cost;
        lit = light;
        name = me.name;
        color = me.color;
        goal = there;
        goalColor = tint;
        Sync.send(this);
    }

    /** For the demo: what its screen would set. */
    public void setUp(String name, DyeColor color, @Nullable GateBlockEntity goal) {
        set((ServerLevel) level, name, color.getId(), goal == null ? 0 : goal.entry((ServerLevel) goal.level).id);
    }

    /**
     * For the demo: as if somebody had just gone through the ring, 1 towards its front, -1 towards its back.
     *
     * @return null if that took them over, {@link #WAIT} while the land over there is being loaded, else what is in the way
     */
    @Nullable
    public Component send(Entity who, int way) {
        return GateTrip.pass((ServerLevel) level, this, who, way);
    }

    /** Somebody set something. */
    void changed(ServerLevel level) {
        look(level, open);
    }

    static void clientTick(Level level, BlockPos pos, BlockState state, GateBlockEntity gate) {
        if (gate.open && gate.veil(0) > 0) Hum.block(level, pos, Sounds.GATE_VEIL, 1, 1);
    }

    /** How it is doing, for the label at the crosshair. */
    public Component describe(ServerLevel level) {
        GateBook.Gate me = entry(level), to = GateBook.of(level.getServer()).get(me.goal);
        if (to == null) return Txt.of("gate.no_goal", "Leads nowhere yet. Use it to choose where to").withStyle(ChatFormatting.YELLOW);
        if (!allowed) return Txt.of("gate.held", "Closed by its signal cable");
        int cost = (int) GateBook.price(level.getServer(), me, to, 0);
        if (stored >= cost) return Txt.of("gate.ready", "To %s, for %s power. Walk through", to.name, cost);
        boolean wired = PowerGrid.statsAt(level, worldPosition).connected();
        return wired ? Txt.of("gate.filling", "To %s. Filling its battery: %s of %s power", to.name, Mth.floor(stored), cost)
                : Txt.of("gate.no_wire", "To %s. Needs %s power, and a power pole near it", to.name, cost).withStyle(ChatFormatting.YELLOW);
    }

    // ------------------------------------------------------------------ power and signals

    /** From the grid's side it only ever takes: what is in its foot is for trips, not for others. */
    @Override
    public double demand() {
        return Math.min(GateRules.DRAWS, GateRules.HOLDS - stored);
    }

    @Override
    public void powerTick(double satisfaction, double used) {
        double more = demand() * satisfaction;
        if (more <= 0) return;
        stored = Math.min(GateRules.HOLDS, stored + more);
        setChanged();
    }

    @Override
    public boolean takesCondition() {
        return true;
    }

    @Override
    public void conditionChanged(boolean met) {
        allowed = met;
    }

    @Override
    public int signalsEvery() {
        return 10;
    }

    @Override
    public void writeSignals(Out out) {
        out.add(Sig.POWER_STORED, Math.round(stored));
        out.add(Sig.POWER_ROOM, Math.round(GateRules.HOLDS));
    }

    // ------------------------------------------------------------------ plans

    /** Name, colour and goal: so a gate that was broken and is built again is the one it was. */
    @Override
    public void copySettings(CompoundTag out) {
        if (!(level instanceof ServerLevel server)) return;
        GateBook.Gate g = entry(server);
        out.putString("name", g.name);
        out.putByte("color", (byte) g.color.getId());
        if (g.goal != 0) out.putInt("goal", g.goal);
    }

    @Override
    public void pasteSettings(CompoundTag in, Mirror mirror, Rotation rotation) {
        if (!(level instanceof ServerLevel server)) return;
        GateBook book = GateBook.of(server.getServer());
        GateBook.Gate g = entry(server), to = book.get(in.getInt("goal"));
        String n = in.getString("name");
        // Two of one name would be no help to anybody
        boolean taken = book.all().stream().anyMatch(o -> o != g && o.name.equals(n));
        boolean leads = to != null && to != g && GateBook.same(server.getServer(), g, to);
        set(server, taken ? g.name : n, in.contains("color") ? in.getByte("color") : g.color.getId(), leads ? to.id : g.goal);
    }

    /** From its screen or a plan. Values that make no sense are put right; who may go where is for the caller to know. */
    void set(ServerLevel level, String name, int color, int goal) {
        GateBook book = GateBook.of(level.getServer());
        GateBook.Gate g = entry(level);
        String n = name.replaceAll("[\\p{Cntrl}\u00a7]", "").strip();
        if (!n.isEmpty()) g.name = n.substring(0, Math.min(GateBook.LONGEST, n.length()));
        g.color = DyeColor.byId(Mth.clamp(color, 0, 15));
        GateBook.Gate to = goal == g.id ? null : book.get(goal);
        g.goal = to == null ? 0 : to.id;
        // The way back, if that one has nowhere to lead to yet
        if (to != null && to.goal == 0) to.goal = g.id;
        book.setDirty();
        changed(level);
    }

    // ------------------------------------------------------------------ for the renderer

    public boolean open() {
        return open;
    }

    public int lit() {
        return lit;
    }

    public DyeColor color() {
        return color;
    }

    public String goal() {
        return goal;
    }

    public DyeColor goalColor() {
        return goalColor;
    }

    /** What a trip costs one person. */
    public int price() {
        return price;
    }

    /** How far it has come, in ticks: 0 at rest, all of them when it is open. */
    private float turned(float partial) {
        if (level == null) return 0;
        float t = Mth.clamp(level.getGameTime() - since + partial, 0, WIND + SPREAD);
        return open ? t : WIND + SPREAD - t;
    }

    /** 0 while the ring is at rest, 1 when it is wound up: the veil comes after that. */
    public float wound(float partial) {
        return Math.min(1, turned(partial) / WIND);
    }

    /** 0 while the veil is down, 1 when it is up. */
    public float veil(float partial) {
        return Math.max(0, turned(partial) - WIND) / SPREAD;
    }

    // ------------------------------------------------------------------ saving

    @Override
    protected void saveAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.saveAdditional(tag, registries);
        tag.putInt("id", id);
        tag.putDouble("stored", stored);
    }

    @Override
    protected void loadAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.loadAdditional(tag, registries);
        if (level != null && level.isClientSide) {
            if (!tag.contains("open")) return;
            name = tag.getString("name");
            goal = tag.getString("goal");
            color = DyeColor.byId(tag.getByte("color"));
            goalColor = DyeColor.byId(tag.getByte("goal_color"));
            lit = tag.getByte("lit");
            price = tag.getInt("price");
            if (open != tag.getBoolean("open")) {
                // From where it is, also if that is halfway
                float left = WIND + SPREAD - turned(0);
                open = !open;
                since = level.getGameTime() - Math.round(open ? WIND + SPREAD - left : left);
            }
            return;
        }
        id = tag.getInt("id");
        stored = Mth.clamp(tag.getDouble("stored"), 0, GateRules.HOLDS);
    }

    @Override
    public CompoundTag getUpdateTag(HolderLookup.Provider registries) {
        CompoundTag tag = new CompoundTag();
        tag.putBoolean("open", open);
        tag.putString("name", name);
        tag.putString("goal", goal);
        tag.putByte("color", (byte) color.getId());
        tag.putByte("goal_color", (byte) goalColor.getId());
        tag.putByte("lit", (byte) lit);
        tag.putInt("price", price);
        return tag;
    }

    @Nullable
    @Override
    public Packet<ClientGamePacketListener> getUpdatePacket() {
        return ClientboundBlockEntityDataPacket.create(this);
    }
}

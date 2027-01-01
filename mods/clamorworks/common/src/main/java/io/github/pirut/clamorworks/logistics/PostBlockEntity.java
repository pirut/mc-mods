package io.github.pirut.clamorworks.logistics;

import io.github.pirut.clamorworks.core.PoleGraph;
import io.github.pirut.clamorworks.core.access.Cables;
import io.github.pirut.clamorworks.core.logic.Sig;
import io.github.pirut.clamorworks.machine.Txt;
import io.github.pirut.clamorworks.world.Builder;
import io.github.pirut.clamorworks.world.Chunks;
import io.github.pirut.clamorworks.world.SignalPort;
import io.github.pirut.clamorworks.world.Sounds;
import it.unimi.dsi.fastutil.longs.LongArrayList;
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
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Mirror;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import org.jetbrains.annotations.Nullable;

/**
 * A power pole. Keeps the wires that end here; both ends of a wire know about it. Redstone or a condition on its signal cable switches
 * it off: its wires go dead then, and come back after.
 */
public final class PostBlockEntity extends BlockEntity implements SignalPort, Builder, PoleGraph.Pole {
    /** Most wires it remembers the wishes of a player about, each way. */
    private static final int MOST_WISHES = 32;
    /** Ticks its wires take to go slack or tight. */
    private static final float EASE = 12;

    /** The other ends, as offsets from here ({@link BlockPos#asLong}), so a copied or moved group keeps its wires. */
    private final LongArrayList wires = new LongArrayList();
    /** Wires a player took down and put up, as offsets too. New ones are strung by these. */
    private final LongArrayList cut = new LongArrayList(), tied = new LongArrayList();
    /** Just placed: the grid will string its wires on the next tick. */
    boolean fresh = true;
    /** Set by the grid. */
    PowerGrid.Net net;
    java.util.List<BlockEntity> supplied = java.util.List.of();
    boolean rescan = true;
    /** By its condition: a pole on a signal cable is a switch. */
    private boolean open = true;
    /** By redstone. */
    private boolean powered;
    boolean checkSignal = true;
    /** Where cables of other mods hang, if any do. */
    private Cables.Plug plug;
    /** Client: whether it is off, and since when; before anything was heard, it always was. */
    private boolean off;
    private double offSince = -1000;
    private boolean heard;

    public PostBlockEntity(BlockPos pos, BlockState state) {
        super(LogisticsContent.POST.get(), pos, state);
    }

    public PostKind kind() {
        return getBlockState().getBlock() instanceof PostBlock post ? post.kind : PostKind.LINE;
    }

    public int wireCount() {
        return wires.size();
    }

    /** The far end of wire {@code i}. */
    public BlockPos wire(int i) {
        long w = wires.getLong(i);
        return worldPosition.offset(BlockPos.getX(w), BlockPos.getY(w), BlockPos.getZ(w));
    }

    @Override
    public boolean wiredTo(PoleGraph.Pole other) {
        return wires.contains(offset(other));
    }

    @Override
    public boolean cutFrom(PoleGraph.Pole other) {
        return cut.contains(offset(other));
    }

    @Override
    public boolean tiedTo(PoleGraph.Pole other) {
        return tied.contains(offset(other));
    }

    @Override
    public int poleX() {
        return worldPosition.getX();
    }

    @Override
    public int poleY() {
        return worldPosition.getY();
    }

    @Override
    public int poleZ() {
        return worldPosition.getZ();
    }

    @Override
    public int reach() {
        return kind().reach;
    }

    @Override
    public Object net() {
        return net;
    }

    /** A player wants a wire to another post, or none. */
    void remember(BlockPos other, boolean wire) {
        long w = offset(other);
        (wire ? cut : tied).rem(w);
        LongArrayList to = wire ? tied : cut;
        if (to.contains(w)) return;
        if (to.size() >= MOST_WISHES) to.removeLong(0);
        to.add(w);
        setChanged();
    }

    void forget(BlockPos other) {
        long w = offset(other);
        if (cut.rem(w) | tied.rem(w)) setChanged();
    }

    void addWire(BlockPos other) {
        long w = offset(other);
        if (wires.contains(w)) return;
        wires.add(w);
        changed();
    }

    void removeWire(BlockPos other) {
        if (wires.rem(offset(other))) changed();
    }

    private long offset(PoleGraph.Pole other) {
        return BlockPos.asLong(other.poleX() - worldPosition.getX(), other.poleY() - worldPosition.getY(), other.poleZ() - worldPosition.getZ());
    }

    private long offset(BlockPos other) {
        return BlockPos.asLong(other.getX() - worldPosition.getX(), other.getY() - worldPosition.getY(), other.getZ() - worldPosition.getZ());
    }

    private void changed() {
        setChanged();
        Sync.send(this);
    }

    // ------------------------------------------------------------------ signal cables

    /** Whether power goes along its wires. */
    @Override
    public boolean conducts() {
        return open && !powered;
    }

    /** What switched it off, in words; null while it is on. */
    @Nullable
    public Component whyOff() {
        return powered ? Txt.of("post.off_redstone", "Switched off by redstone") : open ? null : Txt.of("post.off_cable", "Switched off by its signal cable");
    }

    /** Looks for redstone at any block of the pole. What isn't loaded yet may hold some, so until then it stays as it was. */
    void feel() {
        checkSignal = false;
        if (level == null) return;
        // A block beside it may pass on what comes from one further
        for (int x = -2; x <= 2; x += 4) for (int z = -2; z <= 2; z += 4) if (!Chunks.there(level, worldPosition.offset(x, 0, z))) return;
        boolean now = false;
        for (int y = 0; y < kind().height && !now; y++) {
            BlockPos at = worldPosition.above(y);
            for (Direction d : Direction.values()) {
                BlockPos p = at.relative(d);
                // Its own blocks carry nothing
                if (d.getAxis() == Direction.Axis.Y && p.getY() > worldPosition.getY() - 1 && p.getY() < worldPosition.getY() + kind().height) continue;
                if (level.getSignal(p, d) > 0) {
                    now = true;
                    break;
                }
            }
        }
        if (now == powered) return;
        boolean was = conducts();
        powered = now;
        setChanged();
        if (was != conducts()) thrown();
    }

    private void thrown() {
        if (!(level instanceof ServerLevel server)) return;
        PowerGrid.of(server).switched();
        Sync.send(this);
        (conducts() ? Sounds.POLE_ON : Sounds.POLE_OFF).at(level, worldPosition);
    }

    // ------------------------------------------------------------------ other mods' cables

    /** For a cable that is there now. */
    public Cables.Plug plug() {
        if (plug == null) plug = new Cables.Plug();
        return plug;
    }

    /** Null if nothing hangs on it. */
    Cables.Plug plugged() {
        if (plug != null && plug.idle()) plug = null;
        // What is in it changes all the time
        if (plug != null) setChanged();
        return plug;
    }

    // ------------------------------------------------------------------ for the renderer

    /** Client. */
    public boolean off() {
        return off;
    }

    /** Client: 0 while its wires are tight and live, 1 when they hang dead. {@code now} is {@link BeltWorld#clock}. */
    public float slack(double now) {
        double passed = now - offSince;
        // The clock was set back: that is long ago, then
        float t = passed < -1 ? 1 : (float) Mth.clamp(passed / EASE, 0, 1);
        t = t * t * (3 - 2 * t);
        return off ? t : 1 - t;
    }

    @Override
    public boolean takesCondition() {
        return true;
    }

    @Override
    public void conditionChanged(boolean met) {
        if (open == met) return;
        boolean was = conducts();
        open = met;
        if (was != conducts()) thrown();
    }

    @Override
    public int signalsEvery() {
        return 10;
    }

    @Override
    public void writeSignals(Out out) {
        PowerGrid.Stats s = PowerGrid.statsAt(level, worldPosition);
        out.add(Sig.POWER_MADE, Math.round(s.supply()));
        out.add(Sig.POWER_WANTED, Math.round(s.demand()));
        out.add(Sig.POWER_STORED, Math.round(s.stored()));
        out.add(Sig.POWER_ROOM, Math.round(s.capacity()));
        out.add(Sig.POWER_GOT, Math.round(s.satisfaction() * 100));
    }

    /** Broken, not just unloaded: the wires come down at both ends. */
    void cut() {
        if (level instanceof ServerLevel server) PowerGrid.of(server).cut(this);
    }

    // ------------------------------------------------------------------ plans

    /** The wires a player took down or put up. The rest strings itself. */
    @Override
    public void copySettings(CompoundTag out) {
        if (!cut.isEmpty()) out.putLongArray("cut", cut.toLongArray());
        if (!tied.isEmpty()) out.putLongArray("tied", tied.toLongArray());
    }

    @Override
    public void pasteSettings(CompoundTag in, Mirror mirror, Rotation rotation) {
        read(in, "cut", cut, mirror, rotation);
        read(in, "tied", tied, mirror, rotation);
        setChanged();
        // A new one will string its wires by these anyway
        if (!fresh && level instanceof ServerLevel server) PowerGrid.of(server).obey(this);
    }

    /** Steps to other posts, as far as they make sense. */
    private void read(CompoundTag in, String key, LongArrayList to, Mirror mirror, Rotation rotation) {
        to.clear();
        int far = PostKind.PYLON.reach;
        for (long w : in.getLongArray(key)) {
            int x = BlockPos.getX(w), y = BlockPos.getY(w), z = BlockPos.getZ(w);
            if (to.size() >= MOST_WISHES || Math.abs(x) > far || Math.abs(y) > far || Math.abs(z) > far || x == 0 && y == 0 && z == 0) continue;
            int[] s = Builder.turn(x, z, mirror, rotation);
            long step = BlockPos.asLong(s[0], y, s[1]);
            if (!to.contains(step)) to.add(step);
        }
    }

    // ------------------------------------------------------------------ coming and going

    @Override
    public void setLevel(Level level) {
        super.setLevel(level);
        if (!remove && level instanceof ServerLevel server) PowerGrid.of(server).add(this);
    }

    @Override
    public void clearRemoved() {
        super.clearRemoved();
        if (level instanceof ServerLevel server) PowerGrid.of(server).add(this);
    }

    @Override
    public void setRemoved() {
        super.setRemoved();
        if (level instanceof ServerLevel server) PowerGrid.of(server).remove(this);
    }

    // ------------------------------------------------------------------ saving

    @Override
    protected void saveAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.saveAdditional(tag, registries);
        if (!fresh) tag.putLongArray("wires", wires.toLongArray());
        copySettings(tag);
        if (powered) tag.putBoolean("powered", true);
        if (plug != null) {
            tag.putDouble("plug_in", plug.in());
            tag.putDouble("plug_out", plug.out());
        }
    }

    @Override
    protected void loadAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.loadAdditional(tag, registries);
        read(tag, "cut", cut, Mirror.NONE, Rotation.NONE);
        read(tag, "tied", tied, Mirror.NONE, Rotation.NONE);
        powered = tag.getBoolean("powered");
        if (tag.contains("plug_in")) plug().load(tag.getDouble("plug_in"), tag.getDouble("plug_out"));
        if (level != null && level.isClientSide && tag.contains("off") && off != tag.getBoolean("off")) {
            off = !off;
            // The first time it is not news
            if (heard) offSince = BeltWorld.of(level).clock(0);
        }
        heard = true;
        if (!tag.contains("wires")) return;
        fresh = false;
        wires.clear();
        for (long w : tag.getLongArray("wires")) wires.add(w);
    }

    @Override
    public CompoundTag getUpdateTag(HolderLookup.Provider registries) {
        CompoundTag tag = new CompoundTag();
        tag.putLongArray("wires", wires.toLongArray());
        tag.putBoolean("off", !conducts());
        return tag;
    }

    @Override
    public Packet<ClientGamePacketListener> getUpdatePacket() {
        return ClientboundBlockEntityDataPacket.create(this);
    }
}

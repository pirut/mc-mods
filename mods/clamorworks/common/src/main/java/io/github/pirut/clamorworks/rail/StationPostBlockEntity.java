package io.github.pirut.clamorworks.rail;

import io.github.pirut.clamorworks.core.logic.Sig;
import io.github.pirut.clamorworks.core.rail.Car;
import io.github.pirut.clamorworks.core.rail.RailGraph;
import io.github.pirut.clamorworks.core.rail.Train;
import io.github.pirut.clamorworks.world.Builder;
import io.github.pirut.clamorworks.world.SignalPort;
import javax.annotation.Nullable;
import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.ClientGamePacketListener;
import net.minecraft.network.protocol.game.ClientboundBlockEntityDataPacket;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.Mth;
import net.minecraft.world.item.DyeColor;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Mirror;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;

/** What a station post is set to. {@link RailWorld} has a copy, for trains that plan their way while this chunk is not loaded. */
public final class StationPostBlockEntity extends BlockEntity implements Builder, SignalPort {
    /** What pipes at the post do with the tank cars. */
    static final int BY_ROUTE = 0, FILL = 1, EMPTY = 2;
    static final int LONGEST = 24, MOST = 20;

    private String name = "";
    private DyeColor color = DyeColor.ORANGE;
    /** How many trains may be here or on their way; 0 for any number. */
    private int limit = 2;
    private int pipes;
    /** Redstone; and a condition on a signal cable that is met. */
    private boolean powered, met;
    private int shown;

    public StationPostBlockEntity(BlockPos pos, BlockState state) {
        super(RailContent.STATION_POST_ENTITY.get(), pos, state);
    }

    public String name() {
        return name.isEmpty() ? RailWords.name(worldPosition) : name;
    }

    public DyeColor color() {
        return color;
    }

    int limit() {
        return limit;
    }

    int pipes() {
        return pipes;
    }

    // ------------------------------------------------------------------ on the railway

    @Override
    public void setLevel(Level level) {
        super.setLevel(level);
        register();
    }

    @Override
    public void clearRemoved() {
        super.clearRemoved();
        register();
    }

    void register() {
        register(getBlockState());
    }

    /** Tells the railway of this post as it is now. */
    void register(BlockState state) {
        if (!(level instanceof ServerLevel server) || remove) return;
        // Only what the state says, and without looking at the world: this may be called while the chunk is still loading
        RailGraph.Station s = RailWorld.of(server).station(worldPosition, StationPostBlock.travel(state), name(), color.getTextureDiffuseColor() & 0xFFFFFF, limit);
        met = SignalPort.rule(server, worldPosition) == SignalPort.Rule.MET;
        s.signalled = powered || met;
    }

    void power(boolean on) {
        if (powered == on) return;
        powered = on;
        setChanged();
        register();
    }

    /** @param color a dye's number, @param limit 0 for any number of trains, @param pipes 0 as the route says, 1 fill, 2 empty */
    public void set(String name, int color, int limit, int pipes) {
        String clean = clean(name);
        if (!clean.isEmpty()) this.name = clean;
        this.color = DyeColor.byId(Mth.clamp(color, 0, 15));
        this.limit = Mth.clamp(limit, 0, MOST);
        this.pipes = Mth.clamp(pipes, 0, 2);
        setChanged();
        register();
        if (level != null) level.sendBlockUpdated(worldPosition, getBlockState(), getBlockState(), Block.UPDATE_CLIENTS);
    }

    /** Something a player typed, fit to be a name. */
    static String clean(String s) {
        StringBuilder b = new StringBuilder();
        for (char c : s.strip().toCharArray()) if (c >= 32 && c != 167 && c != 127 && b.length() < LONGEST) b.append(c);
        return b.toString().strip();
    }

    @Nullable
    RailGraph.Station station() {
        return level instanceof ServerLevel server ? RailWorld.of(server).stationAt(worldPosition) : null;
    }

    /** 0..15 for a comparator. */
    int fullness() {
        RailGraph.Station s = station();
        if (s == null || s.here() == null) return 0;
        double sum = 0;
        int n = 0;
        for (Car c : s.here().cars()) {
            if (!c.kind.carries()) continue;
            sum += c.load;
            n++;
        }
        return n == 0 ? 1 : 1 + Mth.floor(sum / n * 14);
    }

    static void tick(Level level, BlockPos pos, BlockState state, StationPostBlockEntity post) {
        // Asked, not waited for: a condition that was met before the post was there to hear it, or whose cable was cut, makes no news
        if (post.met != (SignalPort.rule(level, pos) == SignalPort.Rule.MET)) post.register();
        if (level.getGameTime() % 10 != 0) return;
        int now = post.fullness();
        if (now == post.shown) return;
        post.shown = now;
        level.updateNeighbourForOutputSignal(pos, state.getBlock());
    }

    // ------------------------------------------------------------------ signal cables

    /** A condition that is met counts as the signal that the "on a signal" rule waits for. */
    @Override
    public boolean takesCondition() {
        return true;
    }

    @Override
    public void writeSignals(Out out) {
        RailGraph.Station s = station();
        if (s == null) return;
        out.add(Sig.TRAINS, s.booked().size());
        Train t = s.here();
        if (t == null) return;
        for (Car c : t.cars()) {
            CarBox box = CarBox.of(c);
            if (c.kind.carries()) for (int i = 0; i < box.items.getContainerSize(); i++) out.item(box.items.getItem(i));
            if (box.fluid != null) out.fluid(box.fluid, box.amount);
        }
    }

    // ------------------------------------------------------------------ plans

    @Override
    public void copySettings(CompoundTag out) {
        if (!name.isEmpty()) out.putString("name", name);
        out.putByte("color", (byte) color.getId());
        out.putByte("limit", (byte) limit);
        if (pipes != 0) out.putByte("pipes", (byte) pipes);
    }

    @Override
    public void pasteSettings(CompoundTag in, Mirror mirror, Rotation rotation) {
        set(in.getString("name"), in.contains("color") ? in.getByte("color") : DyeColor.ORANGE.getId(), in.contains("limit") ? in.getByte("limit") : 2, in.getByte("pipes"));
    }

    // ------------------------------------------------------------------ saving

    @Override
    protected void saveAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.saveAdditional(tag, registries);
        copySettings(tag);
        if (powered) tag.putBoolean("powered", true);
    }

    @Override
    protected void loadAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.loadAdditional(tag, registries);
        name = clean(tag.getString("name"));
        color = tag.contains("color") ? DyeColor.byId(tag.getByte("color")) : DyeColor.ORANGE;
        limit = tag.contains("limit") ? Mth.clamp(tag.getByte("limit"), 0, MOST) : 2;
        pipes = Mth.clamp(tag.getByte("pipes"), 0, 2);
        powered = tag.getBoolean("powered");
        register();
    }

    @Override
    public CompoundTag getUpdateTag(HolderLookup.Provider registries) {
        CompoundTag tag = super.getUpdateTag(registries);
        copySettings(tag);
        return tag;
    }

    @Override
    public Packet<ClientGamePacketListener> getUpdatePacket() {
        return ClientboundBlockEntityDataPacket.create(this);
    }
}

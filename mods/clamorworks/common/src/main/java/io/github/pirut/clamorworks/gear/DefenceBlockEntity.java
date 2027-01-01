package io.github.pirut.clamorworks.gear;

import io.github.pirut.clamorworks.world.SignalPort;
import java.util.List;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.ClientGamePacketListener;
import net.minecraft.network.protocol.game.ClientboundBlockEntityDataPacket;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;

/**
 * What the flame turret, the long gun and the listening post share: a head that turns the same way on both sides, one line that says how it
 * is doing, and telling clients only what they show. Angles are the model's: yaw 0 looks north and grows towards west, pitch grows upwards.
 */
public abstract class DefenceBlockEntity extends BlockEntity implements SignalPort {
    protected float yaw, pitch;
    private float yawO, pitchO;
    /** Ticks since it was loaded. */
    protected int age;
    private boolean stale;

    protected DefenceBlockEntity(BlockEntityType<?> type, BlockPos pos, BlockState state) {
        super(type, pos, state);
        yaw = yawO = 180 - state.getValue(DefenceBlock.FACING).toYRot();
    }

    final void tick(Level level) {
        age++;
        if (level instanceof ServerLevel server) {
            serve(server);
            if (stale) send(server);
            return;
        }
        yawO = yaw;
        pitchO = pitch;
        show(level);
    }

    /** Server, every tick. */
    protected abstract void serve(ServerLevel level);

    /** Client, every tick. */
    protected abstract void show(Level level);

    /** One line, for the label at the crosshair and for a player who asks. */
    public abstract Component status();

    /** A line that asks the player to do something: yellow, as everywhere. */
    protected static Component todo(MutableComponent line) {
        return line.withStyle(ChatFormatting.YELLOW);
    }

    protected abstract void writeShown(CompoundTag tag);

    protected abstract void readShown(CompoundTag tag);

    public int comparator() {
        return 0;
    }

    /** Whether it can use this item (not: whether there is room). */
    public boolean takes(ItemStack stack) {
        return false;
    }

    void loadFrom(Player player, ItemStack held) {}

    /** An empty hand on it. */
    void touched(Player player) {}

    void dropAll() {}

    /** The player may give it a condition on a signal cable. */
    @Override
    public boolean takesCondition() {
        return true;
    }

    protected final boolean allowed() {
        return level == null || SignalPort.allowed(level, worldPosition);
    }

    // ------------------------------------------------------------------ turning

    /** Turns one tick's worth towards a point; true when it is on it. */
    protected final boolean turnTo(Vec3 pivot, Vec3 aim, float speed, float slack) {
        Vec3 d = aim.subtract(pivot);
        return turnTo((float) Mth.atan2(-d.x, -d.z) * Mth.RAD_TO_DEG, (float) Mth.atan2(d.y, Math.sqrt(d.x * d.x + d.z * d.z)) * Mth.RAD_TO_DEG, speed, slack);
    }

    protected final boolean turnTo(float wantYaw, float wantPitch, float speed, float slack) {
        yaw = Mth.approachDegrees(yaw, wantYaw, speed);
        pitch = Mth.approach(pitch, wantPitch, speed * 0.7f);
        return Math.abs(Mth.wrapDegrees(wantYaw - yaw)) < slack && Math.abs(wantPitch - pitch) < slack;
    }

    public float yaw(float partial) {
        return Mth.rotLerp(partial, yawO, yaw);
    }

    public float pitch(float partial) {
        return Mth.lerp(partial, pitchO, pitch);
    }

    /** Client: seconds it has been there, for animations. */
    public float seconds(float partial) {
        return (age + partial) / 20;
    }

    // ------------------------------------------------------------------ saving and sending

    protected final void markStale() {
        stale = true;
    }

    private void send(ServerLevel level) {
        stale = false;
        List<ServerPlayer> players = level.getChunkSource().chunkMap.getPlayers(new ChunkPos(worldPosition), false);
        if (players.isEmpty()) return;
        Packet<ClientGamePacketListener> packet = getUpdatePacket();
        for (ServerPlayer p : players) p.connection.send(packet);
    }

    @Override
    public Packet<ClientGamePacketListener> getUpdatePacket() {
        return ClientboundBlockEntityDataPacket.create(this);
    }

    /** Only what the client shows. It arrives in {@link #loadAdditional} there. */
    @Override
    public CompoundTag getUpdateTag(HolderLookup.Provider registries) {
        CompoundTag tag = new CompoundTag();
        tag.putBoolean("shown", true);
        tag.putFloat("yaw", yaw);
        tag.putFloat("pitch", pitch);
        writeShown(tag);
        return tag;
    }

    @Override
    protected void saveAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.saveAdditional(tag, registries);
        tag.putFloat("yaw", yaw);
        tag.putFloat("pitch", pitch);
    }

    @Override
    protected void loadAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.loadAdditional(tag, registries);
        boolean shown = tag.getBoolean("shown");
        // A client that is already turning its own copy keeps it, unless it has drifted far off
        boolean keep = shown && age > 0 && Math.abs(Mth.wrapDegrees(tag.getFloat("yaw") - yaw)) < 40;
        if (!keep && tag.contains("yaw")) {
            yaw = yawO = tag.getFloat("yaw");
            pitch = pitchO = tag.getFloat("pitch");
        }
        if (shown) readShown(tag);
    }
}

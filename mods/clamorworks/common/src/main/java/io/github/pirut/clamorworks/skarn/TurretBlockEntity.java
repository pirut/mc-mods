package io.github.pirut.clamorworks.skarn;

import io.github.pirut.clamorworks.choir.SeamWorld;
import io.github.pirut.clamorworks.core.TechTree;
import io.github.pirut.clamorworks.gear.Sights;
import io.github.pirut.clamorworks.team.Teams;
import io.github.pirut.clamorworks.world.SignalPort;
import io.github.pirut.clamorworks.world.Spot;
import java.util.List;
import java.util.Objects;
import javax.annotation.Nullable;
import net.minecraft.core.BlockPos;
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
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.CollisionContext;

/**
 * What both turrets do: look for the nearest Skarn (or geode) in sight, turn to it, and say when they are on it. The
 * server sends only what the turret is aiming at; the client turns its own copy towards that, so it moves smoothly.
 *
 * <p>Angles are the model's: yaw 0 looks north and grows towards west, pitch grows upwards.
 */
public abstract class TurretBlockEntity extends BlockEntity implements SignalPort {
    private static final float TURN = 18, ON_TARGET = 5;

    protected float yaw, pitch;
    /** Client: a tick ago. */
    private float yawO, pitchO;

    /** Server: what it is aiming at. At most one of the two. */
    @Nullable
    private SkarnEntity creature;
    @Nullable
    private BlockPos geode;
    /** What the clients know: an entity id or -1, and the geode. */
    private int targetId = -1;
    private int lookIn;
    private double bonus = 1;
    private int bonusIn;
    private boolean stale;

    protected TurretBlockEntity(BlockEntityType<?> type, BlockPos pos, BlockState state) {
        super(type, pos, state);
        yaw = yawO = 180 - state.getValue(TurretBlock.FACING).toYRot();
    }

    /** The player may give it a condition on a signal cable: without a target it does nothing. */
    @Override
    public boolean takesCondition() {
        return true;
    }

    /** How far it sees, in blocks. */
    public abstract double range();

    /** Height of the pivot of its barrel over the bottom of the block, as in the art. */
    public abstract double pivotHeight();

    /** Has what it takes to hurt something, or may have in a moment. */
    protected abstract boolean able();

    /** Server, every tick. {@code onTarget}: there is a target and the barrel points at it. */
    protected abstract void work(ServerLevel level, boolean onTarget);

    /** Client, every tick. */
    protected void animate(Level level) {}

    /** One line for a player who asks. */
    public abstract Component status();

    public Vec3 pivot() {
        return new Vec3(worldPosition.getX() + 0.5, worldPosition.getY() + pivotHeight(), worldPosition.getZ() + 0.5);
    }

    void tick(Level level) {
        if (level instanceof ServerLevel server) {
            if (--lookIn <= 0 || creature != null && !creature.isAlive()) {
                // A quiet turret looks less often
                lookIn = creature != null ? 6 : 14;
                choose(server);
            }
            Vec3 aim = aim(1);
            boolean on = aim != null && turnTo(aim);
            work(server, on);
            if (stale) send(server);
            return;
        }
        yawO = yaw;
        pitchO = pitch;
        Vec3 aim = aim(1);
        if (aim != null) turnTo(aim);
        else pitch = Mth.approach(pitch, 0, 2);
        animate(level);
    }

    // ------------------------------------------------------------------ aiming

    public boolean hasTarget() {
        return creature != null || geode != null || targetId >= 0;
    }

    /** The point it aims at, or null without a target (or, on a client, if the target isn't known there). */
    @Nullable
    public Vec3 aim(float partialTick) {
        if (geode != null) return Vec3.atBottomCenterOf(geode).add(0, 1.1, 0);
        Entity e = creature;
        if (e == null && targetId >= 0 && level != null) e = level.getEntity(targetId);
        return e == null ? null : e.getPosition(partialTick).add(0, e.getBbHeight() * 0.55, 0);
    }

    /** Turns one tick's worth; true when the barrel is on it. */
    private boolean turnTo(Vec3 aim) {
        Vec3 d = aim.subtract(pivot());
        float wantYaw = (float) Mth.atan2(-d.x, -d.z) * Mth.RAD_TO_DEG;
        float wantPitch = Mth.clamp((float) Mth.atan2(d.y, Math.sqrt(d.x * d.x + d.z * d.z)) * Mth.RAD_TO_DEG, -50, 75);
        yaw = Mth.approachDegrees(yaw, wantYaw, TURN);
        pitch = Mth.approach(pitch, wantPitch, TURN * 0.7f);
        return Math.abs(Mth.wrapDegrees(wantYaw - yaw)) < ON_TARGET && Math.abs(wantPitch - pitch) < ON_TARGET;
    }

    /** Degrees between the barrel and a creature. */
    protected float off(Entity e) {
        Vec3 d = e.position().add(0, e.getBbHeight() * 0.5, 0).subtract(pivot());
        return Math.abs(Mth.wrapDegrees((float) Mth.atan2(-d.x, -d.z) * Mth.RAD_TO_DEG - yaw));
    }

    /** From the pivot towards a point, as far as {@link #range} or the first solid block: where a beam ends. */
    protected Vec3 beamEnd(Level level, Vec3 towards) {
        Vec3 from = pivot(), way = towards.subtract(from).normalize(), to = from.add(way.scale(range()));
        BlockHitResult hit = level.clip(new ClipContext(from.add(way.scale(0.9)), to, ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, CollisionContext.empty()));
        return hit.getType() == HitResult.Type.MISS ? to : hit.getLocation();
    }

    public float yaw(float partialTick) {
        return Mth.rotLerp(partialTick, yawO, yaw);
    }

    public float pitch(float partialTick) {
        return Mth.lerp(partialTick, pitchO, pitch);
    }

    /**
     * Picks whom to shoot: see {@link Sights#pick}, or else a nest in sight.
     */
    protected void choose(ServerLevel level) {
        if (!able() || !SignalPort.allowed(level, worldPosition)) {
            target(null, null);
            return;
        }
        Vec3 from = pivot();
        SkarnEntity best = Sights.pick(level, from, range(), Vec3.ZERO, creature, null);
        if (best != null) {
            target(best, null);
            return;
        }
        // A Mother Seam that has shut only costs bolts
        BlockPos nest = SkarnWorld.at(level, worldPosition).nearestGeode(worldPosition, g -> !SeamWorld.shut(level, g));
        boolean sees = nest != null && nest.closerToCenterThan(from, range()) && level.isLoaded(nest)
                && level.getBlockState(nest).getBlock() instanceof GeodeBlock && Sights.clear(level, from, Vec3.atBottomCenterOf(nest).add(0, 1.1, 0), nest);
        target(null, sees ? nest : null);
    }

    private void target(@Nullable SkarnEntity e, @Nullable BlockPos nest) {
        if (creature == e && Objects.equals(geode, nest)) return;
        creature = e;
        geode = nest;
        targetId = e == null ? -1 : e.getId();
        stale = true;
        retargeted();
    }

    /** The target changed. */
    protected void retargeted() {}

    /** Distance to the target; 0 without one. */
    protected double distance() {
        Vec3 aim = aim(1);
        return aim == null ? 0 : aim.distanceTo(pivot());
    }

    // ------------------------------------------------------------------ hurting

    /** What an amount of damage is with what research adds. */
    /** What research adds to this kind of turret alone, as a fraction. */
    protected double moreDamage() {
        return 0;
    }

    protected float raised(ServerLevel level, double amount) {
        if (--bonusIn <= 0) {
            bonusIn = 20;
            bonus = 1 + Math.max(0, Teams.research(this).bonus(TechTree.TURRET_DAMAGE) + moreDamage());
        }
        return (float) (amount * bonus);
    }

    /** What it aims at, if that is a Skarn. */
    @Nullable
    protected SkarnEntity creature() {
        return creature;
    }

    /** Turrets don't wait for the moment of grace after another hit. */
    protected static void shoot(ServerLevel level, SkarnEntity e, float damage) {
        e.invulnerableTime = 0;
        e.hurt(level.damageSources().generic(), damage);
    }

    /** Hurts the target. */
    protected void damage(ServerLevel level, double amount) {
        hit(level, raised(level, amount));
    }

    /** The same with everything in it already. */
    protected void hit(ServerLevel level, float dealt) {
        if (creature != null && creature.isAlive()) {
            shoot(level, creature, dealt);
        } else if (geode != null && level.getBlockEntity(geode) instanceof GeodeBlockEntity nest) {
            nest.hurt(level, dealt, null);
        }
    }

    // ------------------------------------------------------------------ saving and sending

    /** Clients should hear about a change. */
    protected void markStale() {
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
        tag.putFloat("yaw", yaw);
        tag.putFloat("pitch", pitch);
        tag.putInt("target", targetId);
        if (geode != null) Spot.put(tag, "nest", geode);
        writeShown(tag);
        return tag;
    }

    protected void writeShown(CompoundTag tag) {}

    protected void readShown(CompoundTag tag) {}

    @Override
    protected void saveAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.saveAdditional(tag, registries);
        tag.putFloat("yaw", yaw);
        tag.putFloat("pitch", pitch);
    }

    @Override
    protected void loadAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.loadAdditional(tag, registries);
        boolean shown = tag.contains("target");
        // A client that is already turning its own copy keeps it, unless it has drifted far off
        boolean keep = shown && level != null && Math.abs(Mth.wrapDegrees(tag.getFloat("yaw") - yaw)) < 45;
        if (!keep && tag.contains("yaw")) {
            yaw = yawO = tag.getFloat("yaw");
            pitch = pitchO = tag.getFloat("pitch");
        }
        if (!shown) return;
        targetId = tag.getInt("target");
        geode = tag.contains("nest") ? Spot.get(tag, "nest") : null;
        readShown(tag);
    }
}

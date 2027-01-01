package io.github.pirut.clamorworks.skarn;

import io.github.pirut.clamorworks.core.TechTree;
import io.github.pirut.clamorworks.machine.BigBlock;
import io.github.pirut.clamorworks.machine.TechState;
import io.github.pirut.clamorworks.world.SignalPort;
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

    /** Those in range, to choose from; shared, as turrets look one after the other. */
    private static final SkarnEntity[] IN_RANGE = new SkarnEntity[1200];
    private static final SkarnEntity[] FIRST = new SkarnEntity[4];
    private static final double[] FIRST_D = new double[FIRST.length];

    /**
     * Picks whom to shoot: the nearest awake Skarn in sight, since those are at the wall, but not one that other turrets have already
     * promised enough to kill. Guards asleep round a nest are left to sleep.
     */
    protected void choose(ServerLevel level) {
        if (!able() || !SignalPort.allowed(level, worldPosition)) {
            target(null, null);
            return;
        }
        Vec3 from = pivot();
        long now = level.getGameTime();
        SkarnWorld world = SkarnWorld.of(level);
        int n = world.swarm().near(from.x, from.z, range(), IN_RANGE), found = 0;
        for (int i = 0; i < n; i++) {
            SkarnEntity e = IN_RANGE[i];
            IN_RANGE[i] = null;
            if (e != creature && e.spoken(now) <= 0) continue;
            double d = e.distanceToSqr(from);
            if (d > range() * range()) continue;
            // The few nearest, in order: looking along a line is the dear part
            int at = found < FIRST.length ? found++ : FIRST.length;
            for (; at > 0 && FIRST_D[at - 1] > d; at--) {
                if (at == FIRST.length) continue;
                FIRST[at] = FIRST[at - 1];
                FIRST_D[at] = FIRST_D[at - 1];
            }
            if (at == FIRST.length) continue;
            FIRST[at] = e;
            FIRST_D[at] = d;
        }
        SkarnEntity best = null;
        for (int i = 0; i < found; i++) {
            if (best == null && valid(level, FIRST[i], from)) best = FIRST[i];
            FIRST[i] = null;
        }
        if (best != null) {
            // Not from one to the other and back: the one it is on will do unless it is much farther off
            boolean stay = creature != null && best != creature && creature.spoken(now) > 0 && creature.distanceToSqr(from) < 2 * best.distanceToSqr(from)
                    && valid(level, creature, from);
            if (!stay) target(best, null);
            return;
        }
        BlockPos nest = world.nearestGeode(worldPosition);
        boolean sees = nest != null && nest.closerToCenterThan(from, range()) && level.isLoaded(nest)
                && level.getBlockState(nest).getBlock() instanceof GeodeBlock && clear(level, from, Vec3.atBottomCenterOf(nest).add(0, 1.1, 0), nest);
        target(null, sees ? nest : null);
    }

    private boolean valid(ServerLevel level, SkarnEntity e, Vec3 from) {
        if (!e.isAlive() || e.level() != level || e.distanceToSqr(from) > range() * range()) return false;
        // The middle, or for tall ones the top
        return clear(level, from, e.position().add(0, e.getBbHeight() * 0.55, 0), null)
                || e.getBbHeight() > 1 && clear(level, from, e.position().add(0, e.getBbHeight() * 0.9, 0), null);
    }

    /** Nothing solid between. {@code end}: a geode whose own blocks don't count. */
    private static boolean clear(ServerLevel level, Vec3 from, Vec3 to, @Nullable BlockPos end) {
        Vec3 way = to.subtract(from);
        double far = way.length();
        if (far < 1.2) return true;
        // From outside the turret's own upper block
        Vec3 start = from.add(way.scale(0.9 / far));
        for (int walls = 0; walls < 4; walls++) {
            BlockHitResult hit = level.clip(new ClipContext(start, to, ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, CollisionContext.empty()));
            if (hit.getType() == HitResult.Type.MISS || end != null && BigBlock.resolve(level, hit.getBlockPos()).equals(end)) return true;
            // Fences and walls stop feet half a block above what there is to see of them: bolts go over
            double over = hit.getBlockPos().getY() + 1, beyond = hit.getLocation().distanceTo(from) + 1.1;
            if (hit.getLocation().y < over || beyond >= far) return false;
            start = from.add(way.scale(beyond / far));
            if (start.y < over) return false;
        }
        return false;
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
    protected float raised(ServerLevel level, double amount) {
        if (--bonusIn <= 0) {
            bonusIn = 20;
            bonus = 1 + Math.max(0, TechState.get(level.getServer()).research().bonus(TechTree.TURRET_DAMAGE));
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
        float dealt = raised(level, amount);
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
        if (geode != null) tag.putLong("nest", geode.asLong());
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
        geode = tag.contains("nest") ? BlockPos.of(tag.getLong("nest")) : null;
        readShown(tag);
    }
}

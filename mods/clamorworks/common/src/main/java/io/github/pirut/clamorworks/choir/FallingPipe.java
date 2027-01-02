package io.github.pirut.clamorworks.choir;

import io.github.pirut.clamorworks.core.choir.Giant;
import io.github.pirut.clamorworks.world.Chunks;
import io.github.pirut.clamorworks.world.Sounds;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.BlockParticleOption;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.syncher.EntityDataAccessor;
import net.minecraft.network.syncher.EntityDataSerializers;
import net.minecraft.network.syncher.SynchedEntityData;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;
import org.joml.Vector3f;

/**
 * One of the Colossus's pipes on its way: up from his back, over, and straight down on the place that is marked all that time. A Howler's shout
 * breaks it in the air. Its way is the same sum on both sides, so nothing has to be sent.
 */
public final class FallingPipe extends Entity {
    private static final EntityDataAccessor<Vector3f> FROM = SynchedEntityData.defineId(FallingPipe.class, EntityDataSerializers.VECTOR3),
            TO = SynchedEntityData.defineId(FallingPipe.class, EntityDataSerializers.VECTOR3);
    private static final EntityDataAccessor<Float> HIGH = SynchedEntityData.defineId(FallingPipe.class, EntityDataSerializers.FLOAT);

    private Colossus thrower;
    private final double[] from = new double[3], to = new double[3], at = new double[3];

    public FallingPipe(EntityType<? extends FallingPipe> type, Level level) {
        super(type, level);
        noPhysics = true;
    }

    FallingPipe(ServerLevel level, Colossus thrower, Vec3 from, Vec3 to, double high) {
        this(ChoirContent.COLOSSUS_SHARD.get(), level);
        this.thrower = thrower;
        entityData.set(FROM, from.toVector3f());
        entityData.set(TO, to.toVector3f());
        entityData.set(HIGH, (float) high);
        setPos(from);
    }

    @Override
    protected void defineSynchedData(SynchedEntityData.Builder builder) {
        builder.define(FROM, new Vector3f());
        builder.define(TO, new Vector3f());
        builder.define(HIGH, 0f);
    }

    /** Where it will come down. */
    public Vec3 mark() {
        return new Vec3(entityData.get(TO));
    }

    /** 0 to 1: how far it has got. */
    public float way(float partial) {
        return Mth.clamp((tickCount + partial) / Giant.PIPE_FLIES, 0, 1);
    }

    public boolean falls() {
        return tickCount > Giant.PIPE_FLIES - Giant.PIPE_FALLS;
    }

    @Override
    public void tick() {
        xo = xOld = getX();
        yo = yOld = getY();
        zo = zOld = getZ();
        set(from, entityData.get(FROM));
        set(to, entityData.get(TO));
        Giant.pipe(from, to, entityData.get(HIGH), tickCount, at);
        if (!(level() instanceof ServerLevel level)) {
            setPos(at[0], at[1], at[2]);
            if (falls()) level().addParticle(ParticleTypes.FLAME, getX(), getY() + 1, getZ(), 0, 0.05, 0);
            return;
        }
        if (thrower == null || thrower.isRemoved() && !falls()) {
            shatter();
            return;
        }
        if (falls() && roof(level, getY(), at[1])) return;
        setPos(at[0], at[1], at[2]);
        if (tickCount >= Giant.PIPE_FLIES) burst(level, 1);
    }

    private static void set(double[] out, Vector3f v) {
        out[0] = v.x;
        out[1] = v.y;
        out[2] = v.z;
    }

    /** What somebody has put over their head gives way, or takes the blow for them. */
    private boolean roof(ServerLevel level, double above, double below) {
        for (int y = Mth.floor(above); y > Math.max(Mth.floor(below), Mth.floor(to[1]) + 1); y--) {
            BlockPos p = BlockPos.containing(to[0], y, to[2]);
            BlockState s = Chunks.state(level, p);
            if (s == null || Terrain.top(level, p, s) <= 0) continue;
            if (Terrain.natural(s) && y > to[1] + 6) continue;
            thrower.crush(level, p, 260);
            if (Terrain.top(level, p, level.getBlockState(p)) <= 0) continue;
            setPos(to[0], y + 1, to[2]);
            burst(level, 0.5);
            return true;
        }
        return false;
    }

    private void burst(ServerLevel level, double force) {
        thrower.pipeLands(level, position(), force);
        dust(level, 40);
        Sounds.COLOSSUS_RAIN.at(level, getX(), getY(), getZ());
        discard();
    }

    private void dust(ServerLevel level, int n) {
        level.sendParticles(new BlockParticleOption(ParticleTypes.BLOCK, Blocks.BASALT.defaultBlockState()), getX(), getY() + 0.5, getZ(), n, 0.9, 0.6, 0.9, 0.15);
        level.sendParticles(ParticleTypes.FLAME, getX(), getY() + 0.5, getZ(), n / 3, 0.8, 0.3, 0.8, 0.05);
    }

    /** A shout has broken it in the air. */
    void shatter() {
        if (!(level() instanceof ServerLevel level) || isRemoved()) return;
        dust(level, 24);
        Sounds.SKARN_SHARD.at(level, getX(), getY(), getZ());
        discard();
    }

    /** Where the server says it is doesn't matter: see the class comment. */
    @Override
    public void lerpTo(double x, double y, double z, float yaw, float pitch, int steps) {}

    @Override
    public boolean shouldBeSaved() {
        return false;
    }

    @Override
    public boolean isAttackable() {
        return false;
    }

    @Override
    public boolean shouldRenderAtSqrDistance(double distance) {
        return distance < 160 * 160;
    }

    @Override
    protected void readAdditionalSaveData(CompoundTag tag) {}

    @Override
    protected void addAdditionalSaveData(CompoundTag tag) {}
}

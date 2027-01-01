package io.github.pirut.clamorworks.skarn;

import io.github.pirut.clamorworks.gear.DefenceBlockEntity;
import io.github.pirut.clamorworks.gear.GearDamage;
import io.github.pirut.clamorworks.machine.BigBlock;
import javax.annotation.Nullable;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.BlockParticleOption;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.network.syncher.EntityDataAccessor;
import net.minecraft.network.syncher.EntityDataSerializers;
import net.minecraft.network.syncher.SynchedEntityData;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.tags.DamageTypeTags;
import net.minecraft.util.Mth;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;

/**
 * A tower of living rock that grows at old nests and stays where it is. It throws shards at whoever comes within {@link #RANGE} blocks and at
 * works that are put up there. Steel in the hand and bolts from a rifle do little to it; fire and blasts a lot, and a turret with iron clips
 * sees a little farther than it does.
 */
public class SkarnSpire extends SkarnEntity {
    /** Blocks it throws: a bit less than a turret with iron clips shoots, and no more than one with stone clips. */
    public static final int RANGE = 24;
    /** Ticks it takes to come out of the ground, as the art has it; and the tick of a throw from which it no longer follows its target. */
    public static final int GROWS = 60;
    private static final int HOLD = 20;
    /** Where the loaded shard is, over its feet. */
    private static final double TIP = 3.1;
    /** What is left of a hit: with what one has in the hand, from a bow or a gun, and from flames and blasts. */
    private static final float HAND = 0.25f, SHOT = 0.4f;
    static final float FORCE = 1.6f;

    private static final EntityDataAccessor<Boolean> GROWING = SynchedEntityData.defineId(SkarnSpire.class, EntityDataSerializers.BOOLEAN);

    /** Its place in the nest it belongs to. */
    @Nullable
    NestField.Post post;
    private int grown;
    /** The part of the works it throws at, and when it last looked for one. */
    @Nullable
    private BlockPos mark;
    private long marked = Long.MIN_VALUE / 2;
    /** Where its target was a tick ago, and which way it goes, evened out. */
    private Vec3 was = Vec3.ZERO, goes = Vec3.ZERO;

    public SkarnSpire(EntityType<? extends SkarnSpire> type, Level level) {
        super(type, level);
    }

    @Override
    public SkarnKind kind() {
        return SkarnKind.SPIRE;
    }

    @Override
    protected void defineSynchedData(SynchedEntityData.Builder builder) {
        super.defineSynchedData(builder);
        builder.define(GROWING, false);
    }

    /** It comes out of the ground before everybody's eyes. */
    void grow() {
        entityData.set(GROWING, true);
        grown = 0;
    }

    /** Both sides. */
    public boolean growing() {
        return entityData.get(GROWING);
    }

    /** It stays. */
    @Override
    public void march(BlockPos target) {}

    // ------------------------------------------------------------------ the swarm calls these

    /** Every tick. */
    void stand(ServerLevel level, Swarm swarm, long now) {
        if (growing()) {
            grown++;
            if (grown % 6 == 0) {
                level.sendParticles(new BlockParticleOption(ParticleTypes.BLOCK, rubble(grade())), getX(), getY() + 0.1, getZ(), 10, 0.7, 0.1, 0.7, 0.1);
                playSound(SoundEvents.DEEPSLATE_BREAK, 1.2f, 0.5f);
            }
            if (grown >= GROWS) entityData.set(GROWING, false);
            return;
        }
        strikeStep(level);
        if ((now + getId()) % 10 != 0) return;
        // The ground may be dug away under it
        double floor = swarm.land.stand(getBlockX(), getBlockZ(), getY(), 0, 1);
        if (floor < getY() - 0.01) setPos(getX(), Math.max(floor, getY() - 4), getZ());
        if (readyToStrike() && !swarm.hushed()) look(level, swarm, now);
    }

    private void look(ServerLevel level, Swarm swarm, long now) {
        ServerPlayer best = null;
        double bestD = RANGE * RANGE;
        for (ServerPlayer p : swarm.players()) {
            double d = p.distanceToSqr(this);
            if (d >= bestD || !canAttack(p) || !sees(level, p.getEyePosition(), null) && !sees(level, p.position().add(0, 0.4, 0), null)) continue;
            best = p;
            bestD = d;
        }
        if (best != null) {
            foe = best;
            was = best.position();
            goes = Vec3.ZERO;
            beginStrike(null);
            return;
        }
        foe = null;
        if (now - marked > 50) {
            marked = now;
            mark = BlockWounds.allowed(level) ? works(level) : null;
        }
        if (mark != null && BlockWounds.isWorks(level, mark, level.getBlockState(mark))) beginStrike(mark);
    }

    /** The nearest turret in reach and in sight, or else the nearest of anything that was built. */
    @Nullable
    private BlockPos works(ServerLevel level) {
        BlockPos best = null;
        double bestScore = Double.MAX_VALUE;
        int looks = 12;
        for (int cx = Mth.floor(getX() - RANGE) >> 4; cx <= Mth.floor(getX() + RANGE) >> 4; cx++) {
            for (int cz = Mth.floor(getZ() - RANGE) >> 4; cz <= Mth.floor(getZ() + RANGE) >> 4; cz++) {
                LevelChunk chunk = level.getChunkSource().getChunkNow(cx, cz);
                if (chunk == null) continue;
                for (BlockEntity be : chunk.getBlockEntities().values()) {
                    BlockPos p = be.getBlockPos();
                    double d = p.distToCenterSqr(position());
                    double score = be instanceof TurretBlockEntity || be instanceof DefenceBlockEntity ? d : d + 1e6;
                    if (d > RANGE * RANGE || score >= bestScore || !Solid.of(be.getBlockState()).works || looks-- <= 0 || !sees(level, Vec3.atCenterOf(p), p)) continue;
                    best = p;
                    bestScore = score;
                }
            }
        }
        return best;
    }

    private Vec3 tip() {
        return position().add(0, TIP, 0);
    }

    /** Nothing solid between, apart from {@code end} itself. */
    private boolean sees(ServerLevel level, Vec3 to, @Nullable BlockPos end) {
        BlockHitResult hit = level.clip(new ClipContext(tip(), to, ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, this));
        return hit.getType() == HitResult.Type.MISS || end != null && BigBlock.resolve(level, hit.getBlockPos()).equals(end);
    }

    // ------------------------------------------------------------------ throwing

    /** It follows its target for a second, and then holds still and throws: who turns round then is missed. */
    @Override
    void strikeTick(int tick) {
        if (foe != null && tick <= kind().hitTick) {
            Vec3 now = foe.position();
            goes = goes.scale(0.75).add(now.subtract(was).scale(0.25));
            was = now;
        }
        if (tick > HOLD) return;
        Vec3 aim = aim();
        if (aim == null) return;
        face(aim.x - getX(), aim.z - getZ(), 12);
        double flat = Math.hypot(aim.x - getX(), aim.z - getZ());
        float pitch = (float) -Mth.atan2(aim.y - getY() - TIP, flat) * Mth.RAD_TO_DEG;
        setXRot(Mth.approach(getXRot(), Mth.clamp(pitch, -40, 35), 6));
    }

    @Override
    void land(ServerLevel level) {
        Vec3 aim = aim();
        if (aim == null) return;
        // Where a walking target will be, more or less
        if (strikeBlock() == null && foe != null) {
            double ticks = aim.distanceTo(tip()) / SpireShard.SPEED;
            aim = aim.add(Mth.clamp(goes.x, -0.4, 0.4) * ticks * 0.7, 0, Mth.clamp(goes.z, -0.4, 0.4) * ticks * 0.7);
        }
        SpireShard shard = new SpireShard(level, this, grade(), (float) kind().damage(grade()), kind().blockDamage(grade()));
        Vec3 from = tip(), way = aim.subtract(from).normalize();
        shard.setPos(from.x + way.x * 1.2, from.y + way.y * 1.2, from.z + way.z * 1.2);
        shard.hurl(aim);
        level.addFreshEntity(shard);
        playSound(SoundEvents.TRIDENT_THROW.value(), 2, 0.6f);
        playSound(SoundEvents.DEEPSLATE_PLACE, 1.5f, 0.6f);
    }

    // ------------------------------------------------------------------ being hurt

    /** What a hit does to it: see {@link #HAND} and the others. */
    static float worth(DamageSource source, float amount) {
        if (source.is(DamageTypeTags.IS_EXPLOSION) || source.is(GearDamage.BLAST) || source.is(GearDamage.FLAME)) return amount * FORCE;
        if (source.is(GearDamage.BOLT) || source.is(DamageTypeTags.IS_PROJECTILE)) return amount * SHOT;
        return source.getDirectEntity() instanceof Player ? amount * HAND : amount;
    }

    @Override
    public boolean hurt(DamageSource source, float amount) {
        return super.hurt(source, worth(source, amount));
    }

    /** It is part of the land: nothing moves it. */
    @Override
    public void knockback(double strength, double x, double z) {}
}

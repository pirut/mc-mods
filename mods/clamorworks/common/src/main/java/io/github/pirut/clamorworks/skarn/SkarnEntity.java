package io.github.pirut.clamorworks.skarn;

import io.github.pirut.clamorworks.ModItems;
import javax.annotation.Nullable;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.particles.BlockParticleOption;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.syncher.EntityDataAccessor;
import net.minecraft.network.syncher.EntityDataSerializers;
import net.minecraft.network.syncher.SynchedEntityData;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.tags.ItemTags;
import net.minecraft.util.Mth;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.ai.attributes.AttributeInstance;
import net.minecraft.world.entity.ai.attributes.AttributeSupplier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.ai.goal.FloatGoal;
import net.minecraft.world.entity.ai.goal.LookAtPlayerGoal;
import net.minecraft.world.entity.ai.goal.RandomLookAroundGoal;
import net.minecraft.world.entity.ai.goal.WaterAvoidingRandomStrollGoal;
import net.minecraft.world.entity.ai.goal.target.HurtByTargetGoal;
import net.minecraft.world.entity.ai.goal.target.NearestAttackableTargetGoal;
import net.minecraft.world.entity.decoration.ArmorStand;
import net.minecraft.world.entity.monster.Monster;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.GameRules;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

/**
 * Living rock, woken by noise. All four kinds share this: a grade that makes them tougher, a march towards whatever is
 * loudest, and a strike that takes time. The blow lands on a fixed frame of the attack animation, so a player who sees it
 * coming can step away.
 */
public abstract class SkarnEntity extends Monster {
    private static final EntityDataAccessor<Integer> GRADE = SynchedEntityData.defineId(SkarnEntity.class, EntityDataSerializers.INT);
    /** Entity event: a strike begins. */
    private static final byte STRIKE = 4;
    /** After this many ticks without a blow struck or a target seen it goes back to being rubble. */
    private static final int SETTLE = 9600;
    /** A target farther off than this is forgotten. */
    private static final double GIVE_UP = 44;

    /** Client: {@code tickCount} when the last strike began. */
    private int strikeSeen = -1000;
    /** Client: blocks walked, and how much of a walk it is. */
    private float walked, walkedO, pace, paceO;

    /** Server: ticks into the strike, or -1. */
    private int strike = -1;
    private int rest;
    @Nullable
    private BlockPos strikeBlock;
    @Nullable
    private BlockPos march;
    private int settle = SETTLE;

    protected SkarnEntity(EntityType<? extends SkarnEntity> type, Level level) {
        super(type, level);
        xpReward = switch (kind()) {
            case CHIPPER -> 3;
            case RAM, LOBBER -> 8;
            case MONOLITH -> 60;
        };
    }

    /** A constant of the class: the constructor already needs it. */
    public abstract SkarnKind kind();

    /** Makes one of a kind and a grade, ready to add to the level. */
    @Nullable
    public static SkarnEntity create(ServerLevel level, SkarnKind kind, int grade, double x, double y, double z, float yaw) {
        SkarnEntity e = SkarnContent.type(kind).create(level);
        if (e == null) return null;
        e.moveTo(x, y, z, yaw, 0);
        e.yBodyRot = e.yHeadRot = yaw;
        e.setGrade(grade);
        return e;
    }

    static AttributeSupplier.Builder attributes(SkarnKind kind) {
        boolean big = kind == SkarnKind.MONOLITH;
        return Monster.createMonsterAttributes()
                .add(Attributes.MAX_HEALTH, kind.health(0))
                .add(Attributes.ATTACK_DAMAGE, kind.damage(0))
                .add(Attributes.MOVEMENT_SPEED, kind.speed(0))
                .add(Attributes.KNOCKBACK_RESISTANCE, kind.hold)
                .add(Attributes.ARMOR, kind == SkarnKind.RAM || big ? 8 : 3)
                .add(Attributes.FOLLOW_RANGE, big ? 36 : 26)
                .add(Attributes.STEP_HEIGHT, big ? 2.1 : 1.05);
    }

    @Override
    protected void registerGoals() {
        goalSelector.addGoal(0, new FloatGoal(this));
        goalSelector.addGoal(2, new SkarnGoals.Fight(this));
        goalSelector.addGoal(3, new SkarnGoals.Wreck(this));
        goalSelector.addGoal(4, new SkarnGoals.March(this));
        goalSelector.addGoal(6, new WaterAvoidingRandomStrollGoal(this, 0.6));
        goalSelector.addGoal(7, new LookAtPlayerGoal(this, Player.class, 10));
        goalSelector.addGoal(8, new RandomLookAroundGoal(this));
        targetSelector.addGoal(1, new HurtByTargetGoal(this, SkarnEntity.class));
        targetSelector.addGoal(2, new NearestAttackableTargetGoal<>(this, Player.class, true));
    }

    // ------------------------------------------------------------------ grade

    @Override
    protected void defineSynchedData(SynchedEntityData.Builder builder) {
        super.defineSynchedData(builder);
        builder.define(GRADE, 0);
    }

    public int grade() {
        return Mth.clamp(entityData.get(GRADE), 0, 3);
    }

    /** 0 slate, 1 clay, 2 chalk, 3 obsidian. Also restores full health. */
    public void setGrade(int grade) {
        entityData.set(GRADE, Mth.clamp(grade, 0, 3));
        applyGrade();
        setHealth(getMaxHealth());
    }

    private void applyGrade() {
        base(getAttribute(Attributes.MAX_HEALTH), kind().health(grade()));
        base(getAttribute(Attributes.ATTACK_DAMAGE), kind().damage(grade()));
        base(getAttribute(Attributes.MOVEMENT_SPEED), kind().speed(grade()));
    }

    private static void base(@Nullable AttributeInstance a, double value) {
        if (a != null) a.setBaseValue(value);
    }

    /** What its chips look like, for particles. */
    static BlockState rubble(int grade) {
        return (switch (grade) {
            case 1 -> Blocks.TERRACOTTA;
            case 2 -> Blocks.CALCITE;
            case 3 -> Blocks.OBSIDIAN;
            default -> Blocks.STONE;
        }).defaultBlockState();
    }

    void chips(int count) {
        if (!(level() instanceof ServerLevel level)) return;
        double w = getBbWidth() * 0.35, h = getBbHeight() * 0.3;
        level.sendParticles(new BlockParticleOption(ParticleTypes.BLOCK, rubble(grade())), getX(), getY(0.5), getZ(), count, w, h, w, 0.05);
    }

    // ------------------------------------------------------------------ marching

    /** Where it is heading, or null. */
    @Nullable
    public BlockPos march() {
        return march;
    }

    /** Sends it towards a place; it wrecks what it finds there. */
    public void march(@Nullable BlockPos target) {
        march = target == null ? null : target.immutable();
        if (target != null) settle = SETTLE;
    }

    /** It got there and nothing is left: on to the next loud place, if there is one near. */
    void arrived() {
        BlockPos next = level() instanceof ServerLevel level ? DinData.of(level).loudest(blockPosition(), 96) : null;
        march = next == null || march != null && next.closerThan(march, 8) ? null : next;
    }

    /** Goes back to rubble, with no reward. */
    public void crumble() {
        chips(20);
        playSound(SoundEvents.STONE_BREAK, 1, 0.6f);
        discard();
    }

    // ------------------------------------------------------------------ striking

    boolean striking() {
        return strike >= 0;
    }

    boolean readyToStrike() {
        return strike < 0 && rest <= 0;
    }

    /** Starts the attack animation. {@code block}: what to hit, if it isn't (only) the target. */
    void beginStrike(@Nullable BlockPos block) {
        strike = 0;
        strikeBlock = block;
        settle = SETTLE;
        getNavigation().stop();
        level().broadcastEntityEvent(this, STRIKE);
        playSound(SoundEvents.GRINDSTONE_USE, 0.5f * loudness(), getVoicePitch() * 0.8f);
    }

    /** Where the blow is aimed: the block, or the middle of the target. */
    @Nullable
    Vec3 aim() {
        if (strikeBlock != null) return Vec3.atCenterOf(strikeBlock);
        LivingEntity t = getTarget();
        return t == null ? null : t.position().add(0, t.getBbHeight() * 0.5, 0);
    }

    @Nullable
    BlockPos strikeBlock() {
        return strikeBlock;
    }

    /** How close its box should come to what it attacks before it strikes. */
    double closeTo() {
        return kind().reach * 0.6;
    }

    /** Whether a strike begun now would reach. */
    boolean inReach(AABB box) {
        return gap(getBoundingBox(), box) <= kind().reach;
    }

    /** Distance between two boxes; 0 if they touch. */
    static double gap(AABB a, AABB b) {
        double x = Math.max(0, Math.max(a.minX - b.maxX, b.minX - a.maxX));
        double y = Math.max(0, Math.max(a.minY - b.maxY, b.minY - a.maxY));
        double z = Math.max(0, Math.max(a.minZ - b.maxZ, b.minZ - a.maxZ));
        return Math.sqrt(x * x + y * y + z * z);
    }

    /** Every server tick of a strike, from 1. */
    protected void strikeTick(int tick) {
        Vec3 aim = aim();
        if (aim != null && tick <= kind().hitTick) face(aim, 18);
    }

    /** The frame the blow lands on. */
    protected abstract void land(ServerLevel level);

    void face(Vec3 at, float step) {
        double dx = at.x - getX(), dz = at.z - getZ();
        if (dx * dx + dz * dz < 0.01) return;
        float yaw = (float) Mth.atan2(dz, dx) * Mth.RAD_TO_DEG - 90;
        setYRot(Mth.approachDegrees(getYRot(), yaw, step));
        yBodyRot = yHeadRot = getYRot();
    }

    /** Hurts a creature with this one's blow and shoves it away. Skarn don't hurt each other. */
    boolean blow(LivingEntity e, double strength, double shove, double lift) {
        if (!e.isAlive() || e instanceof SkarnEntity || e instanceof ArmorStand) return false;
        float damage = (float) (getAttributeValue(Attributes.ATTACK_DAMAGE) * strength);
        if (!e.hurt(damageSources().mobAttack(this), damage)) return false;
        if (shove > 0) e.knockback(shove, getX() - e.getX(), getZ() - e.getZ());
        if (lift > 0) e.setDeltaMovement(e.getDeltaMovement().add(0, lift * (1 - e.getAttributeValue(Attributes.KNOCKBACK_RESISTANCE)), 0));
        e.hurtMarked = true;
        return true;
    }

    boolean breakBlock(ServerLevel level, @Nullable BlockPos pos, double strength) {
        return pos != null && BlockWounds.hit(level, pos, (float) (kind().blockDamage(grade()) * strength), this);
    }

    /**
     * The nearest block that stops this one from walking towards a point: something at least two high, or too high to
     * step on. Null if the way is open or can't be broken.
     */
    @Nullable
    BlockPos inTheWay(double x, double z) {
        double dx = x - getX(), dz = z - getZ(), len = Math.sqrt(dx * dx + dz * dz);
        if (len < 0.1) return null;
        dx /= len;
        dz /= len;
        int feet = Mth.floor(getY() + 0.1), top = Mth.floor(getY() + Math.max(1.5, getBbHeight() - 0.05));
        for (double s = 0.35; s <= 1.8; s += 0.35) {
            AABB box = getBoundingBox().move(dx * s, 0, dz * s).deflate(0.08, 0, 0.08);
            BlockPos best = null;
            double bestD = Double.MAX_VALUE;
            for (BlockPos p : BlockPos.betweenClosed(Mth.floor(box.minX), feet, Mth.floor(box.minZ), Mth.floor(box.maxX), top, Mth.floor(box.maxZ))) {
                BlockState state = level().getBlockState(p);
                if (state.isAir()) continue;
                double high = state.getCollisionShape(level(), p).max(Direction.Axis.Y);
                // An empty shape answers minus infinity
                if (!(high > 0) || p.getY() + high - getY() <= maxUpStep() + 0.01) continue;
                if (BlockWounds.toughness(level(), p, state) < 0) continue;
                double d = p.distToCenterSqr(getX(), getY() + 1, getZ());
                if (d < bestD) {
                    bestD = d;
                    best = p.immutable();
                }
            }
            if (best != null) return best;
        }
        return null;
    }

    /** True for the one that walks straight through things instead of looking for a path. */
    boolean ploughs() {
        return false;
    }

    @Override
    protected void customServerAiStep() {
        super.customServerAiStep();
        if (rest > 0) rest--;
        LivingEntity target = getTarget();
        if (target != null && tickCount % 20 == 0 && (!target.isAlive() || !canAttack(target) || distanceToSqr(target) > GIVE_UP * GIVE_UP)) setTarget(null);
        if (strike >= 0) {
            strike++;
            strikeTick(strike);
            if (strike == kind().hitTick && level() instanceof ServerLevel level) land(level);
            if (strike >= kind().strikeTicks) {
                strike = -1;
                strikeBlock = null;
                rest = kind().restTicks + random.nextInt(8);
            }
        }
        if (getTarget() == null && !isPersistenceRequired() && !hasCustomName() && --settle <= 0) crumble();
    }

    // ------------------------------------------------------------------ being hurt

    /** A pickaxe is the right tool for a walking rock. */
    @Override
    public boolean hurt(DamageSource source, float amount) {
        if (source.getEntity() instanceof SkarnEntity) return false;
        if (source.getDirectEntity() instanceof Player p && p.getMainHandItem().is(ItemTags.PICKAXES)) amount *= 1.6f;
        boolean hurt = super.hurt(source, amount);
        if (hurt) chips(kind() == SkarnKind.MONOLITH ? 8 : 4);
        return hurt;
    }

    @Override
    public void die(DamageSource source) {
        boolean first = !dead;
        super.die(source);
        if (!first || !dead || !(level() instanceof ServerLevel level)) return;
        chips(kind() == SkarnKind.MONOLITH ? 50 : 14);
        if (!level.getGameRules().getBoolean(GameRules.RULE_DOMOBLOOT)) return;
        int most = kind().shards + grade();
        int n = kind() == SkarnKind.CHIPPER ? random.nextInt(most + 1) : most / 2 + random.nextInt(most / 2 + 2);
        while (n > 0) {
            int stack = Math.min(n, 4);
            spawnAtLocation(new ItemStack(ModItems.SKARN_SHARD.get(), stack));
            n -= stack;
        }
    }

    /** Lies there for the length of the death animation. */
    @Override
    protected void tickDeath() {
        deathTime++;
        if (deathTime >= kind().deathTicks && !level().isClientSide() && !isRemoved()) {
            chips(kind() == SkarnKind.MONOLITH ? 40 : 8);
            remove(Entity.RemovalReason.KILLED);
        }
    }

    @Override
    public boolean canBeAffected(MobEffectInstance effect) {
        return !effect.is(MobEffects.POISON) && !effect.is(MobEffects.WITHER) && super.canBeAffected(effect);
    }

    @Override
    protected int decreaseAirSupply(int air) {
        return air;
    }

    @Override
    public boolean causeFallDamage(float distance, float multiplier, DamageSource source) {
        return false;
    }

    @Override
    public boolean isAlliedTo(Entity other) {
        return other instanceof SkarnEntity || super.isAlliedTo(other);
    }

    /** A wave keeps coming while its players are far away; {@link #SETTLE} ends it instead. */
    @Override
    public boolean removeWhenFarAway(double distance) {
        return false;
    }

    // ------------------------------------------------------------------ sound

    private float loudness() {
        return kind() == SkarnKind.MONOLITH ? 2.2f : kind() == SkarnKind.CHIPPER ? 0.6f : 1;
    }

    @Override
    public float getVoicePitch() {
        float base = switch (kind()) {
            case CHIPPER -> 0.95f;
            case RAM -> 0.6f;
            case LOBBER -> 0.72f;
            case MONOLITH -> 0.5f;
        };
        return base + (random.nextFloat() - 0.5f) * 0.12f;
    }

    @Override
    protected float getSoundVolume() {
        return loudness();
    }

    @Nullable
    @Override
    protected SoundEvent getAmbientSound() {
        return SoundEvents.DEEPSLATE_STEP;
    }

    @Override
    public int getAmbientSoundInterval() {
        return 160;
    }

    @Override
    protected SoundEvent getHurtSound(DamageSource source) {
        return SoundEvents.STONE_HIT;
    }

    @Override
    protected SoundEvent getDeathSound() {
        return SoundEvents.DEEPSLATE_BREAK;
    }

    @Override
    protected void playStepSound(BlockPos pos, BlockState state) {
        playSound(kind() == SkarnKind.CHIPPER ? SoundEvents.STONE_STEP : SoundEvents.DEEPSLATE_STEP, 0.25f * loudness(), getVoicePitch());
    }

    // ------------------------------------------------------------------ client animation

    @Override
    public void handleEntityEvent(byte id) {
        if (id == STRIKE) strikeSeen = tickCount;
        else super.handleEntityEvent(id);
    }

    /** Keeps the walk animation in step with the ground. */
    @Override
    public void tick() {
        super.tick();
        if (!level().isClientSide()) return;
        double dx = getX() - xo, dz = getZ() - zo, went = Math.sqrt(dx * dx + dz * dz);
        walkedO = walked;
        paceO = pace;
        if (went < 2) walked += (float) went;
        pace += ((went > 0.008 && !isDeadOrDying() ? 1 : 0) - pace) * 0.25f;
    }

    /** Client: seconds into the walk animation, by distance, so the feet don't slide. */
    public float walkSeconds(float partialTick) {
        return Mth.lerp(partialTick, walkedO, walked) / kind().stride * kind().cycle;
    }

    /** Client: 0 standing, 1 walking, eased. */
    public float pace(float partialTick) {
        return Mth.lerp(partialTick, paceO, pace);
    }

    /** Client: seconds since the last strike began; the renderer plays {@code attack} while this is shorter than it. */
    public float strikeSeconds(float partialTick) {
        return (tickCount - strikeSeen + partialTick) / 20f;
    }

    // ------------------------------------------------------------------ saving

    @Override
    public void addAdditionalSaveData(CompoundTag tag) {
        super.addAdditionalSaveData(tag);
        tag.putInt("grade", grade());
        tag.putInt("settle", settle);
        if (march != null) tag.putLong("march", march.asLong());
    }

    @Override
    public void readAdditionalSaveData(CompoundTag tag) {
        super.readAdditionalSaveData(tag);
        entityData.set(GRADE, Mth.clamp(tag.getInt("grade"), 0, 3));
        applyGrade();
        if (!tag.contains("Health")) setHealth(getMaxHealth());
        if (tag.contains("settle")) settle = tag.getInt("settle");
        march = tag.contains("march") ? BlockPos.of(tag.getLong("march")) : null;
    }
}

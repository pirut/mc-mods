package io.github.pirut.clamorworks.skarn;

import io.github.pirut.clamorworks.ModItems;
import javax.annotation.Nullable;
import net.minecraft.core.BlockPos;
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
import net.minecraft.world.Difficulty;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.ai.attributes.AttributeInstance;
import net.minecraft.world.entity.ai.attributes.AttributeSupplier;
import net.minecraft.world.entity.ai.attributes.Attributes;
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
 * Living rock, woken by noise, and never alone. To stay cheap by the hundred it does next to nothing by itself: {@link #tick}
 * leaves out everything vanilla does for a mob (goals, pathfinding, pushing, block collisions), and the {@link Swarm} of the level walks,
 * steers and strikes for all of them in one go. To everything else it is an ordinary monster: it can be shot, hit, named and killed.
 */
public abstract class SkarnEntity extends Monster {
    private static final EntityDataAccessor<Integer> GRADE = SynchedEntityData.defineId(SkarnEntity.class, EntityDataSerializers.INT);
    private static final EntityDataAccessor<Boolean> ASLEEP = SynchedEntityData.defineId(SkarnEntity.class, EntityDataSerializers.BOOLEAN);
    /** Entity event: a strike begins. */
    private static final byte STRIKE = 4;
    /** Ticks a client takes to close the gap to where the server says it is; the server tells every {@link SkarnContent#TELL_EVERY}. */
    private static final int GLIDE = SkarnContent.TELL_EVERY + 1;

    // ------------------------------------------------------------------ the swarm's notes (server)

    /** Whether the swarm has it on a list, and where. */
    boolean listed;
    int index;
    /** What it is out for. Both null: it stands where it was put. */
    @Nullable
    Swarm.Attack attack;
    @Nullable
    NestField nest;
    /** Its number in the nest, and its place there. */
    int berth = -1;
    double postX, postZ;
    @Nullable
    LivingEntity foe;
    /** The part of the works it goes for. */
    @Nullable
    BlockPos prey;
    /** The way it wants to go (a unit vector, or 0), and how briskly. */
    float wantX, wantZ, pace = 1;
    /** How it moves, apart from being shoved; what hit it; how fast it falls. */
    float goX, goZ, kickX, kickZ, fall;
    /** Its place in the front of its column: see {@link io.github.pirut.clamorworks.core.swarm.Front#abreast}. */
    float homeX, homeZ, lane;
    /** A run in a straight line that steering doesn't touch. */
    float runX, runZ;
    /** The floor it stands on, for the column it was worked out for. */
    int floorX = Integer.MIN_VALUE, floorZ;
    double floorY;
    long floorAt;
    int blocked, idle, sideFor;
    double markX, markZ;
    /** Damage that turrets have promised it, and until when that counts. */
    private float promised;
    private long promisedUntil;
    /** Ticks into the strike, or -1. */
    private int strike = -1;
    private int rest;
    @Nullable
    private BlockPos strikeBlock;
    /** Ticks until it is rubble; -1: not at all. */
    int crumbleIn = -1;
    private float drag = 1;
    private long dragUntil;

    // ------------------------------------------------------------------ client

    /** {@code tickCount} when the last strike began. */
    private int strikeSeen = -1000;
    /** Blocks walked, and how much of a walk it is. */
    private float walked, walkedO, stir, stirO;
    private int glide;
    private double glideX, glideY, glideZ;
    private float glideYaw, glidePitch;

    protected SkarnEntity(EntityType<? extends SkarnEntity> type, Level level) {
        super(type, level);
        xpReward = switch (kind()) {
            case CHIPPER -> 1;
            case RAM, LOBBER -> 6;
            case MONOLITH -> 50;
            case SPIRE -> 25;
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
        // The head is never turned again: each turn would be a packet of its own
        e.yBodyRot = e.yHeadRot = yaw;
        e.setGrade(grade);
        return e;
    }

    static AttributeSupplier.Builder attributes(SkarnKind kind) {
        return Monster.createMonsterAttributes()
                .add(Attributes.MAX_HEALTH, kind.health(0))
                .add(Attributes.ATTACK_DAMAGE, kind.damage(0))
                .add(Attributes.MOVEMENT_SPEED, kind.speed)
                .add(Attributes.KNOCKBACK_RESISTANCE, kind.hold)
                .add(Attributes.ARMOR, kind == SkarnKind.RAM || kind == SkarnKind.MONOLITH ? 8 : 0)
                .add(Attributes.STEP_HEIGHT, kind.step);
    }

    /** None: the swarm decides. */
    @Override
    protected void registerGoals() {}

    // ------------------------------------------------------------------ grade and sleep

    @Override
    protected void defineSynchedData(SynchedEntityData.Builder builder) {
        super.defineSynchedData(builder);
        builder.define(GRADE, 0);
        builder.define(ASLEEP, false);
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
    }

    private static void base(@Nullable AttributeInstance a, double value) {
        if (a != null) a.setBaseValue(value);
    }

    /** Standing guard at a nest without a thought: it costs the server nothing and the client one still picture. */
    public boolean isAsleep() {
        return entityData.get(ASLEEP);
    }

    void setAsleep(boolean asleep) {
        entityData.set(ASLEEP, asleep);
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

    /** Sends it to wreck what stands at a place and around it, along the swarm's shared way there. */
    public void march(BlockPos target) {
        if (level() instanceof ServerLevel level) SkarnWorld.of(level).swarm().join(this, target);
    }

    /** Slows it for some ticks, to {@code to} of its pace (0..1): goo, mud. Vanilla's slowness does nothing to it. */
    public void slow(float to, int ticks) {
        drag = Mth.clamp(to, 0, 1);
        dragUntil = level().getGameTime() + ticks;
    }

    float drag(long now) {
        return now < dragUntil ? drag : 1;
    }

    /** Goes back to rubble, with no reward. */
    public void crumble() {
        chips(10);
        if (kind() != SkarnKind.CHIPPER || random.nextInt(6) == 0) playSound(SoundEvents.STONE_BREAK, 1, 0.6f);
        discard();
    }

    // ------------------------------------------------------------------ ticking

    /** In place of all that {@code LivingEntity} and {@code Mob} do in a tick. */
    @Override
    public void tick() {
        if (!(level() instanceof ServerLevel level)) {
            clientTick();
            return;
        }
        long began = System.nanoTime();
        if (!listed && !isNoAi() && !isDeadOrDying()) SkarnWorld.of(level).swarm().enlist(this);
        if (hurtTime > 0) hurtTime--;
        if (invulnerableTime > 0) invulnerableTime--;
        if (lastHurtByPlayerTime > 0) lastHurtByPlayerTime--;
        if (isDeadOrDying()) tickDeath();
        else if (getY() < level.getMinBuildHeight() - 32) discard();
        else if (!getActiveEffects().isEmpty()) tickEffects();
        Swarm.spent += System.nanoTime() - began;
    }

    /** Lies there for the length of the death animation. */
    @Override
    protected void tickDeath() {
        deathTime++;
        if (deathTime >= kind().deathTicks && !level().isClientSide() && !isRemoved()) {
            if (kind() != SkarnKind.CHIPPER) chips(kind() == SkarnKind.MONOLITH || kind() == SkarnKind.SPIRE ? 40 : 8);
            remove(Entity.RemovalReason.KILLED);
        }
    }

    /** No distances to work out for hundreds every tick: only whether the world has become peaceful. */
    @Override
    public void checkDespawn() {
        if ((tickCount + getId()) % 32 == 0 && level().getDifficulty() == Difficulty.PEACEFUL) discard();
    }

    /** Keeps them out of vanilla's monster cap, so the nights stay as they are. */
    @Override
    public boolean requiresCustomPersistence() {
        return true;
    }

    @Override
    public boolean removeWhenFarAway(double distance) {
        return false;
    }

    /**
     * Those of a nest or an attack are remembered by {@link SkarnWorld}, as numbers, not one by one in the chunks. And those that are about to lie
     * down are not remembered at all: loaded again, they would have forgotten that and stay for good.
     */
    @Override
    public boolean shouldBeSaved() {
        return attack == null && nest == null && crumbleIn < 0 && super.shouldBeSaved();
    }

    // ------------------------------------------------------------------ striking

    boolean striking() {
        return strike >= 0;
    }

    boolean readyToStrike() {
        return strike < 0 && rest <= 0;
    }

    /** Starts the attack animation. {@code block}: what to hit, or null for its foe. */
    void beginStrike(@Nullable BlockPos block) {
        strike = 0;
        strikeBlock = block;
        runX = runZ = 0;
        level().broadcastEntityEvent(this, STRIKE);
        if (kind() != SkarnKind.CHIPPER) playSound(SoundEvents.GRINDSTONE_USE, 0.5f * loudness(), getVoicePitch() * 0.8f);
    }

    /** One tick of striking or resting; the swarm calls it. */
    void strikeStep(ServerLevel level) {
        if (strike < 0) {
            if (rest > 0) rest--;
            return;
        }
        strike++;
        strikeTick(strike);
        if (strike == kind().hitTick) land(level);
        if (strike >= kind().strikeTicks) {
            strike = -1;
            strikeBlock = null;
            runX = runZ = 0;
            rest = kind().restTicks + random.nextInt(8);
        }
    }

    /** Where the blow is aimed: the block, or the middle of the foe. */
    @Nullable
    Vec3 aim() {
        if (strikeBlock != null) return Vec3.atCenterOf(strikeBlock);
        return foe == null ? null : foe.position().add(0, foe.getBbHeight() * 0.5, 0);
    }

    @Nullable
    BlockPos strikeBlock() {
        return strikeBlock;
    }

    /** How close its box should come to what it attacks. */
    double closeTo() {
        return kind().reach * 0.5;
    }

    /** Whether a strike begun now would reach something this far off (edge to edge) whose feet are {@code rise} blocks above its own. */
    boolean inReach(double gap, double rise) {
        return gap <= kind().reach;
    }

    /** Distance between two boxes; 0 if they touch. */
    static double gap(AABB a, AABB b) {
        double x = Math.max(0, Math.max(a.minX - b.maxX, b.minX - a.maxX));
        double y = Math.max(0, Math.max(a.minY - b.maxY, b.minY - a.maxY));
        double z = Math.max(0, Math.max(a.minZ - b.maxZ, b.minZ - a.maxZ));
        return Math.sqrt(x * x + y * y + z * z);
    }

    /** Every tick of a strike, from 1. */
    void strikeTick(int tick) {
        if (tick > kind().hitTick) return;
        Vec3 aim = aim();
        if (aim != null) face(aim.x - getX(), aim.z - getZ(), 18);
    }

    /** The frame the blow lands on. */
    abstract void land(ServerLevel level);

    void face(double dx, double dz, float step) {
        if (dx * dx + dz * dz < 0.01) return;
        setYRot(Mth.approachDegrees(getYRot(), (float) Mth.atan2(dz, dx) * Mth.RAD_TO_DEG - 90, step));
    }

    /** Hurts a creature with this one's blow and shoves it away. Skarn don't hurt each other. */
    boolean blow(LivingEntity e, double strength, double shove, double lift) {
        if (!e.isAlive() || e instanceof SkarnEntity || e instanceof ArmorStand) return false;
        float damage = (float) (getAttributeValue(Attributes.ATTACK_DAMAGE) * strength);
        if (!e.hurt(damageSources().mobAttack(this), damage)) return false;
        if (attack != null) attack.stir = level().getGameTime();
        if (shove > 0) e.knockback(shove, getX() - e.getX(), getZ() - e.getZ());
        if (lift > 0) e.setDeltaMovement(e.getDeltaMovement().add(0, lift * (1 - e.getAttributeValue(Attributes.KNOCKBACK_RESISTANCE)), 0));
        e.hurtMarked = true;
        return true;
    }

    boolean breakBlock(ServerLevel level, @Nullable BlockPos pos, double strength) {
        return pos != null && SkarnWorld.of(level).swarm().dig(pos, (float) (kind().blockDamage(grade()) * strength), this);
    }

    /** True for the one that walks straight through things. */
    boolean ploughs() {
        return false;
    }

    /** What it walks into gives way; only for those that {@link #ploughs}. */
    void plough(ServerLevel level) {}

    // ------------------------------------------------------------------ being hurt

    /**
     * Turrets that are about to shoot it say so, and others then look for someone else. Returns how much health it will have left.
     */
    float spoken(long now) {
        return getHealth() - (now > promisedUntil ? 0 : promised);
    }

    void promise(long now, float damage, int ticks) {
        promised = (now > promisedUntil ? 0 : promised) + damage;
        promisedUntil = Math.max(promisedUntil, now + ticks);
    }

    void kept(float damage) {
        promised = Math.max(0, promised - damage);
    }

    /** A pickaxe is the right tool for a walking rock. */
    @Override
    public boolean hurt(DamageSource source, float amount) {
        if (source.getEntity() instanceof SkarnEntity) return false;
        if (source.getDirectEntity() instanceof Player p && p.getMainHandItem().is(ItemTags.PICKAXES)) amount *= 1.6f;
        boolean hurt = super.hurt(source, amount);
        if (hurt && level() instanceof ServerLevel level) {
            if (kind() != SkarnKind.CHIPPER || random.nextInt(4) == 0) chips(kind() == SkarnKind.MONOLITH ? 6 : 3);
            if (source.getEntity() instanceof LivingEntity by) SkarnWorld.of(level).swarm().struck(this, by);
            else if (isAsleep()) SkarnWorld.of(level).swarm().struck(this, null);
        }
        return hurt;
    }

    /** How it moves is no one's business but the swarm's: a hit need not be sent as motion. */
    @Override
    protected void markHurt() {}

    @Override
    public void die(DamageSource source) {
        boolean first = !dead;
        super.die(source);
        if (!first || !dead || !(level() instanceof ServerLevel level)) return;
        chips(kind() == SkarnKind.MONOLITH || kind() == SkarnKind.SPIRE ? 50 : kind() == SkarnKind.CHIPPER ? 5 : 12);
        if (!level.getGameRules().getBoolean(GameRules.RULE_DOMOBLOOT)) return;
        // Hundreds die in an attack: most chippers leave nothing
        int most = kind().shards + grade(), n = kind() == SkarnKind.CHIPPER ? random.nextInt(7) == 0 ? 1 : 0 : most / 2 + random.nextInt(most / 2 + 2);
        while (n > 0) {
            int stack = Math.min(n, 4);
            spawnAtLocation(new ItemStack(ModItems.SKARN_SHARD.get(), stack));
            n -= stack;
        }
    }

    @Override
    public boolean canBeAffected(MobEffectInstance effect) {
        return !effect.is(MobEffects.POISON) && !effect.is(MobEffects.WITHER) && super.canBeAffected(effect);
    }

    @Override
    public boolean causeFallDamage(float distance, float multiplier, DamageSource source) {
        return false;
    }

    @Override
    public boolean isAlliedTo(Entity other) {
        return other instanceof SkarnEntity || super.isAlliedTo(other);
    }

    // The crowd keeps its own distance; vanilla pushing would look for neighbours once for each of them

    @Override
    public boolean isPushable() {
        return false;
    }

    @Override
    public void push(Entity other) {}

    @Override
    protected boolean canRide(Entity vehicle) {
        return false;
    }

    // ------------------------------------------------------------------ sound

    private float loudness() {
        return kind() == SkarnKind.MONOLITH || kind() == SkarnKind.SPIRE ? 2.2f : kind() == SkarnKind.CHIPPER ? 0.5f : 1;
    }

    @Override
    public float getVoicePitch() {
        float base = switch (kind()) {
            case CHIPPER -> 0.95f;
            case RAM -> 0.6f;
            case LOBBER -> 0.72f;
            case MONOLITH, SPIRE -> 0.5f;
        };
        return base + (random.nextFloat() - 0.5f) * 0.12f;
    }

    @Override
    protected float getSoundVolume() {
        return loudness();
    }

    /** One in a few of the small ones is heard: together they are loud enough. */
    @Nullable
    @Override
    protected SoundEvent getHurtSound(DamageSource source) {
        return kind() == SkarnKind.CHIPPER && random.nextInt(3) != 0 ? null : SoundEvents.STONE_HIT;
    }

    @Nullable
    @Override
    protected SoundEvent getDeathSound() {
        return kind() == SkarnKind.CHIPPER && random.nextInt(3) != 0 ? null : SoundEvents.DEEPSLATE_BREAK;
    }

    // ------------------------------------------------------------------ client

    @Override
    public void handleEntityEvent(byte id) {
        if (id == STRIKE) strikeSeen = tickCount;
        else super.handleEntityEvent(id);
    }

    @Override
    public void lerpTo(double x, double y, double z, float yaw, float pitch, int steps) {
        glideX = x;
        glideY = y;
        glideZ = z;
        glideYaw = yaw;
        glidePitch = pitch;
        glide = GLIDE;
    }

    /** Glides to where the server said, and keeps the walk in step with the ground. */
    private void clientTick() {
        yBodyRotO = yBodyRot;
        xRotO = getXRot();
        if (glide > 0) {
            double k = 1.0 / glide--;
            setPos(Mth.lerp(k, getX(), glideX), Mth.lerp(k, getY(), glideY), Mth.lerp(k, getZ(), glideZ));
            setYRot(Mth.rotLerp((float) k, getYRot(), glideYaw));
            setXRot(Mth.lerp((float) k, getXRot(), glidePitch));
        }
        yBodyRot = getYRot();
        walkedO = walked;
        stirO = stir;
        double dx = getX() - xo, dz = getZ() - zo, went = Math.sqrt(dx * dx + dz * dz);
        if (went < 2) walked += (float) went;
        stir += ((went > 0.008 && !isDeadOrDying() ? 1 : 0) - stir) * 0.25f;
        if (hurtTime > 0) hurtTime--;
        if (isDeadOrDying()) tickDeath();
    }

    /** Client: seconds into the walk animation, by distance, so the feet don't slide. */
    public float walkSeconds(float partialTick) {
        return Mth.lerp(partialTick, walkedO, walked) / kind().stride * kind().cycle;
    }

    /** Client: 0 standing, 1 walking, eased. */
    public float pace(float partialTick) {
        return Mth.lerp(partialTick, stirO, stir);
    }

    /** Client: seconds since the last strike began; the renderer plays {@code attack} while this is shorter than it. */
    public float strikeSeconds(float partialTick) {
        return (tickCount - strikeSeen + partialTick) / 20f;
    }

    /** Vanilla stops drawing things this small after 50 blocks; an army has to be seen coming. */
    @Override
    public boolean shouldRenderAtSqrDistance(double distance) {
        double far = 144 * getViewScale();
        return distance < far * far;
    }

    // ------------------------------------------------------------------ saving

    @Override
    public void addAdditionalSaveData(CompoundTag tag) {
        super.addAdditionalSaveData(tag);
        tag.putInt("grade", grade());
    }

    @Override
    public void readAdditionalSaveData(CompoundTag tag) {
        super.readAdditionalSaveData(tag);
        entityData.set(GRADE, Mth.clamp(tag.getInt("grade"), 0, 3));
        applyGrade();
        if (!tag.contains("Health")) setHealth(getMaxHealth());
    }
}

package io.github.pirut.clamorworks.skarn;

import io.github.pirut.clamorworks.ModItems;
import io.github.pirut.clamorworks.gear.GearDamage;
import io.github.pirut.clamorworks.world.Hum;
import io.github.pirut.clamorworks.world.Hurtable;
import io.github.pirut.clamorworks.world.Lands;
import io.github.pirut.clamorworks.world.Nether;
import io.github.pirut.clamorworks.world.Sounds;
import javax.annotation.Nullable;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.particles.BlockParticleOption;
import net.minecraft.core.particles.ParticleOptions;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.syncher.EntityDataAccessor;
import net.minecraft.network.syncher.EntityDataSerializers;
import net.minecraft.network.syncher.SynchedEntityData;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.tags.DamageTypeTags;
import net.minecraft.tags.ItemTags;
import net.minecraft.util.Mth;
import net.minecraft.world.Difficulty;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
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
import net.minecraft.world.level.block.BaseFireBlock;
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
    private static final EntityDataAccessor<Boolean> CINDER = SynchedEntityData.defineId(SkarnEntity.class, EntityDataSerializers.BOOLEAN);
    private static final EntityDataAccessor<Boolean> TUNED = SynchedEntityData.defineId(SkarnEntity.class, EntityDataSerializers.BOOLEAN);
    /** The car it hangs on, as its entity's number and one, and where on it: see {@link #hold}. */
    private static final EntityDataAccessor<Integer> HELD = SynchedEntityData.defineId(SkarnEntity.class, EntityDataSerializers.INT);
    private static final EntityDataAccessor<Float> GRIP = SynchedEntityData.defineId(SkarnEntity.class, EntityDataSerializers.FLOAT);
    /** Entity events: a strike begins; it is thrown off its feet, and is on them again. */
    private static final byte STRIKE = 4, DOWN = 61, UP = 62;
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
    /** Who tells it what to do if it is on nobody's list: see {@link Mind}. */
    @Nullable
    public Mind mind;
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
    /** Caves: for how many thoughts it goes by the middle of the way, since it got stuck. Ticks left of a climb, and that climb, as a CaveField says it. */
    int careful, climbing;
    final float[] climb = new float[5];
    double markX, markZ;
    /** It has reached the place its attack goes for. */
    boolean there;
    /** Damage that turrets have promised it, and until when that counts. */
    private float promised;
    private long promisedUntil;
    /** Ticks into the strike, or -1. */
    private int strike = -1;
    private int rest;
    @Nullable
    private BlockPos strikeBlock;
    /** In place of a block or a foe: the car this blow is meant for. */
    @Nullable
    private Entity strikeCraft;
    /** The car of a train it is after; and the one it hangs on, at which side and how far along. */
    @Nullable
    Entity craft, held;
    private float grip;
    /** Ticks it has hung there. */
    int hung;
    /** Ticks until it is rubble; -1: not at all. */
    int crumbleIn = -1;
    private float drag = 1;
    private long dragUntil;
    /** Until when it lies on the ground; 0: it stands. */
    private long downUntil;

    // ------------------------------------------------------------------ client

    /** {@code tickCount} when the last strike began. */
    private int strikeSeen = -1000;
    private boolean down;
    /** How far it lies, 0 to 1. */
    private float lying, lyingO;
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
            case COLOSSUS -> 500;
        };
    }

    /** A constant of the class: the constructor already needs it. */
    public abstract SkarnKind kind();

    /**
     * For one that belongs to neither a nest nor an attack: asked every {@link Swarm#THINK} ticks where it wants to go and whom to hit. What it does
     * about it (steps, walls in the way, blows and their timing, the crowd round it) is the swarm's work as with all others.
     */
    public interface Mind {
        /** Calls {@link #walk}, {@link #fight}, or neither to stand still. With somebody to fight it goes for him by itself. */
        void think(SkarnEntity self, ServerLevel level);

        /** A player uses a hand on it. */
        default InteractionResult touched(SkarnEntity self, Player player, InteractionHand hand) {
            return InteractionResult.PASS;
        }

        /** What is left of a hit before its armour takes its part; 0: it feels nothing. */
        default float taken(SkarnEntity self, DamageSource source, float amount) {
            return amount;
        }

        /** It was killed. */
        default void died(SkarnEntity self, DamageSource source) {}
    }

    /** For a {@link Mind}: goes straight for a place, {@code briskly} 0 to 1. */
    public void walk(double x, double z, float briskly) {
        double dx = x - getX(), dz = z - getZ(), d = Math.sqrt(dx * dx + dz * dz);
        pace = briskly;
        wantX = d < 0.05 ? 0 : (float) (dx / d);
        wantZ = d < 0.05 ? 0 : (float) (dz / d);
    }

    /** For a {@link Mind}: whom to go for and hit from now on; null for nobody. */
    public void fight(@Nullable LivingEntity who) {
        foe = who;
    }

    /** Whom it goes for now. */
    @Nullable
    public LivingEntity foe() {
        return foe;
    }

    /** Makes one of a kind and a grade, ready to add to the level: a Cinder Skarn in nether land. */
    @Nullable
    public static SkarnEntity create(ServerLevel level, SkarnKind kind, int grade, double x, double y, double z, float yaw) {
        return create(level, kind, grade, Nether.at(level, BlockPos.containing(x, y, z)), x, y, z, yaw);
    }

    @Nullable
    public static SkarnEntity create(ServerLevel level, SkarnKind kind, int grade, boolean cinder, double x, double y, double z, float yaw) {
        SkarnEntity e = SkarnContent.type(kind).create(level);
        if (e == null) return null;
        e.entityData.set(CINDER, cinder);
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
        builder.define(CINDER, false);
        builder.define(TUNED, false);
        builder.define(HELD, 0);
        builder.define(GRIP, 0f);
    }

    public int grade() {
        return Mth.clamp(entityData.get(GRADE), 0, 3);
    }

    /** One of the Nether: fire does nothing to it, and what it hits burns. */
    public boolean cinder() {
        return entityData.get(CINDER);
    }

    /** What it looks like: its grade, or 4 for a Cinder Skarn of any grade. */
    public int skin() {
        return cinder() ? CINDERS : grade();
    }

    /** The look of the Cinder Skarn, of their shots and their nests. */
    public static final int CINDERS = 4;

    /** On the players' side: wild ones are its enemies, turrets leave it alone, and it hurts nobody else. */
    public boolean tuned() {
        return entityData.get(TUNED);
    }

    public void tune(boolean tuned) {
        entityData.set(TUNED, tuned);
    }

    /** Whether the two would fight. */
    public boolean against(SkarnEntity other) {
        return tuned() != other.tuned();
    }

    /** Those it lives with. */
    final SkarnWorld world(ServerLevel level) {
        return SkarnWorld.of(level, cinder());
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

    /** What its chips look like, for particles. {@code skin}: see {@link #skin}. */
    static BlockState rubble(int skin) {
        return (switch (skin) {
            case 1 -> Blocks.TERRACOTTA;
            case 2 -> Blocks.CALCITE;
            case 3 -> Blocks.OBSIDIAN;
            case CINDERS -> Blocks.BLACKSTONE;
            default -> Blocks.STONE;
        }).defaultBlockState();
    }

    void chips(int count) {
        if (!(level() instanceof ServerLevel level)) return;
        double w = getBbWidth() * 0.35, h = getBbHeight() * 0.3;
        level.sendParticles(new BlockParticleOption(ParticleTypes.BLOCK, rubble(skin())), getX(), getY(0.5), getZ(), count, w, h, w, 0.05);
    }

    /** Sends it to wreck what stands at a place and around it, along the swarm's shared way there. */
    public void march(BlockPos target) {
        if (level() instanceof ServerLevel level) world(level).swarm().join(this, target);
    }

    /** Slows it for some ticks, to {@code to} of its pace (0..1): goo, mud. Vanilla's slowness does nothing to it. */
    public void slow(float to, int ticks) {
        drag = Mth.clamp(to, 0, 1);
        dragUntil = level().getGameTime() + ticks;
    }

    float drag(long now) {
        return now < dragUntil ? drag : 1;
    }

    /** Throws it off its feet for some ticks: it breaks off its strike, and neither walks nor hits till it is up again. */
    public void topple(int ticks) {
        long now = level().getGameTime();
        if (ticks <= 0 || level().isClientSide || isDeadOrDying()) return;
        if (downUntil == 0) level().broadcastEntityEvent(this, DOWN);
        downUntil = Math.max(downUntil, now + ticks);
        if (strike >= 0) rest = kind().restTicks;
        strike = -1;
        strikeBlock = null;
        strikeCraft = null;
        runX = runZ = wantX = wantZ = 0;
    }

    boolean lies() {
        return downUntil != 0;
    }

    /** Goes back to rubble, with no reward. */
    public void crumble() {
        chips(10);
        if (kind() != SkarnKind.CHIPPER || random.nextInt(6) == 0) Sounds.SKARN_CRUMBLE.from(this);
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
        if (!listed && !isNoAi() && !isDeadOrDying()) world(level).swarm().enlist(this);
        if (hurtTime > 0) hurtTime--;
        if (invulnerableTime > 0) invulnerableTime--;
        if (lastHurtByPlayerTime > 0) lastHurtByPlayerTime--;
        if (downUntil != 0 && level.getGameTime() >= downUntil) {
            downUntil = 0;
            level.broadcastEntityEvent(this, UP);
        }
        if (isDeadOrDying()) tickDeath();
        else if (getY() < Lands.bottom(level) - 32) discard();
        else if (!getActiveEffects().isEmpty()) tickEffects();
        Swarm.spent += System.nanoTime() - began;
    }

    /** Lies there for the length of the death animation. */
    @Override
    protected void tickDeath() {
        deathTime++;
        if (deathTime == 1 && cinder() && !level().isClientSide() && (kind() != SkarnKind.CHIPPER || random.nextInt(4) == 0)) Sounds.SKARN_CINDER_DEATH.from(this);
        if (deathTime >= kind().deathTicks && !level().isClientSide() && !isRemoved()) {
            if (kind() != SkarnKind.CHIPPER) chips(big() ? 40 : 8);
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
     * down are not remembered at all: loaded again, they would have forgotten that and stay for good. Who gives one a {@link Mind} remembers it himself.
     */
    @Override
    public boolean shouldBeSaved() {
        return attack == null && nest == null && mind == null && crumbleIn < 0 && super.shouldBeSaved();
    }

    // ------------------------------------------------------------------ striking

    boolean striking() {
        return strike >= 0;
    }

    boolean readyToStrike() {
        return strike < 0 && rest <= 0 && downUntil == 0;
    }

    /** Starts the attack animation. {@code block}: what to hit, or null for its foe. */
    void beginStrike(@Nullable BlockPos block) {
        beginStrike(block, null);
    }

    /** The same at a car of a train. */
    void strikeAt(Entity craft) {
        beginStrike(null, craft);
    }

    private void beginStrike(@Nullable BlockPos block, @Nullable Entity craft) {
        strike = 0;
        strikeBlock = block;
        strikeCraft = craft;
        runX = runZ = 0;
        level().broadcastEntityEvent(this, STRIKE);
        if (kind() != SkarnKind.CHIPPER || random.nextInt(4) == 0) voice().strike().from(this, 1, getVoicePitch());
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
            strikeCraft = null;
            runX = runZ = 0;
            rest = kind().restTicks + random.nextInt(8);
        }
    }

    /** Begins to climb the cliff in front of it. {@code way}: see {@link io.github.pirut.clamorworks.core.swarm.CaveField#way}. */
    void climb(float[] way) {
        if (climbing > 0) return;
        System.arraycopy(way, 0, climb, 0, climb.length);
        climbing = 60 + (int) ((way[2] - getY()) * 24);
        wantX = way[0];
        wantZ = way[1];
    }

    /** Where the blow is aimed: the block, or the middle of the foe. */
    @Nullable
    Vec3 aim() {
        if (strikeBlock != null) return Vec3.atCenterOf(strikeBlock);
        if (strikeCraft != null) return strikeCraft.getBoundingBox().getCenter();
        return foe == null ? null : foe.position().add(0, foe.getBbHeight() * 0.5, 0);
    }

    @Nullable
    BlockPos strikeBlock() {
        return strikeBlock;
    }

    @Nullable
    Entity strikeCraft() {
        return strikeCraft;
    }

    /** Hits a car with this one's blow, if it is still there. */
    boolean wreck(ServerLevel level, @Nullable Entity craft, double strength) {
        if (!(craft instanceof Hurtable h) || !h.intact() || tuned() || !BlockWounds.allowed(level)) return false;
        boolean broken = h.wreck(level, (float) (getAttributeValue(Attributes.ATTACK_DAMAGE) * strength), this);
        if (attack != null) {
            attack.stir = level.getGameTime();
            if (broken) attack.broke++;
        }
        return true;
    }

    // ------------------------------------------------------------------ hanging on a train

    /** Blocks from the middle of a car to its side; and from there to the middle of a small one, and of a ram, that hangs on it. */
    private static final double SIDE = 0.5, SMALL = 0.94, LARGE = 1.25;

    /** Bites into the side of a car and goes along with it, on the side where it is. {@code along}: blocks from the car's middle towards its front. */
    void hold(Entity craft, double along) {
        float yaw = craft.getYRot() * Mth.DEG_TO_RAD;
        double left = (getX() - craft.getX()) * Mth.cos(yaw) + (getZ() - craft.getZ()) * Mth.sin(yaw);
        held = craft;
        hung = 0;
        // Side and place in one number: 1 to 2 on the left, -1 to -2 on the right
        grip = (float) ((left >= 0 ? 1 : -1) * (1.5 + Mth.clamp(along, -0.49, 0.49)));
        entityData.set(HELD, craft.getId() + 1);
        entityData.set(GRIP, grip);
        strike = -1;
        strikeBlock = null;
        strikeCraft = null;
        runX = runZ = 0;
    }

    /** Lets go, and falls where it is. */
    void letGo() {
        held = null;
        entityData.set(HELD, 0);
        floorX = Integer.MIN_VALUE;
        fall = 0;
    }

    /** Where it hangs on a car that stands at a place and looks some way. */
    private Vec3 hanging(double x, double y, double z, float yRot, float grip) {
        float yaw = yRot * Mth.DEG_TO_RAD;
        double out = Math.signum(grip) * (SIDE + (kind() == SkarnKind.RAM ? LARGE : SMALL)), along = Math.abs(grip) - 1.5;
        return new Vec3(x + Mth.cos(yaw) * out - Mth.sin(yaw) * along, y, z + Mth.sin(yaw) * out + Mth.cos(yaw) * along);
    }

    /** Goes along with its car for a tick. */
    void cling() {
        Vec3 at = hanging(held.getX(), held.getY(), held.getZ(), held.getYRot(), grip);
        setPos(at.x, at.y, at.z);
        setYRot((float) Mth.atan2(held.getZ() - at.z, held.getX() - at.x) * Mth.RAD_TO_DEG - 90);
    }

    /** Client: the car it hangs on, or null. */
    @Nullable
    public Entity heldCar() {
        int id = entityData.get(HELD);
        return id == 0 || isDeadOrDying() ? null : level().getEntity(id - 1);
    }

    /** Client: where it is drawn while it hangs on a car, which may be a tick ahead of it. */
    public Vec3 hangsAt(Entity car, float partialTick) {
        return hanging(Mth.lerp(partialTick, car.xOld, car.getX()), Mth.lerp(partialTick, car.yOld, car.getY()), Mth.lerp(partialTick, car.zOld, car.getZ()),
                Mth.rotLerp(partialTick, car.yRotO, car.getYRot()), entityData.get(GRIP));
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
        if (!e.isAlive() || e instanceof SkarnEntity s && !against(s) || e instanceof ArmorStand) return false;
        float damage = (float) (getAttributeValue(Attributes.ATTACK_DAMAGE) * strength);
        if (!e.hurt(damageSources().mobAttack(this), damage)) return false;
        if (attack != null) attack.stir = level().getGameTime();
        if (cinder()) {
            e.igniteForSeconds(kind() == SkarnKind.CHIPPER ? 2 : 5);
            if (kind() != SkarnKind.CHIPPER || random.nextInt(4) == 0) Sounds.SKARN_CINDER_STRIKE.from(this);
        }
        if (shove > 0) e.knockback(shove, getX() - e.getX(), getZ() - e.getZ());
        if (lift > 0) e.setDeltaMovement(e.getDeltaMovement().add(0, lift * (1 - e.getAttributeValue(Attributes.KNOCKBACK_RESISTANCE)), 0));
        e.hurtMarked = true;
        return true;
    }

    boolean breakBlock(ServerLevel level, @Nullable BlockPos pos, double strength) {
        // Those of the players leave what is built alone
        if (pos == null || tuned()) return false;
        if (cinder()) kindle(level, pos, random.nextInt(kind() == SkarnKind.CHIPPER ? 12 : 3) == 0);
        return world(level).swarm().dig(pos, (float) (kind().blockDamage(grade()) * strength), this);
    }

    /** What burns catches fire now and then when a Cinder Skarn hits it. Machines don't burn. */
    static void kindle(ServerLevel level, BlockPos pos, boolean now) {
        if (!now || !BlockWounds.allowed(level) || !level.getBlockState(pos).ignitedByLava()) return;
        Direction side = Direction.getRandom(level.random);
        BlockPos at = pos.relative(side);
        if (BaseFireBlock.canBePlacedAt(level, at, side.getOpposite())) level.setBlockAndUpdate(at, BaseFireBlock.getState(level, at));
    }

    /** True for the one that walks straight through things. */
    boolean ploughs() {
        return false;
    }

    /** What it walks into gives way; only for those that {@link #ploughs}. */
    void plough(ServerLevel level) {}

    @Override
    protected InteractionResult mobInteract(Player player, InteractionHand hand) {
        if (tuned()) return level().isClientSide ? InteractionResult.SUCCESS : mind != null ? mind.touched(this, player, hand) : InteractionResult.PASS;
        return super.mobInteract(player, hand);
    }

    // ------------------------------------------------------------------ being hurt

    /**
     * Turrets that are about to shoot it say so, and others then look for someone else. Returns how much health it will have left.
     */
    public float spoken(long now) {
        return getHealth() - (now > promisedUntil ? 0 : promised);
    }

    public void promise(long now, float damage, int ticks) {
        promised = (now > promisedUntil ? 0 : promised) + damage;
        promisedUntil = Math.max(promisedUntil, now + ticks);
    }

    public void kept(float damage) {
        promised = Math.max(0, promised - damage);
    }

    /** A pickaxe is the right tool for a walking rock. */
    @Override
    public boolean hurt(DamageSource source, float amount) {
        if (source.getEntity() instanceof SkarnEntity s && !against(s)) return false;
        if (cinder() && (source.is(DamageTypeTags.IS_FIRE) || source.is(GearDamage.FLAME))) return false;
        if (source.getDirectEntity() instanceof Player p && p.getMainHandItem().is(ItemTags.PICKAXES)) amount *= 1.6f;
        if (mind != null && (amount = mind.taken(this, source, amount)) <= 0) return false;
        boolean hurt = super.hurt(source, amount);
        if (hurt && level() instanceof ServerLevel level) {
            if (kind() != SkarnKind.CHIPPER || random.nextInt(4) == 0) chips(kind() == SkarnKind.MONOLITH ? 6 : 3);
            if (source.getEntity() instanceof LivingEntity by) world(level).swarm().struck(this, by);
            else if (isAsleep()) world(level).swarm().struck(this, null);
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
        if (mind != null) mind.died(this, source);
        chips(big() ? 50 : kind() == SkarnKind.CHIPPER ? 5 : 12);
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
        return other instanceof SkarnEntity s && !against(s) || super.isAlliedTo(other);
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

    private boolean big() {
        return kind().height > 3;
    }

    /** What it sounds like. */
    public final Sounds.Voice voice() {
        return switch (kind()) {
            case CHIPPER -> Sounds.CHIPPER;
            case RAM -> Sounds.RAM;
            case LOBBER -> Sounds.LOBBER;
            case MONOLITH -> Sounds.MONOLITH;
            case SPIRE -> Sounds.SPIRE;
            case COLOSSUS -> Sounds.COLOSSUS;
        };
    }

    /** The blow has landed. Those in tune ring with it. */
    final void thud() {
        voice().land().from(this, 1, getVoicePitch());
        if (tuned()) Sounds.GUARD_STRIKE.from(this);
    }

    /** The harder the stone, the lower; those in tune with a player are higher. */
    @Override
    public float getVoicePitch() {
        return (tuned() ? 1.2f : 1.05f - 0.05f * grade()) + (random.nextFloat() - 0.5f) * 0.12f;
    }

    /** Its sounds are as loud as it is big already. */
    @Override
    protected float getSoundVolume() {
        return 1;
    }

    /** One in a few of the small ones is heard: together they are loud enough. */
    @Nullable
    @Override
    protected SoundEvent getHurtSound(DamageSource source) {
        return kind() == SkarnKind.CHIPPER && random.nextInt(3) != 0 ? null : voice().hurt().get();
    }

    @Nullable
    @Override
    protected SoundEvent getDeathSound() {
        return kind() == SkarnKind.CHIPPER && random.nextInt(3) != 0 ? null : voice().death().get();
    }

    // ------------------------------------------------------------------ client

    @Override
    public void handleEntityEvent(byte id) {
        if (id == STRIKE) strikeSeen = tickCount;
        else if (id == DOWN || id == UP) down = id == DOWN;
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
        Entity car = heldCar();
        if (car != null) {
            glide = 0;
            Vec3 at = hangsAt(car, 1);
            setPos(at.x, at.y, at.z);
            setYRot((float) Mth.atan2(car.getZ() - at.z, car.getX() - at.x) * Mth.RAD_TO_DEG - 90);
        } else if (glide > 0) {
            double k = 1.0 / glide--;
            setPos(Mth.lerp(k, getX(), glideX), Mth.lerp(k, getY(), glideY), Mth.lerp(k, getZ(), glideZ));
            setYRot(Mth.rotLerp((float) k, getYRot(), glideYaw));
            setXRot(Mth.lerp((float) k, getXRot(), glidePitch));
        }
        yBodyRot = getYRot();
        lyingO = lying;
        lying = Mth.approach(lying, down ? 1 : 0, down ? 0.25f : 0.1f);
        walkedO = walked;
        stirO = stir;
        double dx = getX() - xo, dz = getZ() - zo, went = Math.sqrt(dx * dx + dz * dz);
        if (car != null) went = 0;
        if (went < 2) walked += (float) went;
        tread();
        stir += ((went > 0.008 && !isDeadOrDying() ? 1 : 0) - stir) * 0.25f;
        if (hurtTime > 0) hurtTime--;
        if (isDeadOrDying()) tickDeath();
        if (cinder() && !isDeadOrDying() && (tickCount + getId()) % 15 == 0) ember(ParticleTypes.SMOKE, getBbHeight() * (kind() == SkarnKind.RAM ? 0.8 : 1), kind() == SkarnKind.MONOLITH ? 0.45 : -0.2, 0.02);
        still = tuned() && stir < 0.02f && hurtTime == 0 && tickCount - strikeSeen > 60 ? still + 1 : 0;
        settledO = settled;
        settled = Mth.approach(settled, still > 60 ? 1 : 0, 1 / 6f);
    }

    /** Client: how long a tuned one has had nothing to do, and how far it has settled down, 0..1. */
    private int still;
    private float settled, settledO;

    /** Client: 0 on its guard, 1 at rest. Only tuned ones ever rest. */
    public float resting(float partialTick) {
        return Mth.lerp(partialTick, settledO, settled);
    }

    /** Client: smoke and sparks of one that burns inside. {@code ahead}: of the middle of its feet. */
    private void ember(ParticleOptions what, double up, double ahead, double rises) {
        float yaw = yBodyRot * Mth.DEG_TO_RAD;
        level().addParticle(what, getX() - Mth.sin(yaw) * ahead + (random.nextDouble() - 0.5) * 0.2, getY() + up, getZ() + Mth.cos(yaw) * ahead + (random.nextDouble() - 0.5) * 0.2, 0, rises, 0);
    }

    /** Client: the last footfall it was heard with. */
    private int trod;

    /** Client: a sound for each foot that comes down, in step with the animation. In a crowd only the nearest are heard; the rest is a rumble. */
    private void tread() {
        Sounds.Sound step = voice().step();
        if (step == null || kind() == SkarnKind.COLOSSUS) return;
        // Two of the many feet of the small ones sound as one
        int foot = (int) (walked / kind().stride * (kind() == SkarnKind.RAM ? 4 : 2));
        if (foot == trod) return;
        trod = foot;
        if (cinder() && !isDeadOrDying()) ember(ParticleTypes.SMALL_FLAME, getBbHeight() * 0.3, 0.3 * getBbWidth(), -0.04);
        if (!down) Hum.tap(level(), blockPosition(), step, 1, getVoicePitch());
    }

    /** Client: seconds into the walk animation, by distance, so the feet don't slide. */
    public float walkSeconds(float partialTick) {
        return Mth.lerp(partialTick, walkedO, walked) / kind().stride * kind().cycle;
    }

    /** Client: 0 standing, 1 walking, eased. */
    public float pace(float partialTick) {
        return Mth.lerp(partialTick, stirO, stir);
    }

    /** Client: 0 on its feet, 1 flat on the ground. */
    public float lying(float partialTick) {
        return Mth.lerp(partialTick, lyingO, lying);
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
        if (cinder()) tag.putBoolean("cinder", true);
        if (tuned()) tag.putBoolean("tuned", true);
    }

    @Override
    public void readAdditionalSaveData(CompoundTag tag) {
        super.readAdditionalSaveData(tag);
        entityData.set(GRADE, Mth.clamp(tag.getInt("grade"), 0, 3));
        entityData.set(CINDER, tag.getBoolean("cinder"));
        entityData.set(TUNED, tag.getBoolean("tuned"));
        applyGrade();
        if (!tag.contains("Health")) setHealth(getMaxHealth());
    }
}

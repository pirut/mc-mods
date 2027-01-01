package io.github.pirut.clamorworks.rail;

import io.github.pirut.clamorworks.gear.RepairKitItem;
import io.github.pirut.clamorworks.ModItems;
import io.github.pirut.clamorworks.core.Fluid;
import io.github.pirut.clamorworks.core.rail.Car;
import io.github.pirut.clamorworks.core.rail.CarKind;
import io.github.pirut.clamorworks.core.rail.Train;
import io.github.pirut.clamorworks.machine.Status;
import io.github.pirut.clamorworks.machine.Txt;
import io.github.pirut.clamorworks.world.Hum;
import io.github.pirut.clamorworks.world.Hurtable;
import io.github.pirut.clamorworks.world.Looked;
import io.github.pirut.clamorworks.world.Sounds;
import java.util.LinkedHashSet;
import java.util.Set;
import javax.annotation.Nullable;
import net.minecraft.ChatFormatting;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.network.syncher.EntityDataAccessor;
import net.minecraft.network.syncher.EntityDataSerializers;
import net.minecraft.network.syncher.SynchedEntityData;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.Mth;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityDimensions;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Pose;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

/**
 * A car as one sees and touches it. The train it belongs to is kept by {@link RailWorld}, which makes these where somebody may be near, puts them in
 * their place every tick and takes them away again; nothing of value is in here. On the client each car works out its place from its train's track.
 */
public class CarEntity extends Entity implements Looked, Hurtable {
    private static final EntityDataAccessor<Integer> TRAIN = SynchedEntityData.defineId(CarEntity.class, EntityDataSerializers.INT);
    private static final EntityDataAccessor<Integer> CAR = SynchedEntityData.defineId(CarEntity.class, EntityDataSerializers.INT);
    private static final EntityDataAccessor<Byte> KIND = SynchedEntityData.defineId(CarEntity.class, EntityDataSerializers.BYTE);
    /** 0..100: how full. */
    private static final EntityDataAccessor<Byte> LOAD = SynchedEntityData.defineId(CarEntity.class, EntityDataSerializers.BYTE);
    /** A fluid's number + 1. */
    private static final EntityDataAccessor<Byte> FLUID = SynchedEntityData.defineId(CarEntity.class, EntityDataSerializers.BYTE);
    private static final EntityDataAccessor<Byte> FLAGS = SynchedEntityData.defineId(CarEntity.class, EntityDataSerializers.BYTE);
    /** 0..100: how whole it is. */
    private static final EntityDataAccessor<Byte> HEALTH = SynchedEntityData.defineId(CarEntity.class, EntityDataSerializers.BYTE);
    private static final int FLIPPED = 1, HOT = 2, STANDING = 4;
    /** Ticks a blow shows. */
    private static final int SHAKE = 8;
    /** Half the distance between its two axles, in blocks. */
    static final float AXLE = 0.5f, CART_AXLE = 0.32f;

    /** Server: who can see it, and so has to know about the train. */
    final Set<ServerPlayer> seenBy = new LinkedHashSet<>();
    private int shaken;
    /** Client: how far its wheels have rolled, in blocks, forwards as the car looks. */
    private float rolled, rolledO;
    private double puff;

    public CarEntity(EntityType<? extends CarEntity> type, Level level) {
        super(type, level);
        noPhysics = true;
        blocksBuilding = true;
    }

    @Override
    protected void defineSynchedData(SynchedEntityData.Builder builder) {
        builder.define(TRAIN, 0);
        builder.define(CAR, 0);
        builder.define(KIND, (byte) CarKind.CARGO.ordinal());
        builder.define(LOAD, (byte) 0);
        builder.define(FLUID, (byte) 0);
        builder.define(FLAGS, (byte) 0);
        builder.define(HEALTH, (byte) 100);
    }

    /** Nothing: see the class comment. */
    @Override
    protected void readAdditionalSaveData(CompoundTag tag) {}

    @Override
    protected void addAdditionalSaveData(CompoundTag tag) {}

    // ------------------------------------------------------------------ whose it is

    /** Server: tells it what it is, and how that is doing. */
    void show(Train t, Car car, CarBox box) {
        entityData.set(TRAIN, t.id);
        entityData.set(CAR, car.id);
        entityData.set(KIND, (byte) car.kind.ordinal());
        double load = box.load();
        entityData.set(LOAD, (byte) (load <= 0 ? 0 : Math.max(1, (int) (load * 100))));
        entityData.set(HEALTH, (byte) Mth.clamp(Mth.ceil(box.health * 100), 0, 100));
        entityData.set(FLUID, (byte) (box.fluid == null || box.amount <= 0 ? 0 : box.fluid.ordinal() + 1));
        entityData.set(FLAGS, (byte) ((car.flipped ? FLIPPED : 0) | (t.hot() && t.speed() > 0 ? HOT : 0) | (t.speed() == 0 ? STANDING : 0)));
    }

    public int trainId() {
        return entityData.get(TRAIN);
    }

    public int carId() {
        return entityData.get(CAR);
    }

    public CarKind kind() {
        return CarKind.of(entityData.get(KIND));
    }

    /** 0..1. */
    public float load() {
        return entityData.get(LOAD) / 100f;
    }

    /** How whole it is, 0..1. */
    public float health() {
        return entityData.get(HEALTH) / 100f;
    }

    @Nullable
    public Fluid fluid() {
        int f = entityData.get(FLUID) - 1;
        return f < 0 || f >= Fluid.values().length ? null : Fluid.values()[f];
    }

    public boolean flipped() {
        return (entityData.get(FLAGS) & FLIPPED) != 0;
    }

    /** The fire is lit and pulls. */
    public boolean hot() {
        return (entityData.get(FLAGS) & HOT) != 0;
    }

    /** Server: the train and its car this stands for; null if they are gone. */
    @Nullable
    final Train train() {
        return level() instanceof ServerLevel server ? Railway.of(server.getServer()).net.train(trainId()) : null;
    }

    @Nullable
    final CarBox box() {
        Train t = train();
        Car car = t == null ? null : t.car(carId());
        return car == null ? null : CarBox.of(car);
    }

    // ------------------------------------------------------------------ where it is

    /** The middle between its two axles, and where it looks. Called every tick on the server, and by the client for itself. */
    void put(double[] front, double[] back, boolean flipped) {
        double dx = front[0] - back[0], dy = front[1] - back[1], dz = front[2] - back[2];
        double x = (front[0] + back[0]) / 2, y = (front[1] + back[1]) / 2, z = (front[2] + back[2]) / 2;
        double flat = Math.sqrt(dx * dx + dz * dz);
        float yaw = (float) (Mth.atan2(-dx, dz) * Mth.RAD_TO_DEG), pitch = (float) (-Mth.atan2(dy, flat) * Mth.RAD_TO_DEG);
        if (flipped) {
            yaw += 180;
            pitch = -pitch;
        }
        float turn = Mth.wrapDegrees(yaw - getYRot());
        setYRot(getYRot() + turn);
        setXRot(pitch);
        setPos(x, y, z);
        // Whoever rides along keeps looking the same way out of the car
        if (Math.abs(turn) < 90) turnRiders(turn);
    }

    private void turnRiders(float by) {
        if (by == 0) return;
        for (Entity e : getPassengers()) {
            // Players turn their own heads, each on their own computer; the server turns animals
            if (level().isClientSide ? !(e instanceof Player p && p.isLocalPlayer()) : e instanceof Player) continue;
            e.setYRot(e.getYRot() + by);
            e.setYHeadRot(e.getYHeadRot() + by);
        }
    }

    /** Long along the way it looks, where that is along an axis; else a square. */
    @Override
    protected AABB makeBoundingBox() {
        double a = getYRot() * Mth.DEG_TO_RAD, s = Math.abs(Math.sin(a)), c = Math.abs(Math.cos(a));
        double half = s > 0.9 || c > 0.9 ? 0.92 : 0.72, side = s > 0.9 || c > 0.9 ? 0.48 : 0.72;
        double x = s > c ? half : side, z = s > c ? side : half;
        return new AABB(getX() - x, getY(), getZ() - z, getX() + x, getY() + getBbHeight(), getZ() + z);
    }

    @Override
    public void tick() {
        baseTick();
        if (shaken > 0) shaken--;
        if (!level().isClientSide) {
            // Its train went away, or has another one for this car
            CarBox box = box();
            if (box == null || box.entity != this) discard();
            return;
        }
        TrainView view = TrainView.of(trainId());
        rolledO = rolled;
        if (view == null || !view.place(this)) return;
        // Turning any faster wheels would seem to stand still or to run backwards
        double by = view.moved(), shown = Math.abs(by) <= 0.5 ? by : Math.signum(by) * Math.min(0.75, 0.5 + (Math.abs(by) - 0.5) * 0.2);
        rolled += (float) (shown * (flipped() ? -1 : 1));
        if (kind() == CarKind.ENGINE) steam(Math.abs(by));
        if (health() < 0.3f) burn();
        hum(view, Math.abs(by));
    }

    /** What a car under way sounds like: wheels, the rush at speed, brakes, and the joints of the rails in time with how far it has gone. */
    private void hum(TrainView view, double by) {
        if (health() < 0.3f) Hum.entity(this, Sounds.TRAIN_BURN, 1, 1 - 2 * health());
        boolean goes = by > 0.01;
        // Steam as it sets off, and a little of it when it has come to a stop
        if (kind() == CarKind.ENGINE && goes != going && tickCount > 40 && (hot() || !goes)) Sounds.TRAIN_STEAM.from(this, goes ? 1 : 0.5f, goes ? 1 : 1.2f);
        going = goes;
        if (!goes) return;
        float pace = (float) Math.min(1, by / 0.9), fast = (float) Mth.clamp((by - 0.8) / 1.2, 0, 1);
        Hum.entity(this, Sounds.TRAIN_ROLL, 0.7f + 0.4f * pace, pace * (1 - 0.6f * fast));
        if (fast > 0) Hum.entity(this, Sounds.TRAIN_RUSH, 0.75f + 0.4f * fast, fast);
        float brakes = (float) Mth.clamp(-view.gain() * 60 - 0.15, 0, 1);
        if (brakes > 0) Hum.entity(this, Sounds.TRAIN_BRAKE, 0.9f + 0.15f * pace, brakes * Math.min(1, pace * 2));
        // One clack for four blocks, and at speed for more, so that it stays a beat
        joint += by;
        if (joint < Math.max(4, by * 6)) return;
        joint = 0;
        Hum.tap(level(), blockPosition(), Sounds.TRAIN_CLACK, 0.5f + 0.5f * pace, 0.9f + 0.2f * fast + 0.06f * random.nextFloat());
    }

    /** Client: blocks since its wheels went over a joint, and whether it was under way a tick ago. */
    private double joint;
    private boolean going;

    /** Badly hurt: it smokes, and throws a spark now and then. */
    private void burn() {
        if (random.nextFloat() > 0.5f) return;
        Vec3 at = position().add(new Vec3((random.nextDouble() - 0.5) * 0.7, kind() == CarKind.ENGINE ? 1.1 : 0.9, (random.nextDouble() - 0.5) * 1.2).yRot(-getYRot() * Mth.DEG_TO_RAD));
        level().addParticle(health() < 0.15f ? ParticleTypes.LARGE_SMOKE : ParticleTypes.SMOKE, at.x, at.y, at.z, 0, 0.05, 0);
        if (random.nextInt(12) == 0) level().addParticle(ParticleTypes.LAVA, at.x, at.y, at.z, 0, 0, 0);
    }

    /** From the server's own notes of where it is, for clients that don't know the train yet. */
    @Override
    public void lerpTo(double x, double y, double z, float yRot, float xRot, int steps) {
        if (TrainView.of(trainId()) != null) return;
        setPos(x, y, z);
        setRot(yRot, xRot);
    }

    /** Smoke and the beat of the pistons, by the way it has gone. */
    private void steam(double by) {
        puff += by;
        if (by == 0 || puff < Math.max(0.8, by * 3)) return;
        puff = 0;
        if (!hot()) return;
        Vec3 pipe = position().add(new Vec3(0, 1.62, 0.55).yRot(-getYRot() * Mth.DEG_TO_RAD));
        level().addParticle(by > 0.3 ? ParticleTypes.LARGE_SMOKE : ParticleTypes.SMOKE, pipe.x, pipe.y, pipe.z, 0, 0.06, 0);
        Sounds.TRAIN_CHUFF.at(level(), pipe.x, pipe.y, pipe.z, 1, 0.9f + 0.1f * (float) Math.min(3, by));
    }

    /** Whether the rail below it is one to go fast on. */
    public boolean onFastRail() {
        return Sides.fast(level().getBlockState(blockPosition())) || Sides.fast(level().getBlockState(blockPosition().below()));
    }

    /** Blocks its wheels have rolled, forwards as the car looks. */
    public float rolled(float partial) {
        return Mth.lerp(partial, rolledO, rolled);
    }

    /** It was hit a moment ago. */
    public boolean shaken() {
        return shaken > 0;
    }

    // ------------------------------------------------------------------ what it is to others

    /** Trains are seen from as far as the client knows of them. */
    @Override
    public boolean shouldRenderAtSqrDistance(double distance) {
        double far = 160 * getViewScale();
        return distance < far * far;
    }

    @Override
    public boolean isPickable() {
        return !isRemoved();
    }

    @Override
    public boolean isPushable() {
        return false;
    }

    @Override
    public void push(Entity other) {}

    /** One can stand on it and walk against it while it stands still. */
    @Override
    public boolean canBeCollidedWith() {
        return !isRemoved() && (entityData.get(FLAGS) & STANDING) != 0;
    }

    @Override
    public boolean canUsePortal(boolean withPassengers) {
        return false;
    }

    @Override
    public boolean isInvulnerableTo(DamageSource source) {
        return source.is(net.minecraft.tags.DamageTypeTags.IS_FALL) || super.isInvulnerableTo(source);
    }

    @Override
    public boolean hurt(DamageSource source, float amount) {
        if (isInvulnerableTo(source) || isRemoved()) return false;
        if (level().isClientSide) return true;
        CarBox box = box();
        if (box == null) return false;
        // Who built it takes it down in a few blows
        boolean own = source.getEntity() instanceof Player, creative = source.getEntity() instanceof Player p && p.hasInfiniteMaterials();
        blow((ServerLevel) level(), box, creative ? Float.MAX_VALUE : own ? amount * 4 : amount, source.getEntity(), !creative);
        return true;
    }

    /** True if that broke it. */
    private boolean blow(ServerLevel level, CarBox box, float damage, @Nullable Entity by, boolean item) {
        Sounds.TRAIN_HIT.from(this);
        level.broadcastEntityEvent(this, (byte) 60);
        gameEvent(net.minecraft.world.level.gameevent.GameEvent.ENTITY_DAMAGE, by);
        RailWorld w = RailWorld.of(level);
        boolean broken = box.hurt(damage);
        box.changed = true;
        if (!(by instanceof Player)) w.attacked(this, broken);
        if (broken) w.wreck(this, item);
        return broken;
    }

    // ------------------------------------------------------------------ the Skarn, and who mends

    @Override
    public boolean wreck(ServerLevel level, float damage, @Nullable Entity by) {
        CarBox box = isRemoved() ? null : box();
        return box != null && blow(level, box, damage, by, true);
    }

    @Override
    public boolean intact() {
        return !isRemoved() && box() != null;
    }

    @Override
    public double pace() {
        Train t = train();
        return t == null ? 0 : t.speed();
    }

    @Override
    public int crew() {
        return trainId();
    }

    /** Mends a share of it, 0..1 of a whole car. True if there was anything to mend. Server only. */
    public boolean mend(float share) {
        CarBox box = isRemoved() ? null : box();
        return box != null && box.mend(share);
    }

    @Override
    public void handleEntityEvent(byte id) {
        if (id == 60) shaken = SHAKE;
        else super.handleEntityEvent(id);
    }

    @Override
    public void startSeenByPlayer(ServerPlayer player) {
        seenBy.add(player);
    }

    @Override
    public void stopSeenByPlayer(ServerPlayer player) {
        seenBy.remove(player);
    }

    @Override
    public ItemStack getPickResult() {
        return item(kind());
    }

    /** What one gets for a car. */
    static ItemStack item(CarKind kind) {
        return new ItemStack(switch (kind) {
            case ENGINE -> RailContent.ENGINE_ITEM.get();
            case CARGO -> RailContent.CARGO_CAR_ITEM.get();
            case TANK -> RailContent.TANK_CAR_ITEM.get();
            case GUN -> RailContent.GUN_CAR_ITEM.get();
            case WAGON -> RailContent.GUN_WAGON_ITEM.get();
            case CHEST_CART -> Items.CHEST_MINECART;
            case HOPPER_CART -> Items.HOPPER_MINECART;
            case CART -> Items.MINECART;
        });
    }

    @Override
    protected Component getTypeName() {
        return kind().vanilla() ? item(kind()).getHoverName() : super.getTypeName();
    }

    // ------------------------------------------------------------------ riding

    private boolean seats() {
        return kind() == CarKind.ENGINE || kind() == CarKind.CART || kind() == CarKind.WAGON;
    }

    @Override
    protected boolean canAddPassenger(Entity passenger) {
        // Nobody saves who rides on what isn't saved: a creature would be gone with the land it was left in
        return passenger instanceof Player && seats() && getPassengers().isEmpty();
    }

    @Override
    protected Vec3 getPassengerAttachmentPoint(Entity passenger, EntityDimensions dimensions, float partialTick) {
        // The bench is at the back of the engine; a model looks north, a yaw of 0 south
        Vec3 seat = switch (kind()) {
            case ENGINE -> new Vec3(0, 0.7, -0.62);
            // Behind the bow, whichever way it points: else it would go through who sits there
            case WAGON -> new Vec3(0, 0.5, -0.875).yRot((gunYaw(partialTick) + getYRot() - 180) * Mth.DEG_TO_RAD);
            default -> new Vec3(0, 0.19, 0);
        };
        return seat.xRot(-getXRot() * Mth.DEG_TO_RAD).yRot(-getYRot() * Mth.DEG_TO_RAD);
    }

    /** Where the gun on it points, if it has one: as a model has it, 180 - the game's yaw. */
    protected float gunYaw(float partial) {
        return 180 - getYRot();
    }

    @Override
    public Vec3 getDismountLocationForPassenger(LivingEntity passenger) {
        for (double side : new double[] {1.1, -1.1}) {
            Vec3 at = position().add(new Vec3(side, 0, 0).yRot(-getYRot() * Mth.DEG_TO_RAD));
            for (double up = 0; up <= 1; up += 0.5) {
                Vec3 p = at.add(0, up, 0);
                if (level().noCollision(passenger, passenger.getDimensions(Pose.STANDING).makeBoundingBox(p))) return p;
            }
        }
        return super.getDismountLocationForPassenger(passenger);
    }

    // ------------------------------------------------------------------ hands on

    @Override
    public InteractionResult interact(Player player, InteractionHand hand) {
        ItemStack held = player.getItemInHand(hand);
        boolean server = !level().isClientSide;
        if (held.getItem() instanceof RepairKitItem) return RepairKitItem.mend(player, hand, this, this::mend);
        if (held.is(ModItems.SPANNER.get())) {
            if (server) RailWorld.of((ServerLevel) level()).spanner((ServerPlayer) player, this);
            return InteractionResult.sidedSuccess(!server);
        }
        if (held.getItem() instanceof CarItem car) {
            if (server) RailWorld.of((ServerLevel) level()).hitch((ServerPlayer) player, this, car.kind, held);
            return InteractionResult.sidedSuccess(!server);
        }
        if (player.isSecondaryUseActive()) {
            if (server) openTrain((ServerPlayer) player);
            return InteractionResult.sidedSuccess(!server);
        }
        return use(player, held);
    }

    /** An open hand. */
    protected InteractionResult use(Player player, ItemStack held) {
        if (seats() && getPassengers().isEmpty()) {
            if (level().isClientSide) return InteractionResult.SUCCESS;
            if (!player.startRiding(this)) return InteractionResult.PASS;
            if (kind() == CarKind.ENGINE) player.displayClientMessage(Txt.of("train.keys", "Forward and back drive, left and right pick the way. Open your inventory for its route"), true);
            return InteractionResult.CONSUME;
        }
        if (!level().isClientSide) openTrain((ServerPlayer) player);
        return InteractionResult.sidedSuccess(level().isClientSide);
    }

    final void openTrain(ServerPlayer player) {
        Train t = train();
        if (t != null) TrainMenu.open(player, t);
    }

    // ------------------------------------------------------------------ the label beside the crosshair

    @Override
    public Component lookWhat() {
        return switch (kind()) {
            case ENGINE -> Txt.of("look.engine", "Pulls the train. Get in to drive, or sneak and use it to give it a route");
            case CARGO -> Txt.of("look.cargo_car", "Carries items. Arms and hoppers load it at a station");
            case TANK -> Txt.of("look.tank_car", "Carries fluids. Pipes at a Station Post fill and empty it");
            case GUN -> Txt.of("look.gun_car", "A Long Gun on wheels. Fires while its train stands. Use it to choose at what, or with long shells to load it");
            case WAGON -> Txt.of("look.gun_wagon", "Shoots Skarn while the train runs. Use it with clips to load it, or get on and aim");
            case CHEST_CART, HOPPER_CART, CART -> Txt.of("look.coupled_cart", "A minecart, hitched to the train");
        };
    }

    /** How full or busy it is, and, if it has been hurt, how much of it is left. */
    @Nullable
    @Override
    public final Component lookNow() {
        Component doing = doing();
        int left = Math.round(health() * 100);
        if (left >= 100) return doing;
        Component hurt = Txt.of("look.now.car_hurt", "Damaged: %s%% left. A Repair Kit mends it", left).withStyle(ChatFormatting.YELLOW);
        return doing == null ? hurt : Component.empty().append(doing).append(". ").append(hurt);
    }

    @Nullable
    protected Component doing() {
        if (kind() == CarKind.TANK) {
            Fluid f = fluid();
            return f == null ? Txt.of("look.now.tank_car_empty", "Empty, with room for %s", CarBox.TANK)
                    : Txt.of("look.now.tank_car", "%s: %s%% full", Status.fluid(f), Math.round(load() * 100));
        }
        if (kind().carries()) return load() <= 0 ? Txt.of("look.now.car_empty", "Empty") : Txt.of("look.now.car", "%s%% full", Math.max(1, Math.round(load() * 100)));
        TrainView view = TrainView.of(trainId());
        return view == null ? null : view.status;
    }
}

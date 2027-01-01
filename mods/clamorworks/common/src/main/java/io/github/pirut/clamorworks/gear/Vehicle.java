package io.github.pirut.clamorworks.gear;

import io.github.pirut.clamorworks.ModItems;
import io.github.pirut.clamorworks.core.gear.Drive;
import io.github.pirut.clamorworks.core.gear.Gun;
import io.github.pirut.clamorworks.core.gear.Leash;
import io.github.pirut.clamorworks.core.gear.Rig;
import io.github.pirut.clamorworks.core.gear.Trigger;
import io.github.pirut.clamorworks.machine.Fuel;
import io.github.pirut.clamorworks.machine.Txt;
import io.github.pirut.clamorworks.skarn.Din;
import io.github.pirut.clamorworks.world.ItemPort;
import io.github.pirut.clamorworks.world.Looked;
import io.github.pirut.clamorworks.world.Sounds;
import io.github.pirut.clamorworks.world.Spot;
import java.util.List;
import java.util.function.Consumer;
import java.util.function.Predicate;
import javax.annotation.Nullable;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.core.NonNullList;
import net.minecraft.core.particles.BlockParticleOption;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.game.ClientboundMoveVehiclePacket;
import net.minecraft.network.syncher.EntityDataAccessor;
import net.minecraft.network.syncher.EntityDataSerializers;
import net.minecraft.network.syncher.SynchedEntityData;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.tags.BlockTags;
import net.minecraft.util.Mth;
import net.minecraft.world.ContainerHelper;
import net.minecraft.world.Containers;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.MenuProvider;
import net.minecraft.world.SimpleContainer;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityDimensions;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.HasCustomInventoryScreen;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.MoverType;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.ChestMenu;
import net.minecraft.world.inventory.MenuType;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;

/**
 * Something to drive. The driver's own client moves it, as the game does with boats, so it answers at once; the server takes the
 * position, checks it, and does everything that counts: fuel, guns, damage, running things over. Fuel and ammunition come straight out
 * of the trunk. It is never destroyed: at no health it breaks down, and a repair kit gets it going again.
 */
public class Vehicle extends Glide implements HasCustomInventoryScreen, MenuProvider, Looked {
    private static final EntityDataAccessor<Float> HEALTH = SynchedEntityData.defineId(Vehicle.class, EntityDataSerializers.FLOAT);
    /** Seconds of driving left, with everything in the trunk that burns. */
    private static final EntityDataAccessor<Integer> FUEL = SynchedEntityData.defineId(Vehicle.class, EntityDataSerializers.INT);
    private static final EntityDataAccessor<Byte> FLAGS = SynchedEntityData.defineId(Vehicle.class, EntityDataSerializers.BYTE);
    /** Shots for the gun, and for the sprayer. */
    static final EntityDataAccessor<Integer> SHOTS = SynchedEntityData.defineId(Vehicle.class, EntityDataSerializers.INT),
            LICKS = SynchedEntityData.defineId(Vehicle.class, EntityDataSerializers.INT);
    /** What the gun follows by itself, or -1. */
    private static final EntityDataAccessor<Integer> TARGET = SynchedEntityData.defineId(Vehicle.class, EntityDataSerializers.INT);
    private static final int ARMED = 1, ORDERED = 2;
    /** Which of the gun's loads it fires next. */
    static final EntityDataAccessor<Byte> LOADED = SynchedEntityData.defineId(Vehicle.class, EntityDataSerializers.BYTE);
    /** How far the guns can turn up and down. */
    private static final float UP = 60, DOWN = 25;

    public final Rig rig;
    protected final Drive drive;
    final SimpleContainer trunk;

    /** Set by the client: reads the driver's keys into {@link #throttle}, {@link #turn} and {@link #hand} right before a tick of driving. */
    public static Consumer<Vehicle> keys = v -> {};
    /** Set by the client: called for every vehicle whose engine runs, every tick. */
    public static Consumer<Vehicle> hum = v -> {};
    /** Client: the sound of its engine, while there is one. */
    public Object engine;
    /** What the driver wants. The server sets them when it drives by itself. */
    public double throttle, turn;
    public boolean hand;

    private final Trigger main = new Trigger(), second = new Trigger();
    private final Kits.Chamber mainClip = new Kits.Chamber(), secondClip = new Kits.Chamber();
    /** Ticks for which the gunner counts as firing by hand: then a walker's gun doesn't choose for itself. */
    private int byHand;
    private double burn;
    /** Burn time of what lies in the trunk, as last counted. */
    private double stock;
    /** There was a fire when last looked. */
    private boolean lit;
    /** Who has just got in, and ticks until they are told what the keys do: the game's own line about getting out comes first. */
    @Nullable
    private ServerPlayer aboard;
    private int greet;
    private Vec3 was = Vec3.ZERO, good = Vec3.ZERO;
    /** What the driver's client is believed. */
    private final Leash leash = new Leash();
    private long checked;
    /** Where it has been told to go by itself. */
    @Nullable
    protected BlockPos order;

    // For the eye: how far the picture still hangs behind after a step up, how it leans, how far its wheels have rolled
    protected float lag, lagO;
    private float lean, leanO, roll, rollO, leftTrack, leftTrackO, rightTrack, rightTrackO, steer, steerO;

    public Vehicle(EntityType<? extends Vehicle> type, Level level, Rig rig) {
        super(type, level);
        this.rig = rig;
        drive = new Drive(rig);
        trunk = new SimpleContainer(rig.trunk) {
            @Override
            public boolean stillValid(Player player) {
                return !isRemoved() && player.distanceToSqr(Vehicle.this) < 100;
            }

            @Override
            public boolean canPlaceItem(int slot, ItemStack stack) {
                return fits(stack);
            }
        };
        blocksBuilding = true;
    }

    @Override
    protected void defineSynchedData(SynchedEntityData.Builder builder) {
        builder.define(HEALTH, 1f);
        builder.define(FUEL, 0);
        builder.define(FLAGS, (byte) 0);
        builder.define(SHOTS, 0);
        builder.define(LICKS, 0);
        builder.define(TARGET, -1);
        builder.define(LOADED, (byte) 0);
    }

    // ------------------------------------------------------------------ how it is

    /** 0..1. */
    public float health() {
        return entityData.get(HEALTH);
    }

    public boolean broken() {
        return health() <= 0;
    }

    /** Seconds of driving left, with everything in the trunk that burns. */
    public int fuelSeconds() {
        return entityData.get(FUEL);
    }

    public int shots(boolean sprayer) {
        return entityData.get(sprayer ? LICKS : SHOTS);
    }

    /** Bare id of what its gun fires next. */
    public String loaded() {
        List<Gun.Load> all = gun().loads;
        return all.get(Mth.clamp(entityData.get(LOADED), 0, all.size() - 1)).item();
    }

    private boolean flag(int f) {
        return (entityData.get(FLAGS) & f) != 0;
    }

    private void flag(int f, boolean on) {
        byte b = entityData.get(FLAGS);
        entityData.set(FLAGS, (byte) (on ? b | f : b & ~f));
    }

    /** It has a gun that the one at the wheel or behind it fires. Only the buggy has to be given one; the Skyship's two look after themselves. */
    public boolean armed() {
        return rig == Rig.BUGGY ? flag(ARMED) : rig != Rig.SKYSHIP;
    }

    /** It is on its way somewhere by itself. */
    public boolean ordered() {
        return flag(ORDERED);
    }

    public Gun gun() {
        return rig == Rig.CRAWLER ? Gun.LAUNCHER : Gun.REPEATER;
    }

    /** Ticks between two shots of its gun. */
    public int every() {
        return rig == Rig.CRAWLER ? 30 : 3;
    }

    /** The engine runs: somebody is at the wheel (or it drives itself) and there is a fire to drive with. */
    public boolean running() {
        return !broken() && fuelSeconds() > 0 && (getControllingPassenger() != null || ordered());
    }

    // ------------------------------------------------------------------ riders

    @Nullable
    @Override
    public LivingEntity getControllingPassenger() {
        return !ordered() && getFirstPassenger() instanceof Player p ? p : null;
    }

    /** Who has the gun: the last one aboard who doesn't hold a gun of their own. */
    @Nullable
    public Player gunner() {
        List<Entity> all = getPassengers();
        if (rig != Rig.BUGGY) return !all.isEmpty() && all.get(0) instanceof Player p && GunItem.of(p.getMainHandItem()) == null ? p : null;
        for (int i = all.size() - 1; i >= 0; i--) if (all.get(i) instanceof Player p && GunItem.of(p.getMainHandItem()) == null) return p;
        return null;
    }

    @Override
    protected boolean canAddPassenger(Entity passenger) {
        return passenger instanceof Player && getPassengers().size() < 2;
    }

    @Override
    protected void addPassenger(Entity passenger) {
        super.addPassenger(passenger);
        if (!(passenger instanceof ServerPlayer p)) return;
        aboard = p;
        greet = 5;
        Sounds.VEHICLE_GET_IN.from(this, 1, rig == Rig.BUGGY ? 1.2f : 0.95f);
    }

    /** What somebody who got in has to know: why it won't go, or what the keys do. */
    protected Component greeting(Player p) {
        if (broken()) return Txt.of("vehicle.is_broken", "It is broken down. Get out and use a Repair Kit on it").withStyle(ChatFormatting.YELLOW);
        if (p == getFirstPassenger() && burn + stock() <= 0) return noFuel();
        Component out = Component.keybind("key.sneak"), fire = Component.keybind("key.use"), jump = Component.keybind("key.jump");
        boolean guns = armed() && gunner() == p;
        if (rig == Rig.CRAWLER && guns) return Txt.of("vehicle.keys_crawler", "%s: cannon. %s: flame sprayer. %s: get out", fire, jump, out);
        if (rig == Rig.WALKER && guns) return Txt.of("vehicle.keys_walker", "It shoots by itself. %s: shoot where you look. %s: get out", fire, out);
        if (rig == Rig.BUGGY && p == getFirstPassenger()) {
            return guns ? Txt.of("vehicle.keys_buggy_gun", "%s: fire. %s: slide. %s: get out", fire, jump, out) : Txt.of("vehicle.keys_buggy", "%s: slide. %s: get out", jump, out);
        }
        return guns ? Txt.of("vehicle.keys_gun", "%s: fire. %s: get out", fire, out) : Txt.of("vehicle.keys_out", "%s: get out", out);
    }

    protected Component noFuel() {
        return Txt.of("vehicle.no_fuel", "No fuel. Put coal or anything else that burns in the trunk").withStyle(ChatFormatting.YELLOW);
    }

    /** Seats as in the art, in blocks from the middle, looking north: x to the right, z to the back. */
    private Vec3 seat(int i) {
        return switch (rig) {
            case BUGGY -> new Vec3(i == 0 ? -0.375 : 0.375, 0.62, 0.125);
            case CRAWLER -> i == 0 ? new Vec3(0, 2.1, 0.5) : new Vec3(0, 1.62, 1.5);
            case WALKER -> new Vec3(0, 1.0, i == 0 ? -0.6 : 0.5);
            // See Skyship: they depend on how it hangs
            case SKYSHIP -> Vec3.ZERO;
        };
    }

    /** A point of the model in the world's directions. */
    protected Vec3 turned(Vec3 model) {
        return model.yRot((180 - getYRot()) * Mth.DEG_TO_RAD);
    }

    @Override
    protected Vec3 getPassengerAttachmentPoint(Entity passenger, EntityDimensions dimensions, float partialTick) {
        return turned(seat(Math.max(0, getPassengers().indexOf(passenger)))).add(0, lag, 0);
    }

    @Override
    protected void positionRider(Entity passenger, Entity.MoveFunction callback) {
        super.positionRider(passenger, callback);
        if (!turnsAlong(passenger) || drive.turned == 0) return;
        float by = (float) drive.turned;
        passenger.setYRot(passenger.getYRot() + by);
        passenger.setYHeadRot(passenger.getYHeadRot() + by);
    }

    /** In the open car one looks where it goes; from a turret one looks where one looks. */
    protected boolean turnsAlong(Entity passenger) {
        return rig == Rig.BUGGY;
    }

    @Override
    public Vec3 getDismountLocationForPassenger(LivingEntity passenger) {
        double out = getBbWidth() / 2 + passenger.getBbWidth() / 2 + 0.15;
        for (double side : new double[]{-out, out}) {
            Vec3 at = position().add(turned(new Vec3(side, 0, 0)));
            for (double up = 0; up <= 1; up += 0.5) {
                Vec3 p = at.add(0, up, 0);
                if (level().noCollision(passenger, passenger.getDimensions(net.minecraft.world.entity.Pose.STANDING).makeBoundingBox(p))) return p;
            }
        }
        return super.getDismountLocationForPassenger(passenger);
    }

    @Override
    public InteractionResult interact(Player player, InteractionHand hand) {
        ItemStack held = player.getItemInHand(hand);
        boolean server = !level().isClientSide();
        if (held.is(ModItems.SPANNER.get()) && player.isSecondaryUseActive()) {
            if (server) pickUp(player);
            return InteractionResult.sidedSuccess(!server);
        }
        if (held.getItem() instanceof RepairKitItem) {
            if (health() >= 1) return InteractionResult.PASS;
            if (server) {
                mend(0.25f);
                RepairKitItem.used((ServerLevel) level(), position().add(0, 1, 0), player, held, hand);
            }
            return InteractionResult.sidedSuccess(!server);
        }
        if (held.is(GearContent.SWIVEL_MOUNT.get()) && rig == Rig.BUGGY && !flag(ARMED)) {
            if (server) {
                flag(ARMED, true);
                held.consume(1, player);
                Sounds.TURRET_LOAD.from(this);
            }
            return InteractionResult.sidedSuccess(!server);
        }
        if (player.isSecondaryUseActive()) {
            if (server) openCustomInventoryScreen(player);
            return InteractionResult.sidedSuccess(!server);
        }
        if (!canAddPassenger(player)) return InteractionResult.PASS;
        return !server || player.startRiding(this) ? InteractionResult.sidedSuccess(!server) : InteractionResult.PASS;
    }

    // ------------------------------------------------------------------ every tick

    @Override
    int glideTicks() {
        return 4;
    }

    @Override
    public float maxUpStep() {
        return rig.step;
    }

    @Override
    public void tick() {
        lagO = lag;
        lag = settles(lag);
        super.tick();
        if (isControlledByLocalInstance()) {
            ownWay();
            drive();
        } else {
            drive.turned = 0;
            if (level().isClientSide()) {
                float yaw = getYRot();
                glide();
                drive.turned = Mth.wrapDegrees(getYRot() - yaw);
            }
            setDeltaMovement(Vec3.ZERO);
        }
        if (level() instanceof ServerLevel server) serve(server);
        else look();
    }

    /** How far the picture of it hangs beside its place a tick later. */
    protected float settles(float lag) {
        return Math.abs(lag) < 0.016f ? 0 : lag * 0.62f;
    }

    /** One tick of driving, on whichever side moves it. */
    protected void drive() {
        wish();
        boolean wet = isInWater();
        double grip = onGround() ? Mth.clamp((1 - level().getBlockState(getBlockPosBelowThatAffectsMyMovement()).getBlock().getFriction()) / 0.4, 0.08, 1) : wet ? 0.5 : 0;
        drive.tick(getYRot(), throttle, turn, hand, wet ? 0.35 : ground(), grip, running());
        setYRot(getYRot() + (float) drive.turned);
        double x = getX(), y = getY(), z = getZ();
        double vy = onGround() ? -0.1 : Math.max(-2, (getDeltaMovement().y - (wet ? 0.02 : 0.07)) * (wet ? 0.85 : 0.98));
        Vec3 want = new Vec3(drive.moveX, vy, drive.moveZ);
        setDeltaMovement(want);
        move(MoverType.SELF, want);
        double went = Math.hypot(getX() - x, getZ() - z), wanted = Math.hypot(want.x, want.z);
        if (wanted > 0.01 && went < wanted * 0.98) {
            if (wanted > 0.3 && went < wanted * 0.5) {
                Sounds.VEHICLE_BUMP.butFor(getControllingPassenger() instanceof Player p ? p : null, level(), getX(), getY(), getZ(), 1, 1);
            }
            drive.bumped(went / wanted);
        }
        double up = getY() - y;
        if (up > 0.2 && onGround()) lag = Math.max(-1.5f, lag - (float) up);
        setDeltaMovement(getX() - x, onGround() ? 0 : vy, getZ() - z);
    }

    /** Finds out what the driver wants: nothing, if this side is the server. */
    protected final void wish() {
        throttle = turn = 0;
        hand = false;
        if (level().isClientSide()) keys.accept(this);
    }

    /** What the wheels are on. */
    private double ground() {
        if (!onGround()) return 1;
        BlockState s = level().getBlockState(getBlockPosBelowThatAffectsMyMovement());
        double k = s.is(BlockTags.SAND) || s.is(BlockTags.SNOW) || s.is(Blocks.SOUL_SAND) || s.is(Blocks.MUD) ? 0.62 : s.is(BlockTags.DIRT) ? 0.84 : 1;
        // Tracks don't care much
        return rig == Rig.BUGGY ? k : 0.5 + k / 2;
    }

    /** The client's share: wheels, lean, smoke. */
    protected void look() {
        double dx = getX() - xo, dz = getZ() - zo, a = Math.toRadians(getYRot());
        float ahead = (float) (-Math.sin(a) * dx + Math.cos(a) * dz);
        float spin = (float) (Mth.wrapDegrees(getYRot() - yRotO) * Mth.DEG_TO_RAD * 1.15);
        rollO = roll;
        roll += ahead;
        leftTrackO = leftTrack;
        rightTrackO = rightTrack;
        leftTrack += ahead + spin;
        rightTrack += ahead - spin;
        steerO = steer;
        float bend = Math.abs(ahead) > 0.02f ? (float) Math.toDegrees(Math.atan(Mth.wrapDegrees(getYRot() - yRotO) * Mth.DEG_TO_RAD * 1.9 / ahead)) : 0;
        steer += (Mth.clamp(getControllingPassenger() != null && isControlledByLocalInstance() ? (float) drive.steer : bend, -35, 35) - steer) * 0.4f;
        leanO = lean;
        double rise = getY() - yo;
        float slope = Math.abs(ahead) > 0.03 && onGround() ? (float) Math.toDegrees(Math.atan2(rise, Math.abs(ahead))) * Math.signum(ahead) : 0;
        lean += (Mth.clamp(slope, -28, 28) - lean) * 0.25f;
        if (running()) hum.accept(this);
        if (hand && Math.abs(ahead) > 0.15f && onGround()) skid();
        if (level().random.nextInt(4) != 0) return;
        if (!broken() && health() < 0.35f) level().addParticle(ParticleTypes.SMOKE, getRandomX(0.4), getY() + getBbHeight() * 0.8, getRandomZ(0.4), 0, 0.04, 0);
        if (broken()) {
            level().addParticle(ParticleTypes.LARGE_SMOKE, getRandomX(0.4), getY() + getBbHeight() * 0.8, getRandomZ(0.4), 0, 0.05, 0);
        } else if (running() && rig != Rig.WALKER) {
            Vec3 pipe = position().add(turned(rig == Rig.BUGGY ? new Vec3(0.62, 0.62, 1.4) : new Vec3(1, 1.75, 1.6)));
            level().addParticle(ParticleTypes.SMOKE, pipe.x, pipe.y, pipe.z, 0, 0.03, 0);
        }
    }

    /** Client: the buggy slides, and throws up what it slides on. */
    private void skid() {
        BlockPos on = getBlockPosBelowThatAffectsMyMovement();
        BlockState ground = level().getBlockState(on);
        if (ground.isAir()) return;
        for (int s = -1; s <= 1; s += 2) {
            Vec3 wheel = position().add(turned(new Vec3(s * 0.8, 0.1, 0.9)));
            level().addParticle(new BlockParticleOption(ParticleTypes.BLOCK, ground), wheel.x, wheel.y, wheel.z, 0, 0.12, 0);
        }
        if (tickCount % 6 == 0) Sounds.VEHICLE_SKID.from(this);
    }

    public float lean(float partial) {
        return Mth.lerp(partial, leanO, lean);
    }

    public float lag(float partial) {
        return Mth.lerp(partial, lagO, lag);
    }

    /** Degrees the front wheels stand to the right. */
    public float steer(float partial) {
        return Mth.lerp(partial, steerO, steer);
    }

    /** Blocks rolled: 0 all, 1 left track, 2 right track. */
    public float rolled(int which, float partial) {
        return which == 0 ? Mth.lerp(partial, rollO, roll) : which == 1 ? Mth.lerp(partial, leftTrackO, leftTrack) : Mth.lerp(partial, rightTrackO, rightTrack);
    }

    /** Client: how fast it goes, in blocks per second. */
    public double speed() {
        return Math.hypot(getX() - xo, getZ() - zo) * 20;
    }

    // ------------------------------------------------------------------ the server's share

    private void serve(ServerLevel level) {
        if (tickCount <= 1) was = good = position();
        if (greet > 0 && --greet == 0 && aboard != null) {
            if (aboard.getVehicle() == this) aboard.displayClientMessage(greeting(aboard), true);
            aboard = null;
        }
        Vec3 now = position();
        double went = Math.hypot(now.x - was.x, now.z - was.z);
        ServerPlayer driver = getControllingPassenger() instanceof ServerPlayer p ? p : null;
        boolean pulls = pulls(driver);
        burn(pulls);
        if (pulls && running() && tickCount % 10 == 0) {
            double loud = driver == null ? 1 : Kits.of(driver).suit.loud();
            Din.emit(level, blockPosition(), rig.din * 10 * loud);
        }
        if (tickCount % 4 == 0 && went > 0.07 && rig.crushes() > 0) crush(level, driver, now.subtract(was), went);
        if (driver != null && tickCount % 20 == 0) check(driver, now);
        if (driver == null) {
            good = now;
            leash.reset();
        }
        // It may just have been put back
        was = position();
        if (!broken()) guns(level);
        if (tickCount % 10 == 0) count();
    }

    /** Whether the engine has to work right now. */
    protected boolean pulls(@Nullable ServerPlayer driver) {
        return driver != null && (driver.zza != 0 || driver.xxa != 0) || order != null;
    }

    /** What its fire makes of an item, in ticks of burning; 0 if it takes no such thing. */
    protected int heat(ItemStack stack) {
        return Fuel.ticks(stack);
    }

    /** What is left of one: the bucket that the lava came in. */
    protected ItemStack ashes(ItemStack stack) {
        Item leaves = stack.getItem().getCraftingRemainingItem();
        return leaves == null ? ItemStack.EMPTY : new ItemStack(leaves);
    }

    /** What the fire takes in a tick while somebody sits there and nothing has to be moved. */
    protected double idles() {
        return 0.05;
    }

    private void burn(boolean pulls) {
        if (broken()) return;
        if (burn > 0) burn = Math.max(0, burn - (pulls ? rig.fuel : isVehicle() ? idles() : 0));
        if (burn <= 0 && (isVehicle() || order != null)) {
            for (int i = 0; i < trunk.getContainerSize(); i++) {
                ItemStack s = trunk.getItem(i);
                int ticks = heat(s);
                if (ticks <= 0) continue;
                burn = ticks;
                ItemStack left = ashes(s);
                trunk.removeItem(i, 1);
                if (!left.isEmpty()) Containers.dropItemStack(level(), getX(), getY() + 1, getZ(), trunk.addItem(left));
                stock = stock();
                if (!lit) Sounds.VEHICLE_START.from(this, 1, rig == Rig.BUGGY ? 1.25f : 0.9f);
                break;
            }
            boolean out = lit && burn <= 0;
            lit = burn > 0;
            if (out) Sounds.VEHICLE_STALL.from(this, 1, rig == Rig.BUGGY ? 1.25f : 0.9f);
            // At once when it goes out, and again whenever somebody tries to drive without
            if (out || burn <= 0 && pulls && tickCount % 40 == 0) tell(noFuel());
        }
        if (tickCount % 10 == 0) stock = stock();
        int seconds = Mth.ceil((burn + stock) / rig.fuel / 20);
        if (seconds != fuelSeconds()) entityData.set(FUEL, seconds);
    }

    private double stock() {
        double sum = 0;
        for (int i = 0; i < trunk.getContainerSize(); i++) sum += (double) heat(trunk.getItem(i)) * trunk.getItem(i).getCount();
        return sum;
    }

    /** Runs over what is in front. */
    private void crush(ServerLevel level, @Nullable Player driver, Vec3 way, double went) {
        double k = Math.min(1.2, went / rig.top);
        AABB box = getBoundingBox().expandTowards(way.normalize().scale(rig == Rig.CRAWLER ? 1.2 : 0.8)).inflate(0.15, 0, 0.15);
        List<LivingEntity> hit = Targets.foes(level, box);
        if (hit.isEmpty()) return;
        DamageSource source = GearDamage.of(level, GearDamage.CRUSH, this, driver);
        float damage = (float) (rig.crushes() * k * GearDamage.guns(level, driver));
        int kills = 0;
        for (LivingEntity e : hit) {
            e.hurt(source, damage);
            if (!e.isAlive()) kills++;
            Bursts.push(e, position(), 0.5 * k);
            if (e.getBbWidth() > 1.3f) wear(rig == Rig.BUGGY ? 3 : 1);
        }
        if (rig == Rig.BUGGY) wear(0.15f * hit.size());
        if (driver instanceof ServerPlayer p) GearNet.hit(p, hit.size(), kills);
        Sounds.VEHICLE_CRUSH.from(this);
    }

    /** Once a second: a driver can't have gone farther than the vehicle can. The game itself only stops what is faster than an arrow. */
    private void check(ServerPlayer driver, Vec3 now) {
        long clock = System.nanoTime();
        double seconds = Mth.clamp((clock - checked) / 1e9, 0, 5);
        checked = clock;
        if (honest(seconds, now.subtract(good)) || driver.isCreative()) {
            good = now;
            return;
        }
        setPos(good);
        driver.connection.send(new ClientboundMoveVehiclePacket(this));
    }

    /** Whether it can have gone that way in that time, with a driver whose own client says so. Asked about once a second. */
    protected boolean honest(double seconds, Vec3 way) {
        return leash.passes(seconds, Math.hypot(way.x, way.z), (fuelSeconds() > 0 ? rig.top : rig.top * 0.5) * 20);
    }

    protected final void tell(Component line) {
        for (Entity e : getPassengers()) if (e instanceof Player p) p.displayClientMessage(line, true);
    }

    // ------------------------------------------------------------------ guns

    /** From the gunner's client: {@code which} 1 is the gun, 2 the sprayer. */
    void trigger(ServerPlayer by, int which, boolean on) {
        if (by != gunner() || !armed()) return;
        if (which == 1) byHand = on ? Trigger.STALE : 0;
        Trigger t = which == 2 ? second : main;
        if (on) t.press();
        else t.release();
    }

    /** What its gun turns on, as in the art. */
    private Vec3 pivot() {
        return position().add(0, lag, 0).add(switch (rig) {
            case BUGGY -> turned(new Vec3(0, 31 / 16.0, 0.5));
            case CRAWLER -> turned(new Vec3(0, 2, 0.125));
            case WALKER -> new Vec3(0, -0.31, 0);
            case SKYSHIP -> Vec3.ZERO;
        });
    }

    /** Where the gun points: {yaw, pitch} in the game's degrees. Straight ahead while nobody has it. */
    public float[] aim(float partial) {
        Entity t = entityData.get(TARGET) < 0 ? null : level().getEntity(entityData.get(TARGET));
        if (t != null) return angles(t.getPosition(partial).add(0, t.getBbHeight() * 0.55, 0).subtract(pivot()));
        Player g = gunner();
        if (g == null || broken() || !armed()) return new float[]{Mth.rotLerp(partial, yRotO, getYRot()), 0};
        return new float[]{g.getViewYRot(partial), Mth.clamp(g.getViewXRot(partial), -UP, rig == Rig.WALKER ? 85 : DOWN)};
    }

    private static float[] angles(Vec3 d) {
        return new float[]{(float) (Mth.atan2(d.z, d.x) * Mth.RAD_TO_DEG) - 90, (float) -(Mth.atan2(d.y, Math.sqrt(d.x * d.x + d.z * d.z)) * Mth.RAD_TO_DEG)};
    }

    /** The mouth of the gun for a way to point. {@code sprayer}: the crawler's flame nozzle. */
    public Vec3 muzzle(float yaw, float pitch, boolean sprayer) {
        if (sprayer) return position().add(0, lag, 0).add(turned(new Vec3(0.75, 0.875, -1.9)));
        Vec3 dir = Vec3.directionFromRotation(pitch, yaw);
        return pivot().add(dir.scale(switch (rig) {
            case BUGGY -> 1.15;
            case CRAWLER -> 2.15;
            case WALKER, SKYSHIP -> 1;
        }));
    }

    /** Straight from the mouth to what the gunner's eye rests on. */
    private static Vec3 converge(Level level, Player gunner, Vec3 mouth, double range) {
        BlockHitResult eye = Targets.sight(level, gunner.getEyePosition(), gunner.getLookAngle(), range);
        Vec3 to = eye.getType() == HitResult.Type.MISS ? gunner.getEyePosition().add(gunner.getLookAngle().scale(range)) : eye.getLocation();
        Vec3 way = to.subtract(mouth);
        // Something right in front of the nose: shoot straight on instead of back
        return way.dot(gunner.getLookAngle()) < 1 ? gunner.getLookAngle() : way.normalize();
    }

    private void guns(ServerLevel level) {
        if (!armed()) return;
        Player g = gunner();
        if (g == null) {
            main.drop();
            second.drop();
        }
        LivingEntity self = null;
        if (rig == Rig.WALKER) {
            // It looks out for itself, unless the one at the gun does
            int id = entityData.get(TARGET);
            boolean manual = g != null && byHand > 0 && byHand-- > 0;
            if (manual) {
                id = -1;
            } else if (tickCount % 7 == 0 || id >= 0 && !(level.getEntity(id) instanceof LivingEntity l && l.isAlive())) {
                Vec3 from = pivot();
                LivingEntity t = shots(false) <= 0 ? null : Targets.nearest(level, from, 28, e -> Targets.clear(level, from, Targets.middle(e)));
                id = t == null ? -1 : t.getId();
            }
            if (id != entityData.get(TARGET)) entityData.set(TARGET, id);
            self = id >= 0 && level.getEntity(id) instanceof LivingEntity l && l.isAlive() ? l : null;
            if (self != null || manual) main.press();
            else main.release();
        }
        double rate = GearDamage.pace(level, g);
        for (int n = main.tick(every(), rate); n > 0; n--) fire(level, g, self);
        if (rig != Rig.CRAWLER || g == null) return;
        for (int n = second.tick(Gun.LANCE.every, 1); n > 0; n--) spray(level, g);
    }

    private void fire(ServerLevel level, @Nullable Player g, @Nullable LivingEntity self) {
        Gun gun = gun();
        Gun.Load load = next(gun, mainClip);
        if (load == null) {
            main.dry(30);
            Sounds.GUN_EMPTY.from(this);
            if (g != null) g.displayClientMessage(noAmmo(gun), true);
            return;
        }
        float[] a = self != null ? angles(Targets.middle(self).subtract(pivot())) : aim(1);
        Vec3 mouth = muzzle(a[0], a[1], false);
        Vec3 dir = self != null || g == null ? Vec3.directionFromRotation(a[1], a[0]) : converge(level, g, mouth, gun.range);
        float roll = level.random.nextFloat();
        double power = GearDamage.guns(level, g != null ? g : getControllingPassenger());
        ServerPlayer shooter = g instanceof ServerPlayer p && self == null ? p : null;
        if (gun == Gun.REPEATER) {
            GunPlay.Result r = GunPlay.bolts(level, g != null ? g : this, mouth, dir, gun, load, 1.3, roll, power * (rig == Rig.WALKER ? 1.5 : 1));
            if (shooter != null && r.hits() > 0) GearNet.hit(shooter, r.hits(), r.kills());
        } else {
            LivingEntity owner = g != null ? g : getControllingPassenger();
            if (owner == null) return;
            Shell.Kind kind = Shell.Kind.of(load.item(), true);
            Shell s = new Shell(level, owner, kind, kind.damage * power);
            s.setPos(mouth);
            s.shoot(dir.x, dir.y, dir.z, 2.3f, 0.4f);
            level.addFreshEntity(s);
        }
        float[] shown = angles(dir);
        (rig == Rig.CRAWLER ? Sounds.VEHICLE_CANNON : GunPlay.sound(gun)).butFor(shooter, level, mouth.x, mouth.y, mouth.z, 1, GunPlay.pitch(gun, roll));
        GearNet.shot(level, shooter, getId(), gun, 1, load.pellets(), roll, getX(), getY(), getZ(), shown[0], shown[1]);
        Din.emit(level, blockPosition(), gun.din);
    }

    private void spray(ServerLevel level, Player g) {
        Gun.Load load = next(Gun.LANCE, secondClip);
        if (load == null) {
            second.dry(30);
            Sounds.GUN_EMPTY.from(this);
            g.displayClientMessage(noAmmo(Gun.LANCE), true);
            return;
        }
        // The nozzle sits on the nose and turns a third of the way round
        float yaw = getYRot() + Mth.clamp(Mth.wrapDegrees(g.getYRot() - getYRot()), -75, 75);
        Vec3 mouth = muzzle(yaw, 0, true), dir = Vec3.directionFromRotation(Mth.clamp(g.getXRot(), -15, 20), yaw);
        int n = GunPlay.flame(level, g, getId(), mouth, dir, Gun.LANCE.range + 2, 20, load.damage() * 1.2 * GearDamage.guns(level, g), 40);
        float roll = level.random.nextFloat();
        ServerPlayer shooter = g instanceof ServerPlayer p ? p : null;
        if (shooter != null && n > 0) GearNet.hit(shooter, n, 0);
        GunPlay.sound(Gun.LANCE).butFor(shooter, level, mouth.x, mouth.y, mouth.z, 1, GunPlay.pitch(Gun.LANCE, roll));
        GearNet.shot(level, shooter, getId(), Gun.LANCE, 2, 1, roll, getX(), getY(), getZ(), yaw, Mth.clamp(g.getXRot(), -15, 20));
        Din.emit(level, blockPosition(), Gun.LANCE.din);
    }

    private static Component noAmmo(Gun gun) {
        return Txt.of("vehicle.no_ammo", "Nothing to fire. The trunk needs %s", GunItem.ammo(gun)).withStyle(ChatFormatting.YELLOW);
    }

    /** One shot from the open clip, or from the next one in the trunk. */
    @Nullable
    private Gun.Load next(Gun gun, Kits.Chamber c) {
        if (c.left <= 0) {
            for (int i = 0; i < trunk.getContainerSize() && c.left <= 0; i++) {
                Gun.Load l = trunk.getItem(i).isEmpty() ? null : GunPlay.load(gun, trunk.getItem(i));
                if (l == null) continue;
                c.item = l.item();
                c.left = l.shots();
                trunk.removeItem(i, 1);
            }
            if (c.left <= 0) return null;
        }
        c.left--;
        return gun.load(c.item);
    }

    /** What is left for the guns, for the strip on the gunner's screen. */
    private void count() {
        if (!armed()) return;
        int n = mainClip.left, m = secondClip.left;
        Gun.Load next = n > 0 ? gun().load(mainClip.item) : null;
        for (int i = 0; i < trunk.getContainerSize(); i++) {
            ItemStack s = trunk.getItem(i);
            if (s.isEmpty()) continue;
            Gun.Load l = GunPlay.load(gun(), s);
            if (l != null) n += l.shots() * s.getCount();
            if (next == null) next = l;
            l = rig == Rig.CRAWLER ? GunPlay.load(Gun.LANCE, s) : null;
            if (l != null) m += l.shots() * s.getCount();
        }
        entityData.set(SHOTS, n);
        entityData.set(LICKS, m);
        entityData.set(LOADED, (byte) Math.max(0, gun().loads.indexOf(next)));
    }

    // ------------------------------------------------------------------ the label at the crosshair

    @Override
    public Component lookWhat() {
        return switch (rig) {
            case BUGGY -> Txt.of("look.buggy", "Two seats, and fast. Use it to get in, sneak and use it for its trunk");
            case CRAWLER -> Txt.of("look.crawler", "Drives over Skarn. Use it to get in, sneak and use it for its trunk");
            case WALKER -> Txt.of("look.walker", "Steps over everything. Use it to get in, sneak and use it for its trunk");
            case SKYSHIP -> Txt.of("look.skyship", "Flies, with a crew of four. Use it to get on, sneak and use it for its hold");
        };
    }

    @Override
    public Component lookNow() {
        if (broken()) return Txt.of("look.now.vehicle_broken", "Broken down. Use a Repair Kit on it").withStyle(ChatFormatting.YELLOW);
        int whole = Math.max(1, Math.round(health() * 100));
        if (ordered()) return Txt.of("look.now.vehicle_goes", "On its way by itself. %s%% whole", whole);
        int fuel = fuelSeconds();
        if (fuel <= 0) return Txt.of("look.now.vehicle_cold", "No fuel in the trunk. %s%% whole", whole).withStyle(ChatFormatting.YELLOW);
        return fuel < 120 ? Txt.of("look.now.vehicle_seconds", "Fuel for %s seconds. %s%% whole", fuel, whole) : Txt.of("look.now.vehicle", "Fuel for %s minutes. %s%% whole", fuel / 60, whole);
    }

    // ------------------------------------------------------------------ orders

    /** Sends it somewhere by itself, or (null) lets it stand. Only walkers listen. */
    public void order(@Nullable BlockPos to) {
        order = rig == Rig.WALKER && !broken() && to != null ? to.immutable() : null;
        flag(ORDERED, order != null);
        drive.stop();
        throttle = turn = 0;
    }

    @Nullable
    public BlockPos order() {
        return order;
    }

    // ------------------------------------------------------------------ damage

    /** Takes its part of a blow at a rider. Returns the rest. */
    float shelter(DamageSource source, float blow) {
        if (broken()) return blow;
        float part = (float) (blow * rig.shelters());
        wear(part * 0.7f);
        return blow - part;
    }

    protected Component brokenLine() {
        return Txt.of("vehicle.broken", "It has broken down. Use a Repair Kit on it");
    }

    final void wear(float damage) {
        if (broken() || damage <= 0) return;
        float h = Math.max(0, health() - damage / (float) rig.health);
        entityData.set(HEALTH, h);
        if (h > 0) return;
        main.drop();
        second.drop();
        order(null);
        Sounds.VEHICLE_BREAK.from(this);
        tell(brokenLine());
    }

    void mend(float share) {
        entityData.set(HEALTH, Math.min(1, health() + share));
    }

    /** It is about to be gone for good: what it holds outside its trunk goes into that or on the ground. */
    protected void unload() {}

    @Override
    public boolean hurt(DamageSource source, float amount) {
        if (level().isClientSide() || isRemoved() || isInvulnerableTo(source)) return false;
        if (source.getEntity() instanceof Player p) {
            // In creative a punch clears it away, as with boats
            if (!p.getAbilities().instabuild || p.getVehicle() == this) return false;
            unload();
            Containers.dropContents(level(), this, trunk);
            discard();
            return true;
        }
        wear(amount);
        Sounds.VEHICLE_HIT.from(this);
        return true;
    }

    @Override
    public boolean causeFallDamage(float distance, float multiplier, DamageSource source) {
        if (distance > 8 && !level().isClientSide()) wear((distance - 8) * 3);
        return false;
    }

    @Override
    public boolean isPickable() {
        return !isRemoved();
    }

    @Override
    protected Entity.MovementEmission getMovementEmission() {
        return Entity.MovementEmission.EVENTS;
    }

    /** Longer than its box. */
    @Override
    public AABB getBoundingBoxForCulling() {
        return getBoundingBox().inflate(2.5);
    }

    // ------------------------------------------------------------------ trunk

    @Override
    public void openCustomInventoryScreen(Player player) {
        if (!level().isClientSide()) player.openMenu(this);
    }

    @Override
    public AbstractContainerMenu createMenu(int id, Inventory inventory, Player player) {
        int rows = rig.trunk / 9;
        ChestMenu menu = new ChestMenu(rows == 3 ? MenuType.GENERIC_9x3 : rows == 4 ? MenuType.GENERIC_9x4 : MenuType.GENERIC_9x6, id, inventory, trunk, rows);
        // A chest's slots take anything. These ask first
        for (int i = 0; i < rig.trunk; i++) {
            Slot was = menu.slots.get(i), now = new Slot(trunk, i, was.x, was.y) {
                @Override
                public boolean mayPlace(ItemStack stack) {
                    return fits(stack);
                }
            };
            now.index = was.index;
            menu.slots.set(i, now);
        }
        return menu;
    }

    /** A vehicle folds up with its trunk, so another one in there would fold up with its own, and so on without end. */
    private static boolean fits(ItemStack stack) {
        return !(stack.getItem() instanceof VehicleItem);
    }

    /** What an arm beside it can load and unload, while it stands. */
    private final ItemPort port = new ItemPort() {
        @Override
        public ItemStack extract(Predicate<ItemStack> want, int max, boolean simulate) {
            for (int i = 0; i < trunk.getContainerSize(); i++) {
                ItemStack s = trunk.getItem(i);
                if (s.isEmpty() || !want.test(s)) continue;
                int n = Math.min(max, s.getCount());
                return simulate ? s.copyWithCount(n) : trunk.removeItem(i, n);
            }
            return ItemStack.EMPTY;
        }

        @Override
        public ItemStack insert(ItemStack stack, int stepX, int stepZ, boolean simulate) {
            if (!fits(stack)) return stack;
            if (!simulate) return trunk.addItem(stack.copy());
            int left = stack.getCount();
            for (int i = 0; i < trunk.getContainerSize() && left > 0; i++) {
                ItemStack s = trunk.getItem(i);
                if (s.isEmpty()) return ItemStack.EMPTY;
                if (ItemStack.isSameItemSameComponents(s, stack)) left -= Math.max(0, s.getMaxStackSize() - s.getCount());
            }
            return left <= 0 ? ItemStack.EMPTY : left == stack.getCount() ? stack : stack.copyWithCount(left);
        }
    };

    /** Whether it has room where it is, to be put down there. */
    protected boolean fits() {
        return level().noCollision(this, getBoundingBox().deflate(0.05));
    }

    /** For {@code world.EntityPorts}: the vehicle that stands at a block, if one does. */
    @Nullable
    static ItemPort portAt(Level level, BlockPos pos) {
        List<Vehicle> here = level.getEntitiesOfClass(Vehicle.class, new AABB(pos));
        for (Vehicle v : here) if (!v.isVehicle() && v.getDeltaMovement().horizontalDistanceSqr() < 1e-4) return v.port;
        return null;
    }

    // ------------------------------------------------------------------ into a bag and back

    /** Folds it up, trunk and all. */
    private void pickUp(Player player) {
        ejectPassengers();
        order(null);
        // What holds things itself stays out, as with the game's own boxes: a bag in a bag in a bag is more than a line can carry
        for (int i = 0; i < trunk.getContainerSize(); i++) {
            if (!trunk.getItem(i).getItem().canFitInsideContainerItems()) Containers.dropItemStack(level(), getX(), getY() + 0.5, getZ(), trunk.removeItemNoUpdate(i));
        }
        ItemStack s = new ItemStack(GearContent.vehicleItem(rig));
        CompoundTag tag = new CompoundTag();
        addAdditionalSaveData(tag);
        VehicleItem.pack(s, tag);
        Sounds.VEHICLE_STOW.from(this);
        player.getInventory().placeItemBackInInventory(s);
        discard();
    }

    @Nullable
    @Override
    public ItemStack getPickResult() {
        return new ItemStack(GearContent.vehicleItem(rig));
    }

    @Override
    protected void addAdditionalSaveData(CompoundTag tag) {
        tag.putFloat("health", health());
        tag.putDouble("burn", burn);
        tag.putBoolean("armed", flag(ARMED));
        if (order != null) Spot.put(tag, "order", order);
        clip(tag, "main", mainClip);
        clip(tag, "second", secondClip);
        ContainerHelper.saveAllItems(tag, trunk.getItems(), registryAccess());
    }

    private static void clip(CompoundTag tag, String key, Kits.Chamber c) {
        if (c.left <= 0) return;
        tag.putString(key, c.item);
        tag.putInt(key + "_left", c.left);
    }

    @Override
    protected void readAdditionalSaveData(CompoundTag tag) {
        entityData.set(HEALTH, tag.contains("health") ? Mth.clamp(tag.getFloat("health"), 0, 1) : 1);
        burn = tag.getDouble("burn");
        lit = burn > 0;
        entityData.set(FUEL, Mth.ceil(burn / rig.fuel / 20));
        flag(ARMED, tag.getBoolean("armed"));
        order = tag.contains("order") ? Spot.get(tag, "order") : null;
        flag(ORDERED, order != null);
        unclip(tag, "main", mainClip, gun());
        unclip(tag, "second", secondClip, Gun.LANCE);
        NonNullList<ItemStack> items = NonNullList.withSize(rig.trunk, ItemStack.EMPTY);
        ContainerHelper.loadAllItems(tag, items, registryAccess());
        for (int i = 0; i < rig.trunk; i++) trunk.setItem(i, items.get(i));
    }

    private static void unclip(CompoundTag tag, String key, Kits.Chamber c, Gun gun) {
        Gun.Load l = gun.load(tag.getString(key));
        c.left = l == null ? 0 : Math.min(tag.getInt(key + "_left"), l.shots());
        c.item = l == null ? "" : l.item();
    }
}

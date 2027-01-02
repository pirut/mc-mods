package io.github.pirut.clamorworks.gear;

import io.github.pirut.clamorworks.ModItems;
import io.github.pirut.clamorworks.core.gear.Flight;
import io.github.pirut.clamorworks.core.gear.Hull;
import io.github.pirut.clamorworks.core.gear.Leash;
import io.github.pirut.clamorworks.core.gear.Rig;
import io.github.pirut.clamorworks.core.gear.Trigger;
import io.github.pirut.clamorworks.machine.TechState;
import io.github.pirut.clamorworks.machine.Txt;
import io.github.pirut.clamorworks.skarn.SkarnShot;
import io.github.pirut.clamorworks.team.Teams;
import io.github.pirut.clamorworks.world.Chunks;
import io.github.pirut.clamorworks.world.Hum;
import io.github.pirut.clamorworks.world.Hurtable;
import io.github.pirut.clamorworks.world.Lands;
import io.github.pirut.clamorworks.world.Sounds;
import io.github.pirut.clamorworks.world.Spot;
import java.util.Arrays;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import javax.annotation.Nullable;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.network.syncher.EntityDataAccessor;
import net.minecraft.network.syncher.EntityDataSerializers;
import net.minecraft.network.syncher.SynchedEntityData;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.tags.BlockTags;
import net.minecraft.tags.FluidTags;
import net.minecraft.util.Mth;
import net.minecraft.world.Containers;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityDimensions;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.MoverType;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

/**
 * A wooden boat under a balloon, lifted by a Seam Heart over a lava burner: {@link Flight} says how it flies. The pilot's own client moves it, as with every
 * {@link Vehicle}. A crew of four: one at the wheel, who also lets the charges go, one at each gun, and one with free hands, to mend it on the way.
 * Torn open it goes down slowly, whoever is at the wheel, and keeps everything it has on board. Left alone it makes fast to a fence or a pole close by, or settles on the ground.
 */
public final class Skyship extends Vehicle implements WagonGun.Seat, Hurtable {
    /** Seats. */
    public static final int PILOT = 0, LEFT = 1, RIGHT = 2, GUEST = 3, CREW = 4;
    /** How high above the keel it turns when it leans. */
    public static final double PIVOT = 1.5;

    /** Who sits where: {s: four entity ids, or -1}. */
    private static final EntityDataAccessor<CompoundTag> SEATS = SynchedEntityData.defineId(Skyship.class, EntityDataSerializers.COMPOUND_TAG);
    private static final EntityDataAccessor<CompoundTag> GUN_L = SynchedEntityData.defineId(Skyship.class, EntityDataSerializers.COMPOUND_TAG),
            GUN_R = SynchedEntityData.defineId(Skyship.class, EntityDataSerializers.COMPOUND_TAG);
    /** The last volley of each gun: its number, and four times the distance it goes in the lowest byte. */
    private static final EntityDataAccessor<Integer> VOLLEY_L = SynchedEntityData.defineId(Skyship.class, EntityDataSerializers.INT),
            VOLLEY_R = SynchedEntityData.defineId(Skyship.class, EntityDataSerializers.INT);
    /** The post it is tied to. */
    private static final EntityDataAccessor<Optional<BlockPos>> MOORED = SynchedEntityData.defineId(Skyship.class, EntityDataSerializers.OPTIONAL_BLOCK_POS);

    /** Where the four stand (the last one sits), in blocks as in the model: x to the right, y above the keel, z to the back. */
    private static final double[][] FEET = {{0, 0.75, 3.25}, {-1, 0.75, 0.4}, {1, 0.75, 0.4}, {0, 0.65, -3}};
    /** What a rider's own place is above their feet, for the game. */
    private static final double HIPS = 0.6;
    /** What the guns turn on: 10 pixels above the plates of their brackets. */
    private static final double GUN_X = 2.125, GUN_Y = 1.5;
    /** The balloon as an egg: its middle above the keel, and half its width, height and length. */
    private static final double BAG_Y = 6.75, BAG_W = 2.75, BAG_H = 2, BAG_L = 5.75;

    /** What the rack takes. */
    private static final Shell.Kind[] DROPS = {Shell.Kind.BLAST, Shell.Kind.SLOW, Shell.Kind.SWARM, Shell.Kind.EMBER};
    private static final int DROP_EVERY = 10;
    /** What a charge does more than a thrown one: it comes from high up. */
    private static final double HEAVIER = 1.5;
    /** Ticks of full work in a drum (or a bucket) of lava, and in an ember cell. */
    private static final int DRUM = 4800, CELL = 24_000;
    /** How far off the post may be, and how slow the ship has to be for it. */
    private static final int ROPE = 6, ROPE_DOWN = 8;
    private static final double SLOW = 0.15;

    /** What the pilot wants: -1 down, 1 up. */
    public double lift;
    private final Flight flight = new Flight();
    private final Flight.Lean lean = new Flight.Lean();
    /** Where it was a tick ago, how far it has come since, and the same evened out. */
    @Nullable
    private Vec3 seen;
    private float seenYaw;
    private Vec3 going = Vec3.ZERO;
    /** The server moves it: nothing has moved for a while, so it is only looked at now and then. */
    private boolean rests;

    // Server
    private final int[] crew = {-1, -1, -1, -1};
    private final Side[] sides = {new Side(0), new Side(1)};
    private final Trigger rack = new Trigger();
    private final Leash heights = new Leash(), climbs = new Leash();
    private int coldFor = 1000;
    private final long[] asked = new long[CREW], warned = new long[CREW];
    /** Who flew it last: their team's research counts. */
    @Nullable
    private UUID owner;

    // Client
    private float bank, bankO, nose, noseO, prop, propO, rudder, rudderO, flame, flameO;

    public Skyship(EntityType<? extends Skyship> type, Level level) {
        super(type, level, Rig.SKYSHIP);
        setNoGravity(true);
        Arrays.fill(asked, -1000);
        Arrays.fill(warned, -1000);
    }

    @Override
    protected void defineSynchedData(SynchedEntityData.Builder builder) {
        super.defineSynchedData(builder);
        builder.define(SEATS, new CompoundTag());
        builder.define(GUN_L, new CompoundTag());
        builder.define(GUN_R, new CompoundTag());
        builder.define(VOLLEY_L, 0);
        builder.define(VOLLEY_R, 0);
        builder.define(MOORED, Optional.empty());
    }

    @Override
    public void onSyncedDataUpdated(EntityDataAccessor<?> key) {
        super.onSyncedDataUpdated(key);
        if (!level().isClientSide()) return;
        for (int i = 0; i < 2; i++) {
            EntityDataAccessor<CompoundTag> gun = i == 0 ? GUN_L : GUN_R;
            EntityDataAccessor<Integer> volley = i == 0 ? VOLLEY_L : VOLLEY_R;
            if (gun.equals(key) && !entityData.get(gun).isEmpty()) sides[i].gun.readShown(entityData.get(gun));
            // What was fired before it came into view is no news
            if (volley.equals(key) && tickCount > 1) sides[i].gun.recoil(entityData.get(volley) & 255);
        }
    }

    // ------------------------------------------------------------------ how it is

    /** The burner burns. */
    @Override
    public boolean running() {
        return !broken() && fuelSeconds() > 0 && isVehicle();
    }

    /** The post it is tied to, or null. */
    @Nullable
    public BlockPos moored() {
        return entityData.get(MOORED).orElse(null);
    }

    /** Charges in the hold. */
    public int charges() {
        return entityData.get(LICKS);
    }

    /** Bare id of what the rack lets go next. */
    @Override
    public String loaded() {
        return DROPS[Mth.clamp(entityData.get(LOADED), 0, DROPS.length - 1)].item;
    }

    /** How far it goes in a tick, evened out. */
    public Vec3 going() {
        return going;
    }

    /** A point of the ship, given as in the model in blocks from the middle of its keel, in the world's directions and as the ship hangs now. */
    private Vec3 hung(double x, double y, double z) {
        double[] p = {x, y, z};
        Flight.Lean.hang(p, lean.bank, lean.nose, PIVOT);
        return turned(new Vec3(p[0], p[1], p[2]));
    }

    // ------------------------------------------------------------------ the crew

    /** Which seat somebody on board has. */
    public int place(Entity rider) {
        int[] ids = level().isClientSide() ? entityData.get(SEATS).getIntArray("s") : crew;
        if (ids.length == CREW) for (int i = 0; i < CREW; i++) if (ids[i] == rider.getId()) return i;
        // Not told yet: the first that nobody on board has
        for (int i = 0; i < CREW; i++) if (ids.length != CREW || at(ids[i]) == null) return i;
        return GUEST;
    }

    @Nullable
    private Entity at(int id) {
        if (id >= 0) for (Entity e : getPassengers()) if (e.getId() == id) return e;
        return null;
    }

    private void seated() {
        for (int i = 0; i < CREW; i++) if (at(crew[i]) == null) crew[i] = -1;
        CompoundTag tag = new CompoundTag();
        tag.putIntArray("s", crew.clone());
        entityData.set(SEATS, tag);
    }

    @Nullable
    @Override
    public LivingEntity getControllingPassenger() {
        for (Entity e : getPassengers()) if (e instanceof Player p && place(p) == PILOT) return p;
        return null;
    }

    @Nullable
    @Override
    public Player gunner() {
        return null;
    }

    /** Each gunner has their own: see {@link #wagonGun(Player)}. */
    @Nullable
    @Override
    public WagonGun wagonGun() {
        return null;
    }

    @Nullable
    @Override
    public WagonGun wagonGun(Player rider) {
        int i = place(rider);
        return i == LEFT || i == RIGHT ? sides[i - LEFT].gun : null;
    }

    /** Client, and for drawing: 0 the left one, 1 the right one. */
    public WagonGun gun(int side) {
        return sides[side].gun;
    }

    @Override
    protected boolean canAddPassenger(Entity passenger) {
        return passenger instanceof Player && getPassengers().size() < CREW;
    }

    @Override
    protected void addPassenger(Entity passenger) {
        super.addPassenger(passenger);
        if (level().isClientSide()) return;
        for (int i = 0; i < CREW; i++) if (at(crew[i]) == null) crew[i] = -1;
        for (int i = 0; i < CREW; i++) {
            if (crew[i] != -1) continue;
            crew[i] = passenger.getId();
            break;
        }
        rests = false;
        seated();
    }

    @Override
    protected void removePassenger(Entity passenger) {
        int was = level().isClientSide() ? -1 : place(passenger);
        super.removePassenger(passenger);
        if (!(level() instanceof ServerLevel level) || isRemoved()) return;
        if (was == PILOT) rack.drop();
        seated();
        if (getPassengers().isEmpty() && moored() == null) moor(post(level));
    }

    /** From the client of one who isn't at the wheel: to the next seat that is free. */
    void move(ServerPlayer rider) {
        int from = place(rider);
        if (from == PILOT || crew[from] != rider.getId()) return;
        for (int k = 1; k < CREW; k++) {
            int to = (from + k) % CREW;
            if (at(crew[to]) != null) continue;
            crew[from] = -1;
            crew[to] = rider.getId();
            seated();
            rider.displayClientMessage(greeting(rider), true);
            return;
        }
        rider.displayClientMessage(Txt.of("skyship.full", "Every other place is taken"), true);
    }

    @Override
    protected Component greeting(Player p) {
        if (broken()) return brokenLine();
        Component out = Component.keybind("key.sneak"), use = Component.keybind("key.use"), jump = Component.keybind("key.jump"), down = Component.keybind("key.sprint");
        return switch (place(p)) {
            case PILOT -> fuelSeconds() <= 0 ? noFuel() : Txt.of("skyship.keys_pilot", "%s: up. %s: down. %s: drop charges. %s: get off", jump, down, use, out);
            case GUEST -> Txt.of("skyship.keys_guest", "A Repair Kit works from here. %s: another place. %s: get off", jump, out);
            default -> Txt.of("skyship.keys_gun", "It shoots by itself. %s: shoot where you look. %s: another place. %s: get off", use, jump, out);
        };
    }

    @Override
    protected Component noFuel() {
        return Txt.of("skyship.no_fuel", "No fuel. Put drums of lava or ember cells in the hold").withStyle(ChatFormatting.YELLOW);
    }

    @Override
    protected Component brokenLine() {
        return Txt.of("skyship.torn", "The balloon is torn open. Mend it with a Repair Kit, or go down with it").withStyle(ChatFormatting.YELLOW);
    }

    @Override
    protected Vec3 getPassengerAttachmentPoint(Entity passenger, EntityDimensions dimensions, float partialTick) {
        double[] feet = FEET[place(passenger)];
        return hung(feet[0], feet[1], feet[2]).add(0, HIPS + lag, 0);
    }

    /** Whoever shoots looks where they look. */
    @Override
    protected boolean turnsAlong(Entity passenger) {
        int i = place(passenger);
        return i == PILOT || i == GUEST;
    }

    // ------------------------------------------------------------------ getting off

    /**
     * Asked every tick in which a rider crouches: may they get off? Where there is safe ground or water near, or at the post, yes. High up and over lava
     * only if they mean it, and crouch twice.
     * Server.
     */
    public boolean lets(Player rider) {
        if (!(level() instanceof ServerLevel level)) return true;
        int i = place(rider);
        long now = level.getGameTime();
        boolean fresh = now < asked[i] || now - asked[i] > 3;
        asked[i] = now;
        if (!fresh && now % 5 != 0) return false;
        // The last one to go ties it up first
        BlockPos post = moored() != null || getPassengers().size() > 1 ? moored() : post(level);
        if (footing(rider, post) != null) return true;
        if (!fresh) return false;
        if (now >= warned[i] && now - warned[i] < 60) return true;
        warned[i] = now;
        Component key = Component.keybind("key.sneak");
        rider.displayClientMessage((lavaBelow() ? Txt.of("skyship.lava", "There is lava below. %s once more to get off all the same", key)
                : Txt.of("skyship.high", "It is a long way down. %s once more to jump off", key)).withStyle(ChatFormatting.YELLOW), true);
        return false;
    }

    private boolean lavaBelow() {
        BlockPos.MutableBlockPos p = blockPosition().above().mutable();
        for (int down = 0; down < 40 && Chunks.there(level(), p); down++, p.move(0, -1, 0)) {
            if (level().getFluidState(p).is(FluidTags.LAVA)) return true;
            if (!level().getBlockState(p).isAir()) return false;
        }
        return false;
    }

    /** The nearest safe place beside the boat, not far below it; or round the top of a post. */
    @Nullable
    private Vec3 footing(LivingEntity who, @Nullable BlockPos post) {
        Vec3 best = null;
        double near = 1e9;
        for (int i = post == null ? 0 : -9; i < 8; i++) {
            Vec3 at = i < 0 ? Vec3.atBottomCenterOf(post.offset((i + 9) % 3 - 1, 1, (i + 9) / 3 - 1)) : position().add(turned(new Vec3(i % 2 == 0 ? -2.2 : 2.2, 1, i / 2 * 2 - 3)));
            Vec3 on = Aboard.stand(level(), who, BlockPos.containing(at), 6);
            double d = on == null ? 1e9 : on.distanceToSqr(who.position());
            if (d >= near) continue;
            near = d;
            best = on;
        }
        return best;
    }

    @Override
    public Vec3 getDismountLocationForPassenger(LivingEntity passenger) {
        Vec3 on = footing(passenger, moored());
        return on != null ? on : position().add(turned(new Vec3(passenger.getX() % 1 < 0.5 ? -2.3 : 2.3, 0.5, 0)));
    }

    // ------------------------------------------------------------------ the post

    /** The top of the nearest fence, wall, chain or rod that a rope reaches, if the ship is slow enough and hangs in the air. */
    @Nullable
    private BlockPos post(ServerLevel level) {
        if (broken() || going.lengthSqr() > SLOW * SLOW || grounded()) return null;
        BlockPos best = null, here = blockPosition();
        double near = 1e9;
        BlockPos.MutableBlockPos up = new BlockPos.MutableBlockPos();
        for (BlockPos p : BlockPos.betweenClosed(here.offset(-ROPE, -ROPE_DOWN, -ROPE), here.offset(ROPE, 2, ROPE))) {
            if (!Chunks.there(level, p) || !holds(level.getBlockState(p)) || holds(level.getBlockState(up.setWithOffset(p, 0, 1, 0)))) continue;
            double d = p.distToCenterSqr(position());
            if (d >= near) continue;
            near = d;
            best = p.immutable();
        }
        return best;
    }

    private static boolean holds(BlockState s) {
        return s.is(BlockTags.FENCES) || s.is(BlockTags.WALLS) || s.is(Blocks.CHAIN) || s.is(Blocks.LIGHTNING_ROD) || s.is(Blocks.IRON_BARS);
    }

    private void moor(@Nullable BlockPos post) {
        if (post == null && moored() == null) return;
        entityData.set(MOORED, Optional.ofNullable(post));
        rests = false;
        Sounds.SHIP_MOOR.from(this, 1, post == null ? 1.15f : 1);
    }

    // ------------------------------------------------------------------ flying

    /** For {@link Hull}: what the game says is in the way. */
    private final Hull.Room room = (x0, y0, z0, x1, y1, z1) -> level().noCollision(this, new AABB(x0, y0, z0, x1, y1, z1));
    private final Hull hull = new Hull();

    @Override
    protected boolean fits() {
        return Hull.fits(room, getX(), getY(), getZ(), getYRot());
    }

    /** Its keel is on something, or in water. */
    public boolean grounded() {
        return !Hull.free(room, getX(), getY(), getZ(), getYRot(), getX(), getY() - 0.1, getZ(), getYRot()) || swims(0);
    }

    /** A boat is a boat. Its heart has nothing against lava either. */
    private boolean swims(double up) {
        AABB b = getBoundingBox();
        return level().containsAnyLiquid(new AABB(b.minX + 0.3, b.minY + up, b.minZ + 0.3, b.maxX - 0.3, b.minY + up + 0.3, b.maxZ - 0.3));
    }

    @Override
    protected void drive() {
        lift = 0;
        wish();
        drive.turned = 0;
        boolean manned = isVehicle();
        if (rests && !manned && tickCount % 20 != 0) return;
        boolean fire = manned ? running() : !broken();
        // Left alone: down, gently, or where it is on its rope
        double up = manned ? lift : moored() != null ? 0 : -Flight.SETTLES / Flight.DIVE;
        if (up > 0 && getY() > Lands.top(level()) + 48) up = 0;
        flight.tick(getYRot(), throttle, turn, up, fire);
        // The rope holds it
        if (!manned && moored() != null) flight.bumped(0.9);

        double rise = flight.moveY;
        if (rise <= 0 && swims(0.3)) rise = flight.rise = 0.03;
        else if (rise < 0 && swims(0)) rise = flight.rise = 0;
        Vec3 ahead = new Vec3(flight.moveX, 0, flight.moveZ);
        if (ahead.lengthSqr() > 1e-6 && !Chunks.there(level(), BlockPos.containing(position().add(ahead.normalize().scale(8))))) {
            // The land there isn't here yet
            flight.moveX = flight.moveZ = 0;
            flight.bumped(0.9);
        }
        hull.go(flight, room, getX(), getY(), getZ(), getYRot(), rise);
        if (hull.bumped) Sounds.VEHICLE_BUMP.from(this);
        drive.turned = hull.turned;
        setYRot(getYRot() + (float) hull.turned);
        setPos(getX() + hull.dx, getY() + hull.dy, getZ() + hull.dz);
        setDeltaMovement(hull.dx, hull.dy, hull.dz);
        rests = !manned && hull.dx == 0 && hull.dy == 0 && hull.dz == 0 && hull.turned == 0;
    }

    /** It has found its way already: nothing of the game's own may push it or hold it up. */
    @Override
    public void move(MoverType type, Vec3 way) {
        setPos(getX() + way.x, getY() + way.y, getZ() + way.z);
    }

    @Override
    protected float settles(float lag) {
        // It breathes, as long as it hangs in the air
        if (!level().isClientSide()) return 0;
        float deep = rests || onLand ? 0 : 0.07f;
        return Mth.lerp(0.1f, lag, deep * Mth.sin((tickCount + getId() * 13) * 0.055f));
    }

    private boolean onLand;

    @Override
    public void tick() {
        boolean mine = isControlledByLocalInstance();
        super.tick();
        Vec3 now = position();
        float yaw = getYRot();
        if (seen == null || seen.distanceToSqr(now) > 64) {
            seen = now;
            seenYaw = yaw;
        }
        Vec3 way = now.subtract(seen);
        float by = Mth.wrapDegrees(yaw - seenYaw);
        seen = now;
        seenYaw = yaw;
        // What comes over the line comes in fits and starts
        going = going.lerp(way, mine ? 1 : 0.3);
        if (!mine) flight.follow(going.x, going.y, going.z, yaw, by);
        double a = yaw * Mth.DEG_TO_RAD;
        lean.tick(-Math.sin(a) * going.x + Math.cos(a) * going.z, going.y, by);
        if (tickCount % 5 == 0 && !rests) onLand = grounded();
        if (level() instanceof ServerLevel level) work(level);
        else show();
    }

    // ------------------------------------------------------------------ the server's share

    private void work(ServerLevel level) {
        if (getControllingPassenger() instanceof ServerPlayer pilot) owner = pilot.getUUID();
        coldFor = running() ? 0 : coldFor + 1;
        BlockPos post = moored();
        // The pilot casts off by setting out
        if (post != null && (broken() || isVehicle() && going.lengthSqr() > 0.05 * 0.05 || tickCount % 20 == 0 && lost(level, post))) moor(null);
        if (tickCount % 10 == 0) count();
        for (Side s : sides) {
            ServerPlayer g = at(crew[LEFT + s.side]) instanceof ServerPlayer p && GunItem.of(p.getMainHandItem()) == null ? p : null;
            if (broken()) continue;
            if (tickCount % 10 == s.side && s.gun.shots() < Crossbow.CLIP) feed(s.gun);
            if (!isVehicle() && !s.gun.able()) continue;
            if (g != null) s.gun.hand(g, g.getYRot(), g.getXRot(), false);
            s.gun.serve(level);
            if (!s.stale) continue;
            s.stale = false;
            CompoundTag tag = new CompoundTag();
            s.gun.writeShown(tag);
            entityData.set(s.side == 0 ? GUN_L : GUN_R, tag);
        }
        ServerPlayer pilot = getControllingPassenger() instanceof ServerPlayer p ? p : null;
        if (pilot == null || broken()) rack.drop();
        for (int n = rack.tick(DROP_EVERY, 1); n > 0 && pilot != null; n--) release(level, pilot);
        if (broken()) return;
        // The balloon is no part of its box: a player beside the boat could touch nothing else
        AABB bag = AABB.ofSize(position().add(hung(0, BAG_Y, 0)), BAG_L * 2, BAG_H * 2 + 1, BAG_L * 2);
        for (SkarnShot s : level.getEntitiesOfClass(SkarnShot.class, bag, e -> !e.isRemoved() && inBag(e.position()))) s.strike(this);
    }

    private boolean lost(ServerLevel level, BlockPos post) {
        return post.distToCenterSqr(position()) > (ROPE_DOWN + 4) * (ROPE_DOWN + 4) || Chunks.there(level, post) && !holds(level.getBlockState(post));
    }

    private boolean inBag(Vec3 at) {
        Vec3 d = at.subtract(position().add(hung(0, BAG_Y, 0))).yRot((getYRot() - 180) * Mth.DEG_TO_RAD);
        double x = d.x / BAG_W, y = d.y / BAG_H, z = d.z / BAG_L;
        return x * x + y * y + z * z < 1;
    }

    /** One clip at a time out of the hold, so that what the guns haven't used yet can still be taken out. */
    private void feed(WagonGun gun) {
        for (int i = 0; i < trunk.getContainerSize(); i++) {
            ItemStack s = trunk.getItem(i);
            if (!WagonGun.takes(s) || !gun.insert(s.copyWithCount(1), false).isEmpty()) continue;
            trunk.removeItem(i, 1);
            return;
        }
    }

    /** What is in the hold for the guns and the rack. */
    private void count() {
        int bolts = 0, charges = 0, next = -1;
        for (int i = 0; i < trunk.getContainerSize(); i++) {
            ItemStack s = trunk.getItem(i);
            if (s.isEmpty()) continue;
            if (WagonGun.takes(s)) bolts += s.getCount() * Crossbow.CLIP;
            int k = drop(s);
            if (k < 0) continue;
            charges += s.getCount();
            if (next < 0) next = k;
        }
        entityData.set(SHOTS, bolts);
        entityData.set(LICKS, charges);
        entityData.set(LOADED, (byte) Math.max(0, next));
    }

    /** Which of {@link #DROPS} an item is, or -1. */
    private static int drop(ItemStack stack) {
        if (stack.isEmpty()) return -1;
        String id = ModItems.id(stack);
        for (int k = 0; k < DROPS.length; k++) if (id.equals("clamorworks:" + DROPS[k].item)) return k;
        return -1;
    }

    /** From the pilot's client: the use key is down or not. */
    void drop(ServerPlayer by, boolean on) {
        if (place(by) != PILOT) return;
        if (on) rack.press();
        else rack.release();
    }

    /** Where the rack lets go, from its place. */
    public Vec3 rackAt() {
        return position().add(hung(0, -0.4, 0));
    }

    private void release(ServerLevel level, ServerPlayer pilot) {
        for (int i = 0; i < trunk.getContainerSize(); i++) {
            int k = drop(trunk.getItem(i));
            if (k < 0) continue;
            Shell.Kind kind = DROPS[k];
            Vec3 from = rackAt();
            // The big one reaches whoever stands near
            if (!Targets.clear(level, from.add(0, 0.5, 0), from.add(0, kind == Shell.Kind.EMBER ? -11 : -2, 0))) {
                rack.dry(20);
                pilot.displayClientMessage(Txt.of("skyship.low", "Too low to drop that"), true);
                return;
            }
            trunk.removeItem(i, 1);
            Shell s = new Shell(level, pilot, kind, kind.damage * HEAVIER * GearDamage.guns(level, pilot));
            s.setPos(from);
            s.setDeltaMovement(going.x, Math.min(0, going.y) - 0.1, going.z);
            level.addFreshEntity(s);
            Sounds.SHIP_DROP.at(level, from.x, from.y, from.z);
            if (kind == Shell.Kind.EMBER) rack.dry(40);
            count();
            return;
        }
        rack.dry(30);
        Sounds.GUN_EMPTY.from(this);
        pilot.displayClientMessage(Txt.of("skyship.no_charges", "Nothing to drop. The hold needs blast charges or ember shells").withStyle(ChatFormatting.YELLOW), true);
    }

    @Override
    protected boolean pulls(@Nullable ServerPlayer driver) {
        return driver != null && (driver.zza != 0 || driver.xxa != 0 || going.y > 0.02);
    }

    /** To hang still in the air takes fire too. */
    @Override
    protected double idles() {
        return moored() != null || onLand ? 0 : 0.35;
    }

    @Override
    protected int heat(ItemStack stack) {
        if (stack.isEmpty()) return 0;
        return stack.is(Items.LAVA_BUCKET) ? DRUM : switch (ModItems.id(stack)) {
            case "clamorworks:drum_lava" -> DRUM;
            case "clamorworks:ember_cell" -> CELL;
            case "clamorworks:bright_cell" -> CELL * 2;
            default -> 0;
        };
    }

    @Override
    protected ItemStack ashes(ItemStack stack) {
        return stack.is(Items.LAVA_BUCKET) ? new ItemStack(Items.BUCKET) : ModItems.stack(ModItems.id(stack).equals("clamorworks:drum_lava") ? "clamorworks:drum" : "clamorworks:spent_cell", 1);
    }

    /** Also how high: nobody climbs without a fire, except for what it still rises by itself. */
    @Override
    protected boolean honest(double seconds, Vec3 way) {
        boolean level = super.honest(seconds, way), high = heights.passes(seconds, Math.abs(way.y), Flight.DIVE * 20);
        return climbs.passes(seconds, Math.max(0, way.y), coldFor < 100 ? Flight.CLIMB * 20 : 0.1) && high && level;
    }

    // ------------------------------------------------------------------ what it stands

    @Override
    public boolean wreck(ServerLevel level, float damage, @Nullable Entity by) {
        if (!intact()) return false;
        wear(damage);
        Sounds.VEHICLE_HIT.from(this);
        return broken();
    }

    @Override
    public boolean intact() {
        return !isRemoved() && !broken();
    }

    @Override
    public double pace() {
        return going.length();
    }

    @Override
    public int crew() {
        return getId();
    }

    @Override
    public boolean causeFallDamage(float distance, float multiplier, net.minecraft.world.damagesource.DamageSource source) {
        return false;
    }

    @Override
    protected void unload() {
        for (Side s : sides) for (ItemStack clip : s.gun.empty()) if (!clip.isEmpty()) Containers.dropItemStack(level(), getX(), getY(), getZ(), clip);
    }

    /** With the balloon. */
    @Override
    public AABB getBoundingBoxForCulling() {
        return new AABB(getX() - 7, getY() - 1.5, getZ() - 7, getX() + 7, getY() + 10, getZ() + 7);
    }

    @Override
    protected void addAdditionalSaveData(CompoundTag tag) {
        super.addAdditionalSaveData(tag);
        for (Side s : sides) {
            CompoundTag gun = new CompoundTag();
            s.gun.save(gun, registryAccess());
            tag.put(s.side == 0 ? "gun_l" : "gun_r", gun);
        }
        if (moored() != null) Spot.put(tag, "moored", moored());
        if (owner != null) tag.putUUID("owner", owner);
    }

    @Override
    protected void readAdditionalSaveData(CompoundTag tag) {
        super.readAdditionalSaveData(tag);
        for (Side s : sides) s.gun.load(tag.getCompound(s.side == 0 ? "gun_l" : "gun_r"), registryAccess());
        // Folded up and put down somewhere else it finds no post there, and lets go
        entityData.set(MOORED, tag.contains("moored") ? Optional.of(Spot.get(tag, "moored")) : Optional.empty());
        owner = tag.hasUUID("owner") ? tag.getUUID("owner") : null;
    }

    // ------------------------------------------------------------------ one of its two guns

    private final class Side implements WagonGun.Mount {
        final int side;
        final WagonGun gun = new WagonGun(this);
        boolean stale = true;
        private int volleys;

        Side(int side) {
            this.side = side;
        }

        @Override
        public Vec3 pivot() {
            return position().add(hung(side == 0 ? -GUN_X : GUN_X, GUN_Y, 0)).add(0, lag, 0);
        }

        @Override
        public Vec3 speed() {
            return going;
        }

        @Override
        public float heading() {
            return 180 - getYRot();
        }

        /** Outwards. */
        @Override
        public float rests() {
            return side == 0 ? 60 : -60;
        }

        @Override
        public float down() {
            return -85;
        }

        @Override
        public float up() {
            return 60;
        }

        @Override
        public BlockPos home() {
            return blockPosition();
        }

        @Override
        public Component name() {
            return getDisplayName();
        }

        @Override
        public TechState research(ServerLevel level) {
            return Teams.research(level.getServer(), owner);
        }

        /** Here these are its own: each gun only has one side. */
        @Override
        public void ownCars(List<AABB> out) {
            double a = getYRot() * Mth.DEG_TO_RAD;
            for (double[] b : Hull.BODY) {
                // Not the box that is square to the world: the gun's own pivot may be in that
                if (b == Hull.BODY[0]) continue;
                double x = getX() + Math.sin(a) * b[0], z = getZ() - Math.cos(a) * b[0];
                out.add(new AABB(x - b[1], getY() + b[2], z - b[1], x + b[1], getY() + b[3], z + b[1]));
            }
        }

        @Override
        public void changed() {
            stale = true;
        }

        @Override
        public void stale() {
            stale = true;
        }

        @Override
        public void fired(int distanceTimes4) {
            entityData.set(side == 0 ? VOLLEY_L : VOLLEY_R, ++volleys << 8 | Mth.clamp(distanceTimes4, 0, 255));
        }
    }

    // ------------------------------------------------------------------ the client's share

    /** All of it is in {@link #show}. */
    @Override
    protected void look() {}

    private void show() {
        for (Side s : sides) s.gun.show();
        boolean fire = running();
        double fast = Math.min(1, going.horizontalDistance() / Flight.TOP), rise = Mth.clamp(going.y / Flight.CLIMB, -1, 1);
        float turning = Mth.clamp((float) (flight.turned / Flight.TURN), -1, 1);
        bankO = bank;
        noseO = nose;
        bank = (float) lean.bank;
        nose = (float) lean.nose;
        propO = prop;
        prop += (float) ((fire ? 5 : 0) + 55 * fast);
        rudderO = rudder;
        rudder += (turning * 30 - rudder) * 0.15f;
        flameO = flame;
        // Full on while it rises, a lick now and then while it hangs there
        float want = !fire ? 0 : rise > 0.1 ? (float) (0.6 + 0.4 * rise) : rise < -0.1 ? 0.12f : 0.3f + 0.1f * Mth.sin(tickCount * 0.21f);
        flame += (want - flame) * 0.2f;

        Hum.entity(this, Sounds.SHIP_BURNER, 0.9f + 0.2f * flame, flame);
        if (fast > 0.03) Hum.entity(this, Sounds.SHIP_PROPS, (float) (0.7 + 0.5 * fast), (float) Math.min(1, 0.2 + fast));
        double wind = Math.min(1, going.length() / Flight.TOP);
        if (wind > 0.08) for (Entity e : getPassengers()) if (e instanceof Player p && p.isLocalPlayer()) Hum.entity(this, Sounds.SHIP_WIND, (float) (0.75 + 0.5 * wind), (float) wind);
        float strain = Math.abs(bank - bankO) + Math.abs(nose - noseO);
        if (!onLand && random.nextInt(strain > 0.25f ? 30 : 240) == 0) Sounds.SHIP_CREAK.from(this, 0.6f + 0.4f * random.nextFloat(), 0.85f + 0.3f * random.nextFloat());

        if (fire && random.nextFloat() < flame * 0.5f) {
            Vec3 at = position().add(hung(0, 3.6, 0));
            level().addParticle(ParticleTypes.LAVA, at.x, at.y, at.z, 0, 0, 0);
        }
        if (fire && random.nextInt(12) == 0) {
            Vec3 at = position().add(hung(0, 4.5, 0));
            level().addParticle(ParticleTypes.SMOKE, at.x, at.y, at.z, 0, 0.03, 0);
        }
        if (health() < 0.5f && random.nextFloat() < (broken() ? 0.9f : 0.5f - health())) {
            Vec3 at = position().add(hung(random.nextGaussian(), broken() ? BAG_Y : 1, random.nextGaussian() * 2));
            level().addParticle(broken() ? ParticleTypes.CAMPFIRE_COSY_SMOKE : ParticleTypes.LARGE_SMOKE, at.x, at.y, at.z, 0, 0.05, 0);
        }
        // A wake in the water, and dust where it comes down
        if (onLand && going.horizontalDistance() > 0.05 && random.nextInt(3) == 0) {
            Vec3 at = position().add(hung(random.nextBoolean() ? -1.3 : 1.3, 0.1, random.nextDouble() * 6 - 3));
            level().addParticle(swims(0) ? ParticleTypes.SPLASH : ParticleTypes.POOF, at.x, at.y, at.z, 0, 0.02, 0);
        }
    }

    /** Degrees it leans to the right. */
    public float bank(float partial) {
        return Mth.lerp(partial, bankO, bank);
    }

    /** Degrees its nose is up. */
    public float nose(float partial) {
        return Mth.lerp(partial, noseO, nose);
    }

    public float prop(float partial) {
        return Mth.lerp(partial, propO, prop);
    }

    /** Degrees, to the right above 0. */
    public float rudder(float partial) {
        return Mth.lerp(partial, rudderO, rudder);
    }

    /** 0..1. */
    public float flame(float partial) {
        return Mth.lerp(partial, flameO, flame);
    }
}

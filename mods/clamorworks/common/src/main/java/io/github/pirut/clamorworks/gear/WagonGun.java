package io.github.pirut.clamorworks.gear;

// For the rail agent: this is the whole gun of a Gun Wagon. The car needs: a WagonGun in its box (server) and one in its entity (client), a Mount for each, and the entity to implement WagonGun.Seat.

import io.github.pirut.clamorworks.choir.Deafened;
import io.github.pirut.clamorworks.core.TechTree;
import io.github.pirut.clamorworks.core.gear.Gun;
import io.github.pirut.clamorworks.core.gear.Trigger;
import io.github.pirut.clamorworks.machine.TechState;
import io.github.pirut.clamorworks.machine.Txt;
import io.github.pirut.clamorworks.skarn.Clip;
import io.github.pirut.clamorworks.skarn.Din;
import io.github.pirut.clamorworks.skarn.SkarnEntity;
import io.github.pirut.clamorworks.team.Teams;
import io.github.pirut.clamorworks.world.ItemPort;
import io.github.pirut.clamorworks.world.Sounds;
import io.github.pirut.clamorworks.world.Works;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;
import java.util.function.IntFunction;
import java.util.function.Predicate;
import javax.annotation.Nullable;
import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

/**
 * The gun of a Gun Wagon: the crossbow turret's five bores and clips on a base that moves up to three blocks a tick. It shoots by itself, or where
 * the player points who sits at it.
 *
 * <p>Server: call {@link #serve} every tick; {@link #hand} before it, every tick while a player sits there; {@link #save} and {@link #load} it; send
 * {@link #writeShown} to clients when {@link Mount#stale} is called. Client: {@link #readShown}, {@link #show} every tick, {@link #recoil} when
 * {@link Mount#fired} says so; the tracers and the stars at the mouth are drawn from here, the car's renderer only turns the head and plays {@code fire}. Angles are those of the models, in the world: yaw 0 looks north and grows towards west, pitch grows upwards (the same as
 * {@link LongGunCore}).
 */
public final class WagonGun implements ItemPort {
    /** What it stands on. */
    public interface Mount {
        /** What the barrel turns on, now. */
        Vec3 pivot();

        /** How far that moves in a tick, in blocks: zero while the train stands. */
        Vec3 speed();

        /** The place the noise comes from, and alerts point to. */
        BlockPos home();

        /** For alerts. */
        Component name();

        /** Something that has to be saved is different. */
        void changed();

        /** What the clients show is different: send {@link #writeShown}. */
        void stale();

        /** A volley leaves: have every client near it call {@link #recoil} with this number. */
        void fired(int distanceTimes4);

        /** Where the car looks, as a model's yaw (180 - getYRot()): the gun turns along with it, and rests that way. */
        default float heading() {
            return 0;
        }

        /** Where it looks when there is nobody about: so far to the left of {@link #heading}. */
        default float rests() {
            return 0;
        }

        /** How far it can look down and up, in degrees. */
        default float down() {
            return -35;
        }

        default float up() {
            return 75;
        }

        /** Whose research counts: that of the team the train belongs to. */
        default TechState research(ServerLevel level) {
            return Teams.research(level, home());
        }

        /** The boxes of the other cars of its own train within about 30 blocks: it never shoots through those. Not its own car's. */
        default void ownCars(List<AABB> out) {}
    }

    /** What the car's entity implements, so that the use key of whoever rides it fires, and the strip on their screen knows the gun. */
    public interface Seat {
        /** Server: the gun that shoots. Client: the one that is shown. Null while there is none. */
        @Nullable
        WagonGun wagonGun();

        /** The same for one of several riders, where not everybody has one, or the same one. */
        @Nullable
        default WagonGun wagonGun(Player rider) {
            return wagonGun();
        }
    }

    private static final int SLOTS = 6, PER_SLOT = 20, FULL = (SLOTS * PER_SLOT + 1) * Crossbow.CLIP;
    /** Degrees it turns in a tick, on top of what the target slips by; and how near the barrel has to point. */
    private static final float TURN = 18, ON_TARGET = 5;
    /** From what it turns on to the mouths of its bores, in blocks. */
    private static final double BARREL = 1.2;
    /** From here on it counts as moving, in blocks a tick. */
    private static final double MOVES = 0.3;

    /** Set by the client: an entity by its number, and what to show when a bolt leaves. */
    public static IntFunction<Entity> find = id -> null;
    public static Consumer<WagonGun> spark = g -> {};

    private final Mount mount;
    private final Crossbow bow = new Crossbow(SLOTS, PER_SLOT);
    private final Crossbow.Aim aim = new Aim();
    private float yaw, pitch, yawO, pitchO;
    private float heading;
    private boolean headed;
    private int age;

    // Server
    @Nullable
    private SkarnEntity creature;
    private int lookIn;
    private final List<AABB> own = new ArrayList<>();
    private double bonus = 1;
    private int told;
    /** Who sits at it, for how many more ticks that counts, and for how many they count as shooting: then it doesn't choose for itself. */
    @Nullable
    private ServerPlayer gunner;
    private int seated, byHand;
    private boolean pulls;
    /** Where the gunner points: they know that better than we do, on a train that is somewhere else by the time we hear of it. */
    @Nullable
    private Vec3 point;
    private int pointAge;

    // Client
    /** The entity it points at, or (by hand) the player it points with; -1 for nobody. */
    private int shownAt = -1;
    private boolean shownHand;
    private Clip shownClip = Clip.STONE;
    private int shownShots, fired = -1000;
    private float firedAt = 8;
    @Nullable
    private Vec3 last;

    public WagonGun(Mount mount) {
        this.mount = mount;
    }

    // ------------------------------------------------------------------ the server

    public void serve(ServerLevel level) {
        Vec3 at = mount.pivot(), speed = mount.speed();
        boolean moves = speed.lengthSqr() > MOVES * MOVES;
        begin();
        if (age % 20 == 1) bonus = 1 + Math.max(0, mount.research(level).bonus(TechTree.TURRET_DAMAGE));
        if (seated > 0 && --seated == 0 || gunner != null && gunner.isRemoved()) {
            gunner = null;
            byHand = 0;
            pulls = false;
        }
        boolean hand = byHand > 0;
        if (hand && --byHand == 0) {
            pulls = false;
            mount.stale();
        }
        // After a Colossus has roared it finds nothing by itself for some seconds, like every turret
        boolean deaf = !hand && Deafened.here(level, at);
        if ((hand || deaf) && creature != null) creature(null);
        if (!hand && !deaf) {
            double range = bow.next().range;
            if (creature != null && (!creature.isAlive() || creature.distanceToSqr(at) > (range + 3) * (range + 3))) lookIn = 0;
            if (--lookIn <= 0) {
                // A quiet one looks less often, unless the land flies past
                lookIn = creature != null ? moves ? 3 : 6 : moves ? 4 : 14;
                choose(level);
            }
        }
        boolean on = false;
        if (hand) {
            on = turn(at, pointed(level, at), speed.scale(-1)) && pulls;
        } else if (creature != null) {
            on = turn(at, middle(creature), creature.position().subtract(creature.xo, creature.yo, creature.zo).subtract(speed));
            // What was free to see a moment ago may be behind a hill by now
            if (on && moves && bow.ready() && !Sights.sees(level, at, bow.next().range, creature, this::free)) {
                lookIn = 0;
                on = false;
            }
        } else {
            rest();
        }
        bow.tick(level, on, aim);
        if (!bow.able() && (age + mount.home().hashCode()) % 100 == 0 && Sights.marching(level) > 0) {
            Works.alert(level, mount.home(), Works.Alert.NO_AMMO, mount.name(), mount.research(level).team());
        }
        int now = bow.shots() * 4 + bow.next().ordinal();
        if (age % 10 == 0 && now != told) {
            told = now;
            mount.stale();
        }
    }

    private void choose(ServerLevel level) {
        own.clear();
        mount.ownCars(own);
        // By where it will be when the first bolts leave
        creature(bow.able() ? Sights.pick(level, mount.pivot(), bow.next().range, mount.speed().scale(3), creature, this::free) : null);
    }

    private void creature(@Nullable SkarnEntity e) {
        if (e == creature) return;
        creature = e;
        mount.stale();
    }

    /** Nothing of its own train is between it and a point. */
    private boolean free(Vec3 to) {
        Vec3 from = mount.pivot();
        for (AABB box : own) if (box.contains(to) || box.clip(from, to).isPresent()) return false;
        return true;
    }

    /**
     * Every tick while a player sits at it, before {@link #serve}. {@code yaw, pitch}: their look, as the game has it. {@code fire}: false will do, the use key of
     * a rider gets here by itself if the entity is a {@link Seat}. Without these calls it aims by itself again.
     */
    public void hand(ServerPlayer by, float yaw, float pitch, boolean fire) {
        gunner = by;
        seated = 3;
        if (fire) pull(true);
        if (point == null || ++pointAge > 10) point = by.getEyePosition().add(Vec3.directionFromRotation(pitch, yaw).scale(Gun.REPEATER.range));
    }

    /** From the gunner's client: the use key is down or not, and what it is pointed at. */
    void trigger(ServerPlayer by, CompoundTag tag) {
        if (by != gunner) return;
        boolean on = tag.getBoolean("on");
        if (on && tag.contains("x")) {
            Vec3 to = new Vec3(tag.getDouble("x"), tag.getDouble("y"), tag.getDouble("z"));
            double far = to.distanceToSqr(mount.pivot());
            // Also keeps out what is no number
            if (far < 90 * 90) {
                point = to;
                pointAge = 0;
            }
        }
        pull(on);
    }

    private void pull(boolean on) {
        if (on && byHand == 0) mount.stale();
        // Let go, it follows the gunner's eye a little longer before it looks for itself
        if (on || byHand > 0) byHand = Trigger.STALE;
        pulls = on;
    }

    private Vec3 pointed(ServerLevel level, Vec3 at) {
        return point == null ? at.add(direction()) : point;
    }

    /** What the five bores ask for. */
    private final class Aim implements Crossbow.Aim {
        @Nullable
        @Override
        public SkarnEntity creature() {
            double range = bow.next().range + 3;
            return byHand > 0 || creature == null || creature.distanceToSqr(mount.pivot()) > range * range ? null : creature;
        }

        @Override
        public boolean aims() {
            return byHand > 0;
        }

        @Override
        public boolean again(ServerLevel level) {
            choose(level);
            return creature != null && Math.abs(Mth.wrapDegrees(yawTo(middle(creature).subtract(mount.pivot())) - yaw)) < 40;
        }

        /** By hand: wherever the gunner points, at anything a gun may hit. Nests too. */
        @Override
        public void other(ServerLevel level, float damage) {
            if (gunner == null) return;
            Vec3 at = mount.pivot(), barrel = direction(), way = pointed(level, at).subtract(at).normalize();
            // The barrel leads a little; but it has to point that way
            if (way.dot(barrel) < 0.9) way = barrel;
            GunPlay.Result r = GunPlay.bolts(level, gunner, at.add(way.scale(0.6)), way, Gun.REPEATER, new Gun.Load("", 1, damage, 1, 1), 0.6, level.random.nextFloat(), 1);
            if (r.hits() > 0) GearNet.hit(gunner, r.hits(), r.kills());
        }

        @Override
        public float raised(ServerLevel level, double amount) {
            return (float) (amount * bonus);
        }

        @Override
        public int team(ServerLevel level) {
            return mount.research(level).team();
        }

        @Override
        public void volley(ServerLevel level, Clip clip) {
            Vec3 at = mount.pivot();
            double far = byHand > 0 ? point == null ? 24 : point.distanceTo(at) : creature == null ? 8 : creature.position().distanceTo(at);
            mount.fired((int) Math.max(4, Math.min(127, far * 4)));
            Sounds.TURRET_WAGON.at(level, at.x, at.y, at.z, 1, 1.1f * clip.pitch);
            Din.emit(level, mount.home(), 1);
        }

        @Override
        public void changed() {
            mount.changed();
        }
    }

    // ------------------------------------------------------------------ turning, the same on both sides

    private static Vec3 middle(Entity e) {
        return e.position().add(0, e.getBbHeight() * 0.55, 0);
    }

    private static float yawTo(Vec3 way) {
        return (float) Mth.atan2(-way.x, -way.z) * Mth.RAD_TO_DEG;
    }

    private static float pitchTo(Vec3 way) {
        return (float) Mth.atan2(way.y, Math.sqrt(way.x * way.x + way.z * way.z)) * Mth.RAD_TO_DEG;
    }

    /** A new tick: the car may have turned, and the gun on it with it. */
    private void begin() {
        age++;
        yawO = yaw;
        pitchO = pitch;
        float now = mount.heading();
        float by = Mth.wrapDegrees(now - heading);
        heading = now;
        if (!headed) {
            headed = true;
            yaw = yawO = now + mount.rests();
        } else {
            yaw += by;
        }
    }

    /**
     * Turns one tick's worth to where a point will be when the next bolt leaves.
     *
     * @param slips how far the point moves in a tick, as seen from here
     * @return whether the barrel points there
     */
    private boolean turn(Vec3 at, Vec3 to, Vec3 slips) {
        Vec3 now = to.subtract(at), next = now.add(slips);
        float wantYaw = yawTo(next), wantPitch = Mth.clamp(pitchTo(next), mount.down(), mount.up());
        // At three blocks a tick something beside the track goes by faster than a turret on the ground ever has to turn
        float by = TURN + 1.5f * Math.abs(Mth.wrapDegrees(wantYaw - yawTo(now)));
        yaw = Mth.approachDegrees(yaw, wantYaw, by);
        pitch = Mth.approach(pitch, wantPitch, by * 0.7f);
        return Math.abs(Mth.wrapDegrees(wantYaw - yaw)) < ON_TARGET && Math.abs(wantPitch - pitch) < ON_TARGET;
    }

    /** Nobody about: back to looking ahead. */
    private void rest() {
        yaw = Mth.approachDegrees(yaw, heading + mount.rests(), 3);
        pitch = Mth.approach(pitch, 0, 2);
    }

    /** Where the barrel points. */
    public Vec3 direction() {
        return Vec3.directionFromRotation(-pitch, 180 - yaw);
    }

    /** The mouths of its bores. */
    public Vec3 mouth() {
        return mount.pivot().add(direction().scale(BARREL));
    }

    // ------------------------------------------------------------------ for players and arms

    /** It has something to fire. */
    public boolean able() {
        return bow.able();
    }

    /** One line that says how it is doing. On both sides. */
    public Component status() {
        return Crossbow.status(clip(), shots());
    }

    /** What to tell a player who has just sat down at it: what the keys do. */
    public static Component greeting(Player player) {
        return Txt.of("vehicle.keys_walker", "It shoots by itself. %s: shoot where you look. %s: get out", Component.keybind("key.use"), Component.keybind("key.sneak"));
    }

    /** Bolts left, loaded and in clips. On both sides. */
    public long shots() {
        return shown ? shownShots : bow.shots();
    }

    /** What it fires next. On both sides. */
    public Clip clip() {
        return shown ? shownClip : bow.next();
    }

    /** 0..1: how full it is of clips. On both sides. */
    public float fill() {
        return Math.min(1, shots() / (float) FULL);
    }

    /** Whether this is a clip. */
    public static boolean takes(ItemStack stack) {
        return Clip.of(stack) != null;
    }

    /** Puts clips in and returns what didn't fit. */
    public ItemStack insert(ItemStack stack, boolean simulate) {
        ItemStack left = bow.insert(stack, simulate);
        if (!simulate && left != stack) mount.changed();
        return left;
    }

    /** All clips, when the car is taken apart. */
    public ItemStack[] empty() {
        return bow.empty();
    }

    @Override
    public ItemStack insert(ItemStack stack, int stepX, int stepZ, boolean simulate) {
        return insert(stack, simulate);
    }

    /** It keeps what it is given. */
    @Override
    public ItemStack extract(Predicate<ItemStack> want, int max, boolean simulate) {
        return ItemStack.EMPTY;
    }

    // ------------------------------------------------------------------ saving

    public void save(CompoundTag tag, HolderLookup.Provider registries) {
        bow.save(tag, registries);
    }

    public void load(CompoundTag tag, HolderLookup.Provider registries) {
        bow.load(tag, registries);
    }

    // ------------------------------------------------------------------ what clients know

    /** Only {@link #readShown} sets it: this is the one a client shows. */
    private boolean shown;

    public void writeShown(CompoundTag tag) {
        tag.putFloat("yaw", yaw);
        tag.putFloat("pitch", pitch);
        boolean hand = byHand > 0 && gunner != null;
        tag.putBoolean("hand", hand);
        tag.putInt("at", hand ? gunner.getId() : creature == null ? -1 : creature.getId());
        tag.putByte("clip", (byte) bow.next().ordinal());
        tag.putInt("shots", bow.shots());
    }

    public void readShown(CompoundTag tag) {
        // One that is already turning by itself goes on, unless it is far off
        if (!shown || Math.abs(Mth.wrapDegrees(tag.getFloat("yaw") - yaw)) > 60) {
            yaw = yawO = tag.getFloat("yaw");
            pitch = pitchO = tag.getFloat("pitch");
            heading = mount.heading();
            headed = true;
        }
        shown = true;
        shownHand = tag.getBoolean("hand");
        shownAt = tag.getInt("at");
        shownClip = Clip.values()[Math.floorMod(tag.getByte("clip"), Clip.values().length)];
        shownShots = tag.getInt("shots");
    }

    /** Client, every tick. */
    public void show() {
        begin();
        Vec3 at = mount.pivot(), speed = last == null || last.distanceToSqr(at) > 36 ? Vec3.ZERO : at.subtract(last);
        last = at;
        Entity e = shownAt < 0 ? null : find.apply(shownAt);
        if (e == null) rest();
        else if (shownHand) turn(at, e.getEyePosition().add(Vec3.directionFromRotation(e.getViewXRot(1), e.getViewYRot(1)).scale(32)), Vec3.ZERO);
        else turn(at, middle(e), e.position().subtract(e.xo, e.yo, e.zo).subtract(speed));
        // It doesn't stay as far off as it was when the first one left
        if (e != null && !shownHand) firedAt = Math.max(1, (float) middle(e).distanceTo(at));
        for (int s : Crossbow.SHOTS) if (age - fired == s) spark.accept(this);
    }

    /** Client: a volley leaves. */
    public void recoil(int distanceTimes4) {
        // The first bolt with the next tick
        fired = age + 1;
        firedAt = Math.max(1, distanceTimes4 / 4f);
    }

    public float yaw(float partial) {
        return Mth.rotLerp(partial, yawO, yaw);
    }

    public float pitch(float partial) {
        return Mth.lerp(partial, pitchO, pitch);
    }

    /** Seconds since the last volley began: the {@code fire} animation of bolt_turret. Below 0 in the tick before. */
    public float firedSeconds(float partial) {
        return (age - fired + partial) / 20;
    }

    /** How far away the target of the last volley was. */
    public float firedDistance() {
        return firedAt;
    }
}

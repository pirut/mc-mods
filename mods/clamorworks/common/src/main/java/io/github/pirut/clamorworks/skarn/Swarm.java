package io.github.pirut.clamorworks.skarn;

import io.github.pirut.clamorworks.core.Waking;
import io.github.pirut.clamorworks.core.swarm.Burrow;
import io.github.pirut.clamorworks.core.swarm.Cave;
import io.github.pirut.clamorworks.core.swarm.CaveField;
import io.github.pirut.clamorworks.core.swarm.Crowd;
import io.github.pirut.clamorworks.core.swarm.FlowField;
import io.github.pirut.clamorworks.core.swarm.Front;
import io.github.pirut.clamorworks.machine.BigBlock;
import io.github.pirut.clamorworks.rail.CarEntity;
import io.github.pirut.clamorworks.world.Chunks;
import io.github.pirut.clamorworks.world.Hurtable;
import io.github.pirut.clamorworks.world.Lands;
import io.github.pirut.clamorworks.world.Nether;
import io.github.pirut.clamorworks.world.Sounds;
import io.github.pirut.clamorworks.world.Step;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.BitSet;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import javax.annotation.Nullable;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.BlockParticleOption;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.Mth;
import net.minecraft.util.RandomSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.projectile.Projectile;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

/**
 * Every Skarn of one level that is up and about, moved in one go at the end of each tick.
 *
 * <p>An {@link Attack} has one {@link Route}: a flow field everybody in it follows, whatever their number. Each tick the crowd is solved
 * once, every body takes its step, and one in {@link #THINK} thinks: whom to fight, which machine to go for, what to do about a wall.
 * Those in parts of the level where nothing moves are kept as {@link Far} columns, a few numbers each, and walk on as such until they
 * reach land that is awake. Sleeping guards are only asked now and then whether someone is near.
 *
 * <p>In the Nether the land has a roof, floors above floors, cliffs and seas of lava. There the way comes from a {@link CaveField}, and they climb
 * and dig where it says so; everything else is the same.
 */
public final class Swarm {
    /** Ticks between two thoughts of the same body. */
    private static final int THINK = 5;
    /** The side of a flow field and of its cells, in blocks, and how many cells all fields together work out in a tick. */
    private static final int FIELD = 384, CELL = 2, FIELD_WORK = 450;
    /** Works in this range of a target belong to it; from this far they stop following the field and pick something to wreck. */
    private static final int WORKS = 56, PICK = 24;
    private static final SkarnKind[] KINDS = SkarnKind.values();
    /** New bodies in a tick. */
    private static final int BIRTHS = 12;
    /** From how far a marcher, and a guard, turns on a player. */
    private static final double SEES = 11, GUARDS = 20;
    /** Bites on one creature are put together and dealt this often: vanilla lets only one hit through in that time. */
    private static final int BITE_EVERY = 10;
    /** Ticks after which attackers that got nowhere give up. */
    private static final int PATIENCE = 6000;
    /** The same for fields of caves, which hold so many floors; and ticks between two readings of that land, if it has changed a lot and a little. */
    private static final int CAVE_WORK = 900, FLOORS = 120_000, SOON = 100, LATER = 1200;
    /** Blocks a tick up a cliff, for the quickest. */
    private static final float CLIMBS = 0.13f;
    /** From how far a marcher goes for a car of a train, and throws at one, and how high up; and how many hang on one at most (a ram counts twice) or gather round it. */
    private static final double CARS = 14, THROWS = 24, HIGH = 14;
    private static final int HANG = 4, ROUND = 16;
    /** One that hangs on a train saws at it every so many ticks, as hard as so much of a blow; and lets go of itself after about so many. */
    private static final int SAW = 16, TIRED = 400;
    /** Blocks round the place where a train was heard in which its line is taken apart. */
    private static final int LINE = 13;
    /** Chunks of each field that are looked at in a tick, for land that was loaded since. */
    private static final int GLANCES = 32;

    /** The shared way to one place. */
    private static final class Route {
        /** One of the two. */
        @Nullable
        final FlowField field;
        @Nullable
        final CaveField cave;
        /** Caves: what it leads to, the nearest of it; and whether the land has changed since it was read, much or only by those who dig their way. */
        private List<BlockPos> goals = List.of();
        private boolean stale, scratched;
        final int x, y, z;
        long used, read;
        /** Which chunks of the field were loaded when last looked at, row by row from ({@code cx}, {@code cz}), and which is next. */
        private final BitSet loaded = new BitSet();
        private final int cx, cz;
        private int next;

        Route(Land land, int x, int y, int z, boolean roofed) {
            field = roofed ? null : new FlowField(land, FIELD, CELL, FlowField.Rules.WALKER);
            cave = roofed ? new CaveField(land, FIELD, FLOORS) : null;
            this.x = x;
            this.y = y;
            this.z = z;
            cx = x - FIELD / 2 >> 4;
            cz = z - FIELD / 2 >> 4;
            for (int i = 0; i < ACROSS * ACROSS; i++) loaded.set(i, land.loaded(cx + i % ACROSS, cz + i / ACROSS, roofed, y));
        }

        /** Land that was asleep when the field was read is read again once it is there: after a restart that is all of it. */
        void glance(Land land) {
            for (int k = 0; k < GLANCES; k++) {
                int i = next, x = cx + i % ACROSS, z = cz + i / ACROSS;
                next = (next + 1) % (ACROSS * ACROSS);
                boolean now = land.loaded(x, z, cave != null, y);
                if (now && !loaded.get(i)) {
                    if (cave != null) stale = true;
                    else field.changed(x << 4, z << 4, (x << 4) + 15, (z << 4) + 15);
                }
                loaded.set(i, now);
            }
        }

        private static final int ACROSS = FIELD / 16 + 1;

        /** A block is gone. {@code grown}: a piece of the land itself, so the way will hardly be another one. */
        void changed(BlockPos pos, boolean grown) {
            if (cave == null) field.changed(pos.getX() - 1, pos.getZ() - 1, pos.getX() + 1, pos.getZ() + 1);
            else if (grown) scratched = true;
            else stale = true;
        }

        /** Caves: from now on it leads to the nearest of these. */
        void aim(List<BlockPos> works) {
            if (cave == null || works.equals(goals)) return;
            goals = works;
            stale = true;
        }

        boolean busy(long now) {
            if (cave == null) return field.busy();
            if (!cave.busy() && (stale && now - read > SOON || scratched && now - read > LATER)) {
                read = now;
                stale = scratched = false;
                cave.clearTargets();
                // Some of many are enough: whoever gets there sees the rest
                int step = 1 + goals.size() / 200;
                for (int i = 0; i < goals.size(); i += step) cave.target(goals.get(i).getX(), goals.get(i).getY(), goals.get(i).getZ(), 0);
                if (goals.isEmpty()) cave.target(x, y, z, 0);
            }
            return cave.busy();
        }

        void work(int share) {
            if (cave == null) field.work(FIELD_WORK / share);
            else cave.work(CAVE_WORK / share);
        }
    }

    /** All who go for the same works together. */
    static final class Attack {
        BlockPos target;
        Route route;
        int alive, far;
        /** What stands there, as of the last look. */
        List<BlockPos> works = List.of();
        /** How many are after each of them: a count made every second, and added to in between. */
        final Map<BlockPos, Integer> claims = new HashMap<>();
        long looked = Long.MIN_VALUE / 2;
        /** Nothing is left here, and nothing loud is near: they lie down. */
        boolean over;
        /** When they last got anywhere: broke something, hurt somebody, or more of them came. */
        long stir;
        /** It came by itself: then it is said how it went. And how many blocks of the works it broke. */
        boolean told;
        int broke;
        Warnings.End end = Warnings.End.HELD;
        /** How many of it were killed. */
        int fell;
        /** A party after a train that ran past: it wants the line, and has had enough after so many blocks of it. 0: an attack like any other. */
        int enough;
        /** How many set out as columns and how many got there; and where those gave up that didn't, for {@link #account}. */
        int sent, reached;
        final List<String> strayed = new ArrayList<>();

        Attack(BlockPos target) {
            this.target = target.immutable();
        }
    }

    /** A column nobody sees: where it is and who is in it. */
    static final class Far {
        final Attack attack;
        double x, y, z;
        final int[] left = new int[4];
        final int grade;
        /** Ticks until it sets off. */
        int wait;
        /** How often it found the works asleep. */
        int waited;
        /** Ticks of tremors left before it comes out of the ground; -1: not begun. */
        int tremor = -1;
        /** How many it was when it began to come out. */
        int whole;

        Far(Attack attack, double x, double y, double z, int grade) {
            this.attack = attack;
            this.x = x;
            this.y = y;
            this.z = z;
            this.grade = grade;
        }

        int size() {
            return left[0] + left[1] + left[2] + left[3];
        }
    }

    /** Something that can be wrecked and may be on the move: the cars of trains, and a Skyship that has landed or flies low. */
    static final class Craft {
        final Entity body;
        final Hurtable h;
        /** How many are after it, and how many hang on it. */
        private int round, hang;

        private Craft(Entity body, Hurtable h) {
            this.body = body;
            this.h = h;
        }
    }

    /** What there is of it in this land, as of the last second. */
    private final List<Craft> craft = new ArrayList<>();

    private static final SkarnEntity[] CLOSE = new SkarnEntity[64];

    private static final class Bite {
        float sum;
        SkarnEntity by;
    }

    /** What the last hundred ticks cost. Times in milliseconds a tick. */
    public record Stats(int awake, int asleep, int far, double average, double worst) {}

    private final ServerLevel level;
    private final SkarnWorld world;
    /** These are the Cinder Skarn, and the land they are in has a roof. */
    private final boolean cinder;
    final Land land;
    private final Crowd crowd = new Crowd(256);

    private SkarnEntity[] units = new SkarnEntity[256];
    private int count;
    /** How many of {@link #units}, from the front, the crowd knows from its last solve. */
    private int solved;
    private final List<SkarnEntity> sleepers = new ArrayList<>();
    /** They stand in the crowd like rocks and are part of no attack. */
    private final List<SkarnLoner> loners = new ArrayList<>();
    /** Those on the players' side, as of this tick. */
    private final List<SkarnEntity> tuned = new ArrayList<>();
    private int nextSleeper;
    private final List<Attack> attacks = new ArrayList<>();
    private final List<Route> routes = new ArrayList<>();
    private final List<Far> far = new ArrayList<>();
    private final Map<LivingEntity, Bite> bites = new IdentityHashMap<>();
    private final List<ServerPlayer> players = new ArrayList<>();
    private final float[] way = new float[5];
    private int births;

    /** Time the bodies' own ticks took, of all levels, since it was last asked for. */
    static long spent;
    private final long[] took = new long[100];
    private int tookAt;

    Swarm(ServerLevel level, SkarnWorld world) {
        this.level = level;
        this.world = world;
        this.cinder = world.cinder();
        this.land = new Land(level);
    }

    // ------------------------------------------------------------------ asking

    /** The Cinder Skarn: land with a roof, where a height has to come with every place. */
    boolean cinder() {
        return cinder;
    }

    /** Marching or fighting right now, in the whole level, seen or not. Guards of nests don't count. */
    public int marching() {
        // Counted, not added up as they come and go: a slip in that would keep attacks from being sent for good
        int n = 0;
        for (int i = 0; i < count; i++) if (units[i].attack != null) n++;
        for (Far f : far) if (!f.attack.over) n += f.size();
        return n;
    }

    /** Those of them that stand there as bodies. */
    int bodies() {
        int n = 0;
        for (int i = 0; i < count; i++) if (units[i].attack != null) n++;
        return n;
    }

    /** The last attack that is over. */
    @Nullable
    private Attack ended;

    /** For tests: how the attack on a place goes, or how it went if it is over, with where those are who haven't got there. Null if there was none. */
    @Nullable
    public String account(BlockPos at) {
        Attack a = ended != null && ended.target.closerThan(at, 48) ? ended : null;
        for (Attack b : attacks) if (b.target.closerThan(at, 48)) a = b;
        if (a == null) return null;
        List<String> where = new ArrayList<>();
        for (Far f : far) if (f.attack == a) where.add(f.size() + "_under_way_at:" + Mth.floor(f.x) + "," + Mth.floor(f.y) + "," + Mth.floor(f.z));
        int late = 0;
        for (int i = 0; i < count; i++) {
            if (units[i].attack != a || units[i].there) continue;
            late++;
            if (where.size() < 16) where.add(where(units[i]));
        }
        return "sent=" + a.sent + " reached=" + a.reached + " fell=" + a.fell + " broke=" + a.broke + " on_foot=" + late + " strayed=" + a.strayed.size() + " over=" + a.over
                + " where=" + String.join(";", where) + " strayed_at=" + String.join(";", a.strayed.subList(0, Math.min(16, a.strayed.size())));
    }

    /** Kind, place and what holds it up: what the way through the caves says there, for how many thoughts it has been blocked, and how often it has tried in vain. */
    private String where(SkarnEntity e) {
        String way = "";
        if (e.attack != null && e.attack.route.cave != null) {
            int lead = e.attack.route.cave.way(e.getX(), e.getY(), e.getZ(), new float[5]);
            way = lead < 0 ? ":lost" : new String[] {":walks", ":digs_ahead", ":digs_up", ":digs_down", ":climbs"}[Math.min(lead, 4)];
        }
        return e.kind().name().charAt(0) + ":" + e.blockPosition().getX() + "," + e.blockPosition().getY() + "," + e.blockPosition().getZ() + way + ":" + e.blocked + "/" + e.idle;
    }

    /** Tells of the columns out where nobody sees them, for the listening post: each one's middle and how many are in it. */
    public void forEachFar(FarSink out) {
        for (Far f : far) if (f.wait <= 0 && f.size() > 0) out.column(f.x, f.z, f.size());
    }

    public interface FarSink {
        void column(double x, double z, int size);
    }

    public Stats stats() {
        long sum = 0, worst = 0;
        for (long t : took) {
            sum += t;
            worst = Math.max(worst, t);
        }
        int away = 0;
        for (Far f : far) away += f.size();
        return new Stats(count, sleepers.size(), away, sum / 1e6 / took.length, worst / 1e6);
    }

    /**
     * Those awake in a circle, for turrets and blasts; cheap. Fills {@code out} from the front and returns how many; some may have died
     * since the crowd was last looked at. Tuned ones are left out. Where land lies over land, {@link SkarnWorld#near} knows all.
     */
    public int near(double x, double z, double radius, SkarnEntity[] out) {
        return near(x, z, radius, out, 0);
    }

    /** The same, behind the {@code found} that are in there already. */
    int near(double x, double z, double radius, SkarnEntity[] out, int found) {
        int[] at = scratch(out.length);
        int n = crowd.near(x, z, radius, at, out.length - found);
        for (int i = 0; i < n; i++) {
            // Players stand in the crowd too, after the Skarn; and since the last solve some have gone
            SkarnEntity e = at[i] < solved ? seen[at[i]] : null;
            if (e != null && e.isAlive() && !e.tuned()) out[found++] = e;
        }
        return found;
    }

    private int[] scratch = new int[64];
    /** {@link #units} as it was when the crowd was solved. */
    private SkarnEntity[] seen = new SkarnEntity[256];

    private int[] scratch(int n) {
        if (scratch.length < n) scratch = new int[n];
        return scratch;
    }

    // ------------------------------------------------------------------ coming and going

    /** Takes a body on; called from its first tick, or earlier. */
    void enlist(SkarnEntity e) {
        if (e.listed || e.isNoAi()) return;
        e.listed = true;
        if (e instanceof SkarnLoner s) {
            loners.add(s);
            return;
        }
        e.markX = e.getX();
        e.markZ = e.getZ();
        if (e.isAsleep() && e.nest != null) {
            sleepers.add(e);
            return;
        }
        if (e.isAsleep()) e.setAsleep(false);
        add(e);
    }

    private void add(SkarnEntity e) {
        if (count == units.length) units = Arrays.copyOf(units, count * 2);
        e.index = count;
        units[count++] = e;
    }

    private void drop(int i) {
        SkarnEntity last = units[--count];
        units[i] = last;
        last.index = i;
        units[count] = null;
    }

    /** One that is gone: dead, sent away, or its chunk was unloaded, in which case it walks on as a number. */
    private void gone(SkarnEntity e) {
        Attack a = e.attack;
        if (a != null) {
            a.alive--;
            if (e.isDeadOrDying() && !a.over) a.fell++;
            if (e.getRemovalReason() == Entity.RemovalReason.UNLOADED_TO_CHUNK && !a.over) retreat(e, a);
        }
        if (e.nest != null) e.nest.lost(e);
        e.attack = null;
        e.nest = null;
        e.listed = false;
    }

    private void retreat(SkarnEntity e, Attack a) {
        Far into = null;
        for (Far f : far) {
            if (f.attack == a && f.grade == e.grade() && f.tremor < 0 && f.wait <= 0 && Math.abs(f.x - e.getX()) < 24 && Math.abs(f.z - e.getZ()) < 24) into = f;
        }
        if (into == null) far.add(into = new Far(a, e.getX(), e.getY(), e.getZ(), e.grade()));
        into.left[e.kind().ordinal()]++;
        a.far++;
    }

    /** Whether an attack on a place, or on something near it, is under way. */
    boolean attacked(BlockPos target) {
        for (Attack a : attacks) if (!a.over && a.target.closerThan(target, 40)) return true;
        return false;
    }

    /** The attack on a place, a new one if there is none near it yet. */
    Attack attackOn(BlockPos target) {
        for (Attack a : attacks) if (!a.over && a.target.closerThan(target, 40)) return a;
        Attack a = new Attack(target);
        a.route = route(target);
        attacks.add(a);
        return a;
    }

    private Route route(BlockPos target) {
        long now = level.getGameTime();
        for (Route r : routes) {
            if (Math.abs(r.x - target.getX()) > 24 || Math.abs(r.z - target.getZ()) > 24 || cinder && Math.abs(r.y - target.getY()) > 24) continue;
            // Walls may have gone up since
            if (r.cave != null) {
                r.scratched = true;
            } else if (now - r.read > 1200) {
                r.read = now;
                r.field.reread();
            }
            r.used = now;
            return r;
        }
        Route r = new Route(land, target.getX(), target.getY(), target.getZ(), cinder);
        if (r.cave != null) {
            r.cave.center(r.x, r.y, r.z);
            r.cave.target(r.x, r.y, r.z, 0);
        } else {
            r.field.center(r.x, r.z);
            r.field.target(r.x, r.z, 0);
        }
        r.used = r.read = now;
        routes.add(r);
        return r;
    }

    /** Sends one body along. */
    void join(SkarnEntity e, BlockPos target) {
        join(e, attackOn(target));
    }

    void join(SkarnEntity e, Attack a) {
        enlist(e);
        if (e instanceof SkarnLoner || e.tuned()) return;
        if (e.attack == a) return;
        if (e.attack != null) e.attack.alive--;
        if (e.nest != null) {
            e.nest.lost(e);
            e.nest = null;
        }
        wake(e, null);
        e.attack = a;
        e.there = false;
        e.prey = null;
        e.crumbleIn = -1;
        a.alive++;
        a.stir = level.getGameTime();
        line(e, a, e.getX(), e.getZ(), a.alive);
    }

    /** Gives one its place in the front of a column of {@code size} that comes from (x, z). */
    void line(SkarnEntity e, Attack a, double x, double z, int size) {
        double dx = x - a.target.getX() - 0.5, dz = z - a.target.getZ() - 0.5, d = Math.hypot(dx, dz);
        e.homeX = (float) (d < 1 ? 1 : dx / d);
        e.homeZ = (float) (d < 1 ? 0 : dz / d);
        e.lane = (float) (Front.place(e.getId()) * Front.half(size));
    }

    /** A column of an attack, out where nobody sees it. */
    void send(BlockPos target, double x, double y, double z, Waking.Wave wave, int wait) {
        if (wave.size() == 0) return;
        Attack a = attackOn(target);
        Far f = new Far(a, x, y, z, wave.grade());
        f.left[SkarnKind.CHIPPER.ordinal()] = wave.chippers();
        f.left[SkarnKind.RAM.ordinal()] = wave.rams();
        f.left[SkarnKind.LOBBER.ordinal()] = wave.lobbers();
        f.left[SkarnKind.MONOLITH.ordinal()] = wave.monoliths();
        f.wait = wait;
        a.far += f.size();
        a.sent += f.size();
        far.add(f);
    }

    /** All of them lie down: the great bell. */
    void hush() {
        for (int i = 0; i < count; i++) if (units[i].attack != null && !units[i].hasCustomName() && (units[i].crumbleIn < 0 || units[i].crumbleIn > 60)) units[i].crumbleIn = 1 + level.random.nextInt(60);
        for (Attack a : attacks) {
            a.over = true;
            a.far = 0;
        }
        far.clear();
    }

    /** What is under way, to be saved: only where the columns are and who is in them. */
    List<Far> snapshot() {
        List<Far> out = new ArrayList<>();
        for (Far f : far) {
            Far c = new Far(f.attack, f.x, f.y, f.z, f.grade);
            c.wait = f.wait;
            System.arraycopy(f.left, 0, c.left, 0, 4);
            out.add(c);
        }
        for (int i = 0; i < count; i++) {
            SkarnEntity e = units[i];
            if (e.attack == null || e.attack.over || !e.isAlive()) continue;
            Far into = null;
            for (Far f : out) if (f.attack == e.attack && f.grade == e.grade() && f.wait <= 0 && Math.abs(f.x - e.getX()) < 16 && Math.abs(f.z - e.getZ()) < 16) into = f;
            if (into == null) out.add(into = new Far(e.attack, e.getX(), e.getY(), e.getZ(), e.grade()));
            into.left[e.kind().ordinal()]++;
        }
        return out;
    }

    // ------------------------------------------------------------------ every tick

    void tick() {
        long began = System.nanoTime(), now = level.getGameTime();
        land.fresh();
        births = -1;
        players.clear();
        for (ServerPlayer p : level.players()) if (p.isAlive() && !p.isSpectator() && !p.isCreative()) players.add(p);

        for (int i = 0; i < count; i++) {
            SkarnEntity e = units[i];
            if (!e.isRemoved() && !e.isDeadOrDying()) continue;
            gone(e);
            drop(i--);
        }
        for (Iterator<SkarnLoner> i = loners.iterator(); i.hasNext(); ) {
            SkarnLoner s = i.next();
            if (!s.isRemoved() && !s.isDeadOrDying()) continue;
            i.remove();
            gone(s);
        }
        if (now % 20 == 3) crafts();
        int all = count + loners.size();
        tuned.clear();
        if (all > 0) {
            crowd.clear();
            if (seen.length < Math.max(all, units.length)) seen = new SkarnEntity[Math.max(all, units.length)];
            for (int i = 0; i < count; i++) {
                SkarnEntity e = seen[i] = units[i];
                crowd.add(e.getX(), e.getY(), e.getZ(), e.kind().width * 0.46f, e.kind().weight());
                if (e.tuned()) tuned.add(e);
            }
            for (int i = 0; i < loners.size(); i++) {
                SkarnLoner s = loners.get(i);
                seen[count + i] = s;
                crowd.add(s.getX(), s.getY(), s.getZ(), s.kind().width * 0.5f, 0);
            }
            if (solved > all) Arrays.fill(seen, all, solved, null);
            solved = all;
            for (ServerPlayer p : players) crowd.add(p.getX(), p.getY(), p.getZ(), 0.35f, 0);
            crowd.solve();
            // Bodies may leave or join while this runs: those wait for the next tick
            int n = count;
            for (int i = 0; i < n && i < count; i++) {
                SkarnEntity e = units[i];
                if (e != seen[i] || e.isRemoved() || e.isDeadOrDying()) continue;
                if ((now + e.getId()) % THINK == 0) {
                    think(e, i, now);
                    if (e.isRemoved()) continue;
                }
                e.strikeStep(level);
                move(e, i, now);
            }
            for (int i = 0; i < loners.size(); i++) loners.get(i).stand(level, this, now);
        } else if (solved > 0) {
            Arrays.fill(seen, 0, solved, null);
            solved = 0;
            crowd.clear();
            crowd.solve();
        }
        watch(now);
        if (now % BITE_EVERY == 0 && !bites.isEmpty()) deal();
        columns(now);
        fields(now);

        took[tookAt] = System.nanoTime() - began + spent;
        spent = 0;
        tookAt = (tookAt + 1) % took.length;
    }

    /** Once a second, while anybody is about or may be called: what runs on rails here. */
    private void crafts() {
        craft.clear();
        if (players.isEmpty() && level.players().isEmpty() && count == 0) return;
        for (Entity e : level.getAllEntities()) {
            if (e instanceof Hurtable h && h.intact() && Nether.at(level, e.blockPosition()) == cinder) craft.add(new Craft(e, h));
        }
        if (craft.isEmpty()) return;
        for (int i = 0; i < count; i++) {
            SkarnEntity e = units[i];
            if (e.held == null && e.craft == null) continue;
            for (Craft c : craft) {
                if (c.body == e.held) c.hang += e.kind() == SkarnKind.CHIPPER ? 1 : 2;
                else if (c.body == e.craft) c.round++;
            }
        }
    }

    List<Craft> crafted() {
        return craft;
    }

    /** Those whose body touches a box. */
    List<Entity> craftIn(AABB box) {
        List<Entity> out = new ArrayList<>();
        for (Craft c : craft) if (!c.body.isRemoved() && c.body.getBoundingBox().intersects(box)) out.add(c.body);
        return out;
    }

    /** The flow fields get on with their work, and those nobody needs any more go. */
    private void fields(long now) {
        for (Iterator<Attack> i = attacks.iterator(); i.hasNext(); ) {
            Attack a = i.next();
            a.route.used = now;
            if (a.alive <= 0 && a.far <= 0) {
                i.remove();
                ended = a;
                if (!a.over && a.fell >= 8) Step.WAVE.near(level, a.target);
                if (a.told && (a.fell > 0 || a.broke > 0)) Warnings.over(level, a.target, a.fell, a.broke, a.end);
            }
            else if (!a.over && a.alive > 0) look(a, now);
        }
        if (now % 20 == 0) {
            for (Attack a : attacks) a.claims.clear();
            for (int i = 0; i < count; i++) {
                SkarnEntity e = units[i];
                if (e.attack != null && e.prey != null) e.attack.claims.merge(e.prey, 1, Integer::sum);
            }
        }
        int busy = 0;
        for (Iterator<Route> i = routes.iterator(); i.hasNext(); ) {
            Route r = i.next();
            if (now - r.used > 2400) {
                i.remove();
                continue;
            }
            r.glance(land);
            if (r.busy(now)) busy++;
        }
        if (busy == 0) return;
        for (Route r : routes) if (r.busy(now)) r.work(busy);
    }

    /** What is there to wreck: every block entity of ours round the target. Every few seconds. */
    private void look(Attack a, long now) {
        if (now - a.looked < (a.works.isEmpty() ? 40 : 100)) return;
        a.looked = now;
        if (now - a.stir > PATIENCE) {
            // Out of reach, or too hard for them: they give up
            a.over = true;
            a.end = Warnings.End.GAVE_UP;
            for (int i = 0; i < count; i++) if (units[i].attack == a && units[i].crumbleIn < 0) units[i].crumbleIn = 40 + level.random.nextInt(600);
            return;
        }
        if (!BlockWounds.allowed(level)) {
            // They may not break anything here. Then it is the people they want
            a.works = List.of();
            ServerPlayer best = null;
            for (ServerPlayer p : players) if (flat(p, a.target) < 128 && (best == null || flat(p, a.target) < flat(best, a.target))) best = p;
            if (best != null) head(a, best.blockPosition());
            else if (arrived(a)) a.over = true;
            return;
        }
        List<BlockPos> found = new ArrayList<>();
        int cx = a.target.getX() >> 4, cz = a.target.getZ() >> 4, r = WORKS / 16;
        for (int x = cx - r; x <= cx + r; x++) {
            for (int z = cz - r; z <= cz + r; z++) {
                for (BlockEntity be : Chunks.things(level, x, z, a.target.getY(), Chunks.ALL)) {
                    if (Solid.of(be.getBlockState()).works) found.add(be.getBlockPos());
                }
            }
        }
        if (a.enough > 0) {
            if (a.broke >= a.enough) {
                a.over = true;
                return;
            }
            for (int x = -LINE; x <= LINE; x++) {
                for (int z = -LINE; z <= LINE; z++) {
                    for (int y = -4; y <= 5; y++) {
                        BlockState s = land.state(a.target.getX() + x, a.target.getY() + y, a.target.getZ() + z);
                        if (s != null && !s.isAir() && Solid.of(s).line) found.add(a.target.offset(x, y, z));
                    }
                }
            }
        }
        a.works = found;
        a.route.aim(found);
        if (!found.isEmpty() || !arrived(a)) return;
        if (a.enough > 0) {
            a.over = true;
            return;
        }
        // Done here. On to the next noise, or that was it
        BlockPos next = world.loudest(a.target, 160);
        if (next != null && !next.closerThan(a.target, 24)) {
            a.looked = now - 40;
            head(a, next);
        } else {
            a.over = true;
            if (a.broke > 0) a.end = Warnings.End.WON;
        }
    }

    /** All of an attack turn to another place. */
    private void head(Attack a, BlockPos to) {
        if (a.target.closerThan(to, 6)) return;
        a.target = to.immutable();
        a.route = route(to);
        for (int i = 0; i < count; i++) if (units[i].attack == a) line(units[i], a, units[i].getX(), units[i].getZ(), a.alive);
    }

    private boolean arrived(Attack a) {
        for (int i = 0; i < count; i++) {
            SkarnEntity e = units[i];
            if (e.attack == a && flat(e, a.target) < 8 && (!cinder || Math.abs(e.getY() - a.target.getY()) < 8)) return true;
        }
        return false;
    }

    // ------------------------------------------------------------------ thinking

    /** {@code i}: its number in the crowd. */
    private void think(SkarnEntity e, int i, long now) {
        e.wantX = e.wantZ = 0;
        e.pace = 1;
        if (e.attack != null && !e.there && flat(e, e.attack.target) < 12 && Math.abs(e.getY() - e.attack.target.getY()) < 10) {
            e.there = true;
            e.attack.reached++;
        }
        if (e.crumbleIn >= 0 && (e.crumbleIn -= THINK) <= 0) {
            if (e.attack != null && !e.there && e.attack.strayed.size() < 40) e.attack.strayed.add(where(e));
            e.crumble();
            return;
        }
        if (!level.isPositionEntityTicking(e.blockPosition()) || !Chunks.there(level, e.getOnPos())) {
            // At the edge of what is awake. Those of an attack go on as numbers, guards go back to bed
            if (e.attack != null && !e.attack.over) {
                retreat(e, e.attack);
                e.attack.alive--;
                e.attack = null;
                e.discard();
            } else if (e.nest != null) {
                e.discard();
            }
            return;
        }
        if (e.lies()) return;
        if (e.held != null) {
            hang(e);
            return;
        }
        if (e.mind != null) e.mind.think(e, level);
        if (e.foe != null && !worth(e, e.foe)) e.foe = null;
        if (e.foe == null && !e.tuned()) e.foe = seek(e, e.nest != null ? GUARDS : SEES);
        if (e.foe != null) {
            if (e.attack != null && !e.attack.over) e.crumbleIn = -1;
            hunt(e);
        }
        else if (e.attack != null && raid(e)) {
            // Those whose attack is over have this to do as well, as long as they get anywhere with it
            if (now - e.attack.stir < 600) e.crumbleIn = -1;
            else if (e.attack.over && e.crumbleIn < 0) e.crumbleIn = 200 + level.random.nextInt(400);
        }
        else if (e.attack != null) advance(e, e.attack);
        else if (e.nest != null) home(e);
        if (!e.striking() && (e.wantX != 0 || e.wantZ != 0) && i < count && units[i] == e) {
            // Round the heap, not into it
            way[0] = e.wantX;
            way[1] = e.wantZ;
            Front.spill(way, crowd.crush(i), crowd.pushX(i), crowd.pushZ(i), (e.getId() & 1) == 0);
            e.wantX = way[0];
            e.wantZ = way[1];
        }
        unstick(e, now);
    }

    private boolean worth(SkarnEntity e, LivingEntity foe) {
        if (!foe.isAlive() || foe.isRemoved() || foe.level() != level || !e.canAttack(foe)) return false;
        if (foe instanceof ServerPlayer p && (e.tuned() || p.isCreative() || p.isSpectator())) return false;
        if (foe instanceof SkarnEntity s && !e.against(s)) return false;
        // Guards don't leave their nest far behind, marchers don't forget what they came for
        return e.distanceToSqr(foe) < 28 * 28 && (e.nest == null || flat(e, e.nest.centre) < 70);
    }

    @Nullable
    private LivingEntity seek(SkarnEntity e, double range) {
        LivingEntity best = null;
        double bestD = range * range;
        for (ServerPlayer p : players) {
            double d = e.distanceToSqr(p);
            if (d >= bestD) continue;
            bestD = d;
            best = p;
        }
        for (SkarnEntity s : tuned) {
            double d = e.distanceToSqr(s);
            if (d >= bestD || !s.isAlive()) continue;
            bestD = d;
            best = s;
        }
        return best;
    }

    /** Cars of trains near by: who can catch one goes for it, and who is right beside one that runs past bites into its side. True if it has found one. */
    private boolean raid(SkarnEntity e) {
        if (craft.isEmpty() || e.tuned() || !BlockWounds.allowed(level)) {
            e.craft = null;
            return false;
        }
        boolean throwsAt = e.kind() == SkarnKind.LOBBER;
        double range = throwsAt ? THROWS : CARS, best = range;
        Craft to = null;
        for (Craft c : craft) {
            if (c.body.isRemoved() || !c.h.intact()) continue;
            double dx = c.body.getX() - e.getX(), dz = c.body.getZ() - e.getZ(), rise = c.body.getY() - e.getY();
            if (Math.abs(dx) > range || Math.abs(dz) > range || rise < (throwsAt ? -THROWS : -6) || rise > (throwsAt ? HIGH : e.kind().height + 1.5)) continue;
            double d = Math.sqrt(dx * dx + dz * dz), pace = c.h.pace();
            if (pace >= Hurtable.CATCHABLE) {
                // A car has sides to hang on to, and they know how wide it is
                if (c.body instanceof CarEntity && d < 2.6 && Math.abs(rise) < 1.2 && pace < 1.1 && c.hang < HANG && !e.striking() && (e.kind() == SkarnKind.CHIPPER || e.kind() == SkarnKind.RAM && c.hang < HANG - 1)) {
                    c.hang += e.kind() == SkarnKind.CHIPPER ? 1 : 2;
                    e.craft = null;
                    e.hold(c.body, (level.random.nextDouble() - 0.5));
                    return true;
                }
                // Too fast to run after, but not for a stone
                if (!throwsAt || pace > 0.9) continue;
            }
            // Where enough of them are at work already, the next one is as good
            if (c.body != e.craft && c.round >= ROUND) d += 10;
            if (d >= best) continue;
            best = d;
            to = c;
        }
        if (to == null) {
            e.craft = null;
            return false;
        }
        if (to.body != e.craft) to.round++;
        e.craft = to.body;
        AABB box = to.body.getBoundingBox();
        double gap = SkarnEntity.gap(e.getBoundingBox(), box);
        if (e.readyToStrike() && e.inReach(gap, to.body.getY() - e.getY())) {
            e.strikeAt(to.body);
            return true;
        }
        if (gap <= e.closeTo()) return true;
        towards(e, to.body.getX() - e.getX(), to.body.getZ() - e.getZ());
        breach(e);
        return true;
    }

    /** On the side of a running train: it saws away at it until it is thrown off, scraped off, tired, or until the car is gone. */
    private void hang(SkarnEntity e) {
        e.hung += THINK;
        Entity car = e.held;
        if (car.isRemoved() || !(car instanceof Hurtable h) || !h.intact() || car.level() != level || e.hung > TIRED && level.random.nextInt(20) == 0) {
            e.letGo();
            return;
        }
        BlockState beside = land.state(Mth.floor(e.getX()), Mth.floor(e.getY() + 0.6), Mth.floor(e.getZ()));
        if (beside != null && Solid.of(beside).top > 0.6f) {
            // Whatever stands close to the line takes it off again
            e.letGo();
            e.hurt(level.damageSources().flyIntoWall(), (float) (6 + 40 * h.pace()));
            return;
        }
        if (e.hung / SAW != (e.hung - THINK) / SAW) {
            e.wreck(level, car, 0.6);
            e.chips(1);
        }
    }

    private void hunt(SkarnEntity e) {
        LivingEntity t = e.foe;
        double gap = SkarnEntity.gap(e.getBoundingBox(), t.getBoundingBox());
        if (e.readyToStrike() && e.inReach(gap, t.getY() - e.getY())) {
            e.beginStrike(null);
            return;
        }
        if (gap <= e.closeTo()) return;
        towards(e, t.getX() - e.getX(), t.getZ() - e.getZ());
        if (!e.readyToStrike()) return;
        double side = Math.hypot(t.getX() - e.getX(), t.getZ() - e.getZ());
        if (t.getY() - e.getY() > 2 && side < 2 + e.getBbWidth() && !e.tuned()) {
            // Up on a pillar, out of reach: then the pillar goes
            BlockPos foot = land.barrier(Mth.floor(t.getX()), Mth.floor(t.getZ()), e.getY(), e.kind().step, e.kind().height);
            if (foot != null) e.beginStrike(foot);
        } else {
            breach(e);
        }
    }

    private void advance(SkarnEntity e, Attack a) {
        double tx = a.target.getX() + 0.5 - e.getX(), tz = a.target.getZ() + 0.5 - e.getZ(), d2 = tx * tx + tz * tz;
        // Nothing left to break: the last of them still come, look round and lie down
        if (a.over && (d2 < 100 || e.idle > 4)) {
            if (e.crumbleIn < 0 || e.crumbleIn > 440) e.crumbleIn = 40 + level.random.nextInt(400);
            return;
        }
        // And those that never get there don't walk about for ever
        if (a.over && e.crumbleIn < 0) e.crumbleIn = 1200 + level.random.nextInt(600);
        if (gnaw(e)) return;
        if (cinder) {
            delve(e, a);
            return;
        }
        if (d2 < (PICK + 14) * (PICK + 14) && !a.works.isEmpty() || e.prey != null) {
            if (e.prey == null || !BlockWounds.isWorks(level, e.prey, level.getBlockState(e.prey))) e.prey = pick(e, a, Double.MAX_VALUE);
            if (e.prey != null) {
                wreck(e, e.prey);
                return;
            }
        }
        // Who gets nowhere in the queue for a gap tries the wall in front of it
        if (d2 > 9 && e.idle % 3 != 1 && a.route.field.way(e.getX(), e.getZ(), way)) {
            Front.abreast(way, -tx, -tz, e.homeX, e.homeZ, e.lane);
            e.wantX = way[0];
            e.wantZ = way[1];
        } else if (d2 > 9) {
            towards(e, tx, tz);
        } else if (e.getY() > a.target.getY() + 2.5 && e.readyToStrike() && BlockWounds.allowed(level)) {
            // It lies below: dig
            e.beginStrike(BlockPos.containing(e.getX(), e.getY() - 0.5, e.getZ()));
            return;
        }
        breach(e);
    }

    /** Rails and signals it comes across get a bite in passing, from one in a few. */
    private boolean gnaw(SkarnEntity e) {
        if (e.kind() != SkarnKind.CHIPPER && e.kind() != SkarnKind.RAM || !e.readyToStrike() || !BlockWounds.allowed(level)) return false;
        int y = Mth.floor(e.getY() + 0.1);
        for (int i = 0; i < 2; i++) {
            int x = Mth.floor(e.getX() + e.wantX * i), z = Mth.floor(e.getZ() + e.wantZ * i);
            BlockState s = land.state(x, y, z);
            if (s == null || s.isAir() || !Solid.of(s).line) continue;
            // Half of them stop for it, and then stay until it is through
            if (((e.getId() * 31 ^ x * 7 ^ z * 13) & 1) == 0) return false;
            e.beginStrike(new BlockPos(x, y, z));
            return true;
        }
        return false;
    }

    /** The same through caves. What is straight ahead may be behind rock or three floors up, so the field leads to the very door. */
    private void delve(SkarnEntity e, Attack a) {
        if (e.prey != null && (!BlockWounds.isWorks(level, e.prey, level.getBlockState(e.prey)) || e.distanceToSqr(Vec3.atCenterOf(e.prey)) > 14 * 14)) e.prey = null;
        if (e.prey == null && !a.works.isEmpty()) e.prey = pick(e, a, e.kind() == SkarnKind.LOBBER ? 14 : 7);
        if (e.prey != null) {
            wreck(e, e.prey);
            return;
        }
        BlockPos t = a.target;
        int lead = a.route.cave.way(e.getX(), e.getY(), e.getZ(), way);
        if (lead == CaveField.CLIMB && !e.ploughs()) {
            e.climb(way);
            return;
        }
        if (lead == CaveField.LOST || lead == CaveField.CLIMB) {
            // Straight for it, through whatever is there
            towards(e, t.getX() + 0.5 - e.getX(), t.getZ() + 0.5 - e.getZ());
            double up = t.getY() - e.getY();
            lead = up > 1.5 ? CaveField.UP : up < -1.5 ? CaveField.DOWN : CaveField.LEVEL;
            if (flat(e, t) < 1.5 && Math.abs(up) < 3) return;
        } else {
            if (lead == CaveField.WALK && e.blocked >= 6) e.careful = 6;
            if (lead == CaveField.WALK && e.careful > 0) {
                e.careful--;
                a.route.cave.careful(e.getX(), e.getY(), e.getZ(), way);
            }
            e.wantX = way[0];
            e.wantZ = way[1];
            // Who gets nowhere all the same breaks what is ahead
            if (lead == CaveField.WALK && e.blocked < 14) return;
            if (lead == CaveField.WALK) lead = CaveField.UP;
        }
        if (!BlockWounds.allowed(level)) return;
        if (e.ploughs()) {
            if (e.blocked >= 4) {
                e.plough(level);
                e.blocked = 0;
            }
            return;
        }
        // Dig from firm footing only
        if (e.fall != 0 || Math.abs(e.getY() - e.floorY) > 0.01 || !Burrow.next(land, e.getX(), e.getY(), e.getZ(), e.wantX, e.wantZ, lead, e.kind().width * 0.5, e.kind().height, BLOCK)) return;
        // Waiting for the tools, it stays where it is
        e.wantX = e.wantZ = 0;
        if (e.readyToStrike()) e.beginStrike(new BlockPos(BLOCK[0], BLOCK[1], BLOCK[2]));
    }

    private static final int[] BLOCK = new int[3];

    /** Something of the works near this one, at most so many blocks off, not always the nearest, and not where as many are as find room, so that they spread out. */
    @Nullable
    private BlockPos pick(SkarnEntity e, Attack a, double most) {
        BlockPos best = null;
        double bestScore = Double.MAX_VALUE;
        RandomSource random = level.random;
        double x = e.getX(), y = e.getY(), z = e.getZ();
        List<BlockPos> works = a.works;
        // Looking at a part of a large place is enough
        int n = works.size(), step = Math.max(1, n / 400), from = step == 1 ? 0 : random.nextInt(step);
        for (int i = from; i < n; i += step) {
            BlockPos p = works.get(i);
            double dx = p.getX() + 0.5 - x, dy = p.getY() - y, dz = p.getZ() + 0.5 - z;
            double far = Math.sqrt(dx * dx + 2 * dy * dy + dz * dz), score = far + random.nextFloat() * 5;
            if (far > most) continue;
            if (score >= bestScore) continue;
            BlockState s = level.getBlockState(p);
            if (!Solid.of(s).works) continue;
            // A turret shoots back
            if (s.getBlock() instanceof TurretBlock) score -= 5;
            score += Math.max(0, a.claims.getOrDefault(p, 0) - (s.getBlock() instanceof BigBlock big && big.footRadius() > 0 ? 14 : 6)) * 1.2;
            if (score >= bestScore) continue;
            bestScore = score;
            best = p;
        }
        if (best != null) a.claims.merge(best, 1, Integer::sum);
        return best;
    }

    private void wreck(SkarnEntity e, BlockPos prey) {
        double gap = SkarnEntity.gap(e.getBoundingBox(), box(prey));
        if (e.inReach(gap, prey.getY() - e.getY())) {
            if (e.readyToStrike()) e.beginStrike(prey);
            if (gap <= e.closeTo() + 0.3) return;
        }
        double dx = prey.getX() + 0.5 - e.getX(), dz = prey.getZ() + 0.5 - e.getZ();
        towards(e, dx, dz);
        if (dx * dx + dz * dz < 4 && e.readyToStrike() && Math.abs(prey.getY() - e.getY()) > 2) {
            // Right over or under it
            BlockPos at = prey.getY() < e.getY() ? BlockPos.containing(e.getX(), e.getY() - 0.5, e.getZ())
                    : land.barrier(prey.getX(), prey.getZ(), e.getY(), e.kind().step, e.kind().height);
            if (at != null) e.beginStrike(at);
            return;
        }
        breach(e);
    }

    /** All of the block at a position: a machine of many cells from its middle one. */
    AABB box(BlockPos pos) {
        return level.getBlockState(pos).getBlock() instanceof BigBlock big ? BigBlock.box(pos, big.footRadius(), big.footHeight()) : new AABB(pos);
    }

    private void home(SkarnEntity e) {
        double dx = e.postX - e.getX(), dz = e.postZ - e.getZ();
        if (dx * dx + dz * dz > 2.5 && e.idle < 8) {
            towards(e, dx, dz);
            e.pace = 0.6f;
            return;
        }
        // Back at its place, or as near as it gets
        e.idle = 0;
        drop(e.index);
        e.setAsleep(true);
        sleepers.add(e);
    }

    /** If something has been in its way for a moment, it goes at that. */
    private void breach(SkarnEntity e) {
        if (e.blocked < 4 || e.wantX == 0 && e.wantZ == 0 || e.tuned() || !BlockWounds.allowed(level)) return;
        if (e.ploughs()) {
            e.plough(level);
            e.blocked = 0;
            return;
        }
        if (!e.readyToStrike()) return;
        BlockPos wall = barrier(e, e.wantX, e.wantZ);
        if (wall != null) e.beginStrike(wall);
    }

    /** What stops this one from walking a way (a unit vector), or null. */
    @Nullable
    BlockPos barrier(SkarnEntity e, double x, double z) {
        SkarnKind k = e.kind();
        double r = k.width * 0.5;
        for (double ahead = r + 0.15; ahead < r + 1.2; ahead += 0.5) {
            BlockPos p = land.barrier(Mth.floor(e.getX() + x * ahead), Mth.floor(e.getZ() + z * ahead), e.getY(), k.step, k.height);
            if (p == null && k.width > 1) {
                p = land.barrier(Mth.floor(e.getX() + x * ahead - z * r * 0.8), Mth.floor(e.getZ() + z * ahead + x * r * 0.8), e.getY(), k.step, k.height);
                if (p == null) p = land.barrier(Mth.floor(e.getX() + x * ahead + z * r * 0.8), Mth.floor(e.getZ() + z * ahead - x * r * 0.8), e.getY(), k.step, k.height);
            }
            if (p != null) return p;
        }
        return null;
    }

    /** Every two seconds: one that wants to go somewhere and hasn't moved steps aside for a moment. */
    private void unstick(SkarnEntity e, long now) {
        if (e.sideFor > 0) {
            e.sideFor -= THINK;
            float x = e.wantX;
            e.wantX = (e.getId() & 1) == 0 ? -e.wantZ : e.wantZ;
            e.wantZ = (e.getId() & 1) == 0 ? x : -x;
            return;
        }
        if ((now + e.getId()) / THINK % 8 != 0) return;
        double dx = e.getX() - e.markX, dz = e.getZ() - e.markZ;
        e.markX = e.getX();
        e.markZ = e.getZ();
        boolean still = dx * dx + dz * dz < 0.6, wants = e.wantX != 0 || e.wantZ != 0;
        if (!still || !wants || e.striking()) {
            e.idle = 0;
        } else if (++e.idle % 3 == 2) {
            e.sideFor = 15;
        }
    }

    private static void towards(SkarnEntity e, double dx, double dz) {
        double d = Math.sqrt(dx * dx + dz * dz);
        if (d < 0.05) return;
        e.wantX = (float) (dx / d);
        e.wantZ = (float) (dz / d);
    }

    private static double flat(Entity e, BlockPos p) {
        return Math.hypot(p.getX() + 0.5 - e.getX(), p.getZ() + 0.5 - e.getZ());
    }

    // ------------------------------------------------------------------ moving

    private void move(SkarnEntity e, int i, long now) {
        SkarnKind k = e.kind();
        if (e.held != null) {
            e.setDeltaMovement(Vec3.ZERO);
            e.cling();
            return;
        }
        Vec3 hit = e.getDeltaMovement();
        if (hit != Vec3.ZERO) {
            // Blows and blasts arrive as vanilla motion
            e.kickX += (float) hit.x;
            e.kickZ += (float) hit.z;
            if (hit.y > 0.1) e.fall = (float) -Math.min(0.5, hit.y);
            e.setDeltaMovement(Vec3.ZERO);
        }
        float speed = e.striking() ? 0 : k.speed(e.grade()) * e.pace * e.drag(now) / (1 + 0.6f * Math.min(2, crowd.crush(i)));
        e.goX += (e.wantX * speed - e.goX) * 0.35f;
        e.goZ += (e.wantZ * speed - e.goZ) * 0.35f;
        boolean runs = e.runX != 0 || e.runZ != 0;
        double dx = (runs ? e.runX : e.goX) + crowd.pushX(i) + e.kickX, dz = (runs ? e.runZ : e.goZ) + crowd.pushZ(i) + e.kickZ;
        if (e.kickX != 0 || e.kickZ != 0) {
            e.kickX *= 0.6f;
            e.kickZ *= 0.6f;
            if (Math.abs(e.kickX) + Math.abs(e.kickZ) < 0.01f) e.kickX = e.kickZ = 0;
        }
        double x = e.getX(), y = e.getY(), z = e.getZ();
        if (e.climbing > 0) {
            scale(e, k, x, y, z);
            return;
        }
        boolean rests = dx * dx + dz * dz < 2e-5;
        // Standing on something: nothing to work out, but the floor may be dug away
        if (rests && e.fall == 0 && y == e.floorY && (now + e.getId()) % 10 != 0) return;
        if (rests) dx = dz = 0;

        double nx = x + dx, nz = z + dz, floor = floor(e, k, nx, nz, y, dx, dz, now);
        if (floor == Land.WALL) {
            double alongX = Math.abs(dx) > 1e-3 ? floor(e, k, nx, z, y, dx, 0, now) : Land.WALL;
            double alongZ = Math.abs(dz) > 1e-3 ? floor(e, k, x, nz, y, 0, dz, now) : Land.WALL;
            if (alongX != Land.WALL && (alongZ == Land.WALL || Math.abs(dx) >= Math.abs(dz))) {
                nz = z;
                floor = alongX;
            } else if (alongZ != Land.WALL) {
                nx = x;
                floor = alongZ;
            } else {
                nx = x;
                nz = z;
                floor = floor(e, k, x, z, y, 0, 0, now);
                // Too low over its head to step up: then it only comes down. Or shut in, by a block put on top of it
                if (floor == Land.WALL) floor = land.stand(Mth.floor(x), Mth.floor(z), y, 0, k.height);
                if (floor == Land.WALL) floor = y;
            }
            if (e.blocked < 20) e.blocked++;
        } else if (e.blocked > 0 && !rests) {
            e.blocked--;
        }
        double ny;
        if (e.fall < 0 || floor < y - 0.001) {
            e.fall = Math.min(1.5f, e.fall + 0.08f);
            ny = Math.max(floor, y - e.fall);
            if (ny <= floor) e.fall = 0;
        } else {
            e.fall = 0;
            // Up a step in two or three ticks
            ny = Math.min(floor, y + 0.45);
        }
        if (nx != x || ny != y || nz != z) {
            e.setPos(nx, ny, nz);
            e.setOnGround(e.fall == 0);
        }
        if (!e.striking() && (e.wantX != 0 || e.wantZ != 0)) e.face(e.wantX, e.wantZ, k == SkarnKind.CHIPPER ? 24 : 12);
    }

    /** Up a cliff: to where there is room to go straight up, hand over hand, and over the edge. Whatever hits it throws it off. */
    private void scale(SkarnEntity e, SkarnKind k, double x, double y, double z) {
        float[] c = e.climb;
        e.climbing--;
        if (Math.abs(e.kickX) + Math.abs(e.kickZ) > 0.15f || e.lies()) {
            e.climbing = 0;
            return;
        }
        e.fall = 0;
        e.blocked = 0;
        e.floorX = Integer.MIN_VALUE;
        float speed = k.speed(e.grade()), rise = CLIMBS * k.speed / SkarnKind.CHIPPER.speed;
        if (y < c[2]) {
            double nx = x + Mth.clamp(c[3] - x, -speed, speed), nz = z + Mth.clamp(c[4] - z, -speed, speed), ny = y;
            if (Math.abs(c[3] - nx) + Math.abs(c[4] - nz) < 0.3) {
                int bx = Mth.floor(nx), bz = Mth.floor(nz);
                boolean inside = land.at(bx, Mth.floor(y), bz) == Cave.ROCK;
                if (!inside && land.at(bx, Mth.floor(y + Math.min(k.height, 2) + rise), bz) == Cave.ROCK) e.climbing = 0;
                else ny = Math.min(c[2], y + rise);
            }
            e.setPos(nx, ny, nz);
        } else {
            double nx = x + c[0] * speed, nz = z + c[1] * speed;
            e.setPos(nx, y, nz);
            if (land.stand(Mth.floor(nx), Mth.floor(nz), y, 0.5f, k.height) >= c[2] - 0.1) e.climbing = 0;
        }
        e.face(c[0], c[1], 24);
    }

    /** The floor where a step would end, or WALL if the step can't be made: under its middle and under its leading edge. */
    private double floor(SkarnEntity e, SkarnKind k, double x, double z, double y, double dx, double dz, long now) {
        int bx = Mth.floor(x), bz = Mth.floor(z);
        double here;
        if (bx == e.floorX && bz == e.floorZ && y == e.floorY && now - e.floorAt < 10) {
            here = y;
        } else {
            here = land.stand(bx, bz, y, k.step, k.height);
            if (here == Land.WALL) return here;
            e.floorX = bx;
            e.floorZ = bz;
            e.floorY = here;
            e.floorAt = now;
        }
        double d = Math.sqrt(dx * dx + dz * dz);
        if (d < 1e-4) return here;
        double r = k.width * 0.5, ux = dx / d, uz = dz / d;
        here = edge(k, x + ux * r, z + uz * r, bx, bz, y, here);
        if (k.width > 1 && here != Land.WALL) {
            here = edge(k, x + (ux - uz * 0.8) * r, z + (uz + ux * 0.8) * r, bx, bz, y, here);
            if (here != Land.WALL) here = edge(k, x + (ux + uz * 0.8) * r, z + (uz - ux * 0.8) * r, bx, bz, y, here);
        }
        return here;
    }

    private double edge(SkarnKind k, double x, double z, int bx, int bz, double y, double here) {
        int ex = Mth.floor(x), ez = Mth.floor(z);
        if (ex == bx && ez == bz) return here;
        double there = land.stand(ex, ez, y, k.step, k.height);
        return there == Land.WALL ? there : there > here && there > y ? there : here;
    }

    // ------------------------------------------------------------------ hurting

    /** A chipper's bite. They add up; see {@link #BITE_EVERY}. */
    void bite(LivingEntity who, float damage, SkarnEntity by) {
        if (by.attack != null) by.attack.stir = level.getGameTime();
        Bite b = bites.computeIfAbsent(who, w -> new Bite());
        b.sum += damage;
        b.by = by;
    }

    private void deal() {
        for (Map.Entry<LivingEntity, Bite> e : bites.entrySet()) {
            LivingEntity who = e.getKey();
            Bite b = e.getValue();
            if (who.isAlive() && !who.isRemoved()) who.hurt(level.damageSources().mobAttack(b.by), b.sum);
        }
        bites.clear();
    }

    /** The land rests: nobody lifts a stone. */
    boolean hushed() {
        return world.asleep();
    }

    /** Those who can be fought: alive, and neither in creative nor watching. As of this tick. */
    List<ServerPlayer> players() {
        return players;
    }

    /** Whom a heavy blow in a box can hit: everybody of the other side, and the one it was meant for. */
    List<LivingEntity> victims(@Nullable SkarnEntity by, AABB box, @Nullable LivingEntity meant) {
        List<LivingEntity> out = new ArrayList<>();
        if (by != null && by.tuned()) {
            int n = near(box.getCenter().x, box.getCenter().z, Math.hypot(box.getXsize(), box.getZsize()) / 2 + 2, CLOSE);
            for (int i = 0; i < n; i++) {
                if (CLOSE[i].getBoundingBox().intersects(box)) out.add(CLOSE[i]);
                CLOSE[i] = null;
            }
        } else {
            for (ServerPlayer p : players) if (p.getBoundingBox().intersects(box)) out.add(p);
            for (SkarnEntity s : tuned) if (s.isAlive() && s.getBoundingBox().intersects(box)) out.add(s);
        }
        if (meant != null && !out.contains(meant) && meant.isAlive() && meant.getBoundingBox().intersects(box)) out.add(meant);
        return out;
    }

    /** A blow at a block. When it breaks, the ways through there are worked out again. */
    boolean dig(BlockPos pos, float damage, @Nullable Entity by) {
        BlockState was = level.getBlockState(pos);
        boolean works = damage > 0 && BlockWounds.isWorks(level, pos, was), grown = Solid.of(was).grown;
        if (!BlockWounds.hit(level, pos, damage, by)) return false;
        Entity who = by instanceof Projectile shot ? shot.getOwner() : by;
        if (who instanceof SkarnEntity s && s.attack != null) {
            s.attack.stir = level.getGameTime();
            if (works) s.attack.broke++;
        }
        for (Route r : routes) r.changed(pos, grown);
        return true;
    }

    /** One of them was hit. */
    void struck(SkarnEntity e, @Nullable LivingEntity by) {
        if (by instanceof SkarnEntity s && !e.against(s)) return;
        if (e.held != null && level.random.nextInt(4) == 0) e.letGo();
        if (e.nest != null) e.nest.alarm(this, e.getX(), e.getZ(), 14, by);
        if (by != null && (e.foe == null || e.foe.distanceToSqr(e) > by.distanceToSqr(e)) && worth(e, by)) e.foe = by;
        wake(e, by);
    }

    void wake(SkarnEntity e, @Nullable LivingEntity foe) {
        if (foe != null && e.foe == null && worth(e, foe)) e.foe = foe;
        if (!e.isAsleep()) return;
        e.setAsleep(false);
        if (e.listed && sleepers.remove(e)) add(e);
    }

    // ------------------------------------------------------------------ guards

    /** Each sleeper is looked at once a second. */
    private void watch(long now) {
        int n = sleepers.size();
        if (n == 0) return;
        for (int k = (n + 19) / 20; k > 0 && !sleepers.isEmpty(); k--) {
            if (nextSleeper >= sleepers.size()) nextSleeper = 0;
            SkarnEntity e = sleepers.get(nextSleeper);
            if (e.isRemoved() || e.isDeadOrDying()) {
                sleepers.remove(nextSleeper);
                gone(e);
                continue;
            }
            nextSleeper++;
            for (ServerPlayer p : players) {
                double near = p.isCrouching() ? 6 : 14;
                if (e.distanceToSqr(p) > near * near) continue;
                // It doesn't get up alone
                if (e.nest != null) e.nest.alarm(this, e.getX(), e.getZ(), 10, p);
                wake(e, p);
                break;
            }
            for (SkarnEntity s : tuned) {
                if (e.distanceToSqr(s) > 14 * 14) continue;
                if (e.nest != null) e.nest.alarm(this, e.getX(), e.getZ(), 10, s);
                wake(e, s);
                break;
            }
        }
    }

    // ------------------------------------------------------------------ columns

    private void columns(long now) {
        for (Iterator<Far> i = far.iterator(); i.hasNext(); ) {
            Far f = i.next();
            if (f.attack.over || f.size() == 0) {
                // Whoever isn't coming any more must not count as marching
                f.attack.far -= f.size();
                i.remove();
                continue;
            }
            if (f.tremor > 0) {
                shake(f);
                continue;
            }
            if (f.tremor == 0) {
                rise(f);
                continue;
            }
            if (now % 10 != 0) continue;
            if (f.wait > 0) {
                f.wait -= 10;
                continue;
            }
            if (Chunks.alive(level, f.x, cinder ? f.y : Lands.height(level, Lands.OPEN), f.z) && footing(f)) {
                // In sight of somebody it announces itself; out there it is simply on its way
                boolean seen = false;
                for (ServerPlayer p : level.players()) seen |= Math.hypot(p.getX() - f.x, p.getZ() - f.z) < 96;
                f.tremor = seen ? MUSTER : 0;
                continue;
            }
            double dx = f.attack.target.getX() - f.x, dz = f.attack.target.getZ() - f.z, d = Math.hypot(dx, dz);
            if (d < (cinder ? 10 : 24)) {
                // The works themselves are asleep: nobody is there, so nothing happens there
                f.wait = 200;
                if (++f.waited > 60) {
                    f.attack.far -= f.size();
                    i.remove();
                }
                continue;
            }
            f.x += dx / d * PACE * 10;
            f.z += dz / d * PACE * 10;
            f.y += (f.attack.target.getY() - f.y) * Math.min(1, PACE * 10 / d);
        }
    }

    /**
     * Whether a column may come up where it is. Under the open sky anywhere; in caves only where there is a floor from which a way leads to the
     * works, and then its height is set to that. Else it goes on through the rock, as what it is.
     */
    private boolean footing(Far f) {
        if (!cinder) return true;
        CaveField cave = f.attack.route.cave;
        // The first reading of the land takes a moment
        if (f.attack.route.busy(level.getGameTime()) && cave.size() == 0 || cave.busy() && cave.floor(f.x, f.z, f.y) == Integer.MIN_VALUE) return false;
        int best = Integer.MIN_VALUE;
        for (int i = 0; i < 9; i++) {
            int y = cave.floor(f.x + (i % 3 - 1) * 4, f.z + (i / 3 - 1) * 4, f.y);
            if (y != Integer.MIN_VALUE && (best == Integer.MIN_VALUE || Math.abs(y - f.y) < Math.abs(best - f.y))) best = y;
        }
        if (best == Integer.MIN_VALUE) return false;
        f.y = best;
        return true;
    }

    /** Ticks of tremors before a column comes up, and how fast it walks while nobody sees it. */
    static final int MUSTER = 200;
    static final double PACE = 0.2;

    /** The ground shakes loose, more and more of it. */
    private void shake(Far f) {
        f.tremor--;
        RandomSource random = level.random;
        float near = 1 - f.tremor / (float) MUSTER;
        if (f.tremor % 4 == 0) {
            for (int k = 0; k < 2 + near * 8; k++) {
                berth(f);
                int x = Mth.floor(berthX), z = Mth.floor(berthZ), y = surface(x, z, f);
                BlockState s = level.getBlockState(new BlockPos(x, y - 1, z));
                if (s.isAir()) continue;
                level.sendParticles(new BlockParticleOption(ParticleTypes.BLOCK, random.nextInt(3) == 0 ? SkarnEntity.rubble(f.grade) : s),
                        x + 0.5, y + 0.1, z + 0.5, 3 + (int) (near * 5), 0.4, 0.1, 0.4, 0.1 + near * 0.15);
            }
        }
        if (f.tremor % 40 == 0) {
            BlockPos at = new BlockPos(Mth.floor(f.x), surface(Mth.floor(f.x), Mth.floor(f.z), f), Mth.floor(f.z));
            if (f.tremor == 0) Sounds.SKARN_RISE.at(level, at);
            else Sounds.SKARN_QUAKE.at(level, at, 0.5f + 0.5f * near, 0.9f + 0.15f * near);
        }
    }

    private double berthX, berthZ;

    /** A place at random in the ground a column comes out of: three times as wide, seen from the works, as it is deep. */
    private void berth(Far f) {
        if (f.whole == 0) f.whole = f.size();
        RandomSource random = level.random;
        double dx = f.attack.target.getX() + 0.5 - f.x, dz = f.attack.target.getZ() + 0.5 - f.z, d = Math.max(1, Math.hypot(dx, dz));
        double a = random.nextDouble() * Mth.TWO_PI, r = Math.sqrt(random.nextDouble()) * (2.5 + Math.min(9, Math.sqrt(f.whole) * 0.6));
        double deep = Math.cos(a) * r, wide = Math.sin(a) * r * 3;
        berthX = f.x + (dx * deep - dz * wide) / d;
        berthZ = f.z + (dz * deep + dx * wide) / d;
    }

    /** The ground a column comes out of. */
    private int surface(int x, int z, Far f) {
        if (!cinder) return surface(x, z);
        int y = f.attack.route.cave.floor(x, z, f.y);
        return y == Integer.MIN_VALUE || Math.abs(y - f.y) > 14 ? Mth.floor(f.y) : y;
    }

    private int surface(int x, int z) {
        return Lands.surface(level, Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, x, z, Lands.height(level, cinder && Lands.stacked(level) ? Lands.BELOW : Lands.OPEN));
    }

    /** They come up, a few each tick. */
    private void rise(Far f) {
        if (births < 0) births = Mth.clamp(world.berths(), 0, BIRTHS);
        for (int kind = 3; kind >= 0; kind--) {
            while (f.left[kind] > 0) {
                if (births <= 0) return;
                births--;
                f.left[kind]--;
                f.attack.far--;
                SkarnEntity e = null;
                for (int tries = 0; tries < 6 && e == null; tries++) {
                    berth(f);
                    e = placeAt(KINDS[kind], f.grade, berthX, berthZ, cinder ? surface(Mth.floor(berthX), Mth.floor(berthZ), f) : Integer.MIN_VALUE, tries == 5);
                }
                if (e == null) continue;
                join(e, f.attack);
                line(e, f.attack, f.x, f.z, f.whole);
            }
        }
    }

    /**
     * Puts one on the ground in a ring round a point, and into the level. {@code near}: a height to look for a floor at, for places that
     * are not on the surface, and always in caves; Integer.MIN_VALUE for the surface.
     */
    @Nullable
    SkarnEntity place(SkarnKind kind, int grade, double x, double z, double from, double to, int near) {
        for (int tries = 0; tries < 6; tries++) {
            double a = level.random.nextDouble() * Mth.TWO_PI, r = from + Math.sqrt(level.random.nextDouble()) * (to - from);
            double px = x + Math.cos(a) * r, pz = z + Math.sin(a) * r;
            SkarnEntity e = placeAt(kind, grade, px, pz, near, tries == 5);
            if (e != null) return e;
        }
        return null;
    }

    @Nullable
    SkarnEntity placeAt(SkarnKind kind, int grade, double x, double z, int near, boolean anyhow) {
        int bx = Mth.floor(x), bz = Mth.floor(z);
        if (land.chunk(bx, bz) == null) return null;
        double y = cinder ? land.floor(bx, bz, near == Integer.MIN_VALUE ? surface(bx, bz) : near, 14, kind.height, true)
                : near == Integer.MIN_VALUE ? surface(bx, bz) : land.stand(bx, bz, near, 3, kind.height);
        if (y == Land.WALL || y == Land.PIT) return null;
        if (!anyhow && land.stand(bx, bz, y, 0.5f, kind.height) == Land.WALL) return null;
        SkarnEntity e = SkarnEntity.create(level, kind, grade, cinder, x, y, z, level.random.nextFloat() * 360);
        return e != null && level.addFreshEntity(e) ? e : null;
    }
}

package io.github.pirut.clamorworks.rail;

import io.github.pirut.clamorworks.Clamorworks;
import io.github.pirut.clamorworks.core.Fluid;
import io.github.pirut.clamorworks.core.Spots;
import io.github.pirut.clamorworks.core.book.RailBook;
import io.github.pirut.clamorworks.core.rail.Car;
import io.github.pirut.clamorworks.core.rail.CarKind;
import io.github.pirut.clamorworks.core.rail.Course;
import io.github.pirut.clamorworks.core.rail.Mood;
import io.github.pirut.clamorworks.core.rail.RailGraph;
import io.github.pirut.clamorworks.core.rail.RailNet;
import io.github.pirut.clamorworks.core.rail.Ride;
import io.github.pirut.clamorworks.core.rail.Squares;
import io.github.pirut.clamorworks.core.rail.Stop;
import io.github.pirut.clamorworks.core.rail.Train;
import io.github.pirut.clamorworks.logistics.FluidGrid;
import io.github.pirut.clamorworks.machine.TechState;
import io.github.pirut.clamorworks.machine.Txt;
import io.github.pirut.clamorworks.skarn.Din;
import io.github.pirut.clamorworks.skarn.SkarnEntity;
import io.github.pirut.clamorworks.team.Teams;
import io.github.pirut.clamorworks.world.Awake;
import io.github.pirut.clamorworks.world.Chunks;
import io.github.pirut.clamorworks.world.Sounds;
import io.github.pirut.clamorworks.world.Spot;
import io.github.pirut.clamorworks.world.Step;
import io.github.pirut.clamorworks.world.Works;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.WeakHashMap;
import java.util.function.Consumer;
import javax.annotation.Nullable;
import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.RegistryAccess;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.StringTag;
import net.minecraft.nbt.Tag;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.level.TicketType;
import net.minecraft.util.Mth;
import net.minecraft.util.datafix.DataFixTypes;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.damagesource.DamageType;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.vehicle.AbstractMinecart;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.BaseRailBlock;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.DetectorRailBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.portal.DimensionTransition;
import net.minecraft.world.level.saveddata.SavedData;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

/**
 * All trains of a game, whichever of its worlds they are in: {@link RailNet} decides where they go, this ties them to the game. Track, trains and what is in
 * them are saved here, so trains also run where no chunk is loaded, and through portals. What belongs to one world, its rails and posts, is seen to by a
 * {@link RailWorld} each. Server thread only.
 */
public final class Railway extends SavedData implements RailNet.Host {
    /** The second is what each world had for itself before trains went through portals. */
    private static final String NAME = "clamorworks_railway", OLD = "clamorworks_rail";
    private static final ResourceKey<DamageType> RUN_OVER = ResourceKey.create(Registries.DAMAGE_TYPE, Clamorworks.id("run_over"));
    private static final TicketType<ChunkPos> TICKET = TicketType.create("clamorworks_train", Comparator.comparingLong(ChunkPos::toLong), Railway.LASTS);
    /** How long land stays loaded that was asked for, how often it is asked for again, and after how long it is another train's turn if there isn't enough, in ticks. */
    private static final int LASTS = 120, TICKET_EVERY = 50, TURN = 1200;
    /** No car gets this far, in blocks, from one look at it to the next: it has gone through a portal. */
    private static final double JUMP = 64;
    /** Blocks before its station at which a train has the land there loaded. */
    private static final double APPROACH = 110;
    /** An engine is low on fuel when it has less than this left, in ticks of full work: eight pieces of coal. */
    private static final int LOW_FUEL = 8 * 1600;
    /** How long somebody who is back waits for the land their train is on, in ticks. */
    private static final int BACK = 200;
    /** What one pipe connection moves into or out of a standing train, each tick. */
    private static final int FLOW = 40;

    @Nullable
    private static Railway current;

    final MinecraftServer server;
    public final RailNet net = new RailNet(this);
    final PortalRails portals = new PortalRails(this);
    /** The worlds' names by their number on the track, and the worlds, as far as they are there. */
    private final List<String> names = new ArrayList<>();
    private final List<RailWorld> worlds = new ArrayList<>();
    private final Map<ServerLevel, RailWorld> byLevel = new IdentityHashMap<>();
    /** Worlds whose own railway of old has become part of this one. */
    private final Set<String> merged = new LinkedHashSet<>();
    /** Detector rails held down when the game was saved, by world. */
    private final Map<String, long[]> held = new HashMap<>();
    /** Railways that made no sense to this version: nothing of them is thrown away, and each time the game is opened they are tried again. */
    private final ListTag unread = new ListTag();

    private record At(RailWorld world, BlockPos pos) {}

    /** What is known about one train on this side. */
    private static final class Link {
        long nose = Long.MIN_VALUE;
        int relaid, cars;
        boolean moving;
        /** On its way by itself. */
        boolean bound;
        /** For each player who sees it: how the track was numbered, up to which step they know it, what the list of cars was, and the world they saw it in. */
        final Map<ServerPlayer, long[]> told = new HashMap<>();
        String status = "";
        /** Detector rails it holds down, and the cars it had when that was seen to. */
        final Set<At> pressed = new LinkedHashSet<>();
        int felt;
        /** Who it ran into, and when: nobody is hit again in the next moment. */
        final Map<Entity, Long> hits = new WeakHashMap<>();
        int hint;
        /** A player rides on it. */
        boolean ridden;
        /** It has whistled for the portal it is coming to. */
        boolean whistled;
        /** It is coming to where tracks meet, and the server's tick in which it last whistled for that. */
        boolean crossing;
        int blew = -1000;
    }

    /** Who sits in which car. Whoever leaves the game keeps that place for when they are back. */
    private static final class Seat {
        int car, tries;
        boolean away;
    }

    private final Map<Integer, Link> links = new HashMap<>();
    private final Map<UUID, Seat> seats = new HashMap<>();
    /** The train that comes first when land is given out, and since when. */
    private int turn;
    private long turned;
    private final Course.Of course = new Course.Of();
    private final double[] front = new double[3], back = new double[3];

    private Railway(MinecraftServer server) {
        this.server = server;
    }

    public static Railway of(MinecraftServer server) {
        if (current == null || current.server != server) {
            current = server.overworld().getDataStorage().computeIfAbsent(
                    new SavedData.Factory<>(() -> new Railway(server), (tag, registries) -> load(server, tag, registries), DataFixTypes.LEVEL), NAME);
        }
        return current;
    }

    /** The part of a world, if there is a railway yet. */
    @Nullable
    static RailWorld now(ServerLevel level) {
        return current == null || current.server != level.getServer() ? null : current.byLevel.get(level);
    }

    /** Wakes the trains of every world. */
    static void started(MinecraftServer server) {
        for (ServerLevel l : server.getAllLevels()) of(server).at(l);
    }

    static void tickAll(MinecraftServer server) {
        if (current != null && current.server == server && server.tickRateManager().runsNormally()) current.tick();
    }

    static void clear() {
        current = null;
    }

    // ------------------------------------------------------------------ worlds

    RailWorld at(ServerLevel level) {
        RailWorld w = byLevel.get(level);
        if (w != null) return w;
        String name = level.dimension().location().toString();
        int n = names.indexOf(name);
        if (n < 0) {
            n = names.size();
            names.add(name);
        }
        w = new RailWorld(this, level, n);
        while (worlds.size() <= n) worlds.add(null);
        worlds.set(n, w);
        byLevel.put(level, w);
        long[] down = held.remove(name);
        if (down != null) for (long k : down) w.stuck.add(k);
        if (merged.add(name)) merge(w, name);
        return w;
    }

    /** By its number on the track; null if this game has no such world any more. */
    @Nullable
    RailWorld world(int number) {
        return number < 0 || number >= worlds.size() ? null : worlds.get(number);
    }

    @Nullable
    private RailWorld world(RailGraph.Cell c) {
        return world(c.w);
    }

    private static BlockPos pos(RailGraph.Cell c) {
        return new BlockPos(c.x, c.y, c.z);
    }

    // ------------------------------------------------------------------ every tick

    private void tick() {
        long time = server.overworld().getGameTime();
        if (time % 20 == 0) release();
        if (net.trains().isEmpty() && net.graph.signals().isEmpty() && net.graph.stations().isEmpty()) {
            seats.clear();
            // Nobody needs to know this track any more
            for (RailWorld w : worlds) if (w != null) w.idle();
            if (net.graph.size() > 0) {
                net.graph.clear();
                net.settle();
                setDirty();
            }
            return;
        }
        for (RailWorld w : worlds) if (w != null) w.scan();
        portals.tick(time);
        if (net.trains().isEmpty()) {
            seats.clear();
            net.tick();
            lights(time);
            return;
        }
        for (Train t : net.trains()) {
            Link link = link(t);
            if ((time + t.id) % 100 == 0) research(t);
            drivers(t, link);
            if (link.ridden) Ride.hold(net, t, land);
            loads(t, time);
        }
        net.tick();
        lights(time);
        if (time % 5 == 0) fluids();
        for (Train t : new ArrayList<>(net.trains())) {
            // What one train runs over may blow up another, or itself
            if (net.train(t.id) != t) continue;
            Link link = link(t);
            place(t, link, time);
            if (t.speed() > 0) {
                ahead(t, link);
                run(t, link, time);
                if (net.train(t.id) != t) continue;
            }
            if (time % 4 == 0 || t.speed() > 0.3) press(t, link);
            if (t.auto() && t.speed() > 0) {
                link.bound = true;
            } else if (link.bound && t.auto() && t.mood() == Mood.LOADING) {
                link.bound = false;
                Step.TRAIN.all(server);
            }
            if ((time + t.id) % 4 == 0 || link.moving != t.speed() > 0) tell(t, link);
            if ((time + t.id) % 40 == 0) warn(t);
        }
        if (time % 10 == 0) land(time);
        riders();
        setDirty();
    }

    private Link link(Train t) {
        Link link = links.get(t.id);
        if (link == null) {
            links.put(t.id, link = new Link());
            research(t);
        }
        return link;
    }

    /** Whose train it is: the owner of the first engine, or else of the first car that has one. */
    @Nullable
    static UUID owner(Train t) {
        UUID some = null;
        for (Car c : t.cars()) {
            UUID o = CarBox.of(c).owner;
            if (o != null && c.kind == CarKind.ENGINE) return o;
            if (some == null) some = o;
        }
        return some;
    }

    int team(Train t) {
        return Teams.research(server, owner(t)).team();
    }

    /** A train goes by what its owner's team has found out. */
    private void research(Train t) {
        TechState r = Teams.research(server, owner(t));
        t.quick = 1 + Math.max(0, r.bonus(RailBook.TRAIN_SPEED));
        t.strong = 1 + Math.max(0, r.bonus(RailBook.TRAIN_PULL));
        t.firm = 1 + Math.max(0, r.bonus(RailBook.TRAIN_BRAKE));
    }

    // ------------------------------------------------------------------ rails and posts

    /** The next few rails a moving train comes to are looked at every tick: nobody rides over a gap, or through a portal that went out. */
    private void ahead(Train t, Link link) {
        long from = t.noseStep() + 1, to = Math.min(t.endStep(), from + 3 + (long) Math.ceil(t.speed() * 2));
        for (long i = from; i < to; i++) {
            RailGraph.Cell c = t.stepCell(i);
            RailWorld w = world(c);
            if (w == null || !Chunks.there(w.level, pos(c))) continue;
            BlockState s = w.level.getBlockState(pos(c));
            if (c.mouth() >= 0) {
                if (!s.is(Blocks.NETHER_PORTAL)) portals.out(c);
            } else if (!(s.getBlock() instanceof BaseRailBlock)) {
                net.graph.remove(c.w, c.x, c.y, c.z);
            }
        }
        boolean[] portal = {false}, crossing = {false};
        net.ahead(t, 12 + (int) (t.speed() * 30), c -> {
            portal[0] |= c.mouth() >= 0;
            crossing[0] |= c.junction();
        });
        if (portal[0] && !link.whistled && t.hasEngine()) whistle(t, 1);
        link.whistled = portal[0];
        // Where tracks meet as well, softer, and not at every one of them
        int now = server.getTickCount();
        if (crossing[0] && !link.crossing && !portal[0] && t.speed() > 0.3 && now - link.blew > 600 && t.hasEngine()) {
            link.blew = now;
            whistle(t, 0.45f);
        }
        link.crossing = crossing[0];
    }

    private void whistle(Train t, float loud) {
        for (Car c : t.cars()) {
            CarEntity e = CarBox.of(c).entity;
            if (c.kind != CarKind.ENGINE || e == null || e.isRemoved()) continue;
            Sounds.TRAIN_WHISTLE.from(e, loud, 0.98f + 0.04f * e.level().random.nextFloat());
            return;
        }
    }

    @Override
    public void bent(RailGraph.Cell c) {
        RailWorld w = world(c);
        if (w != null) w.bent(c);
    }

    /** Detector rails feel our cars as they do minecarts. */
    private void press(Train t, Link link) {
        if (t.speed() == 0 && !link.pressed.isEmpty() && link.felt == link.cars) return;
        link.felt = link.cars;
        Set<At> now = new LinkedHashSet<>();
        for (long i = t.firstStep(); i <= t.noseStep(); i++) {
            RailGraph.Cell c = t.stepCell(i);
            RailWorld w = world(c);
            if (c.bendy() || c.mouth() >= 0 || w == null) continue;
            BlockPos p = pos(c);
            if (Chunks.there(w.level, p, 2) && w.level.getBlockState(p).getBlock() instanceof DetectorRailBlock) now.add(new At(w, p));
        }
        for (At p : now) if (link.pressed.add(p)) p.world.press(p.pos, true);
        link.pressed.removeIf(p -> {
            if (now.contains(p)) return false;
            p.world.press(p.pos, false);
            return true;
        });
    }

    /** Lets go of what trains held down that are gone, and of what could not be let go of at the time. */
    private void release() {
        links.entrySet().removeIf(e -> {
            if (net.train(e.getKey()) != null) return false;
            for (At p : e.getValue().pressed) p.world.press(p.pos, false);
            return true;
        });
        for (RailWorld w : worlds) if (w != null) w.release();
    }

    /** Shows the lights on the posts. Posts where nobody is are seen to once they are loaded. */
    private void lights(long time) {
        for (RailGraph.Signal s : net.changed) {
            RailWorld w = world(s.w);
            if (w != null) w.light(s);
        }
        net.changed.clear();
        int turn = (int) (time % 40), i = 0;
        List<RailGraph.Signal> gone = null;
        for (RailGraph.Signal s : net.graph.signals()) {
            if (i++ % 40 != turn) continue;
            RailWorld w = world(s.w);
            if (w == null || w.look(s)) continue;
            if (gone == null) gone = new ArrayList<>();
            gone.add(s);
        }
        if (gone != null) for (RailGraph.Signal s : gone) net.graph.removeSignal(s.w, s.x, s.y, s.z);
    }

    // ------------------------------------------------------------------ what is in the cars

    /** The level the front of a train is in, or the first if that is gone. */
    private ServerLevel level(Train t) {
        RailWorld w = world(t.stepCell(t.noseStep()));
        return w == null ? server.overworld() : w.level;
    }

    @Override
    public int fuel(Train train, Car engine) {
        ServerLevel level = level(train);
        int team = team(train), ticks = burn(level, team, CarBox.of(engine), engine);
        // Engines of one train share
        for (Car c : train.cars()) if (ticks == 0 && c.kind == CarKind.ENGINE && c != engine) ticks = burn(level, team, CarBox.of(c), engine);
        return ticks;
    }

    @Override
    public boolean low(Train train) {
        double sum = 0;
        int engines = 0;
        for (Car c : train.cars()) {
            if (c.kind != CarKind.ENGINE) continue;
            CarBox box = CarBox.of(c);
            sum += c.heat;
            for (int i = 0; i < box.items.getContainerSize(); i++) sum += (double) CarBox.fuel(box.items.getItem(i)) * box.items.getItem(i).getCount();
            engines++;
        }
        return sum < engines * LOW_FUEL;
    }

    /** Takes one piece out of a box for an engine. */
    private static int burn(ServerLevel level, int team, CarBox box, Car engine) {
        for (int i = 0; i < box.items.getContainerSize(); i++) {
            ItemStack s = box.items.getItem(i);
            int ticks = CarBox.fuel(s);
            if (ticks <= 0) continue;
            double heat = CarBox.heat(s);
            engine.pull = 1 + 0.3 * heat;
            engine.top = 1 + 0.15 * heat;
            Works.used(level, s.getItem(), 1, team);
            Item left = s.getItem().getCraftingRemainingItem();
            s.shrink(1);
            if (s.isEmpty() && left != null) box.items.setItem(i, new ItemStack(left));
            box.items.setChanged();
            return ticks;
        }
        return 0;
    }

    /** Tells the train how full its cars are, and lets their guns shoot. */
    private void loads(Train t, long time) {
        boolean touched = false;
        for (Car c : t.cars()) {
            CarBox box = CarBox.of(c);
            // Small dents are hammered out on the way
            if (box.health < 1 && box.health > 0.85f && time % 20 == 0) box.health = Math.min(1, box.health + 0.004f);
            if (box.gun != null) box.gun.tick(t, this);
            if (box.turret != null) box.turret.tick(t);
            if (box.changed) {
                box.changed = false;
                c.load = box.load();
                touched |= c.kind.carries();
                if (box.entity != null) box.entity.show(t, c, box);
            }
            // Every slot taken and nothing fitting any more for a while is as full as it gets
            if (c.load < 1 && c.load > 0 && t.loading() && t.quietFor(100) && box.packed()) c.load = 1;
        }
        if (touched) t.touched();
    }

    /** Pipes at station posts, and the tank cars that stand there. */
    private void fluids() {
        for (RailGraph.Station s : net.graph.stations()) {
            Train t = s.here();
            RailWorld w = world(s.w);
            BlockPos p = new BlockPos(s.x, s.y, s.z);
            if (t == null || !t.standing() || w == null || !Chunks.there(w.level, p) || !(w.level.getBlockEntity(p) instanceof StationPostBlockEntity post)) continue;
            Stop stop = t.stops().isEmpty() ? null : t.stops().get(Math.min(t.stop(), t.stops().size() - 1));
            boolean out = post.pipes() == StationPostBlockEntity.EMPTY || post.pipes() == StationPostBlockEntity.BY_ROUTE && stop != null && stop.leave == Stop.Leave.EMPTY;
            FluidGrid grid = FluidGrid.of(w.level);
            for (Car c : t.cars()) {
                if (c.kind != CarKind.TANK) continue;
                CarBox box = CarBox.of(c);
                int moved = 0;
                if (out) {
                    if (box.fluid != null && box.amount > 0) moved = -grid.push(p, box.fluid, Math.min(box.amount, FLOW * 5));
                } else {
                    int room = Math.min(CarBox.TANK - box.amount, FLOW * 5);
                    if (room > 0) {
                        for (Fluid f : Fluid.values()) {
                            if (box.amount > 0 && box.fluid != f) continue;
                            moved = grid.pull(p, f, room);
                            if (moved <= 0) continue;
                            box.fluid = f;
                            break;
                        }
                    }
                }
                if (moved == 0) continue;
                box.amount += moved;
                if (box.amount == 0) box.fluid = null;
                box.changed = true;
            }
        }
    }

    // ------------------------------------------------------------------ cars in the world

    /** Where a place on a train's track is, under it or before it. */
    void point(Train t, long at, double[] to) {
        course.on(t);
        course.point(course.step(at), at, to);
    }

    /** Two places half a block before and behind the middle of a car, in the world it is in. */
    void ends(Train t, Car car, double[] front, double[] back) {
        long middle = middle(t, car), step = course.on(t).step(middle);
        course.point(step, middle + RailGraph.BLOCK / 2, front);
        course.point(step, middle - RailGraph.BLOCK / 2, back);
    }

    /** The world a place on a train's track is in; null if that is gone. */
    @Nullable
    RailWorld world(Train t, long at) {
        course.on(t);
        return world(course.world(course.step(at)));
    }

    /** The middle of a car, in {@link Train#nose}'s measure. */
    static long middle(Train t, Car car) {
        return t.nose() - t.offset(car) - car.kind.length / 2;
    }

    /** The world a car is in, and the rail under its middle there. */
    @Nullable
    RailWorld world(Train t, Car car) {
        return world(t, middle(t, car));
    }

    BlockPos under(Train t, Car car) {
        point(t, middle(t, car), front);
        return BlockPos.containing(front[0], front[1], front[2]);
    }

    /** Puts the cars that players may see where they belong, makes those that are missing and takes away those out of reach. */
    private void place(Train t, Link link, long time) {
        int cars = 0;
        for (Car c : t.cars()) cars = cars * 31 + c.id;
        boolean still = link.nose == t.nose() && link.relaid == t.relaid() && link.cars == cars;
        link.nose = t.nose();
        link.relaid = t.relaid();
        link.cars = cars;
        if (still && (time + t.id) % 10 != 0) return;
        long at = t.nose();
        for (Car c : t.cars()) {
            // Anew for each: putting one into the world may set others looking
            course.on(t);
            CarBox box = CarBox.of(c);
            long middle = at - c.kind.length / 2, axle = (long) ((c.kind.vanilla() ? CarEntity.CART_AXLE : CarEntity.AXLE) * RailGraph.BLOCK), step = course.step(middle);
            at -= c.kind.length;
            course.point(step, middle + axle, front);
            course.point(step, middle - axle, back);
            RailWorld w = world(course.world(step));
            BlockPos here = BlockPos.containing((front[0] + back[0]) / 2, (front[1] + back[1]) / 2, (front[2] + back[2]) / 2);
            CarEntity e = box.entity;
            // A portal may also lead to another height of the same world
            if (e != null && !e.isRemoved() && (w == null || e.level() != w.level || e.distanceToSqr(here.getX(), here.getY(), here.getZ()) > JUMP * JUMP)) {
                cross(e, w, t, c, box, here);
                continue;
            }
            if (e != null && (e.isRemoved() || !Chunks.there(w.level, here) && !e.isVehicle())) {
                if (!e.isRemoved()) e.discard();
                box.entity = e = null;
            }
            if (e == null) {
                if (w != null) make(w, t, c, box, here);
                continue;
            }
            e.show(t, c, box);
            e.put(front, back, c.flipped);
        }
    }

    /** A car's entity where its two axles were just measured to be. Null if no creature would move there. */
    @Nullable
    private CarEntity make(RailWorld w, Train t, Car c, CarBox box, BlockPos here) {
        box.entity = null;
        if (!w.level.isPositionEntityTicking(here) || !Chunks.there(w.level, here)) return null;
        CarEntity e = RailContent.type(c.kind).create(w.level);
        if (e == null) return null;
        box.entity = e;
        e.show(t, c, box);
        e.put(front, back, c.flipped);
        e.setOldPosAndRot();
        if (!w.level.addFreshEntity(e)) box.entity = null;
        return box.entity;
    }

    /** A car has come out of a portal: what one sees of it is another entity there, and who rides on it comes along. */
    private void cross(CarEntity from, @Nullable RailWorld to, Train t, Car c, CarBox box, BlockPos here) {
        Sounds.TRAIN_PORTAL.from(from);
        CarEntity e = to == null ? null : make(to, t, c, box, here);
        if (e != null) {
            Sounds.TRAIN_PORTAL.from(e);
            float turn = Mth.wrapDegrees(e.getYRot() - from.getYRot());
            for (Entity rider : List.copyOf(from.getPassengers())) board(rider, e, turn);
        } else {
            box.entity = null;
        }
        // Whoever could not come along gets off before the portal
        from.ejectPassengers();
        from.discard();
    }

    /** Brings somebody to a car from wherever they are, and sits them in it. */
    private static boolean board(Entity rider, CarEntity e, float turn) {
        rider.stopRiding();
        Entity there = rider.changeDimension(new DimensionTransition((ServerLevel) e.level(), e.position().add(0, 0.5, 0), Vec3.ZERO, rider.getYRot() + turn, rider.getXRot(), DimensionTransition.DO_NOTHING));
        return there != null && there.startRiding(e, true);
    }

    /** Who left the game on a train and is back sits where they sat: the train may be somewhere else by now, and there is a track where they were. */
    private void riders() {
        seats.entrySet().removeIf(entry -> {
            Seat seat = entry.getValue();
            ServerPlayer p = server.getPlayerList().getPlayer(entry.getKey());
            if (p == null) {
                seat.away = true;
                return false;
            }
            if (p.getVehicle() instanceof CarEntity) return false;
            // Got off
            if (!seat.away) return true;
            if (!p.isAlive() || p.isSpectator() || p.isPassenger() || ++seat.tries > BACK) return true;
            for (Train t : net.trains()) {
                Car c = t.car(seat.car);
                if (c == null) continue;
                RailWorld w = world(t, c);
                if (w == null) return true;
                load(w.level, under(t, c));
                CarEntity e = CarBox.of(c).entity;
                if (e == null || e.isRemoved() || e.level() != w.level) return false;
                if (e.isVehicle()) return true;
                board(p, e, 0);
                return true;
            }
            return true;
        });
    }

    /** Everything a moving train does to others. */
    private void run(Train t, Link link, long time) {
        Car first = t.cars().get(0);
        CarEntity nose = CarBox.of(first).entity;
        if (time % 20 == 0) {
            // A fast one is loud, and so is a heavy one: twice as much with a dozen loaded cars behind it as with two
            RailWorld w = world(t, first);
            if (w != null) Din.emit(w.level, under(t, first), 1.2 * t.speed() / Train.PLAIN * Math.min(2.5, 0.75 + t.mass() / 400));
        }
        if (nose == null || nose.isRemoved() || !(nose.level() instanceof ServerLevel level)) return;
        // All the way from where the front was a tick ago to where it will be in the next one, looked at every half block: it may be three blocks in a tick
        double v = t.speed();
        long from = Math.max(t.nose() - (long) (v * RailGraph.BLOCK), t.stepStart(t.firstStep()) + RailGraph.BLOCK / 2), to = t.nose() + (long) ((v + 0.1) * RailGraph.BLOCK);
        int n = 2 + (int) ((to - from) * 2 / RailGraph.BLOCK), seen = byLevel.get(level).w;
        AABB[] spots = new AABB[n];
        Vec3[] ways = new Vec3[n];
        AABB all = null;
        course.on(t);
        for (int i = 0; i < n; i++) {
            long at = Math.min(t.stepStart(t.endStep() - 1) + RailGraph.CURVE, from + (to - from) * i / (n - 1)), step = course.step(at);
            // Around a portal only what is on the side its first car is on
            if (course.world(step) != seen) continue;
            course.point(step, at, front);
            course.point(step, at - RailGraph.BLOCK / 2, back);
            spots[i] = new AABB(front[0] - 0.55, front[1], front[2] - 0.55, front[0] + 0.55, front[1] + 1.4, front[2] + 0.55);
            ways[i] = new Vec3(front[0] - back[0], 0, front[2] - back[2]).normalize();
            all = all == null ? spots[i] : all.minmax(spots[i]);
        }
        if (all == null) return;
        for (Entity e : level.getEntities(nose, all, e -> e.isAlive() && !(e instanceof CarEntity) && !(e.getVehicle() instanceof CarEntity) && !e.isSpectator())) {
            for (int i = n - 1; i >= 0; i--) {
                if (spots[i] == null || !spots[i].intersects(e.getBoundingBox())) continue;
                Long last = link.hits.get(e);
                if (last != null && time - last < 10) break;
                link.hits.put(e, time);
                hit(level, t, e, ways[i], spots[i].getCenter(), v);
                break;
            }
        }
    }

    private static void hit(ServerLevel level, Train t, Entity e, Vec3 way, Vec3 at, double v) {
        if (e instanceof AbstractMinecart cart) {
            // A loose cart is knocked along, and breaks if it is hit hard
            if (v > 0.45) cart.hurt(source(level, t), 12);
            cart.setDeltaMovement(way.scale(Math.min(0.9, v * 1.3)));
            return;
        }
        if (!(e instanceof LivingEntity l)) return;
        // Out of the way sideways, to the side it already is on
        Vec3 off = l.position().subtract(at);
        double side = off.x * -way.z + off.z * way.x;
        Vec3 out = new Vec3(-way.z, 0, way.x).scale(side >= 0 ? 1 : -1);
        float weight = l.getMaxHealth();
        if (v > 0.14) {
            boolean skarn = l instanceof SkarnEntity;
            float harm = (float) ((v - 0.1) * 32 * (skarn ? 2.2 : 1));
            if (l.hurt(source(level, t), harm)) {
                if (skarn) Sounds.VEHICLE_CRUSH.from(l);
                if (!l.isAlive()) weight *= 0.3f;
            }
            // Big ones slow it down, and dent the car in front
            t.slow(Math.min(0.5, weight / 400));
            if (weight > 60) dent(t, Math.min(6, weight / 50));
        }
        // Thrown, but not out of sight
        v = Math.min(v, 1.1);
        l.push(way.x * v * 0.7 + out.x * (0.15 + v * 0.6), 0.1 + v * 0.35, way.z * v * 0.7 + out.z * (0.15 + v * 0.6));
        l.hurtMarked = true;
    }

    private static DamageSource source(ServerLevel level, Train t) {
        CarEntity car = CarBox.of(t.cars().get(0)).entity;
        Entity driver = car == null ? null : car.getFirstPassenger();
        return new DamageSource(level.registryAccess().registryOrThrow(Registries.DAMAGE_TYPE).getHolderOrThrow(RUN_OVER), car, driver);
    }

    private static void dent(Train t, float by) {
        CarBox box = CarBox.of(t.cars().get(0));
        // Never wrecked by what it runs over, only left weak
        box.health = Math.max(0.05f, box.health - by * 2.5f / CarBox.toughness(box.car.kind));
    }

    private void drivers(Train t, Link link) {
        link.ridden = false;
        for (Car c : t.cars()) {
            CarBox box = CarBox.of(c);
            if (box.entity == null || !(box.entity.getFirstPassenger() instanceof Player p)) continue;
            link.ridden = true;
            Seat seat = seats.computeIfAbsent(p.getUUID(), k -> new Seat());
            seat.car = c.id;
            seat.away = false;
            seat.tries = 0;
            if (c.kind != CarKind.ENGINE) continue;
            int push = p.zza > 0.05f ? 1 : p.zza < -0.05f ? -1 : 0, steer = p.xxa > 0.05f ? -1 : p.xxa < -0.05f ? 1 : 0;
            if (t.auto()) {
                // A train with a route only minds somebody who means it
                link.hint = push == 0 ? 0 : link.hint + 1;
                if (link.hint < 8) return;
                p.displayClientMessage(Txt.of("train.taken", "You drive. Its route is off until you press Go"), true);
            }
            net.drive(t, c.flipped ? -push : push, c.flipped ? -steer : steer, c.flipped ? 0.45 : 99);
            return;
        }
    }

    private void warn(Train t) {
        boolean stuck = t.auto() && t.waited() > 2400;
        if (!t.auto() || !t.mood().trouble() && !stuck) return;
        Car first = t.cars().get(0);
        RailWorld w = world(t, first);
        if (w == null) return;
        boolean[] portal = {false};
        net.ahead(t, 6, c -> portal[0] |= c.mouth() >= 0);
        Works.alert(w.level, under(t, first), t.mood() == Mood.NO_FUEL ? Works.Alert.NO_FUEL : portal[0] && !t.mood().trouble() ? Works.Alert.AT_PORTAL : Works.Alert.TRAIN_STUCK,
                Component.literal(t.name).append(": ").append(RailWords.status(t)), team(t));
    }

    // ------------------------------------------------------------------ land

    /** As {@link Ride} wants it: what a train needs that has somebody on board is loaded whatever the settings say, or it would stand there for ever. */
    private final Ride.Land land = new Ride.Land() {
        @Override
        public boolean there(RailGraph.Cell c) {
            RailWorld w = world(c);
            BlockPos p = pos(c);
            return w != null && w.level.isPositionEntityTicking(p) && Chunks.there(w.level, p);
        }

        @Override
        public void ask(RailGraph.Cell c) {
            keep(world(c), pos(c), true);
        }
    };

    /** Has the land loaded that trains need: first for those that are ridden, then, now and then, for the others, as much as there may be. */
    private void land(long time) {
        for (RailWorld w : worlds) {
            if (w == null) continue;
            w.asked.clear();
            w.land.clear();
        }
        List<Train> all = List.copyOf(net.trains());
        boolean never = RailConfig.load == RailConfig.Load.NEVER;
        for (Train t : all) if (link(t).ridden) Ride.ask(net, t, land, !never && (t.speed() > 0 || t.underWay() || t.mood() == Mood.DRIVEN));
        if (never || time % TICKET_EVERY != 0 || all.isEmpty()) return;
        // Where nobody is, a train that gets no land waits for its load for ever. So if there isn't enough for all, they take turns
        int served = all.size();
        for (int i = 0; i < all.size(); i++) if (!land(all.get((turn + i) % all.size()))) served = Math.min(served, i);
        if (served == all.size() || time < turned + TURN) return;
        turned = time;
        turn = (turn + Math.max(1, served)) % all.size();
    }

    /** What a train by itself needs, at a station and shortly before it. False if it could not have all of it. */
    private boolean land(Train t) {
        if (!t.auto()) return true;
        boolean[] all = {true};
        boolean always = RailConfig.load == RailConfig.Load.ALWAYS;
        if (always || t.station() != null) {
            for (Car c : t.cars()) all[0] &= keep(world(t, c), under(t, c), false);
            if (always && t.speed() > 0) Ride.way(net, t, 3.5, true, c -> all[0] &= keep(world(c), pos(c), false));
        }
        RailGraph.Station goal = t.goal();
        if (goal == null || goal.cell() == null) return all[0];
        // Fast ones are there before the land is asked for again
        double near = APPROACH + t.speed() * 80;
        if (goal.w == t.stepCell(t.noseStep()).w) {
            point(t, t.nose(), front);
            if (Math.hypot(goal.x - front[0], goal.z - front[2]) > near) return all[0];
        } else {
            boolean[] there = {false};
            net.ahead(t, (int) near, c -> there[0] |= c == goal.cell());
            if (!there[0]) return all[0];
        }
        BlockPos p = new BlockPos(goal.x, goal.y, goal.z);
        for (double back = 0; back < t.length() + 8; back += 8) all[0] &= keep(world(goal.w), p.relative(Sides.direction(goal.dir).getOpposite(), (int) back), false);
        return all[0];
    }

    /** False if there is no room for it any more. */
    private static boolean keep(@Nullable RailWorld w, BlockPos pos, boolean must) {
        if (w == null || w.asked.contains(Chunks.piece(w.level, pos))) return true;
        if (!w.land.take(pos.getX() >> 4, pos.getZ() >> 4, RailConfig.cap, must)) return false;
        w.asked.add(Chunks.piece(w.level, pos));
        load(w.level, pos);
        // Arms, hoppers and pumps too have to work there, though nobody may be in that world
        Awake.keep(w.level, LASTS);
        return true;
    }

    /** What {@link Chunks#keep} knows such a place by. */
    private record Kept(long piece) {}

    /** Has the land around a place loaded for some seconds. */
    static void load(ServerLevel level, BlockPos pos) {
        ChunkPos c = new ChunkPos(pos);
        level.getChunkSource().addRegionTicket(TICKET, c, Squares.ROUND, c);
        // Where land is kept in cubes a ticket does not bring them
        Chunks.keep(level, new Kept(Chunks.piece(level, pos)), LASTS, pos, 1);
    }

    // ------------------------------------------------------------------ telling players

    /** Sends who sees a train what is new about it. */
    private void tell(Train t, Link link) {
        Set<ServerPlayer> see = null;
        for (Car c : t.cars()) {
            CarEntity e = CarBox.of(c).entity;
            if (e == null || e.seenBy.isEmpty()) continue;
            if (see == null) see = new LinkedHashSet<>();
            see.addAll(e.seenBy);
        }
        boolean was = link.moving;
        link.moving = t.speed() > 0;
        if (see == null) {
            link.told.clear();
            return;
        }
        link.told.keySet().retainAll(see);
        String status = Component.Serializer.toJson(RailWords.status(t), RegistryAccess.EMPTY);
        boolean news = !status.equals(link.status);
        link.status = status;
        long end = Math.min(t.endStep(), t.noseStep() + 3 + (long) Math.ceil(t.speed() * 16));
        for (ServerPlayer p : see) {
            long[] knows = link.told.get(p);
            int w = at(p.serverLevel()).w;
            // Who came to another world has forgotten all trains
            boolean all = knows == null || knows[0] != t.relaid() || knows[2] != link.cars || knows[3] != w;
            if (!all && !link.moving && !was && !news && knows[1] >= end) continue;
            long from = all ? t.firstStep() : Math.max(knows[1], t.firstStep());
            CompoundTag tag = TrainView.write(t, all, from, end, w);
            if (all || news) tag.putString("t", status);
            RailMsg.view(p, tag);
            if (knows == null) link.told.put(p, knows = new long[4]);
            knows[0] = t.relaid();
            knows[1] = Math.max(from, end);
            knows[2] = link.cars;
            knows[3] = w;
        }
    }

    /** For the Works Map: the track, and every train with the way it goes. */
    static void marks(ServerLevel level, Works.MapSink out) {
        RailWorld w = now(level);
        if (w != null) w.rails.marks(w, out);
    }

    private void marks(RailWorld w, Works.MapSink out) {
        // Straight runs as one line each, towards the east and the south
        for (RailGraph.Cell c : net.graph.cells()) {
            if (c.w != w.w) continue;
            for (int side = 1; side <= 2; side++) {
                if (rail(c, side) == null || rail(c, side + 2 & 3) != null) continue;
                RailGraph.Cell e = c;
                for (RailGraph.Cell n; (n = rail(e, side)) != null && n != c; ) e = n;
                if (out.sees(c.x, c.z) || out.sees(e.x, e.z) || out.sees((c.x + e.x) / 2.0, (c.z + e.z) / 2.0)) out.line(c.x + 0.5, c.z + 0.5, e.x + 0.5, e.z + 0.5, 0xFF8A7F72);
            }
        }
        for (RailGraph.Station s : net.graph.stations()) {
            if (s.w == w.w && out.sees(s.x, s.z)) out.mark(s.x + 0.5, s.z + 0.5, Float.NaN, 0xFF000000 | s.color, Component.literal(s.name));
        }
        for (Train t : net.trains()) {
            course.on(t);
            long step = course.step(t.nose());
            if (course.world(step) != w.w) continue;
            course.point(step, t.nose(), front);
            course.point(step, t.nose() - RailGraph.BLOCK, back);
            if (!out.sees(front[0], front[2])) continue;
            float yaw = (float) (Mth.atan2(back[0] - front[0], front[2] - back[2]) * Mth.RAD_TO_DEG);
            out.mark(front[0], front[2], yaw, t.mood().trouble() ? 0xFFE0603A : 0xFFE9A17C, Component.literal(t.name).append(": ").append(RailWords.status(t)));
        }
    }

    /** The rail on a side of another one, in the same world. */
    @Nullable
    private static RailGraph.Cell rail(RailGraph.Cell c, int side) {
        RailGraph.Cell n = c.link(side);
        return n == null || n.mouth() >= 0 ? null : n;
    }

    // ------------------------------------------------------------------ saving

    /** A world's railway as it was saved for itself; the file stays as it is. */
    private static final class Old extends SavedData {
        final CompoundTag tag;

        Old(CompoundTag tag) {
            this.tag = tag;
        }

        @Override
        public CompoundTag save(CompoundTag to, HolderLookup.Provider registries) {
            return to.merge(tag);
        }
    }

    @Override
    public CompoundTag save(CompoundTag tag, HolderLookup.Provider registries) {
        tag.putByteArray("net", net.write());
        ListTag cars = new ListTag();
        for (Train t : net.trains()) for (Car c : t.cars()) cars.add(CarBox.of(c).save(registries));
        tag.put("cars", cars);
        tag.put("worlds", strings(names));
        tag.put("merged", strings(merged));
        Map<RailWorld, LongOpenHashSet> down = new IdentityHashMap<>();
        for (RailWorld w : worlds) if (w != null && !w.stuck.isEmpty()) down.put(w, new LongOpenHashSet(w.stuck));
        for (Link l : links.values()) for (At p : l.pressed) down.computeIfAbsent(p.world, k -> new LongOpenHashSet()).add(Spot.key(p.pos));
        CompoundTag held = new CompoundTag();
        down.forEach((w, set) -> held.putLongArray(names.get(w.w), Spots.out(set.toLongArray())));
        this.held.forEach((name, set) -> held.putLongArray(name, Spots.out(set)));
        if (!held.isEmpty()) tag.put("held", held);
        if (!unread.isEmpty()) tag.put("unread", unread);
        ListTag riders = new ListTag();
        seats.forEach((who, seat) -> {
            CompoundTag one = new CompoundTag();
            one.putUUID("who", who);
            one.putInt("car", seat.car);
            riders.add(one);
        });
        if (!riders.isEmpty()) tag.put("riders", riders);
        return tag;
    }

    private static ListTag strings(Iterable<String> all) {
        ListTag out = new ListTag();
        for (String s : all) out.add(StringTag.valueOf(s));
        return out;
    }

    private static Railway load(MinecraftServer server, CompoundTag tag, HolderLookup.Provider registries) {
        Railway r = new Railway(server);
        ListTag merged = tag.getList("merged", Tag.TAG_STRING);
        for (int i = 0; i < merged.size(); i++) r.merged.add(merged.getString(i));
        ListTag names = tag.getList("worlds", Tag.TAG_STRING);
        for (int i = 0; i < names.size(); i++) r.names.add(names.getString(i));
        if (r.read(tag, 0, registries)) {
            CompoundTag held = tag.getCompound("held");
            for (String name : held.getAllKeys()) r.held.put(name, Spots.in(held.getLongArray(name)));
            ListTag riders = tag.getList("riders", Tag.TAG_COMPOUND);
            for (int i = 0; i < riders.size(); i++) {
                CompoundTag one = riders.getCompound(i);
                if (!one.hasUUID("who")) continue;
                Seat seat = new Seat();
                seat.car = one.getInt("car");
                seat.away = true;
                r.seats.put(one.getUUID("who"), seat);
            }
        }
        // What an older version could not read this one may
        ListTag unread = tag.getList("unread", Tag.TAG_COMPOUND);
        for (int i = 0; i < unread.size(); i++) r.read(unread.getCompound(i), unread.getCompound(i).getInt("world"), registries);
        return r;
    }

    /** Takes in what one world's file holds from before there was one railway for all. */
    private void merge(RailWorld w, String name) {
        Old old = w.level.getDataStorage().get(new SavedData.Factory<>(() -> new Old(new CompoundTag()), (tag, registries) -> new Old(tag.copy()), DataFixTypes.LEVEL), OLD);
        setDirty();
        if (old == null || !read(old.tag, w.w, w.level.registryAccess())) return;
        for (long k : Spots.in(old.tag.getLongArray("held"))) w.stuck.add(k);
        if (old.tag.contains("unread")) read(old.tag.getCompound("unread"), w.w, w.level.registryAccess());
        Clamorworks.LOG.info("The railway of {} is part of the one for all worlds now: {} trains in all", name, net.trains().size());
    }

    /** Adds a saved net and what is in its cars. False if it can't be read: then it is kept as it is, and nothing of it is used. */
    private boolean read(CompoundTag tag, int world, HolderLookup.Provider registries) {
        byte[] bytes = tag.getByteArray("net");
        if (bytes.length == 0) return true;
        Consumer<Car> lost = c -> Clamorworks.LOG.warn("Car {} has no track any more and is gone", c.id);
        try {
            // Tried out first, so that half of it is never mixed up with the rest
            new RailNet(this).read(bytes, world, c -> {});
        } catch (RuntimeException e) {
            Clamorworks.LOG.error("A railway could not be read. It is kept in the file as it was", e);
            CompoundTag kept = tag.copy();
            kept.remove("unread");
            kept.putInt("world", world);
            unread.add(kept);
            setDirty();
            return false;
        }
        RailNet.Moved moved = net.read(bytes, world, lost);
        Map<Integer, CompoundTag> boxes = new HashMap<>();
        ListTag cars = tag.getList("cars", Tag.TAG_COMPOUND);
        for (int i = 0; i < cars.size(); i++) {
            Integer now = moved.cars().get(cars.getCompound(i).getInt("id"));
            if (now != null) boxes.put(now, cars.getCompound(i));
        }
        for (Train t : moved.trains().values()) {
            for (Car c : t.cars()) {
                CompoundTag box = boxes.get(c.id);
                if (box != null) CarBox.of(c).load(box, registries);
            }
        }
        return true;
    }
}

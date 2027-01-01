package io.github.pirut.clamorworks.rail;

import io.github.pirut.clamorworks.Platform;
import io.github.pirut.clamorworks.core.Spots;
import io.github.pirut.clamorworks.core.book.RailBook;
import io.github.pirut.clamorworks.core.rail.Car;
import io.github.pirut.clamorworks.core.rail.CarKind;
import io.github.pirut.clamorworks.core.rail.RailGraph;
import io.github.pirut.clamorworks.core.rail.RailNet;
import io.github.pirut.clamorworks.core.rail.Squares;
import io.github.pirut.clamorworks.core.rail.Train;
import io.github.pirut.clamorworks.gear.WagonGun;
import io.github.pirut.clamorworks.machine.Txt;
import io.github.pirut.clamorworks.skarn.Mending;
import io.github.pirut.clamorworks.team.Teams;
import io.github.pirut.clamorworks.world.Chunks;
import io.github.pirut.clamorworks.world.ItemPort;
import io.github.pirut.clamorworks.world.Sounds;
import io.github.pirut.clamorworks.world.Spot;
import io.github.pirut.clamorworks.world.Works;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import java.util.ArrayDeque;
import java.util.List;
import java.util.function.BiConsumer;
import java.util.function.Consumer;
import javax.annotation.Nullable;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.Container;
import net.minecraft.world.Containers;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.vehicle.AbstractMinecart;
import net.minecraft.world.entity.vehicle.AbstractMinecartContainer;
import net.minecraft.world.entity.vehicle.Minecart;
import net.minecraft.world.entity.vehicle.MinecartChest;
import net.minecraft.world.entity.vehicle.MinecartHopper;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.GameRules;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.BaseRailBlock;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.DetectorRailBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

/**
 * The rails, posts and portals of one world, for the {@link Railway} that all worlds share: rails are found by following the track from every train and post,
 * and looked at again and again for changes. Also what hands do to trains here. Server thread only.
 */
public final class RailWorld {
    final Railway rails;
    final ServerLevel level;
    /** The number of this world on the track. */
    final int w;
    /** The same for all worlds. */
    public final RailNet net;

    // Looking at rails
    private long[] known = {};
    private int at;
    private long listed;
    private final ArrayDeque<BlockPos> fresh = new ArrayDeque<>();
    private final LongOpenHashSet queued = new LongOpenHashSet();
    /** Detector rails that were held down when nobody could let go of them: their chunk was not loaded, or the world was closed. */
    final LongOpenHashSet stuck = new LongOpenHashSet();
    /** Junctions that were set while their chunk was not loaded. */
    private final LongOpenHashSet owed = new LongOpenHashSet();
    /** Places that trains have asked for this time, and the land that takes. */
    final LongOpenHashSet asked = new LongOpenHashSet();
    final Squares land = new Squares();

    private final double[] front = new double[3], back = new double[3];

    RailWorld(Railway rails, ServerLevel level, int w) {
        this.rails = rails;
        this.level = level;
        this.w = w;
        net = rails.net;
    }

    public static RailWorld of(ServerLevel level) {
        return Railway.of(level.getServer()).at(level);
    }

    // ------------------------------------------------------------------ rails

    /** Looks at the track from here on, as far as it goes. */
    void explore(BlockPos pos) {
        for (int dx = -1; dx <= 1; dx++) for (int dy = -1; dy <= 1; dy++) for (int dz = -1; dz <= 1; dz++) queue(pos.offset(dx, dy, dz));
    }

    private void queue(BlockPos pos) {
        if (queued.add(Spot.key(pos))) fresh.add(pos.immutable());
    }

    /** No track is wanted: what was still to be looked at is not any more. */
    void idle() {
        fresh.clear();
        queued.clear();
        known = new long[0];
        at = 0;
    }

    /** A few of the rails that are known, and all that are new. */
    void scan() {
        // Listing them means going through those of all worlds: not every tick where there are only a few, or none
        if (at >= known.length && level.getGameTime() >= listed + 20 && net.graph.size() > 0) {
            listed = level.getGameTime();
            known = net.graph.cells().stream().filter(c -> c.w == w).mapToLong(c -> Spots.key(c.x, c.y, c.z)).toArray();
            at = 0;
        }
        if (known.length > 0) {
            for (int n = Math.min(400, 24 + known.length / 80); n > 0 && at < known.length; n--) look(Spot.of(known[at++]), false);
        }
        for (int n = 500; n > 0 && !fresh.isEmpty(); n--) {
            BlockPos p = fresh.poll();
            queued.remove(Spot.key(p));
            look(p, true);
        }
    }

    private void look(BlockPos p, boolean add) {
        if (!Chunks.there(level, p)) return;
        BlockState state = level.getBlockState(p);
        RailGraph.Cell c = net.graph.get(w, p.getX(), p.getY(), p.getZ());
        int shape = Sides.shape(state);
        if (shape < 0) {
            if (c != null && net.graph.remove(w, p.getX(), p.getY(), p.getZ())) rails.setDirty();
            return;
        }
        if (c == null && !add) return;
        boolean bendy = Sides.bendy(state), fast = Sides.fast(state);
        if (c != null && c.fast() == fast && c.bendy() == bendy && c.shape() != shape && owed.remove(Spot.key(p))) {
            bent(c);
            return;
        }
        if (c != null && c.shape() == shape) owed.remove(Spot.key(p));
        if (net.graph.put(w, p.getX(), p.getY(), p.getZ(), shape, bendy, fast)) rails.setDirty();
        c = net.graph.get(w, p.getX(), p.getY(), p.getZ());
        for (int side = 0; side < 4; side++) {
            if (c.link(side) != null) continue;
            BlockPos q = p.relative(Sides.direction(side));
            if (c.leads(side) && Chunks.there(level, q) && level.getBlockState(q).is(Blocks.NETHER_PORTAL)) {
                rails.portals.ask(this, q, add);
                continue;
            }
            for (int dy = 1; dy >= -1; dy--) {
                BlockPos n = q.offset(0, dy, 0);
                if (net.graph.get(w, n.getX(), n.getY(), n.getZ()) == null && Chunks.there(level, n) && level.getBlockState(n).getBlock() instanceof BaseRailBlock) queue(n);
            }
        }
    }

    /** Whether the rail at a place leads to a side, on its own height. False if there is none. */
    boolean leads(BlockPos p, Direction to) {
        BlockState s = Chunks.state(level, p);
        int shape = s == null ? -1 : Sides.shape(s), side = Sides.side(to);
        if (shape < 0) return false;
        RailGraph.Cell c = net.graph.get(w, p.getX(), p.getY(), p.getZ());
        return RailGraph.leads(shape, side) || c != null && c.leads(side);
    }

    /** A train set a junction. */
    void bent(RailGraph.Cell c) {
        BlockPos p = new BlockPos(c.x, c.y, c.z);
        if (!Chunks.there(level, p)) {
            owed.add(Spot.key(p));
            return;
        }
        BlockState s = level.getBlockState(p);
        if (s.getBlock() instanceof BaseRailBlock rail && !rail.isStraight()) {
            level.setBlock(p, s.setValue(rail.getShapeProperty(), Sides.shape(c.shape())), Block.UPDATE_CLIENTS | Block.UPDATE_KNOWN_SHAPE);
            Sounds.RAIL_SWITCH.at(level, p);
        }
    }

    /** Lets go of detector rails that could not be let go of at the time. */
    void release() {
        if (stuck.isEmpty()) return;
        for (long k : stuck.toLongArray()) {
            BlockPos p = Spot.of(k);
            if (!Chunks.there(level, p, 2) || trainAt(p) != null) continue;
            stuck.remove(k);
            press(p, false);
        }
        rails.setDirty();
    }

    void press(BlockPos p, boolean down) {
        // It tells its neighbours: they have to be there too
        if (!Chunks.there(level, p, 2)) {
            if (!down) stuck.add(Spot.key(p));
            return;
        }
        BlockState s = level.getBlockState(p);
        if (!(s.getBlock() instanceof DetectorRailBlock) || s.getValue(DetectorRailBlock.POWERED) == down) return;
        level.setBlock(p, s.setValue(DetectorRailBlock.POWERED, down), Block.UPDATE_ALL);
        level.updateNeighborsAt(p, s.getBlock());
        level.updateNeighborsAt(p.below(), s.getBlock());
    }

    // ------------------------------------------------------------------ posts

    void signal(BlockPos pos, BlockState state) {
        if (!(state.getBlock() instanceof SignalBlock block)) return;
        RailGraph.Signal s = net.graph.signal(w, pos.getX(), pos.getY(), pos.getZ(), Sides.side(state.getValue(SignalBlock.FACING).getOpposite()),
                block.chain ? RailGraph.CHAIN : RailGraph.PLAIN);
        s.shut = state.getValue(SignalBlock.POWERED) || s.shut && SignalBlock.Cable.holds(level, pos);
        explore(pos);
        rails.setDirty();
    }

    void signalGone(BlockPos pos) {
        net.graph.removeSignal(w, pos.getX(), pos.getY(), pos.getZ());
        rails.setDirty();
    }

    @Nullable
    RailGraph.Signal signalAt(BlockPos pos) {
        return net.graph.signalAt(w, pos.getX(), pos.getY(), pos.getZ());
    }

    /** Looks after a signal now and then. False if it is not there any more. */
    boolean look(RailGraph.Signal s) {
        BlockPos p = new BlockPos(s.x, s.y, s.z);
        if (!Chunks.there(level, p)) return true;
        BlockState state = level.getBlockState(p);
        if (!(state.getBlock() instanceof SignalBlock)) return false;
        s.shut = state.getValue(SignalBlock.POWERED) || SignalBlock.Cable.holds(level, p);
        light(s);
        return true;
    }

    void light(RailGraph.Signal s) {
        BlockPos p = new BlockPos(s.x, s.y, s.z);
        if (!Chunks.there(level, p)) return;
        BlockState state = level.getBlockState(p);
        if (!(state.getBlock() instanceof SignalBlock)) return;
        SignalBlock.Lamp want = SignalBlock.Lamp.of(s.light);
        if (state.getValue(SignalBlock.LIGHT) == want) return;
        level.setBlock(p, state.setValue(SignalBlock.LIGHT, want), Block.UPDATE_CLIENTS);
        Sounds.RAIL_SIGNAL.at(level, p);
        level.updateNeighbourForOutputSignal(p, state.getBlock());
    }

    /** A post was put up, loaded or changed. */
    RailGraph.Station station(BlockPos pos, int travel, String name, int color, int limit) {
        RailGraph.Station s = net.graph.stationAt(w, pos.getX(), pos.getY(), pos.getZ());
        if (s == null) {
            s = net.graph.station(w, pos.getX(), pos.getY(), pos.getZ(), travel);
            s.name = name;
        } else {
            net.graph.station(w, pos.getX(), pos.getY(), pos.getZ(), travel);
            net.rename(s, name);
        }
        s.color = color;
        s.limit = limit;
        explore(pos);
        rails.setDirty();
        return s;
    }

    void stationGone(BlockPos pos) {
        net.removeStation(w, pos.getX(), pos.getY(), pos.getZ());
        rails.setDirty();
    }

    @Nullable
    RailGraph.Station stationAt(BlockPos pos) {
        return net.graph.stationAt(w, pos.getX(), pos.getY(), pos.getZ());
    }

    /** Every station's name once, of all worlds, in alphabetical order. */
    List<String> stationNames() {
        return net.graph.stations().stream().map(s -> s.name).filter(n -> !n.isEmpty()).distinct().sorted(String.CASE_INSENSITIVE_ORDER).toList();
    }

    // ------------------------------------------------------------------ trains at a place

    /** For arms: the car of a standing train over this block or the one below it, or a minecart of the game's own with a chest. */
    @Nullable
    static ItemPort portAt(Level level, BlockPos pos) {
        if (!(level instanceof ServerLevel server)) return null;
        RailWorld w = Railway.now(server);
        if (w != null) {
            for (int down = 0; down <= 1; down++) {
                RailGraph.Cell c = w.net.graph.get(w.w, pos.getX(), pos.getY() - down, pos.getZ());
                Train t = c == null ? null : c.user();
                if (t == null || !t.standing()) continue;
                Car car = t.carOn(c);
                return car == null ? null : CarBox.of(car).port();
            }
        }
        if (!(level.getBlockState(pos).getBlock() instanceof BaseRailBlock)) return null;
        for (AbstractMinecart m : level.getEntitiesOfClass(AbstractMinecart.class, new AABB(pos))) {
            if (m.isAlive() && m instanceof Container box && m.getDeltaMovement().lengthSqr() < 1e-4) return new CarBox.Port(box, s -> true);
        }
        return null;
    }

    /** The train that stands or runs over a rail at a position, or null. For sensors. */
    @Nullable
    public Train trainAt(BlockPos pos) {
        RailGraph.Cell c = net.graph.get(w, pos.getX(), pos.getY(), pos.getZ());
        Train t = c == null ? null : c.user();
        return t != null && t.carOn(c) != null ? t : null;
    }

    // ------------------------------------------------------------------ building trains

    /** Puts a new car on a rail; one that ends up right behind or before a standing train is hitched to it. Null if there is no room. */
    @Nullable
    Train put(BlockPos rail, int facing, Car car) {
        follow(rail);
        RailGraph.Cell c = net.graph.get(w, rail.getX(), rail.getY(), rail.getZ());
        Train t = c == null ? null : net.place(c, facing, car);
        if (t == null) return null;
        CarBox.of(car);
        rails.setDirty();
        Train one = hitch(t);
        return one == null ? t : one;
    }

    /**
     * Builds a whole train at once: the first car on the rail given, the others behind it. For the demo and for commands.
     *
     * @return the train, as long as there was room for it, or null if there was none at all
     */
    @Nullable
    public Train build(BlockPos rail, Direction facing, CarKind... kinds) {
        Train t = null;
        for (CarKind k : kinds) {
            Car car = net.newCar(k);
            if (t == null) {
                follow(rail);
                RailGraph.Cell c = net.graph.get(w, rail.getX(), rail.getY(), rail.getZ());
                t = c == null ? null : net.place(c, Sides.side(facing), car);
                if (t == null) return null;
                continue;
            }
            int way = t.stepWay(t.firstStep());
            RailGraph.Cell behind = t.stepCell(t.firstStep()).link(way & 3);
            Train one = behind == null ? null : net.place(behind, way >> 2 & 3, car), both = one == null ? null : net.couple(t, false);
            if (both == null) {
                if (one != null) net.remove(one);
                break;
            }
            t = both;
        }
        rails.setDirty();
        return t;
    }

    /** The trains whose front is in this world. */
    public List<Train> trains() {
        return net.trains().stream().filter(t -> t.stepCell(t.noseStep()).w == w).toList();
    }

    /** The gun of a gun wagon; null for any other car. */
    @Nullable
    public static WagonGun gun(Car car) {
        CarTurret t = CarBox.of(car).turret;
        return t == null ? null : t.gun;
    }

    /** How whole a car is, 0..1. */
    public static float health(Car car) {
        return CarBox.of(car).health;
    }

    /** What one sees of a car; null where nobody would. */
    @Nullable
    public static CarEntity entity(Car car) {
        return CarBox.of(car).entity;
    }

    /** What is in a car, for whoever fills a train that was just built. */
    public static Container items(Car car) {
        return CarBox.of(car).items;
    }

    /** How a post or signal of ours is doing, and how fast a rail may be run on, in one line; null for any other block. */
    @Nullable
    public static Component describe(ServerLevel level, BlockPos pos, BlockState state) {
        if (state.getBlock() instanceof BaseRailBlock) {
            RailWorld w = of(level);
            double more = 1 + Math.max(0, Teams.research(level, pos).bonus(RailBook.TRAIN_SPEED));
            Component speed = Txt.of("look.now.rail", "Trains: up to %s blocks a second", Math.round(w.net.top(Sides.fast(state), more) * 20)), portal = PortalRails.say(w, pos);
            return portal == null ? speed : Component.empty().append(speed).append(". ").append(portal);
        }
        if (state.getBlock() instanceof SignalBlock) return RailWords.signal(of(level).signalAt(pos));
        return state.getBlock() instanceof StationPostBlock ? RailWords.station(of(level).stationAt(pos)) : null;
    }

    /** What a train is doing, in words. */
    public static Component describe(Train t) {
        return RailWords.status(t);
    }

    /** Hitches a single new car to whatever stands next to it. */
    @Nullable
    private Train hitch(Train t) {
        for (boolean ahead : new boolean[] {true, false}) {
            if (!close(t, ahead)) continue;
            Train one = net.couple(t, ahead);
            if (one != null) return one;
        }
        return null;
    }

    /** New cars only hitch on by themselves where they touch: the spanner does the rest. */
    private boolean close(Train t, boolean ahead) {
        long step = ahead ? t.noseStep() : t.firstStep();
        RailGraph.Cell c = t.stepCell(step);
        int way = t.stepWay(step);
        RailGraph.Cell n = c.link(ahead ? way >> 2 & 3 : way & 3);
        return n != null && n.user() != null && n.user() != t && n.user().speed() == 0;
    }

    /** Reads the track around a rail at once, so that a car can be put on it. */
    private void follow(BlockPos rail) {
        queue(rail);
        for (int n = 600; n > 0 && !fresh.isEmpty(); n--) {
            BlockPos p = fresh.poll();
            queued.remove(Spot.key(p));
            look(p, true);
        }
        net.settle();
    }

    /** Whether a player may change trains and track at a place. */
    static boolean may(Player player, BlockPos at) {
        return may(player, player.level(), at);
    }

    static boolean may(Player player, Level level, BlockPos at) {
        return player.mayBuild() && !player.isSpectator() && level.mayInteract(player, at);
    }

    /** The same for putting something on the track there; also asks the mods that guard land. Once for each time it is done. */
    static boolean mayPut(Player player, BlockPos at) {
        return may(player, at) && (!(player instanceof ServerPlayer p) || Platform.get().mayPlace(p.serverLevel(), at, p));
    }

    /** And for taking something away. */
    static boolean mayTake(Player player, BlockPos at) {
        return may(player, at) && (!(player instanceof ServerPlayer p) || Platform.get().mayBreak(p.serverLevel(), at, p));
    }

    /** A car item used on a car: one more, at the end of the train that is nearer to that car. */
    void hitch(ServerPlayer player, CarEntity at, CarKind kind, ItemStack stack) {
        Train t = at.train();
        Car car = t == null ? null : t.car(at.carId());
        if (car == null || !may(player, at.blockPosition())) return;
        if (t.speed() != 0) {
            say(player, Txt.of("train.moving", "The train has to stand still"));
            return;
        }
        if (!mayPut(player, at.blockPosition())) return;
        int i = t.cars().indexOf(car);
        boolean ahead = i < t.cars().size() - 1 - i;
        long step = ahead ? t.noseStep() : t.firstStep();
        RailGraph.Cell c = t.stepCell(step);
        int way = t.stepWay(step), side = ahead ? way >> 2 & 3 : way & 3;
        RailGraph.Cell n = c.link(side);
        Car made = net.newCar(kind);
        Train one = n == null || t.cars().size() >= RailNet.MOST_CARS ? null : net.place(n, ahead ? side : side + 2 & 3, made);
        if (one == null) {
            say(player, t.cars().size() >= RailNet.MOST_CARS ? Txt.of("train.long", "A train can have %s cars at most", RailNet.MOST_CARS)
                    : Txt.of("train.no_room", "No room there: a car needs two free rails"));
            return;
        }
        CarBox.of(made).owner = player.getUUID();
        if (net.couple(one, !ahead) == null) {
            net.remove(one);
            say(player, Txt.of("train.no_room", "No room there: a car needs two free rails"));
            return;
        }
        stack.consume(1, player);
        Sounds.TRAIN_COUPLE.from(at);
        rails.setDirty();
    }

    /** The spanner on a car: sneaking picks it up; else it unhitches the end that was hit, or hitches what stands close to it. */
    void spanner(ServerPlayer player, CarEntity at) {
        Train t = at.train();
        Car car = t == null ? null : t.car(at.carId());
        if (car == null || !may(player, at.blockPosition())) return;
        if (t.speed() != 0) {
            say(player, Txt.of("train.moving", "The train has to stand still"));
            return;
        }
        if (player.isSecondaryUseActive()) {
            if (!mayTake(player, at.blockPosition())) return;
            CarBox box = CarBox.of(car);
            for (ItemStack s : box.spill()) player.getInventory().placeItemBackInInventory(s);
            if (!player.hasInfiniteMaterials()) player.getInventory().placeItemBackInInventory(CarEntity.item(car.kind));
            Sounds.TRAIN_UNCOUPLE.from(at);
            drop(t, car);
            return;
        }
        // Which end of the car the player stands at, along the track
        rails.ends(t, car, front, back);
        Vec3 eye = player.getEyePosition().add(player.getLookAngle().scale(2));
        boolean ahead = eye.distanceToSqr(front[0], front[1], front[2]) < eye.distanceToSqr(back[0], back[1], back[2]);
        int i = t.cars().indexOf(car), cut = ahead ? i : i + 1;
        Component done;
        Sounds.Sound sound;
        if (cut > 0 && cut < t.cars().size()) {
            Train rest = net.split(t, cut);
            done = rest == null ? Txt.of("train.no_split", "No room to unhitch: the rail before or behind the train has to be free")
                    : Txt.of("train.split", "Unhitched: %s cars here, %s there", t.cars().size(), rest.cars().size());
            sound = rest == null ? Sounds.TOOL_REFUSE : Sounds.TRAIN_UNCOUPLE;
            if (rest != null) free(rest);
        } else {
            Train one = net.couple(t, ahead);
            if (one == null && mayPut(player, at.blockPosition()) && takeCart(t, ahead, player)) one = net.couple(t, ahead);
            done = one == null ? Txt.of("train.nothing", "Nothing to hitch on here. Push the other car closer") : Txt.of("train.hitched", "Hitched: %s cars now", one.cars().size());
            sound = one == null ? Sounds.TOOL_REFUSE : Sounds.TRAIN_COUPLE;
        }
        say(player, done);
        sound.from(at);
        rails.setDirty();
    }

    /** Takes one of the game's minecarts that stands close to an end of the train onto the track as a car. */
    private boolean takeCart(Train t, boolean ahead, ServerPlayer player) {
        long end = ahead ? t.nose() : t.tail();
        if (rails.world(t, end) != this) return false;
        rails.point(t, end, front);
        AABB box = AABB.ofSize(new Vec3(front[0], front[1] + 0.4, front[2]), 3.2, 1.6, 3.2);
        for (AbstractMinecart m : level.getEntitiesOfClass(AbstractMinecart.class, box)) {
            CarKind kind = m instanceof MinecartChest ? CarKind.CHEST_CART : m instanceof MinecartHopper ? CarKind.HOPPER_CART : m.getType() == EntityType.MINECART ? CarKind.CART : null;
            if (kind == null || !m.isAlive() || m.isVehicle()) continue;
            BlockPos p = m.blockPosition();
            RailGraph.Cell c = net.graph.get(w, p.getX(), p.getY(), p.getZ());
            if (c == null) c = net.graph.get(w, p.getX(), p.getY() - 1, p.getZ());
            if (c == null || c.user() != null) continue;
            int way = t.stepWay(ahead ? t.noseStep() : t.firstStep());
            Car car = net.newCar(kind);
            if (net.place(c, ahead ? way >> 2 & 3 : (way & 3) + 2 & 3, car) == null) continue;
            CarBox of = CarBox.of(car);
            of.owner = player.getUUID();
            if (m instanceof AbstractMinecartContainer chest) {
                for (int i = 0; i < Math.min(chest.getContainerSize(), of.items.getContainerSize()); i++) of.items.setItem(i, chest.getItem(i).copy());
                chest.clearContent();
            }
            m.discard();
            return true;
        }
        return false;
    }

    /** A minecart that was unhitched is one of the game's own again. */
    private void free(Train t) {
        if (t.cars().size() != 1 || !t.cars().get(0).kind.vanilla()) return;
        Car car = t.cars().get(0);
        RailWorld to = rails.world(t, car);
        BlockPos p = rails.under(t, car);
        if (to == null || !Chunks.there(to.level, p)) return;
        double x = p.getX() + 0.5, y = p.getY() + 0.0625, z = p.getZ() + 0.5;
        AbstractMinecart cart = switch (car.kind) {
            case CHEST_CART -> new MinecartChest(to.level, x, y, z);
            case HOPPER_CART -> new MinecartHopper(to.level, x, y, z);
            default -> new Minecart(to.level, x, y, z);
        };
        CarBox box = CarBox.of(car);
        if (cart instanceof AbstractMinecartContainer chest) for (int i = 0; i < box.items.getContainerSize(); i++) chest.setItem(i, box.items.removeItemNoUpdate(i));
        drop(t, car);
        to.level.addFreshEntity(cart);
    }

    /** For builder drones: cars that stand and are hurt, each by the rail below its middle. One visit mends a third. */
    static final Mending.Patients PATIENTS = new Mending.Patients() {
        @Override
        public void hurt(ServerLevel level, Consumer<BlockPos> out) {
            each(level, (pos, box) -> out.accept(pos));
        }

        @Override
        public void heal(ServerLevel level, BlockPos pos) {
            each(level, (p, box) -> {
                if (p.equals(pos)) box.mend(0.34f);
            });
        }

        private void each(ServerLevel level, BiConsumer<BlockPos, CarBox> use) {
            RailWorld w = Railway.now(level);
            if (w == null) return;
            for (Train t : w.net.trains()) {
                if (t.speed() > 0) continue;
                for (Car c : t.cars()) {
                    CarBox box = CarBox.of(c);
                    if (box.health < 0.995f && box.entity != null && !box.entity.isRemoved() && box.entity.level() == level) use.accept(w.rails.under(t, c), box);
                }
            }
        }
    };

    /** Somebody hits a car who is no player. */
    void attacked(CarEntity at, boolean broken) {
        Train t = at.train();
        CarBox box = at.box();
        if (t == null || box == null) return;
        Works.alert(level, at.blockPosition(), broken ? Works.Alert.DESTROYED : box.health < 0.25f ? Works.Alert.BADLY_HURT : Works.Alert.TRAIN_ATTACKED,
                Component.literal(t.name).append(", ").append(at.getDisplayName()), rails.team(t));
    }

    /** A car that was broken: what was in it lies around, and what was hitched on behind it stays behind. */
    void wreck(CarEntity at, boolean item) {
        Train t = at.train();
        Car car = t == null ? null : t.car(at.carId());
        if (car == null) {
            at.discard();
            return;
        }
        CarBox box = CarBox.of(car);
        for (ItemStack s : box.spill()) Containers.dropItemStack(level, at.getX(), at.getY() + 0.5, at.getZ(), s);
        if (item && level.getGameRules().getBoolean(GameRules.RULE_DOENTITYDROPS)) at.spawnAtLocation(CarEntity.item(car.kind));
        level.levelEvent(2001, at.blockPosition(), Block.getId(Blocks.IRON_BLOCK.defaultBlockState()));
        Sounds.TRAIN_BREAK.from(at);
        drop(t, car);
    }

    /** Takes a car out of its train and out of the world. */
    private void drop(Train t, Car car) {
        CarBox box = CarBox.of(car);
        net.take(t, car);
        if (box.entity != null) {
            box.entity.ejectPassengers();
            box.entity.discard();
            box.entity = null;
        }
        rails.setDirty();
    }

    private static void say(ServerPlayer player, Component text) {
        player.displayClientMessage(text, true);
    }
}

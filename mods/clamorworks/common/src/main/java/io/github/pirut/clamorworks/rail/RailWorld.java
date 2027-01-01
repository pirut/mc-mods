package io.github.pirut.clamorworks.rail;

import io.github.pirut.clamorworks.Clamorworks;
import io.github.pirut.clamorworks.core.Fluid;
import io.github.pirut.clamorworks.core.Research;
import io.github.pirut.clamorworks.core.book.RailBook;
import io.github.pirut.clamorworks.core.rail.Car;
import io.github.pirut.clamorworks.core.rail.CarKind;
import io.github.pirut.clamorworks.core.rail.RailGraph;
import io.github.pirut.clamorworks.core.rail.RailNet;
import io.github.pirut.clamorworks.core.rail.Stop;
import io.github.pirut.clamorworks.core.rail.Train;
import io.github.pirut.clamorworks.logistics.FluidGrid;
import io.github.pirut.clamorworks.machine.TechState;
import io.github.pirut.clamorworks.machine.Txt;
import io.github.pirut.clamorworks.skarn.Din;
import io.github.pirut.clamorworks.skarn.SkarnEntity;
import io.github.pirut.clamorworks.world.Chunks;
import io.github.pirut.clamorworks.world.ItemPort;
import io.github.pirut.clamorworks.world.Step;
import io.github.pirut.clamorworks.world.Works;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.WeakHashMap;
import javax.annotation.Nullable;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.RegistryAccess;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.level.TicketType;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.Mth;
import net.minecraft.util.datafix.DataFixTypes;
import net.minecraft.world.Container;
import net.minecraft.world.Containers;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.damagesource.DamageType;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.vehicle.AbstractMinecart;
import net.minecraft.world.entity.vehicle.AbstractMinecartContainer;
import net.minecraft.world.entity.vehicle.Minecart;
import net.minecraft.world.entity.vehicle.MinecartChest;
import net.minecraft.world.entity.vehicle.MinecartHopper;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.GameRules;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.BaseRailBlock;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.DetectorRailBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.saveddata.SavedData;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

/**
 * The trains of one level: {@link RailNet} decides where they go, this ties it to the world. Track, trains and what is in them are saved here, so trains
 * also run where no chunk is loaded. Rails are found by following the track from every train and post, and looked at again and again for changes. Server
 * thread only.
 */
public final class RailWorld extends SavedData implements RailNet.Host {
    private static final String NAME = "clamorworks_rail";
    private static final Map<ServerLevel, RailWorld> ALL = new IdentityHashMap<>();
    private static final ResourceKey<DamageType> RUN_OVER = ResourceKey.create(Registries.DAMAGE_TYPE, Clamorworks.id("run_over"));
    private static final TicketType<ChunkPos> TICKET = TicketType.create("clamorworks_train", Comparator.comparingLong(ChunkPos::toLong), 120);
    /** How often chunks are asked for again, in ticks. */
    private static final int TICKET_EVERY = 50;
    /** Blocks before its station at which a train has the land there loaded. */
    private static final double APPROACH = 110;
    /** An engine is low on fuel when it has less than this left, in ticks of full work: eight pieces of coal. */
    private static final int LOW_FUEL = 8 * 1600;
    /** What one pipe connection moves into or out of a standing train, each tick. */
    private static final int FLOW = 40;

    final ServerLevel level;
    public final RailNet net = new RailNet(this);

    // Looking at rails
    private long[] known = {};
    private int at;
    private final ArrayDeque<BlockPos> fresh = new ArrayDeque<>();
    private final LongOpenHashSet queued = new LongOpenHashSet();
    /** Detector rails that were held down when nobody could let go of them: their chunk was not loaded, or the world was closed. */
    private final LongOpenHashSet stuck = new LongOpenHashSet();
    /** Junctions that were set while their chunk was not loaded. */
    private final LongOpenHashSet owed = new LongOpenHashSet();

    /** What is known about one train on this side. */
    private static final class Link {
        long nose = Long.MIN_VALUE;
        int relaid, cars;
        boolean moving;
        /** On its way by itself. */
        boolean bound;
        /** For each player who sees it: how the track was numbered, up to which step they know it, and what the list of cars was. */
        final Map<ServerPlayer, long[]> told = new HashMap<>();
        String status = "";
        /** Detector rails it holds down, and the cars it had when that was seen to. */
        final Set<BlockPos> pressed = new LinkedHashSet<>();
        int felt;
        /** Who it ran into, and when: nobody is hit again in the next moment. */
        final Map<Entity, Long> hits = new WeakHashMap<>();
        int hint;
        /** A player rides on it. */
        boolean ridden;
    }

    private final Map<Integer, Link> links = new HashMap<>();
    private final double[] front = new double[3], back = new double[3];
    private final float[] inside = new float[3];

    /** A saved railway that made no sense to this version: nothing of it is thrown away. */
    @Nullable
    private CompoundTag unread;

    private RailWorld(ServerLevel level) {
        this.level = level;
    }

    public static RailWorld of(ServerLevel level) {
        RailWorld w = ALL.get(level);
        if (w == null) ALL.put(level, w = level.getDataStorage().computeIfAbsent(factory(level), NAME));
        return w;
    }

    private static SavedData.Factory<RailWorld> factory(ServerLevel level) {
        return new SavedData.Factory<>(() -> new RailWorld(level), (tag, registries) -> load(level, tag, registries), DataFixTypes.LEVEL);
    }

    /** Wakes the trains of every level that has any. */
    static void started(MinecraftServer server) {
        for (ServerLevel l : server.getAllLevels()) {
            if (ALL.containsKey(l)) continue;
            RailWorld w = l.getDataStorage().get(factory(l), NAME);
            if (w != null) ALL.put(l, w);
        }
    }

    static void tickAll(MinecraftServer server) {
        if (!server.tickRateManager().runsNormally()) return;
        for (RailWorld w : List.copyOf(ALL.values())) w.tick();
    }

    static void clear() {
        ALL.clear();
    }

    // ------------------------------------------------------------------ every tick

    private void tick() {
        long time = level.getGameTime();
        scan();
        if (time % 100 == 0) {
            Research r = TechState.get(level.getServer()).research();
            net.top = 1 + Math.max(0, r.bonus(RailBook.TRAIN_SPEED));
            net.pull = 1 + Math.max(0, r.bonus(RailBook.TRAIN_PULL));
            net.brakes = 1 + Math.max(0, r.bonus(RailBook.TRAIN_BRAKE));
        }
        if (time % 20 == 0) release();
        if (net.trains().isEmpty()) {
            if (net.graph.signals().isEmpty() && net.graph.stations().isEmpty()) {
                // Nobody needs to know this track any more
                if (net.graph.size() > 0) {
                    for (RailGraph.Cell c : new ArrayList<>(net.graph.cells())) net.graph.remove(c.x, c.y, c.z);
                    net.settle();
                    setDirty();
                }
                return;
            }
            net.tick();
            lights(time);
            return;
        }
        for (Train t : net.trains()) {
            Link link = links.computeIfAbsent(t.id, k -> new Link());
            drivers(t, link);
            if (link.ridden) land(t);
            loads(t);
        }
        net.tick();
        lights(time);
        if (time % 5 == 0) fluids();
        boolean tickets = time % TICKET_EVERY == 0;
        LongOpenHashSet chunks = time % 10 == 0 && RailConfig.load != RailConfig.Load.NEVER ? new LongOpenHashSet() : null;
        for (Train t : new ArrayList<>(net.trains())) {
            Link link = links.computeIfAbsent(t.id, k -> new Link());
            place(t, link, time);
            if (t.speed() > 0) {
                ahead(t);
                run(t, link, time);
            }
            if (time % 4 == 0 || t.speed() > 0.3) press(t, link);
            if (t.auto() && t.speed() > 0) {
                link.bound = true;
            } else if (link.bound && t.auto() && t.mood() == io.github.pirut.clamorworks.core.rail.Mood.LOADING) {
                link.bound = false;
                Step.TRAIN.all(level.getServer());
            }
            if ((time + t.id) % 4 == 0 || link.moving != t.speed() > 0) tell(t, link);
            if ((time + t.id) % 40 == 0) warn(t);
            if (chunks != null && (tickets || link.ridden)) chunks(t, link, chunks);
        }
        setDirty();
    }

    // ------------------------------------------------------------------ rails

    /** Looks at the track from here on, as far as it goes. */
    void explore(BlockPos pos) {
        for (int dx = -1; dx <= 1; dx++) for (int dy = -1; dy <= 1; dy++) for (int dz = -1; dz <= 1; dz++) queue(pos.offset(dx, dy, dz));
    }

    private void queue(BlockPos pos) {
        if (queued.add(pos.asLong())) fresh.add(pos.immutable());
    }

    private void scan() {
        int size = net.graph.size();
        if (size > 0) {
            if (at >= known.length) {
                known = new long[size];
                at = 0;
                int i = 0;
                for (RailGraph.Cell c : net.graph.cells()) known[i++] = BlockPos.asLong(c.x, c.y, c.z);
            }
            for (int n = Math.min(400, 24 + size / 80); n > 0 && at < known.length; n--) look(BlockPos.of(known[at++]), false);
        }
        for (int n = 500; n > 0 && !fresh.isEmpty(); n--) {
            BlockPos p = fresh.poll();
            queued.remove(p.asLong());
            look(p, true);
        }
    }

    private void look(BlockPos p, boolean add) {
        if (!Chunks.there(level, p)) return;
        BlockState state = level.getBlockState(p);
        RailGraph.Cell c = net.graph.get(p.getX(), p.getY(), p.getZ());
        int shape = Sides.shape(state);
        if (shape < 0) {
            if (c != null && net.graph.remove(p.getX(), p.getY(), p.getZ())) setDirty();
            return;
        }
        if (c == null && !add) return;
        boolean bendy = Sides.bendy(state), fast = Sides.fast(state);
        if (c != null && c.fast() == fast && c.bendy() == bendy && c.shape() != shape && owed.remove(p.asLong())) {
            bent(c);
            return;
        }
        if (c != null && c.shape() == shape) owed.remove(p.asLong());
        if (net.graph.put(p.getX(), p.getY(), p.getZ(), shape, bendy, fast)) setDirty();
        c = net.graph.get(p.getX(), p.getY(), p.getZ());
        for (int side = 0; side < 4; side++) {
            if (c.link(side) != null) continue;
            BlockPos q = p.relative(Sides.direction(side));
            for (int dy = 1; dy >= -1; dy--) {
                BlockPos n = q.offset(0, dy, 0);
                if (net.graph.get(n.getX(), n.getY(), n.getZ()) == null && Chunks.there(level, n) && level.getBlockState(n).getBlock() instanceof BaseRailBlock) queue(n);
            }
        }
    }

    /** The next few rails a moving train comes to are looked at every tick: nobody rides over a gap. */
    private void ahead(Train t) {
        long from = t.noseStep() + 1, to = Math.min(t.endStep(), from + 3 + (long) Math.ceil(t.speed() * 2));
        for (long i = from; i < to; i++) {
            RailGraph.Cell c = t.stepCell(i);
            BlockPos p = new BlockPos(c.x, c.y, c.z);
            if (Chunks.there(level, p) && !(level.getBlockState(p).getBlock() instanceof BaseRailBlock)) net.graph.remove(c.x, c.y, c.z);
        }
    }

    @Override
    public void bent(RailGraph.Cell c) {
        BlockPos p = new BlockPos(c.x, c.y, c.z);
        if (!Chunks.there(level, p)) {
            owed.add(p.asLong());
            return;
        }
        BlockState s = level.getBlockState(p);
        if (s.getBlock() instanceof BaseRailBlock rail && !rail.isStraight()) {
            level.setBlock(p, s.setValue(rail.getShapeProperty(), Sides.shape(c.shape())), Block.UPDATE_CLIENTS | Block.UPDATE_KNOWN_SHAPE);
            level.playSound(null, p, SoundEvents.LEVER_CLICK, SoundSource.BLOCKS, 0.25f, 0.6f);
        }
    }

    /** Detector rails feel our cars as they do minecarts. */
    private void press(Train t, Link link) {
        if (t.speed() == 0 && !link.pressed.isEmpty() && link.felt == link.cars) return;
        link.felt = link.cars;
        Set<BlockPos> now = new LinkedHashSet<>();
        for (long i = t.firstStep(); i <= t.noseStep(); i++) {
            RailGraph.Cell c = t.stepCell(i);
            if (c.bendy()) continue;
            BlockPos p = new BlockPos(c.x, c.y, c.z);
            if (Chunks.there(level, p, 2) && level.getBlockState(p).getBlock() instanceof DetectorRailBlock) now.add(p);
        }
        for (BlockPos p : now) if (link.pressed.add(p)) press(p, true);
        link.pressed.removeIf(p -> {
            if (now.contains(p)) return false;
            press(p, false);
            return true;
        });
    }

    /** Lets go of what trains held down that are gone, and of what could not be let go of at the time. */
    private void release() {
        links.entrySet().removeIf(e -> {
            if (net.train(e.getKey()) != null) return false;
            for (BlockPos p : e.getValue().pressed) press(p, false);
            return true;
        });
        if (stuck.isEmpty()) return;
        for (long k : stuck.toLongArray()) {
            BlockPos p = BlockPos.of(k);
            if (!Chunks.there(level, p, 2) || trainAt(p) != null) continue;
            stuck.remove(k);
            press(p, false);
        }
        setDirty();
    }

    private void press(BlockPos p, boolean down) {
        // It tells its neighbours: they have to be there too
        if (!Chunks.there(level, p, 2)) {
            if (!down) stuck.add(p.asLong());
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
        RailGraph.Signal s = net.graph.signal(pos.getX(), pos.getY(), pos.getZ(), Sides.side(state.getValue(SignalBlock.FACING).getOpposite()),
                block.chain ? RailGraph.CHAIN : RailGraph.PLAIN);
        s.shut = state.getValue(SignalBlock.POWERED) || s.shut && SignalBlock.Cable.holds(level, pos);
        explore(pos);
        setDirty();
    }

    void signalGone(BlockPos pos) {
        net.graph.removeSignal(pos.getX(), pos.getY(), pos.getZ());
        setDirty();
    }

    @Nullable
    RailGraph.Signal signalAt(BlockPos pos) {
        return net.graph.signalAt(pos.getX(), pos.getY(), pos.getZ());
    }

    /** Shows the lights on the posts. Posts where nobody is are seen to once they are loaded. */
    private void lights(long time) {
        for (RailGraph.Signal s : net.changed) light(s);
        net.changed.clear();
        int turn = (int) (time % 40), i = 0;
        List<RailGraph.Signal> gone = null;
        for (RailGraph.Signal s : net.graph.signals()) {
            if (i++ % 40 != turn) continue;
            BlockPos p = new BlockPos(s.x, s.y, s.z);
            if (!Chunks.there(level, p)) continue;
            BlockState state = level.getBlockState(p);
            if (state.getBlock() instanceof SignalBlock) {
                s.shut = state.getValue(SignalBlock.POWERED) || SignalBlock.Cable.holds(level, p);
                light(s);
            } else {
                if (gone == null) gone = new ArrayList<>();
                gone.add(s);
            }
        }
        if (gone != null) for (RailGraph.Signal s : gone) signalGone(new BlockPos(s.x, s.y, s.z));
    }

    private void light(RailGraph.Signal s) {
        BlockPos p = new BlockPos(s.x, s.y, s.z);
        if (!Chunks.there(level, p)) return;
        BlockState state = level.getBlockState(p);
        if (!(state.getBlock() instanceof SignalBlock)) return;
        SignalBlock.Lamp want = SignalBlock.Lamp.of(s.light);
        if (state.getValue(SignalBlock.LIGHT) == want) return;
        level.setBlock(p, state.setValue(SignalBlock.LIGHT, want), Block.UPDATE_CLIENTS);
        level.updateNeighbourForOutputSignal(p, state.getBlock());
    }

    /** A post was put up, loaded or changed. */
    RailGraph.Station station(BlockPos pos, int travel, String name, int color, int limit) {
        RailGraph.Station s = net.graph.stationAt(pos.getX(), pos.getY(), pos.getZ());
        if (s == null) {
            s = net.graph.station(pos.getX(), pos.getY(), pos.getZ(), travel);
            s.name = name;
        } else {
            net.graph.station(pos.getX(), pos.getY(), pos.getZ(), travel);
            net.rename(s, name);
        }
        s.color = color;
        s.limit = limit;
        explore(pos);
        setDirty();
        return s;
    }

    void stationGone(BlockPos pos) {
        net.removeStation(pos.getX(), pos.getY(), pos.getZ());
        setDirty();
    }

    @Nullable
    RailGraph.Station stationAt(BlockPos pos) {
        return net.graph.stationAt(pos.getX(), pos.getY(), pos.getZ());
    }

    /** Every station's name once, in alphabetical order. */
    List<String> stationNames() {
        return net.graph.stations().stream().map(s -> s.name).filter(n -> !n.isEmpty()).distinct().sorted(String.CASE_INSENSITIVE_ORDER).toList();
    }

    // ------------------------------------------------------------------ what is in the cars

    @Override
    public int fuel(Train train, Car engine) {
        int ticks = burn(CarBox.of(engine), engine);
        // Engines of one train share
        for (Car c : train.cars()) if (ticks == 0 && c.kind == CarKind.ENGINE && c != engine) ticks = burn(CarBox.of(c), engine);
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
    private int burn(CarBox box, Car engine) {
        for (int i = 0; i < box.items.getContainerSize(); i++) {
            ItemStack s = box.items.getItem(i);
            int ticks = CarBox.fuel(s);
            if (ticks <= 0) continue;
            double heat = CarBox.heat(s);
            engine.pull = 1 + 0.3 * heat;
            engine.top = 1 + 0.15 * heat;
            Works.used(level, s.getItem(), 1);
            Item left = s.getItem().getCraftingRemainingItem();
            s.shrink(1);
            if (s.isEmpty() && left != null) box.items.setItem(i, new ItemStack(left));
            box.items.setChanged();
            return ticks;
        }
        return 0;
    }

    /** Tells the train how full its cars are. */
    private void loads(Train t) {
        boolean touched = false;
        for (Car c : t.cars()) {
            CarBox box = CarBox.of(c);
            // Small dents are hammered out on the way
            if (box.health < 1 && level.getGameTime() % 20 == 0) box.health = Math.min(1, box.health + 0.004f);
            if (box.gun != null) box.gun.tick(level, t, this);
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
            BlockPos p = new BlockPos(s.x, s.y, s.z);
            if (t == null || !t.standing() || !Chunks.there(level, p) || !(level.getBlockEntity(p) instanceof StationPostBlockEntity post)) continue;
            Stop stop = t.stops().isEmpty() ? null : t.stops().get(Math.min(t.stop(), t.stops().size() - 1));
            boolean out = post.pipes() == StationPostBlockEntity.EMPTY || post.pipes() == StationPostBlockEntity.BY_ROUTE && stop != null && stop.leave == Stop.Leave.EMPTY;
            FluidGrid grid = FluidGrid.of(level);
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

    /** For arms: the car of a standing train over this block or the one below it, or a minecart of the game's own with a chest. */
    @Nullable
    static ItemPort portAt(Level level, BlockPos pos) {
        if (!(level instanceof ServerLevel server)) return null;
        RailWorld w = ALL.get(server);
        if (w != null) {
            for (int down = 0; down <= 1; down++) {
                RailGraph.Cell c = w.net.graph.get(pos.getX(), pos.getY() - down, pos.getZ());
                Train t = c == null ? null : c.user();
                if (t == null || !t.standing()) continue;
                Car car = t.carOn(c);
                return car == null ? null : CarBox.of(car).port();
            }
        }
        if (!(level.getBlockState(pos).getBlock() instanceof BaseRailBlock)) return null;
        for (AbstractMinecart m : level.getEntitiesOfClass(AbstractMinecart.class, new AABB(pos))) {
            if (m.isAlive() && m instanceof Container box && m.getDeltaMovement().lengthSqr() < 1e-4) return new CarBox.Port(box, false);
        }
        return null;
    }

    /** The train that stands or runs over a rail at a position, or null. For sensors. */
    @Nullable
    public Train trainAt(BlockPos pos) {
        RailGraph.Cell c = net.graph.get(pos.getX(), pos.getY(), pos.getZ());
        Train t = c == null ? null : c.user();
        return t != null && t.carOn(c) != null ? t : null;
    }

    // ------------------------------------------------------------------ cars in the world

    /** Where a place on a train's track is, under it or before it. */
    private void point(Train t, long at, double[] to) {
        long i = t.noseStep();
        while (i > t.firstStep() && t.stepStart(i) > at) i--;
        while (i + 1 < t.endStep() && t.stepStart(i + 1) <= at) i++;
        RailGraph.Cell c = t.stepCell(i);
        int way = t.stepWay(i), in = way & 3, out = way >> 2 & 3, climb = way >> 4 & 3;
        double length = (in ^ out) != 2 ? RailGraph.CURVE : climb != 0 ? RailGraph.SLOPE : RailGraph.BLOCK;
        TrainView.sample(c.x, c.y, c.z, in, out, climb, (at - t.stepStart(i)) / length, inside, to);
    }

    /** The rail under the middle of a car. */
    private BlockPos under(Train t, Car car) {
        long at = t.nose() - t.offset(car) - car.kind.length / 2;
        point(t, at, front);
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
            CarBox box = CarBox.of(c);
            long middle = at - c.kind.length / 2, axle = (long) ((c.kind.vanilla() ? CarEntity.CART_AXLE : CarEntity.AXLE) * RailGraph.BLOCK);
            at -= c.kind.length;
            point(t, middle + axle, front);
            point(t, middle - axle, back);
            BlockPos here = BlockPos.containing((front[0] + back[0]) / 2, (front[1] + back[1]) / 2, (front[2] + back[2]) / 2);
            CarEntity e = box.entity;
            if (e != null && (e.isRemoved() || !Chunks.there(level, here) && !e.isVehicle())) {
                if (!e.isRemoved()) e.discard();
                box.entity = e = null;
            }
            if (e == null) {
                if (!level.isPositionEntityTicking(here)) continue;
                e = RailContent.type(c.kind).create(level);
                if (e == null) continue;
                box.entity = e;
                e.show(t, c, box);
                e.put(front, back, c.flipped);
                e.setOldPosAndRot();
                if (!level.addFreshEntity(e)) box.entity = null;
                continue;
            }
            e.show(t, c, box);
            e.put(front, back, c.flipped);
        }
    }

    /** Everything a moving train does to others. */
    private void run(Train t, Link link, long time) {
        Car first = t.cars().get(0);
        CarEntity nose = CarBox.of(first).entity;
        if (time % 20 == 0) Din.emit(level, under(t, first), 1.5 * t.speed() / Train.PLAIN);
        if (nose == null) return;
        // All the way from where the front was a tick ago to where it will be in the next one, looked at every half block: it may be three blocks in a tick
        double v = t.speed();
        long from = Math.max(t.nose() - (long) (v * RailGraph.BLOCK), t.stepStart(t.firstStep()) + RailGraph.BLOCK / 2), to = t.nose() + (long) ((v + 0.1) * RailGraph.BLOCK);
        int n = 2 + (int) ((to - from) * 2 / RailGraph.BLOCK);
        AABB[] spots = new AABB[n];
        Vec3[] ways = new Vec3[n];
        AABB all = null;
        for (int i = 0; i < n; i++) {
            long at = Math.min(t.stepStart(t.endStep() - 1) + RailGraph.CURVE, from + (to - from) * i / (n - 1));
            point(t, at, front);
            point(t, at - RailGraph.BLOCK / 2, back);
            spots[i] = new AABB(front[0] - 0.55, front[1], front[2] - 0.55, front[0] + 0.55, front[1] + 1.4, front[2] + 0.55);
            ways[i] = new Vec3(front[0] - back[0], 0, front[2] - back[2]).normalize();
            all = all == null ? spots[i] : all.minmax(spots[i]);
        }
        for (Entity e : level.getEntities(nose, all, e -> e.isAlive() && !(e instanceof CarEntity) && !(e.getVehicle() instanceof CarEntity) && !e.isSpectator())) {
            for (int i = n - 1; i >= 0; i--) {
                if (!spots[i].intersects(e.getBoundingBox())) continue;
                Long last = link.hits.get(e);
                if (last != null && time - last < 10) break;
                link.hits.put(e, time);
                hit(t, e, ways[i], spots[i].getCenter(), v);
                break;
            }
        }
    }

    private void hit(Train t, Entity e, Vec3 way, Vec3 at, double v) {
        if (e instanceof AbstractMinecart cart) {
            // A loose cart is knocked along, and breaks if it is hit hard
            if (v > 0.45) cart.hurt(source(t, e), 12);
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
            if (l.hurt(source(t, e), harm) && !l.isAlive()) weight *= 0.3f;
            // Big ones slow it down, and dent the car in front
            t.slow(Math.min(0.5, weight / 400));
            if (weight > 60) dent(t, Math.min(6, weight / 50));
        }
        // Thrown, but not out of sight
        v = Math.min(v, 1.1);
        l.push(way.x * v * 0.7 + out.x * (0.15 + v * 0.6), 0.1 + v * 0.35, way.z * v * 0.7 + out.z * (0.15 + v * 0.6));
        l.hurtMarked = true;
    }

    private DamageSource source(Train t, Entity hit) {
        CarEntity car = CarBox.of(t.cars().get(0)).entity;
        Entity driver = car == null ? null : car.getFirstPassenger();
        return new DamageSource(level.registryAccess().registryOrThrow(Registries.DAMAGE_TYPE).getHolderOrThrow(RUN_OVER), car, driver);
    }

    private void dent(Train t, float by) {
        CarBox box = CarBox.of(t.cars().get(0));
        // Never wrecked by what it runs over, only left weak
        box.health = Math.max(0.05f, box.health - by / 48);
    }

    private void drivers(Train t, Link link) {
        link.ridden = false;
        for (Car c : t.cars()) {
            CarBox box = CarBox.of(c);
            if (box.entity == null || !(box.entity.getFirstPassenger() instanceof Player p)) continue;
            link.ridden = true;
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
        Works.alert(level, under(t, t.cars().get(0)), t.mood() == io.github.pirut.clamorworks.core.rail.Mood.NO_FUEL ? Works.Alert.NO_FUEL : Works.Alert.TRAIN_STUCK,
                Component.literal(t.name).append(": ").append(RailWords.status(t)));
    }

    // ------------------------------------------------------------------ chunks

    private void chunks(Train t, Link link, LongOpenHashSet chunks) {
        if (link.ridden && t.speed() > 0) way(t, 4, chunks);
        if (!t.auto()) return;
        boolean always = RailConfig.load == RailConfig.Load.ALWAYS;
        if (always || t.station() != null) {
            for (Car c : t.cars()) keep(under(t, c), chunks);
            if (always && t.speed() > 0 && !link.ridden) way(t, 3.5, chunks);
        }
        RailGraph.Station goal = t.goal();
        if (goal == null || goal.cell() == null) return;
        point(t, t.nose(), front);
        // Fast ones are there before the land is asked for again
        if (Math.hypot(goal.x - front[0], goal.z - front[2]) > APPROACH + t.speed() * 80) return;
        BlockPos p = new BlockPos(goal.x, goal.y, goal.z);
        for (double back = 0; back < t.length() + 8; back += 8) keep(p.relative(Sides.direction(goal.dir).getOpposite(), (int) back), chunks);
    }

    /** Keeps the land along a train's way loaded for as far as it gets in some seconds. */
    private void way(Train t, double seconds, LongOpenHashSet chunks) {
        int[] n = {0};
        net.ahead(t, 24 + (int) (t.speed() * 20 * seconds), c -> {
            if (n[0]++ % 12 == 0) keep(new BlockPos(c.x, c.y, c.z), chunks);
        });
    }

    /** With a player on board a train doesn't run into land that isn't there yet: it slows down until it is. */
    private void land(Train t) {
        int[] n = {0, -1};
        long[] last = {Long.MIN_VALUE};
        net.ahead(t, (int) net.stopping(t) + 8, c -> {
            int i = n[0]++;
            long chunk = ChunkPos.asLong(c.x >> 4, c.z >> 4);
            if (n[1] >= 0 || chunk == last[0]) return;
            last[0] = chunk;
            if (!level.isPositionEntityTicking(new BlockPos(c.x, c.y, c.z))) n[1] = i;
        });
        if (n[1] >= 0) net.stopWithin(t, n[1] * 0.78 - 3);
    }

    private void keep(BlockPos pos, LongOpenHashSet chunks) {
        ChunkPos c = new ChunkPos(pos);
        if (chunks.size() >= RailConfig.cap || !chunks.add(c.toLong())) return;
        level.getChunkSource().addRegionTicket(TICKET, c, 2, c);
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
            boolean all = knows == null || knows[0] != t.relaid() || knows[2] != link.cars;
            if (!all && !link.moving && !was && !news && knows[1] >= end) continue;
            long from = all ? t.firstStep() : Math.max(knows[1], t.firstStep());
            CompoundTag tag = TrainView.write(t, all, from, end);
            if (all || news) tag.putString("t", status);
            RailMsg.view(p, tag);
            if (knows == null) link.told.put(p, knows = new long[3]);
            knows[0] = t.relaid();
            knows[1] = Math.max(from, end);
            knows[2] = link.cars;
        }
    }

    /** For the Works Map: the track, and every train with the way it goes. */
    static void marks(ServerLevel level, Works.MapSink out) {
        RailWorld w = ALL.get(level);
        if (w == null) return;
        // Straight runs as one line each, towards the east and the south
        for (RailGraph.Cell c : w.net.graph.cells()) {
            for (int side = 1; side <= 2; side++) {
                if (c.link(side) == null || c.link(side + 2 & 3) != null) continue;
                RailGraph.Cell e = c;
                while (e.link(side) != null && e.link(side) != c) e = e.link(side);
                if (out.sees(c.x, c.z) || out.sees(e.x, e.z) || out.sees((c.x + e.x) / 2.0, (c.z + e.z) / 2.0)) out.line(c.x + 0.5, c.z + 0.5, e.x + 0.5, e.z + 0.5, 0xFF8A7F72);
            }
        }
        for (RailGraph.Station s : w.net.graph.stations()) if (out.sees(s.x, s.z)) out.mark(s.x + 0.5, s.z + 0.5, Float.NaN, 0xFF000000 | s.color, Component.literal(s.name));
        for (Train t : w.net.trains()) {
            w.point(t, t.nose(), w.front);
            w.point(t, t.nose() - RailGraph.BLOCK, w.back);
            if (!out.sees(w.front[0], w.front[2])) continue;
            float yaw = (float) (Mth.atan2(w.back[0] - w.front[0], w.front[2] - w.back[2]) * Mth.RAD_TO_DEG);
            out.mark(w.front[0], w.front[2], yaw, t.mood().trouble() ? 0xFFE0603A : 0xFFE9A17C, Component.literal(t.name).append(": ").append(RailWords.status(t)));
        }
    }

    // ------------------------------------------------------------------ building trains

    /** Puts a new car on a rail; one that ends up right behind or before a standing train is hitched to it. Null if there is no room. */
    @Nullable
    Train put(BlockPos rail, int facing, Car car) {
        follow(rail);
        RailGraph.Cell c = net.graph.get(rail.getX(), rail.getY(), rail.getZ());
        Train t = c == null ? null : net.place(c, facing, car);
        if (t == null) return null;
        CarBox.of(car);
        setDirty();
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
                RailGraph.Cell c = net.graph.get(rail.getX(), rail.getY(), rail.getZ());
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
        setDirty();
        return t;
    }

    /** What is in a car, for whoever fills a train that was just built. */
    public static Container items(Car car) {
        return CarBox.of(car).items;
    }

    /** How a post or signal of ours is doing, and how fast a rail may be run on, in one line; null for any other block. */
    @Nullable
    public static Component describe(ServerLevel level, BlockPos pos, BlockState state) {
        if (state.getBlock() instanceof BaseRailBlock) {
            return Txt.of("look.now.rail", "Trains: up to %s blocks a second", Math.round(of(level).net.top(Sides.fast(state)) * 20));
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
            queued.remove(p.asLong());
            look(p, true);
        }
        net.settle();
    }

    /** Whether a player may change trains and track at a place. */
    static boolean may(Player player, BlockPos at) {
        return player.mayBuild() && !player.isSpectator() && player.level().mayInteract(player, at);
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
        CarBox.of(made);
        if (net.couple(one, !ahead) == null) {
            net.remove(one);
            say(player, Txt.of("train.no_room", "No room there: a car needs two free rails"));
            return;
        }
        stack.consume(1, player);
        level.playSound(null, at.getX(), at.getY(), at.getZ(), SoundEvents.CHAIN_PLACE, SoundSource.NEUTRAL, 1, 0.8f);
        setDirty();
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
            CarBox box = CarBox.of(car);
            for (int i = 0; i < box.items.getContainerSize(); i++) {
                ItemStack s = box.items.removeItemNoUpdate(i);
                if (!s.isEmpty()) player.getInventory().placeItemBackInInventory(s);
            }
            if (box.gun != null) player.getInventory().placeItemBackInInventory(box.gun.core.empty());
            if (!player.hasInfiniteMaterials()) player.getInventory().placeItemBackInInventory(CarEntity.item(car.kind));
            level.playSound(null, at.getX(), at.getY(), at.getZ(), SoundEvents.ARMOR_EQUIP_IRON.value(), SoundSource.NEUTRAL, 1, 0.8f);
            drop(t, car);
            return;
        }
        // Which end of the car the player stands at, along the track
        long middle = t.nose() - t.offset(car) - car.kind.length / 2;
        point(t, middle + RailGraph.BLOCK / 2, front);
        point(t, middle - RailGraph.BLOCK / 2, back);
        Vec3 eye = player.getEyePosition().add(player.getLookAngle().scale(2));
        boolean ahead = eye.distanceToSqr(front[0], front[1], front[2]) < eye.distanceToSqr(back[0], back[1], back[2]);
        int i = t.cars().indexOf(car), cut = ahead ? i : i + 1;
        Component done;
        if (cut > 0 && cut < t.cars().size()) {
            Train rest = net.split(t, cut);
            done = rest == null ? Txt.of("train.no_split", "No room to unhitch: the rail before or behind the train has to be free")
                    : Txt.of("train.split", "Unhitched: %s cars here, %s there", t.cars().size(), rest.cars().size());
            if (rest != null) free(rest);
        } else {
            Train one = net.couple(t, ahead);
            if (one == null && takeCart(t, ahead)) one = net.couple(t, ahead);
            done = one == null ? Txt.of("train.nothing", "Nothing to hitch on here. Push the other car closer") : Txt.of("train.hitched", "Hitched: %s cars now", one.cars().size());
        }
        say(player, done);
        level.playSound(null, at.getX(), at.getY(), at.getZ(), SoundEvents.CHAIN_PLACE, SoundSource.NEUTRAL, 1, 0.8f);
        setDirty();
    }

    /** Takes one of the game's minecarts that stands close to an end of the train onto the track as a car. */
    private boolean takeCart(Train t, boolean ahead) {
        point(t, ahead ? t.nose() : t.tail(), front);
        AABB box = AABB.ofSize(new Vec3(front[0], front[1] + 0.4, front[2]), 3.2, 1.6, 3.2);
        for (AbstractMinecart m : level.getEntitiesOfClass(AbstractMinecart.class, box)) {
            CarKind kind = m instanceof MinecartChest ? CarKind.CHEST_CART : m instanceof MinecartHopper ? CarKind.HOPPER_CART : m.getType() == EntityType.MINECART ? CarKind.CART : null;
            if (kind == null || !m.isAlive() || m.isVehicle()) continue;
            BlockPos p = m.blockPosition();
            RailGraph.Cell c = net.graph.get(p.getX(), p.getY(), p.getZ());
            if (c == null) c = net.graph.get(p.getX(), p.getY() - 1, p.getZ());
            if (c == null || c.user() != null) continue;
            int way = t.stepWay(ahead ? t.noseStep() : t.firstStep());
            Car car = net.newCar(kind);
            if (net.place(c, ahead ? way >> 2 & 3 : (way & 3) + 2 & 3, car) == null) continue;
            CarBox of = CarBox.of(car);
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
        BlockPos p = under(t, car);
        if (!Chunks.there(level, p)) return;
        double x = p.getX() + 0.5, y = p.getY() + 0.0625, z = p.getZ() + 0.5;
        AbstractMinecart cart = switch (car.kind) {
            case CHEST_CART -> new MinecartChest(level, x, y, z);
            case HOPPER_CART -> new MinecartHopper(level, x, y, z);
            default -> new Minecart(level, x, y, z);
        };
        CarBox box = CarBox.of(car);
        if (cart instanceof AbstractMinecartContainer chest) for (int i = 0; i < box.items.getContainerSize(); i++) chest.setItem(i, box.items.removeItemNoUpdate(i));
        drop(t, car);
        level.addFreshEntity(cart);
    }

    /** A car that was broken: what was in it lies around. */
    void wreck(CarEntity at, boolean item, boolean alert) {
        Train t = at.train();
        Car car = t == null ? null : t.car(at.carId());
        if (car == null) {
            at.discard();
            return;
        }
        CarBox box = CarBox.of(car);
        Containers.dropContents(level, at, box.items);
        box.items.clearContent();
        if (box.gun != null) Containers.dropItemStack(level, at.getX(), at.getY() + 0.5, at.getZ(), box.gun.core.empty());
        if (item && level.getGameRules().getBoolean(GameRules.RULE_DOENTITYDROPS)) at.spawnAtLocation(CarEntity.item(car.kind));
        level.levelEvent(2001, at.blockPosition(), Block.getId(Blocks.IRON_BLOCK.defaultBlockState()));
        if (alert) Works.alert(level, at.blockPosition(), Works.Alert.DESTROYED, at.getDisplayName());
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
        setDirty();
    }

    private static void say(ServerPlayer player, Component text) {
        player.displayClientMessage(text, true);
    }

    // ------------------------------------------------------------------ saving

    @Override
    public CompoundTag save(CompoundTag tag, HolderLookup.Provider registries) {
        tag.putByteArray("net", net.write());
        ListTag cars = new ListTag();
        for (Train t : net.trains()) for (Car c : t.cars()) cars.add(CarBox.of(c).save(registries));
        tag.put("cars", cars);
        LongOpenHashSet held = new LongOpenHashSet(stuck);
        for (Link l : links.values()) for (BlockPos p : l.pressed) held.add(p.asLong());
        if (!held.isEmpty()) tag.putLongArray("held", held.toLongArray());
        if (unread != null) tag.put("unread", unread);
        return tag;
    }

    private static RailWorld load(ServerLevel level, CompoundTag tag, HolderLookup.Provider registries) {
        RailWorld w = new RailWorld(level);
        try {
            w.net.read(tag.getByteArray("net"), lost -> Clamorworks.LOG.warn("Car {} has no track any more and is gone", lost.id));
        } catch (RuntimeException e) {
            Clamorworks.LOG.error("The railway of {} could not be read. It is kept in the file as it was", level.dimension().location(), e);
            w = new RailWorld(level);
            w.unread = tag.copy();
            return w;
        }
        for (long k : tag.getLongArray("held")) w.stuck.add(k);
        if (tag.contains("unread")) w.unread = tag.getCompound("unread");
        Map<Integer, CompoundTag> boxes = new HashMap<>();
        ListTag cars = tag.getList("cars", Tag.TAG_COMPOUND);
        for (int i = 0; i < cars.size(); i++) boxes.put(cars.getCompound(i).getInt("id"), cars.getCompound(i));
        for (Train t : w.net.trains()) {
            for (Car c : t.cars()) {
                CompoundTag box = boxes.get(c.id);
                if (box != null) CarBox.of(c).load(box, registries);
            }
        }
        return w;
    }
}

package io.github.pirut.clamorworks.drone;

import io.github.pirut.clamorworks.core.Research;
import io.github.pirut.clamorworks.core.book.DroneBook;
import io.github.pirut.clamorworks.core.drone.DroneGrid;
import io.github.pirut.clamorworks.core.drone.DroneGrid.Drone;
import io.github.pirut.clamorworks.core.drone.DroneGrid.Kind;
import io.github.pirut.clamorworks.core.drone.DroneGrid.Load;
import io.github.pirut.clamorworks.core.drone.DroneGrid.Net;
import io.github.pirut.clamorworks.core.drone.DroneGrid.Site;
import io.github.pirut.clamorworks.core.drone.DroneGrid.Spot;
import io.github.pirut.clamorworks.core.drone.DroneGrid.Tower;
import io.github.pirut.clamorworks.core.drone.Role;
import io.github.pirut.clamorworks.machine.TechState;
import io.github.pirut.clamorworks.plan.Ghosts;
import io.github.pirut.clamorworks.skarn.Din;
import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.UnaryOperator;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.Mth;
import net.minecraft.util.datafix.DataFixTypes;
import net.minecraft.world.Container;
import net.minecraft.world.Containers;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.saveddata.SavedData;
import org.jetbrains.annotations.Nullable;

/**
 * One level's drones, towers and tagged chests, saved with it, and the hands with which {@link DroneGrid} reaches into the world. Nothing
 * here loads a chunk: what isn't loaded is left alone until it is.
 */
public final class DroneLevel extends SavedData implements DroneGrid.Hands<ItemKey> {
    private static final String NAME = "clamorworks_drones";
    /** Ticks between two looks into a chest, and at a player. */
    private static final int LOOK_EVERY = 40, PLAYER_EVERY = 10;
    /** Ids of players' spots: two for each, where no block position can be. */
    private static final long PLAYERS = Long.MIN_VALUE;
    private static final double LAUNCH_DIN = 0.05;

    /** A tag on a block. */
    public static final class Tagged {
        final BlockPos pos;
        final Direction face;
        final Role role;
        final Wishes wishes;
        Spot<ItemKey> spot;

        Tagged(DroneLevel in, BlockPos pos, Direction face, Role role) {
            this.pos = pos.immutable();
            this.face = face;
            this.role = role;
            wishes = new Wishes(() -> in.rewished(this));
        }

        public Role role() {
            return role;
        }

        public Direction face() {
            return face;
        }

        public Wishes wishes() {
            return wishes;
        }
    }

    private static final Map<ServerLevel, DroneLevel> ALL = new IdentityHashMap<>();

    private final DroneGrid<ItemKey> grid = new DroneGrid<>(this);
    private final Map<BlockPos, Tagged> tags = new LinkedHashMap<>();
    /** The same, in any order, for going through them a few at a time. */
    private final List<Tagged> round = new ArrayList<>();
    private final List<CompoundTag> waiting = new ArrayList<>();
    private final ChunkFeed plates = new ChunkFeed(DroneNet.PLATES);
    private final DroneFeed feed = new DroneFeed(grid);
    private final Map<ItemKey, Integer> contents = new LinkedHashMap<>();
    private final Map<UUID, Integer> callers = new LinkedHashMap<>();
    private ServerLevel level;

    /** Server thread only. */
    public static DroneLevel of(ServerLevel level) {
        DroneLevel d = ALL.get(level);
        if (d == null) {
            d = level.getDataStorage().computeIfAbsent(new SavedData.Factory<>(DroneLevel::new, DroneLevel::load, DataFixTypes.LEVEL), NAME);
            d.level = level;
            ALL.put(level, d);
            d.wake();
        }
        return d;
    }

    static void tickAll(MinecraftServer server) {
        if (!server.tickRateManager().runsNormally()) return;
        for (ServerLevel l : server.getAllLevels()) of(l).tick();
    }

    static void clear() {
        ALL.clear();
    }

    public DroneGrid<ItemKey> grid() {
        return grid;
    }

    // ------------------------------------------------------------------ towers

    /** A tower's block entity is here (again). */
    void tower(TowerBlockEntity be) {
        BlockPos p = be.getBlockPos();
        Tower<ItemKey> t = grid.addTower(p.asLong(), p.getX() + 0.5, p.getY() + TowerBlock.DECK, p.getZ() + 0.5, TowerBlock.RANGE);
        t.tag = be;
        grid.awake(t, true);
        setDirty();
    }

    /** Its chunk was unloaded. */
    static void asleep(ServerLevel level, TowerBlockEntity be) {
        DroneLevel d = ALL.get(level);
        Tower<ItemKey> t = d == null ? null : d.grid.tower(be.getBlockPos().asLong());
        if (t == null || t.tag != be) return;
        t.tag = null;
        d.grid.awake(t, false);
    }

    /** It was broken. */
    static void gone(ServerLevel level, BlockPos pos) {
        DroneLevel d = of(level);
        d.grid.removeTower(pos.asLong());
        d.setDirty();
    }

    @Nullable
    Tower<ItemKey> tower(BlockPos pos) {
        return grid.tower(pos.asLong());
    }

    /** Whether some tower reaches here. */
    public boolean covers(BlockPos pos) {
        return grid.towerAt(pos.getX() + 0.5, pos.getZ() + 0.5) != null;
    }

    // ------------------------------------------------------------------ tags

    /** The tag on a block, or on the other half of a double chest. */
    @Nullable
    Tagged tagged(BlockPos pos) {
        if (tags.isEmpty()) return null;
        Tagged t = tags.get(pos);
        if (t != null || !level.isLoaded(pos)) return t;
        BlockPos other = Boxes.otherHalf(level, pos);
        return other == null ? null : tags.get(other);
    }

    Tagged tag(BlockPos pos, Direction face, Role role) {
        untag(pos);
        Tagged t = new Tagged(this, pos, face, role);
        add(t);
        look(t);
        setDirty();
        return t;
    }

    private void add(Tagged t) {
        tags.put(t.pos, t);
        round.add(t);
        t.spot = grid.addSpot(t.pos.asLong(), t.role, t.pos.getX() + 0.5, t.pos.getY() + 1, t.pos.getZ() + 0.5);
        t.spot.tag = t;
        grid.awake(t.spot, false);
        apply(t);
        plates.put(t.pos, TagUse.code(t.role, t.face));
    }

    /** Takes the tag off; true if there was one. Its item is the caller's. */
    boolean untag(BlockPos pos) {
        Tagged t = tags.remove(pos);
        if (t == null) return false;
        round.remove(t);
        grid.removeSpot(t.pos.asLong());
        plates.put(t.pos, 0);
        setDirty();
        return true;
    }

    // ------------------------------------------------------------------ tags in plans

    /** Where a plan's settings keep the tag of a chest. */
    public static final String TAG = "chest_tag";

    /** The tag on exactly this block, for a plan; null if it has none. */
    @Nullable
    public CompoundTag copyTag(BlockPos pos) {
        Tagged t = tags.get(pos);
        if (t == null) return null;
        CompoundTag c = t.wishes.save(level.registryAccess());
        c.putString("role", t.role.id);
        c.putByte("face", (byte) t.face.get3DDataValue());
        return c;
    }

    /** The item that a tag in a plan costs. */
    public static Item tagItem(CompoundTag c) {
        return DroneContent.tag(Role.byId(c.getString("role")));
    }

    /** Puts a planned tag on a block. False if it has one, or can't have one. */
    public boolean stick(BlockPos pos, CompoundTag c, UnaryOperator<Direction> turn) {
        Role role = Role.byId(c.getString("role"));
        if (role == Role.PLAYER || tagged(pos) != null || Boxes.at(level, pos) == null) return false;
        Tagged t = tag(pos, turn.apply(Direction.from3DDataValue(c.getByte("face"))), role);
        t.wishes.load(c, level.registryAccess());
        rewished(t);
        return true;
    }

    /** Takes the tag off exactly this block and hands it over; EMPTY if there is none. */
    public ItemStack peel(BlockPos pos) {
        Tagged t = tags.get(pos);
        return t != null && untag(pos) ? new ItemStack(DroneContent.tag(t.role)) : ItemStack.EMPTY;
    }

    private void rewished(Tagged t) {
        setDirty();
        if (t.spot != null) apply(t);
    }

    private void apply(Tagged t) {
        if (t.role.wants()) grid.wants(t.spot, t.wishes.map());
        if (t.role == Role.STORE) grid.only(t.spot, t.wishes.map().keySet());
        if (t.role == Role.SUPPLY) grid.clear(t.spot, t.wishes.on());
    }

    /** Looks into a chest; takes the tag down if there is no chest any more. */
    private void look(Tagged t) {
        if (!level.isLoaded(t.pos)) {
            grid.awake(t.spot, false);
            return;
        }
        Container c = Boxes.at(level, t.pos);
        if (c == null) {
            untag(t.pos);
            Containers.dropItemStack(level, t.pos.getX() + 0.5, t.pos.getY() + 0.5, t.pos.getZ() + 0.5, new ItemStack(DroneContent.tag(t.role)));
            return;
        }
        grid.awake(t.spot, true);
        contents.clear();
        int free = Boxes.count(c, t.role.gives(), contents);
        grid.seen(t.spot, contents, free);
    }

    // ------------------------------------------------------------------ players

    /** Players with a radio on them: one spot that wants things, and one, their bin, that wants to be emptied. */
    private void players(long now) {
        if (now % PLAYER_EVERY != 0) return;
        Map<UUID, Integer> here = new LinkedHashMap<>();
        for (ServerPlayer p : level.players()) {
            if (!p.isAlive() || p.isSpectator() || !Radios.carries(p)) continue;
            Radios.Radio radio = Radios.of(p);
            if (radio.wishes.isEmpty() && radio.bin.isEmpty() && !callers.containsKey(p.getUUID())) continue;
            here.put(p.getUUID(), p.getId());
            long id = PLAYERS + 2L * p.getId();
            Spot<ItemKey> wants = grid.spot(id), bin = grid.spot(id + 1);
            if (wants == null || wants.tag != p) {
                wants = grid.addSpot(id, Role.PLAYER, p.getX(), p.getY() + 1, p.getZ());
                wants.tag = p;
                bin = grid.addSpot(id + 1, Role.SUPPLY, p.getX(), p.getY() + 1, p.getZ());
                bin.tag = p;
                grid.walks(bin, true);
                grid.clear(bin, true);
            }
            grid.move(wants, p.getX(), p.getY() + 1, p.getZ());
            grid.move(bin, p.getX(), p.getY() + 1, p.getZ());
            grid.wants(wants, radio.wishes.map());
            contents.clear();
            int free = 0;
            for (int i = 0; i < 36; i++) {
                ItemStack s = p.getInventory().getItem(i);
                if (s.isEmpty()) free++;
                else contents.merge(ItemKey.of(s), s.getCount(), Integer::sum);
            }
            for (ItemStack s : p.getInventory().offhand) if (!s.isEmpty()) contents.merge(ItemKey.of(s), s.getCount(), Integer::sum);
            grid.seen(wants, contents, free);
            contents.clear();
            grid.seen(bin, contents, Boxes.count(radio.bin, true, contents));
        }
        for (Map.Entry<UUID, Integer> e : callers.entrySet()) {
            if (e.getValue().equals(here.get(e.getKey()))) continue;
            grid.removeSpot(PLAYERS + 2L * e.getValue());
            grid.removeSpot(PLAYERS + 2L * e.getValue() + 1);
        }
        callers.clear();
        callers.putAll(here);
    }

    // ------------------------------------------------------------------ the tick

    private void tick() {
        long now = level.getGameTime();
        plates.tick(level);
        Ghosts.of(level).tick();
        if (grid.towers().isEmpty() && grid.drones().isEmpty() && tags.isEmpty()) return;
        if (now % 20 == 0) {
            Research r = TechState.get(level.getServer()).research();
            grid.speed = 0.42 * (1 + r.bonus(DroneBook.DRONE_SPEED));
            grid.load = Mth.clamp(8 + (int) Math.round(r.bonus(DroneBook.DRONE_LOAD)), 1, 64);
        }
        if (now % 200 == 0) {
            // A tower that was taken away while its chunk was out of our sight
            for (Tower<ItemKey> t : new ArrayList<>(grid.towers())) {
                BlockPos p = BlockPos.of(t.id);
                if (t.tag == null && level.isLoaded(p) && !(level.getBlockState(p).getBlock() instanceof TowerBlock)) gone(level, p);
            }
        }
        // Going backwards: a look may take the tag it is at off the list
        for (int i = round.size() - 1; i >= 0; i--) if ((i + now) % LOOK_EVERY == 0) look(round.get(i));
        players(now);
        grid.tick(now);
        feed.tick(level);
    }

    // ------------------------------------------------------------------ hands

    private boolean here(Spot<ItemKey> s) {
        return s.tag instanceof ServerPlayer p ? p.isAlive() && !p.hasDisconnected() && p.level() == level : level.isLoaded(((Tagged) s.tag).pos);
    }

    @Override
    public int take(Spot<ItemKey> from, ItemKey item, int n) {
        if (!here(from)) return -1;
        if (from.tag instanceof ServerPlayer p) return Radios.of(p).take(item, n);
        return Boxes.take(level, ((Tagged) from.tag).pos, item, n);
    }

    @Override
    public int put(Spot<ItemKey> to, ItemKey item, int n) {
        if (!here(to)) return -1;
        if (!(to.tag instanceof ServerPlayer p)) return Boxes.put(level, ((Tagged) to.tag).pos, item, n);
        int in = Math.min(n, room(to, item));
        if (in <= 0) return 0;
        ItemStack s = item.stack(in);
        p.getInventory().add(s);
        // In creative mode what doesn't fit is thrown away by the game; anyone else gets it at their feet
        if (!s.isEmpty()) p.drop(s, false);
        level.playSound(null, p.getX(), p.getY(), p.getZ(), SoundEvents.ITEM_PICKUP, SoundSource.PLAYERS, 0.3f, 0.8f);
        return in;
    }

    @Override
    public int room(Spot<ItemKey> spot, ItemKey item) {
        if (!here(spot)) return 0;
        if (!(spot.tag instanceof ServerPlayer p)) return Boxes.room(level, ((Tagged) spot.tag).pos, item);
        int room = 0;
        for (int i = 0; i < 36; i++) {
            ItemStack s = p.getInventory().getItem(i);
            if (s.isEmpty()) room += item.maxStack();
            else if (item.matches(s)) room += Math.max(0, s.getMaxStackSize() - s.getCount());
        }
        return room;
    }

    @Override
    public int stack(ItemKey item) {
        return item.maxStack();
    }

    @Override
    public boolean launch(Tower<ItemKey> tower, Kind kind) {
        if (!(tower.tag instanceof TowerBlockEntity be) || !be.launch(kind)) return false;
        Din.emit(level, be.getBlockPos(), LAUNCH_DIN);
        return true;
    }

    @Override
    public boolean dock(Tower<ItemKey> tower, Kind kind) {
        return tower.tag instanceof TowerBlockEntity be && be.dock(kind);
    }

    @Override
    public void spill(double x, double y, double z, ItemKey item, int n) {
        while (n > 0) {
            int k = Math.min(n, item.maxStack());
            n -= k;
            ItemEntity e = new ItemEntity(level, x, y, z, item.stack(k));
            e.setDefaultPickUpDelay();
            level.addFreshEntity(e);
        }
    }

    @Override
    public void scrap(double x, double y, double z, Kind kind) {
        spill(x, y, z, ItemKey.of(DroneContent.drone(kind)), 1);
    }

    @Override
    public boolean ready(Site<ItemKey> site) {
        return Ghosts.of(level).ready(site);
    }

    @Override
    public DroneGrid.Done work(Site<ItemKey> site, int room, DroneGrid.Out<ItemKey> out) {
        return Ghosts.of(level).work(site, room, out);
    }

    @Override
    public void leg(Drone<ItemKey> drone) {
        feed.leg(drone);
    }

    @Override
    public void landed(Drone<ItemKey> drone) {
        feed.landed(drone);
        setDirty();
    }

    /** The net a place belongs to, or null. */
    @Nullable
    Net<ItemKey> net(BlockPos pos) {
        Tower<ItemKey> t = grid.towerAt(pos.getX() + 0.5, pos.getZ() + 0.5);
        if (t != null) grid.nets();
        return t == null ? null : t.net();
    }

    // ------------------------------------------------------------------ saving

    /** With a drone in the air something changes all the time. */
    @Override
    public boolean isDirty() {
        return super.isDirty() || !grid.drones().isEmpty();
    }

    @Override
    public CompoundTag save(CompoundTag tag, HolderLookup.Provider registries) {
        long[] towers = grid.towers().stream().mapToLong(t -> t.id).toArray();
        tag.putLongArray("towers", towers);
        ListTag list = new ListTag();
        for (Tagged t : tags.values()) {
            CompoundTag c = new CompoundTag();
            c.putLong("pos", t.pos.asLong());
            c.putByte("face", (byte) t.face.get3DDataValue());
            c.putString("role", t.role.id);
            CompoundTag w = t.wishes.save(registries);
            if (!w.isEmpty()) c.put("wishes", w);
            list.add(c);
        }
        tag.put("tags", list);
        ListTag air = new ListTag();
        for (Drone<ItemKey> d : grid.drones()) {
            CompoundTag c = new CompoundTag();
            double[] at = grid.where(d);
            c.putBoolean("builder", d.kind == Kind.BUILDER);
            c.putDouble("x", at[0]);
            c.putDouble("y", at[1]);
            c.putDouble("z", at[2]);
            c.putDouble("charge", d.charge());
            ListTag cargo = new ListTag();
            for (Load<ItemKey> l : d.cargo()) {
                CompoundTag i = new CompoundTag();
                i.put("item", l.item.stack(1).save(registries));
                i.putInt("n", l.n);
                cargo.add(i);
            }
            if (!cargo.isEmpty()) c.put("cargo", cargo);
            air.add(c);
        }
        tag.put("drones", air);
        return tag;
    }

    private static DroneLevel load(CompoundTag tag, HolderLookup.Provider registries) {
        DroneLevel d = new DroneLevel();
        d.waiting.add(tag);
        d.registries = registries;
        return d;
    }

    private HolderLookup.Provider registries;

    /** The rest of loading, once it is known which level this is. */
    private void wake() {
        for (CompoundTag tag : waiting) {
            for (long p : tag.getLongArray("towers")) {
                BlockPos pos = BlockPos.of(p);
                grid.awake(grid.addTower(p, pos.getX() + 0.5, pos.getY() + TowerBlock.DECK, pos.getZ() + 0.5, TowerBlock.RANGE), false);
            }
            ListTag list = tag.getList("tags", Tag.TAG_COMPOUND);
            for (int i = 0; i < list.size(); i++) {
                CompoundTag c = list.getCompound(i);
                Role role = Role.byId(c.getString("role"));
                Tagged t = new Tagged(this, BlockPos.of(c.getLong("pos")), Direction.from3DDataValue(c.getByte("face")), role == Role.PLAYER ? Role.SUPPLY : role);
                t.wishes.load(c.getCompound("wishes"), registries);
                if (!tags.containsKey(t.pos)) add(t);
            }
            ListTag air = tag.getList("drones", Tag.TAG_COMPOUND);
            for (int i = 0; i < air.size(); i++) {
                CompoundTag c = air.getCompound(i);
                List<Load<ItemKey>> cargo = new ArrayList<>();
                ListTag in = c.getList("cargo", Tag.TAG_COMPOUND);
                for (int k = 0; k < in.size(); k++) {
                    ItemStack s = ItemStack.parseOptional(registries, in.getCompound(k).getCompound("item"));
                    int n = in.getCompound(k).getInt("n");
                    if (!s.isEmpty() && n > 0) cargo.add(new Load<>(ItemKey.of(s), n));
                }
                grid.restore(c.getBoolean("builder") ? Kind.BUILDER : Kind.CARRIER, c.getDouble("x"), c.getDouble("y"), c.getDouble("z"), c.getDouble("charge"), cargo);
            }
        }
        waiting.clear();
        registries = null;
    }

    public DroneLevel() {}
}

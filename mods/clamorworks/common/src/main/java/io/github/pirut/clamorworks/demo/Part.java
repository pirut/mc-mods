package io.github.pirut.clamorworks.demo;

import io.github.pirut.clamorworks.Clamorworks;
import io.github.pirut.clamorworks.ModItems;
import io.github.pirut.clamorworks.core.Fluid;
import io.github.pirut.clamorworks.core.FluidNet;
import io.github.pirut.clamorworks.core.MachineSpec;
import io.github.pirut.clamorworks.core.belt.BeltGraph;
import io.github.pirut.clamorworks.core.drone.Role;
import io.github.pirut.clamorworks.drone.DroneLevel;
import io.github.pirut.clamorworks.logistics.BeltBlockEntity;
import io.github.pirut.clamorworks.logistics.DiveBlock;
import io.github.pirut.clamorworks.logistics.FluidGrid;
import io.github.pirut.clamorworks.logistics.PowerGrid;
import io.github.pirut.clamorworks.machine.MachineBlockEntity;
import io.github.pirut.clamorworks.skarn.LodeBlock;
import io.github.pirut.clamorworks.skarn.SkarnEntity;
import io.github.pirut.clamorworks.world.Chunks;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.UnaryOperator;
import javax.annotation.Nullable;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.Container;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.BarrelBlock;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.ChestBlock;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.phys.AABB;

/** One built part of the demo: how to put it up, and how to tell whether it works. The bottom half is a box of building tools. */
public abstract class Part {
    /** The demo's own directions, turned to the way the player looked by {@link Site#turn}. */
    protected static final Direction AHEAD = Direction.NORTH, RIGHT = Direction.EAST, BACK = Direction.SOUTH, LEFT = Direction.WEST;
    /** No neighbour updates, no drops: for clearing and floors. */
    protected static final int QUIET = Block.UPDATE_CLIENTS | Block.UPDATE_KNOWN_SHAPE | Block.UPDATE_SUPPRESS_DROPS;
    protected static final BlockState FLOOR = Blocks.SMOOTH_STONE.defaultBlockState(), BRICKS = Blocks.STONE_BRICKS.defaultBlockState();

    public final Site site;
    protected final ServerLevel level;
    /** Every belt, dive and divider. */
    public final List<BlockPos> belts = new ArrayList<>();
    /** The barrels at the ends of the lines. */
    public final List<BlockPos> boxes = new ArrayList<>();
    /** Controllers of the machines, by a short name. */
    public final Map<String, BlockPos> machines = new LinkedHashMap<>();
    /** A post of the power network, if there is one. */
    public BlockPos post;

    private final List<BlockPos> joints = new ArrayList<>();
    /** Two corners of the floor. */
    private BlockPos near, far;
    private String trouble;
    private boolean excused;

    protected Part(Site site) {
        this.site = site;
        level = site.level();
    }

    public abstract String id();

    /** Puts everything up. Throws if something is missing. */
    protected abstract void build();

    /** Looks at how it is doing. */
    protected abstract void facts(Facts f);

    /** Every server tick while it stands. */
    protected void watch() {}

    /** Whether Skarn that other parts have sent for are taken away when they stray onto this one's floor. For parts that have no defences. */
    protected boolean closed() {
        return false;
    }

    private void keepOut() {
        if (!closed() || near == null || level.getGameTime() % 10 != 0) return;
        for (SkarnEntity e : level.getEntitiesOfClass(SkarnEntity.class, AABB.encapsulatingFullBlocks(near, far).inflate(4, 8, 4))) e.discard();
    }

    /** Once more, for who comes late: another group for the turrets to shoot at, for example. Not every part has something. */
    public void again() {}

    /** Whether it can be told how it is doing by a new one of its kind in the same place, after the game was closed and opened again. */
    protected boolean lasting() {
        return false;
    }

    /** Something died, anywhere. */
    protected void died(LivingEntity entity, DamageSource source) {}

    final void raise() {
        build();
        for (BlockPos p : joints) level.setBlock(p, Block.updateFromNeighbourShapes(level.getBlockState(p), level, p), Block.UPDATE_ALL);
    }

    final void watchSafely() {
        if (trouble != null) return;
        safely(this::keepOut);
        safely(this::watch);
    }

    /** The first thing that went wrong after it was built, or null. */
    @Nullable
    final String trouble() {
        return trouble;
    }

    /** Whether all of its land is there now. It may not be: a player can build something and stand, or walk, far away from it. */
    protected final boolean there() {
        if (near == null) return true;
        for (int x = Math.min(near.getX(), far.getX()) >> 4; x <= Math.max(near.getX(), far.getX()) >> 4; x++) {
            for (int z = Math.min(near.getZ(), far.getZ()) >> 4; z <= Math.max(near.getZ(), far.getZ()) >> 4; z++) if (!Chunks.there(level, new BlockPos(x << 4, near.getY(), z << 4))) return false;
        }
        return true;
    }

    private void safely(Runnable run) {
        try {
            run.run();
        } catch (RuntimeException | LinkageError e) {
            if (trouble != null) return;
            // Without its land anything may fail: that says nothing about the part
            if (!there()) {
                if (!excused) Clamorworks.LOG.info("The {} part of the demo can't do everything while its land is away: {}", id(), e.toString());
                excused = true;
                return;
            }
            trouble = String.valueOf(e.getMessage());
            Clamorworks.LOG.error("The {} part of the demo ran into trouble", id(), e);
        }
    }

    // ------------------------------------------------------------------ looking

    /** Belts of a part that are there, and the items on them, in a level: the server's or a client's copy of it. */
    public static int[] beltItems(Level level, Part part) {
        return beltItems(level, part.belts);
    }

    protected static int[] beltItems(Level level, List<BlockPos> belts) {
        int there = 0, items = 0;
        for (BlockPos p : belts) {
            if (!(level.getBlockEntity(p) instanceof BeltBlockEntity be) || be.cell() == null) continue;
            there++;
            items += be.cell().count(BeltGraph.LEFT) + be.cell().count(BeltGraph.RIGHT);
        }
        return new int[] {there, items};
    }

    /** Items in the container at a position; of one kind, or all with null. */
    protected final int count(BlockPos p, @Nullable Item item) {
        int n = 0;
        if (level.getBlockEntity(p) instanceof Container box) {
            for (int i = 0; i < box.getContainerSize(); i++) if (item == null || box.getItem(i).is(item)) n += box.getItem(i).getCount();
        }
        return n;
    }

    protected final PowerGrid.Stats power() {
        return post == null ? PowerGrid.Stats.NONE : PowerGrid.statsAt(level, post);
    }

    /** Whether the machine with this name does anything right now. */
    protected final boolean runs(String machine) {
        BlockPos p = machines.get(machine);
        return p != null && level.getBlockEntity(p) instanceof MachineBlockEntity m
                && m.getUpdateTag(level.registryAccess()).getCompound("sync").getByte("rate") > 0;
    }

    /** Power, belts and machines, as far as the part has any. */
    protected final void usual(Facts f) {
        if (!belts.isEmpty()) {
            int[] b = beltItems(level, this);
            f.put("belts", b[0] + "/" + belts.size()).put("belt_items", b[1]).need("belts", b[0] == belts.size());
        }
        if (post != null) {
            PowerGrid.Stats p = power();
            f.put("power_made", p.supply()).put("power_wanted", p.demand()).put("power_satisfied", Math.round(p.satisfaction() * 100) + "%")
                    .put("power_stored", p.stored()).put("machines_wired", p.machines()).need("power", p.satisfaction() > 0.5);
        }
        if (!machines.isEmpty()) {
            List<String> still = machines.keySet().stream().filter(n -> !runs(n)).toList();
            f.put("machines_running", (machines.size() - still.size()) + "/" + machines.size()).put("machines_idle", still.isEmpty() ? "none" : String.join(",", still));
        }
    }

    // ------------------------------------------------------------------ building

    /** Clears the room above and lays the floor. */
    protected final void floor(int x0, int x1, int z0, int z1, int height) {
        for (int y = height; y >= 0; y--) {
            for (int x = x0; x <= x1; x++) {
                for (int z = z0; z <= z1; z++) {
                    BlockPos p = site.at(x, y, z);
                    if (!level.getBlockState(p).isAir()) level.setBlock(p, Blocks.AIR.defaultBlockState(), QUIET);
                }
            }
        }
        for (int x = x0; x <= x1; x++) {
            for (int z = z0; z <= z1; z++) {
                boolean edge = x == x0 || x == x1 || z == z0 || z == z1;
                level.setBlock(site.at(x, -1, z), edge ? BRICKS : FLOOR, QUIET);
            }
        }
        near = site.at(x0, 0, z0);
        far = site.at(x1, 0, z1);
        AABB box = new AABB(site.point(x0 - 1, -1, z0 - 1), site.point(x1 + 1, height, z1 + 1));
        // Items, old cars and drones; not players, nor what they ride
        for (Entity e : level.getEntities((Entity) null, box, e -> !(e instanceof Player) && !e.hasPassenger(Player.class::isInstance))) {
            if (!(e instanceof LivingEntity) || e instanceof SkarnEntity) e.discard();
        }
    }

    protected final void bricks(int x, int y, int z) {
        level.setBlock(site.at(x, y, z), BRICKS, Block.UPDATE_ALL);
    }

    /** One of the game's own blocks, made as if the demo's ahead were north. */
    protected final BlockPos put(int x, int y, int z, BlockState state) {
        BlockPos p = site.at(x, y, z);
        level.setBlock(p, state.rotate(site.rotation()), Block.UPDATE_ALL);
        return p;
    }

    /** Our block by id, turned if it can be: to any of six sides, or four. Null leaves it as it is. */
    protected final BlockPos put(int x, int y, int z, String id, Direction facing) {
        BlockPos p = site.at(x, y, z);
        level.setBlock(p, face(block(id), facing), Block.UPDATE_ALL);
        return p;
    }

    protected final BlockState face(Block b, Direction facing) {
        BlockState s = b.defaultBlockState();
        if (facing == null) return s;
        if (s.hasProperty(BlockStateProperties.FACING)) return s.setValue(BlockStateProperties.FACING, site.turn(facing));
        return s.hasProperty(BlockStateProperties.HORIZONTAL_FACING) ? s.setValue(BlockStateProperties.HORIZONTAL_FACING, site.turn(facing)) : s;
    }

    protected final MachineBlockEntity machine(String id, String name, int x, int z, Direction facing) {
        BlockPos p = put(x, 0, z, id, facing);
        machines.put(name, p);
        if (level.getBlockEntity(p) instanceof MachineBlockEntity m) return m;
        throw new IllegalStateException(id + " made no machine at " + p);
    }

    protected final BlockEntity arm(String id, int x, int z, Direction to) {
        return level.getBlockEntity(put(x, 0, z, id, to));
    }

    protected final BlockPos box(int x, int z) {
        BlockPos p = site.at(x, 0, z);
        level.setBlock(p, Blocks.BARREL.defaultBlockState().setValue(BlockStateProperties.FACING, Direction.UP), Block.UPDATE_ALL);
        boxes.add(p);
        return p;
    }

    /** A chest or barrel with a tag on it. {@code wishes}: an item and how many, and so on. */
    protected final BlockPos chest(int x, int z, Block block, Role role, Object... wishes) {
        BlockPos p = put(x, 0, z, block == Blocks.CHEST ? block.defaultBlockState().setValue(ChestBlock.FACING, BACK)
                : block.defaultBlockState().setValue(BarrelBlock.FACING, BACK));
        CompoundTag tag = new CompoundTag();
        ListTag list = new ListTag();
        for (int i = 0; i + 1 < wishes.length; i += 2) {
            CompoundTag wish = new CompoundTag();
            wish.putByte("at", (byte) (i / 2));
            wish.putInt("n", (Integer) wishes[i + 1]);
            wish.put("item", new ItemStack((Item) wishes[i]).save(level.registryAccess()));
            list.add(wish);
        }
        if (!list.isEmpty()) tag.put("items", list);
        tag.putString("role", role.id);
        // On the side that looks at the player
        tag.putByte("face", (byte) site.turn(BACK).get3DDataValue());
        DroneLevel drones = DroneLevel.of(level);
        // One that hung here before this was built anew
        drones.peel(p);
        if (!drones.stick(p, tag, UnaryOperator.<Direction>identity())) throw new IllegalStateException("no tag on the chest at " + p);
        boxes.add(p);
        return p;
    }

    /** Fills empty slots of a container with a kind of item. */
    protected final void stock(BlockPos p, Item item, int count) {
        if (!(level.getBlockEntity(p) instanceof Container box)) throw new IllegalStateException("nothing to fill at " + p);
        int most = item.getDefaultMaxStackSize();
        for (int i = 0; i < box.getContainerSize() && count > 0; i++) {
            if (!box.getItem(i).isEmpty()) continue;
            box.setItem(i, new ItemStack(item, Math.min(count, most)));
            count -= most;
        }
    }

    /** One of our items; throws if there is none of that name. */
    protected static Item item(String id) {
        return BuiltInRegistries.ITEM.getOptional(Clamorworks.id(id)).orElseThrow(() -> new IllegalStateException("no item " + id));
    }

    protected static Block block(String id) {
        return BuiltInRegistries.BLOCK.getOptional(Clamorworks.id(id)).orElseThrow(() -> new IllegalStateException("no block " + id));
    }

    /** Gives a block entity saved data, as if it had been loaded with it. */
    protected final void load(BlockPos p, CompoundTag tag) {
        BlockEntity be = level.getBlockEntity(p);
        if (be == null) throw new IllegalStateException("nothing to load at " + p);
        be.loadWithComponents(tag, level.registryAccess());
    }

    /** The same for what a machine's work keeps. */
    protected final void loadWork(BlockPos p, CompoundTag work) {
        CompoundTag tag = new CompoundTag();
        tag.put("work", work);
        load(p, tag);
    }

    /**
     * Water, one boiler and one engine with coal for an hour: 60 power. Takes x - 2 .. x + 7 and z - 2 .. z + 8 and needs a
     * post within reach of the engine, whose middle is x + 5, z + 6.
     */
    protected final void powerhouse(String name, int x, int z) {
        pool(x, z);
        machine("intake_pump", name + "_pump", x, z, BACK);
        pipe(x + 1, z, x + 6, z);
        fuel(machine("boiler", name + "_boiler", x + 5, z + 2, BACK));
        pipe(x + 4, z + 4, x + 6, z + 4);
        machine("steam_engine", name + "_engine", x + 5, z + 6, BACK);
    }

    /** Three by three of water in the floor. */
    protected final void pool(int x, int z) {
        for (int i = -2; i <= 2; i++) for (int j = -2; j <= 2; j++) level.setBlock(site.at(x + i, -2, z + j), FLOOR, QUIET);
        for (int i = -1; i <= 1; i++) for (int j = -1; j <= 1; j++) level.setBlock(site.at(x + i, -1, z + j), Blocks.WATER.defaultBlockState(), QUIET);
    }

    /** Belts from corner to corner (x, z, x, z, ...). {@code closed}: the last corner is the first one again. */
    protected final void belt(String tier, boolean closed, int... corners) {
        for (int i = 0; i + 3 < corners.length; i += 2) {
            int x = corners[i], z = corners[i + 1], dx = Integer.signum(corners[i + 2] - x), dz = Integer.signum(corners[i + 3] - z);
            Direction to = dx > 0 ? RIGHT : dx < 0 ? LEFT : dz > 0 ? AHEAD : BACK;
            boolean end = i + 5 >= corners.length && !closed;
            while (true) {
                boolean there = x == corners[i + 2] && z == corners[i + 3];
                if (there && !end) break;
                belts.add(put(x, 0, z, tier + "_belt", to));
                if (there) break;
                x += dx;
                z += dz;
            }
        }
    }

    protected final void divider(String tier, int x, int z, Direction to) {
        belts.add(put(x, 0, z, tier + "_divider", to));
    }

    /** Takes the belt between two of its blocks underground. */
    protected final void dive(String tier, int x0, int z0, int x1, int z1, Direction to) {
        int dx = Integer.signum(x1 - x0), dz = Integer.signum(z1 - z0);
        for (int x = x0 + dx, z = z0 + dz; x != x1 || z != z1; x += dx, z += dz) {
            level.setBlock(site.at(x, 0, z), Blocks.AIR.defaultBlockState(), Block.UPDATE_ALL);
            belts.remove(site.at(x, 0, z));
        }
        BlockState end = face(block(tier + "_dive"), to);
        level.setBlock(site.at(x0, 0, z0), end.setValue(DiveBlock.EXIT, false), Block.UPDATE_ALL);
        level.setBlock(site.at(x1, 0, z1), end.setValue(DiveBlock.EXIT, true), Block.UPDATE_ALL);
    }

    /** Lifts the belt one block between {@code x0} and {@code x1}, which are the slopes. Belts find their own slopes. */
    protected final void bridge(String tier, int x0, int z, int x1, Direction to) {
        int dx = Integer.signum(x1 - x0);
        for (int x = x0 + dx; x != x1; x += dx) {
            bricks(x, 0, z);
            belts.remove(site.at(x, 0, z));
            belts.add(put(x, 1, z, tier + "_belt", to));
        }
    }

    protected final void pipe(int x0, int z0, int x1, int z1) {
        run("pipe", x0, z0, x1, z1);
    }

    /** A pipe with a little of a fluid in it, so nothing else gets in first while everything starts. */
    protected final void pipe(Fluid fluid, int x0, int z0, int x1, int z1) {
        for (BlockPos p : run("pipe", x0, z0, x1, z1)) load(p, held(fluid, 20));
    }

    /** Fills pipes one after the other. */
    protected final void pour(Fluid fluid, int amount, List<BlockPos> pipes) {
        for (BlockPos p : pipes) {
            int n = Math.min(amount, FluidNet.PIPE);
            if (n > 0) load(p, held(fluid, n));
            amount -= n;
        }
    }

    /** Blocks that join up with their neighbours, in a straight line. They do that when everything stands. */
    protected final List<BlockPos> run(String id, int x0, int z0, int x1, int z1) {
        int dx = Integer.signum(x1 - x0), dz = Integer.signum(z1 - z0);
        List<BlockPos> out = new ArrayList<>();
        for (int x = x0, z = z0; ; x += dx, z += dz) {
            out.add(put(x, 0, z, id, null));
            if (x == x1 && z == z1) break;
        }
        joints.addAll(out);
        return out;
    }

    /** A tank, three by three, with something in it if {@code amount} is more than 0. */
    protected final BlockPos tank(int x, int z, Fluid fluid, int amount) {
        BlockPos p = put(x, 0, z, "tank", BACK);
        if (amount > 0) load(p, held(fluid, amount));
        return p;
    }

    private static CompoundTag held(Fluid fluid, int amount) {
        CompoundTag tag = new CompoundTag();
        tag.putString("fluid", fluid.id());
        tag.putInt("amount", amount);
        return tag;
    }

    /** What a pipe or tank holds of a fluid; 0 if it is something else. */
    protected final int amount(BlockPos p, Fluid fluid) {
        FluidGrid.Held h = FluidGrid.of(level).held(p);
        return h != null && h.fluid() == fluid ? h.amount() : 0;
    }

    /** In the tanks of a machine and in the pipes at it, of which one of each run is enough. */
    protected final Map<Fluid, Integer> fluids(BlockPos machine, List<BlockPos> pipes) {
        Map<Fluid, Integer> out = new EnumMap<>(Fluid.class);
        for (BlockPos p : pipes) {
            FluidGrid.Held h = FluidGrid.of(level).held(p);
            if (h != null && h.fluid() != null && h.amount() > 0) out.merge(h.fluid(), h.amount(), Integer::sum);
        }
        if (!pipes.isEmpty() && level.getBlockEntity(machine) instanceof MachineBlockEntity m) {
            ListTag tanks = m.saveWithoutMetadata(level.registryAccess()).getList("tanks", Tag.TAG_COMPOUND);
            for (int i = 0; i < tanks.size(); i++) {
                CompoundTag t = tanks.getCompound(i);
                Fluid f = Fluid.byId(t.getString("fluid"));
                if (f != null && t.getInt("amount") > 0) out.merge(f, t.getInt("amount"), Integer::sum);
            }
        }
        return out;
    }

    /** The first pylon is the one the part's power is measured at. */
    protected final void pylon(int x, int z) {
        BlockPos p = put(x, 0, z, "pylon", null);
        if (post == null) post = p;
    }

    /** A battery that is full. */
    protected final void battery(String name, int x, int z) {
        machine("flywheel", name, x, z, BACK);
        CompoundTag work = new CompoundTag();
        work.putDouble("stored", MachineSpec.FLYWHEEL.store());
        loadWork(machines.get(name), work);
    }

    protected final void lode(String id, int x0, int x1, int z0, int z1) {
        BlockState s = block(id).defaultBlockState().setValue(LodeBlock.RICHNESS, LodeBlock.MAX_RICHNESS);
        for (int x = x0; x <= x1; x++) for (int z = z0; z <= z1; z++) level.setBlock(site.at(x, -1, z), s, QUIET);
    }

    protected static void fuel(MachineBlockEntity m) {
        m.setItem(m.fuelSlot(), new ItemStack(Items.COAL, 64));
    }

    /** Into the first input that takes it. */
    protected static void fill(MachineBlockEntity m, String item, int count) {
        ItemStack stack = ModItems.stack(item, count);
        for (int i = 0; i < m.inputSlots(); i++) {
            if (!m.canPlaceItem(i, stack) || !m.getItem(i).isEmpty()) continue;
            m.setItem(i, stack);
            return;
        }
    }

    /**
     * Once the blocks have settled: when all of the part's land has been there for so many ticks without a break. Until then it waits, for ever
     * if need be. What goes wrong then is this part's trouble alone.
     */
    protected final void later(int ticks, Runnable run) {
        later(ticks, ticks, run);
    }

    private void later(int left, int ticks, Runnable run) {
        int pause = Math.min(left, 10);
        Demos.later(level.getServer(), pause, () -> {
            // Another one may have been built in the meantime
            if (Demos.standing(id()) != this) return;
            if (!there()) later(ticks, ticks, run);
            else if (left > pause) later(left - pause, ticks, run);
            else safely(run);
        });
    }
}

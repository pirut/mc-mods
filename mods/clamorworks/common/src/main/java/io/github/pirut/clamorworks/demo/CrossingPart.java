package io.github.pirut.clamorworks.demo;

import io.github.pirut.clamorworks.core.rail.Car;
import io.github.pirut.clamorworks.core.rail.CarKind;
import io.github.pirut.clamorworks.core.rail.Stop;
import io.github.pirut.clamorworks.core.rail.Train;
import io.github.pirut.clamorworks.machine.TechState;
import io.github.pirut.clamorworks.rail.CarEntity;
import io.github.pirut.clamorworks.rail.RailWorld;
import java.util.List;
import java.util.Locale;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.DyeColor;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.NetherPortalBlock;
import net.minecraft.world.level.block.RailBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.RailShape;

/**
 * A line of rails from the Overworld through a nether portal into the Nether, and a train that carries the same iron there and back. For tests, and not
 * among the parts of {@code demo all}: it digs itself a hall down there.
 *
 * <p>The other kind, {@code trains_between}, stops the game's clock in the tick in which one car is on either side, so that the game can be closed
 * right then. Opened again the train has to go on, with all it had.
 */
final class CrossingPart extends Tracks {
    private static final String ABOVE = "Above", BELOW = "Below";
    /** The train of {@code trains_between}: the vault, which stands in the same world, has to leave it out when it counts. */
    static final String HALF = "Half Train";
    /** The rail right before the portal, and the blocks from a portal to the end of its line. */
    private static final int LAST = 18, LINE = 16, IRON = 10 * 64;

    private Site below;
    private boolean seen, through;
    private int down, back;
    private String last = "";

    private final boolean between;

    CrossingPart(Site site, boolean between) {
        super(site);
        this.between = between;
    }

    @Override
    public String id() {
        return between ? "trains_between" : "trains_nether";
    }

    @Override
    protected boolean lasting() {
        return between;
    }

    private String train() {
        return between ? HALF : "Down Train";
    }

    @Override
    protected void build() {
        if (level.dimension() != Level.OVERWORLD) throw new IllegalStateException("only from the Overworld");
        ServerLevel nether = level.getServer().getLevel(Level.NETHER);
        if (nether == null) throw new IllegalStateException("this game has no Nether");
        DemoTech.learn(TechState.get(level.getServer()), "through_the_fire");
        clearTrains(site.at(0, 0, 10), 24);
        floor(-5, 5, -2, 24, 8);
        BlockPos gate = site.at(0, 0, LAST + 1);
        below = new Site(nether, new BlockPos(Math.floorDiv(gate.getX(), 8), 70, Math.floorDiv(gate.getZ(), 8)), site.ahead());
        for (int x = -4; x <= 4; x++) {
            for (int y = -1; y <= 5; y++) {
                for (int z = -4; z <= LINE + 3; z++) {
                    boolean wall = x == -4 || x == 4 || y == -1 || y == 5 || z == -4 || z == LINE + 3;
                    nether.setBlock(below.at(x, y, z), (wall ? Blocks.POLISHED_BLACKSTONE_BRICKS : Blocks.AIR).defaultBlockState(), QUIET);
                }
            }
        }
        portal(site.shifted(0, LAST + 1));
        portal(below);
        Direction.Axis way = site.ahead().getAxis();
        BlockState rail = Blocks.RAIL.defaultBlockState().setValue(RailBlock.SHAPE, way == Direction.Axis.Z ? RailShape.NORTH_SOUTH : RailShape.EAST_WEST);
        // Twice: the first time they look round and turn to each other
        for (int i = 0; i < 2; i++) {
            for (int z = LAST - LINE; z <= LAST; z++) level.setBlock(site.at(0, 0, z), rail, Block.UPDATE_ALL);
            for (int z = 1; z <= LINE; z++) nether.setBlock(below.at(0, 0, z), rail, Block.UPDATE_ALL);
        }
        station(ABOVE, 0, LAST - LINE + 1, BACK, DyeColor.LIGHT_BLUE, 0);
        BlockPos post = below.at(1, 0, LINE - 1);
        nether.setBlock(post, face(block("station_post"), BACK), Block.UPDATE_ALL);
        name(nether, post, BELOW, DyeColor.RED, 0);
        later(40, () -> {
            Train t = train(train(), 0, LAST - 4, AHEAD, List.of(CarKind.ENGINE, CarKind.CARGO), new Stop(BELOW, Stop.Leave.TIME, 3, 0), new Stop(ABOVE, Stop.Leave.TIME, 3, 0));
            for (int i = 0; i < IRON / 64; i++) RailWorld.items(t.cars().get(1)).setItem(i, new ItemStack(Items.IRON_INGOT, 64));
        });
    }

    /** Two by three, lit, with the rails on the right of it. */
    private static void portal(Site s) {
        BlockState lit = Blocks.NETHER_PORTAL.defaultBlockState().setValue(NetherPortalBlock.AXIS, s.ahead().getClockWise().getAxis());
        for (int x = -2; x <= 1; x++) for (int y = -1; y <= 3; y++) if (x == -2 || x == 1 || y == -1 || y == 3) s.level().setBlock(s.at(x, y, 0), Blocks.OBSIDIAN.defaultBlockState(), QUIET);
        for (int x = -1; x <= 0; x++) for (int y = 0; y <= 2; y++) s.level().setBlock(s.at(x, y, 0), lit, QUIET);
    }

    private Train theTrain() {
        // Found again after the game was closed, it only knows the train by its name
        if (below == null) return net().trains().stream().filter(t -> t.name.equals(train())).findFirst().orElse(null);
        return trips.isEmpty() ? null : net().train(trips.get(0).id);
    }

    @Override
    protected void watch() {
        super.watch();
        Train t = theTrain();
        if (t == null) return;
        int there = 0;
        for (Car c : t.cars()) {
            CarEntity e = RailWorld.entity(c);
            if (e != null && e.level() == below.level()) there++;
        }
        seen |= there == t.cars().size();
        // One car on either side
        boolean half = there == 1 && RailWorld.entity(t.cars().get(0)) != null && RailWorld.entity(t.cars().get(1)) != null;
        if (between && half && !through) level.getServer().tickRateManager().setFrozen(true);
        through |= half;
        String at = t.station() == null ? last : t.station().name;
        if (at.equals(last)) return;
        last = at;
        if (at.equals(BELOW)) down++;
        else if (down > 0) back++;
    }

    @Override
    protected void facts(Facts f) {
        Train t = theTrain();
        int iron = 0;
        if (t != null) for (Car c : t.cars()) if (c.kind == CarKind.CARGO) for (int i = 0; i < RailWorld.items(c).getContainerSize(); i++) iron += RailWorld.items(c).getItem(i).getCount();
        f.put("train", t == null ? "gone" : t.mood().toString().toLowerCase(Locale.ROOT)).put("cars", t == null ? 0 : t.cars().size()).put("at", last.isEmpty() ? "nowhere_yet" : last)
                .put("times_below", down).put("times_back", back).put("iron", iron).put("seen_below", seen).put("seen_on_both_sides", through);
        f.need("train_whole", t != null && t.cars().size() == 2).need("cargo_whole", iron == IRON);
        if (!between) f.need("went_below", down > 0).need("came_back", back > 0).need("seen_below", seen);
        else if (below != null) f.need("on_both_sides", through);
        else f.need("went_on", t != null && t.station() != null);
    }
}

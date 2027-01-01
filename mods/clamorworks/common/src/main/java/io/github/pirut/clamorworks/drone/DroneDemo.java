package io.github.pirut.clamorworks.drone;

import io.github.pirut.clamorworks.Clamorworks;
import io.github.pirut.clamorworks.core.drone.DroneGrid.Kind;
import io.github.pirut.clamorworks.core.drone.DroneGrid.Net;
import io.github.pirut.clamorworks.core.drone.Role;
import io.github.pirut.clamorworks.machine.Txt;
import io.github.pirut.clamorworks.plan.Ghosts;
import io.github.pirut.lib.ServerEvents;
import java.util.List;
import java.util.StringJoiner;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.Container;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;

/**
 * For operators: {@code /clamorworks drones} builds a tower at work in front of you: chests with all four tags, a hut planned and being
 * built, and a wall being taken down. {@code /clamorworks drones check} says how far it is, as words and values for scripts.
 */
final class DroneDemo {
    private static BlockPos last;
    private static ServerLevel lastLevel;

    static void init() {
        ServerEvents.onRegisterCommands((dispatcher, context, selection) -> dispatcher.register(Commands.literal("clamorworks").requires(s -> s.hasPermission(2))
                .then(Commands.literal("drones").executes(c -> build(c.getSource())).then(Commands.literal("check").executes(c -> check(c.getSource()))))));
        ServerEvents.onStopped(server -> {
            last = null;
            lastLevel = null;
        });
    }

    private static int build(CommandSourceStack source) {
        ServerLevel level = source.getLevel();
        Direction ahead = Direction.fromYRot(source.getRotation().y);
        BlockPos at = BlockPos.containing(source.getPosition()).relative(ahead, 16);
        last = at;
        lastLevel = level;
        for (BlockPos p : BlockPos.betweenClosed(at.offset(-13, -1, -13), at.offset(13, 9, 13))) {
            level.setBlock(p, p.getY() < at.getY() ? Blocks.SMOOTH_STONE.defaultBlockState() : Blocks.AIR.defaultBlockState(), Block.UPDATE_CLIENTS | Block.UPDATE_SUPPRESS_DROPS);
        }

        // Power: a pole, and batteries that last for a good while
        set(level, at.offset(4, 0, 0), "line_post");
        for (int i = -1; i <= 1; i += 2) {
            set(level, at.offset(6, 0, 3 * i), "flywheel");
            CompoundTag work = new CompoundTag(), tag = new CompoundTag();
            work.putDouble("stored", 2000);
            tag.put("work", work);
            if (level.getBlockEntity(at.offset(6, 0, 3 * i)) != null) level.getBlockEntity(at.offset(6, 0, 3 * i)).loadWithComponents(tag, level.registryAccess());
        }
        set(level, at, "drone_tower");
        if (level.getBlockEntity(at) instanceof TowerBlockEntity tower) {
            for (int i = 0; i < 12; i++) tower.dock(Kind.CARRIER);
            for (int i = 0; i < 8; i++) tower.dock(Kind.BUILDER);
        }

        DroneLevel drones = DroneLevel.of(level);
        Container supply = chest(level, at.offset(-10, 0, -10), Blocks.CHEST), more = chest(level, at.offset(10, 0, -10), Blocks.BARREL);
        chest(level, at.offset(-10, 0, 10), Blocks.CHEST);
        chest(level, at.offset(10, 0, 10), Blocks.BARREL);
        chest(level, at.offset(0, 0, 11), Blocks.BARREL);
        for (Item item : List.of(Items.IRON_INGOT, Items.COPPER_INGOT, Items.REDSTONE, Items.OAK_PLANKS, Items.GLASS)) fill(supply, item, 192);
        for (Item item : List.of(Items.OAK_STAIRS, Items.SPRUCE_LOG, Items.LANTERN, Items.OAK_DOOR, Items.COBBLESTONE)) fill(more, item, 64);
        drones.tag(at.offset(-10, 0, -10), Direction.UP, Role.SUPPLY);
        drones.tag(at.offset(10, 0, -10), Direction.UP, Role.SUPPLY);
        wish(drones.tag(at.offset(-10, 0, 10), Direction.UP, Role.REQUEST), Items.IRON_INGOT, 100, Items.REDSTONE, 40);
        drones.tag(at.offset(10, 0, 10), Direction.UP, Role.STORE);
        wish(drones.tag(at.offset(0, 0, 11), Direction.UP, Role.BUFFER), Items.COPPER_INGOT, 64, Items.GLASS, 20);

        // A wall to be taken down, and a hut to be built
        for (int x = -3; x <= 3; x++) for (int y = 0; y < 3; y++) level.setBlock(at.offset(x, y, -8), Blocks.BRICKS.defaultBlockState(), Block.UPDATE_ALL);
        Ghosts.of(level).demo(at.offset(-9, 0, -3), at.offset(-3, 0, -8), at.offset(3, 2, -8), hut());
        source.sendSuccess(() -> Txt.of("demo.drones", "A drone tower at work in front of you"), true);
        return 1;
    }

    /** Lines of a 5 x 5 hut, from the floor up; see {@link Ghosts#demo}. */
    private static String[][] hut() {
        return new String[][] {
                {"lpppl", "p...p", "p...p", "p...p", "lpdpl"},
                {"lpgpl", "p...p", "g...g", "p...p", "lp.pl"},
                {"lpppl", "p...p", "p.o.p", "p...p", "lpppl"},
                {"nnnnn", "ppppp", "ppppp", "ppppp", "sssss"}};
    }

    private static int check(CommandSourceStack source) {
        if (last == null || lastLevel != source.getLevel()) {
            source.sendFailure(Txt.of("demo.no_drones", "No drones here yet. Build some with /clamorworks drones"));
            return 0;
        }
        Net<ItemKey> net = DroneLevel.of(lastLevel).net(last);
        String line = net == null ? "net=none" : "rest=" + (net.idle(Kind.CARRIER) + net.idle(Kind.BUILDER)) + " flying=" + (net.flying(Kind.CARRIER) + net.flying(Kind.BUILDER))
                + " sites=" + net.sites() + " waiting=" + net.waiting() + " request_iron=" + count(last.offset(-10, 0, 10), Items.IRON_INGOT)
                + " buffer_glass=" + count(last.offset(0, 0, 11), Items.GLASS) + " store_bricks=" + count(last.offset(10, 0, 10), Items.BRICKS)
                + " door=" + lastLevel.getBlockState(last.offset(-7, 0, 1)).is(Blocks.OAK_DOOR) + " hut_missing=" + missing();
        Clamorworks.LOG.info("Drones: {}", line);
        source.sendSuccess(() -> Component.literal(line), false);
        return 1;
    }

    /** The first few blocks of the hut that aren't there yet, and why. */
    private static String missing() {
        Ghosts plans = Ghosts.of(lastLevel);
        StringJoiner out = new StringJoiner(";");
        int n = 0;
        for (BlockPos p : BlockPos.betweenClosed(last.offset(-9, 0, -3), last.offset(-5, 3, 1))) {
            String why = plans.missing(p);
            if (why != null && n++ < 4) out.add(why);
        }
        return n == 0 ? "none" : out.toString();
    }

    private static int count(BlockPos pos, Item item) {
        int n = 0;
        Container c = Boxes.at(lastLevel, pos);
        for (int i = 0; c != null && i < c.getContainerSize(); i++) if (c.getItem(i).is(item)) n += c.getItem(i).getCount();
        return n;
    }

    private static void set(ServerLevel level, BlockPos pos, String id) {
        BlockState s = BuiltInRegistries.BLOCK.get(Clamorworks.id(id)).defaultBlockState();
        level.setBlock(pos, s, Block.UPDATE_ALL);
    }

    private static Container chest(ServerLevel level, BlockPos pos, Block block) {
        BlockState s = block.defaultBlockState();
        if (s.hasProperty(BlockStateProperties.FACING)) s = s.setValue(BlockStateProperties.FACING, Direction.NORTH);
        level.setBlock(pos, s, Block.UPDATE_ALL);
        return Boxes.at(level, pos);
    }

    private static void fill(Container c, Item item, int n) {
        int most = new ItemStack(item).getMaxStackSize();
        for (int i = 0; c != null && i < c.getContainerSize() && n > 0; i++) {
            if (!c.getItem(i).isEmpty()) continue;
            c.setItem(i, new ItemStack(item, Math.min(n, most)));
            n -= most;
        }
    }

    private static void wish(DroneLevel.Tagged t, Item a, int na, Item b, int nb) {
        t.wishes.set(0, new ItemStack(a), na);
        t.wishes.set(1, new ItemStack(b), nb);
    }

    private DroneDemo() {}
}

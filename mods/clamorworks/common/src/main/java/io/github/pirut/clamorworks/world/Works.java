package io.github.pirut.clamorworks.world;

import io.github.pirut.clamorworks.ModItems;
import io.github.pirut.clamorworks.core.Fluid;
import io.github.pirut.clamorworks.core.logic.Sig;
import io.github.pirut.clamorworks.team.Teams;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.function.BiConsumer;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;

/**
 * What every system tells the Works Ledger, the alerts and the Works Map. Call these from wherever the thing happens, on the server
 * thread; they are cheap, and do nothing on a client.
 */
public final class Works {
    // ------------------------------------------------------------------ the ledger

    // Each team has a ledger of its own. A MachineBlockEntity says by itself whose it is, so what is counted in its tick goes to the right one. Whatever else
    // counts something calls it with the team as the last number: Teams.team(blockEntity), or Teams.team(server, uuid) for a train.

    /** The machine at work, or null. */
    private static BlockPos at;

    /** What is counted from now until {@link #done} is that of whoever built what stands here. */
    public static void from(BlockPos pos) {
        at = pos;
    }

    public static void done() {
        at = null;
    }

    private static int team(ServerLevel level) {
        return at == null ? Teams.EVERYONE : Teams.team(level, at);
    }

    /** A machine made this. Only count things once, where they are made; players' own crafting isn't counted. */
    public static void made(Level level, Item item, long n) {
        if (level instanceof ServerLevel s && n > 0) hooks.count(s, team(s), ModItems.id(item), n, true);
    }

    /** A machine (or a turret, an engine, a reactor) used this up. */
    public static void used(Level level, Item item, long n) {
        if (level instanceof ServerLevel s && n > 0) hooks.count(s, team(s), ModItems.id(item), n, false);
    }

    public static void made(Level level, Item item, long n, int team) {
        if (level instanceof ServerLevel s && n > 0) hooks.count(s, team, ModItems.id(item), n, true);
    }

    public static void used(Level level, Item item, long n, int team) {
        if (level instanceof ServerLevel s && n > 0) hooks.count(s, team, ModItems.id(item), n, false);
    }

    public static void used(Level level, Fluid fluid, long n, int team) {
        if (level instanceof ServerLevel s && n > 0) hooks.count(s, team, FLUIDS[fluid.ordinal()], n, false);
    }

    public static void made(Level level, ItemStack stack) {
        if (!stack.isEmpty()) made(level, stack.getItem(), stack.getCount());
    }

    public static void used(Level level, ItemStack stack) {
        if (!stack.isEmpty()) used(level, stack.getItem(), stack.getCount());
    }

    /** Boilers count every tick. */
    private static final String[] FLUIDS = Arrays.stream(Fluid.values()).map(f -> Sig.fluid(f.name())).toArray(String[]::new);

    public static void made(Level level, Fluid fluid, long n) {
        if (level instanceof ServerLevel s && n > 0) hooks.count(s, team(s), FLUIDS[fluid.ordinal()], n, true);
    }

    public static void used(Level level, Fluid fluid, long n) {
        if (level instanceof ServerLevel s && n > 0) hooks.count(s, team(s), FLUIDS[fluid.ordinal()], n, false);
    }

    /** Noise made, in Din. Called by {@code skarn.Din} for everything that is emitted: nobody else has to. */
    public static void noise(Level level, BlockPos pos, double amount) {
        if (level instanceof ServerLevel s && amount > 0) hooks.noise(s, pos, amount);
    }

    /**
     * How a machine is doing, told once a second by each of them, for the ledger and the map.
     *
     * @param status a {@code machine.Status} by its number, with {@code arg} as it goes with that
     * @param rate   0..1 of its full pace
     */
    public static void runs(Level level, BlockPos at, Block block, int status, int arg, double rate) {
        if (level instanceof ServerLevel s) hooks.runs(s, at, block, status, arg, rate);
    }

    // ------------------------------------------------------------------ alerts

    public enum Alert {
        /** Something of ours is being hit, or was broken by the Skarn. */
        ATTACKED, DESTROYED,
        NO_POWER,
        /** A turret or a Gun Wagon without clips, a long gun without shells. */
        NO_AMMO,
        NO_FUEL,
        /** A train that has not been able to go on for a while, or can't find its way. */
        TRAIN_STUCK,
        /** A player's own: a note block on a signal cable. */
        ALARM,
        /** Drones are asked for something that nobody has. */
        DRONES_SHORT,
        /** The Skarn are at a train. */
        TRAIN_ATTACKED,
        /** About to break: a car of a train, or whatever else can be hurt and mended. */
        BADLY_HURT,
        /** A train has been waiting at a portal for a while. */
        AT_PORTAL
    }

    /**
     * Tells the players about trouble at a place, as a small note in the corner that points there. May be called every tick: the same kind near
     * the same place is only told once in a while.
     *
     * @param what the thing it is about, as a name: the block's, or the train's
     */
    public static void alert(Level level, BlockPos at, Alert kind, Component what) {
        if (level instanceof ServerLevel s) hooks.alert(s, at, kind, what, Teams.about(s, at));
    }

    /** The same for something that moves about, so that the place doesn't say whose it is. @param team whose players are told */
    public static void alert(Level level, BlockPos at, Alert kind, Component what, int team) {
        if (level instanceof ServerLevel s) hooks.alert(s, at, kind, what, team);
    }

    // ------------------------------------------------------------------ the map

    /** Where a {@link Marks} puts what is to be seen on the map. */
    public interface MapSink {
        /** @param yaw where it points, in the game's degrees; NaN for no direction. @param color ARGB. @param name shown under the pointer, or null */
        void mark(double x, double z, float yaw, int color, Component name);

        /** A line, as of a track or a flight. */
        void line(double x0, double z0, double x1, double z1, int color);

        /** Whether the player asking sees this place at all: no need to send the rest. */
        boolean sees(double x, double z);

        /** The team of the player asking. Trains, drones and machines are only shown to those they belong to: {@code if (out.team() == Teams.team(...))}. */
        default int team() {
            return Teams.EVERYONE;
        }
    }

    /** Lists a layer's marks, now and then while somebody has the map open. Works from what it knows by itself: loads no chunks. */
    public interface Marks {
        void list(ServerLevel level, MapSink out);
    }

    /** One layer of the map. */
    public record Layer(String id, Component name, String icon, Marks marks) {}

    private static final Map<String, Layer> LAYERS = new LinkedHashMap<>();

    /** Adds a layer ("trains", "drones"), while the mod starts up. {@code icon} is an item id for its button. */
    public static void mapLayer(String id, Component name, String icon, Marks marks) {
        LAYERS.put(id, new Layer(id, name, icon, marks));
    }

    public static Map<String, Layer> mapLayers() {
        return LAYERS;
    }

    /**
     * What a player can order for a place picked on the map: "Fire here", "Walk here". {@code act} runs on the server and answers the player
     * itself. A map screen lists them for the place under the pointer and calls {@code gear.GearNet.orderFromMap}.
     */
    public record MapOrder(String id, Component name, String icon, BiConsumer<ServerPlayer, BlockPos> act) {}

    private static final Map<String, MapOrder> ORDERS = new LinkedHashMap<>();

    /** Adds an order, while the mod starts up. The position's height is that of the ground if it is known, and 0 if not. */
    public static void mapOrder(String id, Component name, String icon, BiConsumer<ServerPlayer, BlockPos> act) {
        ORDERS.put(id, new MapOrder(id, name, icon, act));
    }

    public static Map<String, MapOrder> mapOrders() {
        return ORDERS;
    }

    // ------------------------------------------------------------------ filled in by the logic package

    public interface Hooks {
        void count(ServerLevel level, int team, String what, long n, boolean made);

        void noise(ServerLevel level, BlockPos at, double amount);

        void alert(ServerLevel level, BlockPos at, Alert kind, Component what, int team);

        void runs(ServerLevel level, BlockPos at, Block block, int status, int arg, double rate);
    }

    private static Hooks hooks = new Hooks() {
        @Override
        public void count(ServerLevel level, int team, String what, long n, boolean made) {}

        @Override
        public void noise(ServerLevel level, BlockPos at, double amount) {}

        @Override
        public void alert(ServerLevel level, BlockPos at, Alert kind, Component what, int team) {}

        @Override
        public void runs(ServerLevel level, BlockPos at, Block block, int status, int arg, double rate) {}
    };

    public static void hooks(Hooks by) {
        hooks = by;
    }

    private Works() {}
}

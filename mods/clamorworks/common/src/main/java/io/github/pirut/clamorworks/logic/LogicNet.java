package io.github.pirut.clamorworks.logic;

import io.github.pirut.clamorworks.Clamorworks;
import io.github.pirut.clamorworks.ModItems;
import io.github.pirut.clamorworks.core.logic.Comparer;
import io.github.pirut.clamorworks.core.logic.SignalGraph;
import io.github.pirut.clamorworks.core.logic.Signals;
import io.github.pirut.clamorworks.logistics.BeltBlockEntity;
import io.github.pirut.clamorworks.machine.BigBlock;
import io.github.pirut.clamorworks.team.Teams;
import io.github.pirut.clamorworks.world.Chunks;
import io.github.pirut.clamorworks.world.SignalPort;
import io.github.pirut.clamorworks.world.Spot;
import io.github.pirut.clamorworks.world.Stacks;
import io.github.pirut.lib.Net;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;
import net.minecraft.core.BlockPos;
import net.minecraft.core.RegistryAccess;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.state.BlockState;
import org.jetbrains.annotations.Nullable;

/** Messages about cables, the blocks on them and their screens, the ledger, alerts and the map. */
public final class LogicNet {
    /** To clients. */
    private static final ResourceLocation CABLES = Clamorworks.id("cables"), HOLD = Clamorworks.id("cable_hold"), OPEN = Clamorworks.id("logic_open"),
            LIVE = Clamorworks.id("logic_live"), DIVIDER = Clamorworks.id("divider"), PAGE = Clamorworks.id("ledger_page"), ALERT = Clamorworks.id("alert"),
            TILES = Clamorworks.id("map_tiles"), MARKS = Clamorworks.id("map_marks");
    /** To the server. */
    private static final ResourceLocation ASK = Clamorworks.id("logic_ask"), SET = Clamorworks.id("logic_set"), CUT = Clamorworks.id("logic_cut"), EDIT = Clamorworks.id("logic_edit"),
            DIVIDER_SET = Clamorworks.id("divider_set"), ASK_PAGE = Clamorworks.id("ledger_ask"), ASK_MAP = Clamorworks.id("map_ask"), STAMP = Clamorworks.id("settings");

    /** What the client does with each; set at its start, so nothing here names a client class. */
    public static Consumer<CompoundTag> onCables = t -> {}, onHold = t -> {}, onOpen = t -> {}, onLive = t -> {}, onDivider = t -> {}, onPage = t -> {},
            onAlert = t -> {}, onTiles = t -> {}, onMarks = t -> {};
    public static Runnable openLedger = () -> {};

    /** How far from a block its settings can be changed. */
    private static final double REACH = 12;
    /** Signals in one message at most. */
    private static final int MOST = 60;

    static void init() {
        Net.toClient(CABLES, t -> onCables.accept(t));
        Net.toClient(HOLD, t -> onHold.accept(t));
        Net.toClient(OPEN, t -> onOpen.accept(t));
        Net.toClient(LIVE, t -> onLive.accept(t));
        Net.toClient(DIVIDER, t -> onDivider.accept(t));
        Net.toClient(PAGE, t -> onPage.accept(t));
        Net.toClient(ALERT, t -> onAlert.accept(t));
        Net.toClient(TILES, t -> onTiles.accept(t));
        Net.toClient(MARKS, t -> onMarks.accept(t));
        Net.toServer(ASK, (player, t) -> {
            SignalWorld.Knot k = knot(player, t);
            if (k != null) Net.send(player, LIVE, live(player.serverLevel(), k));
            else Net.send(player, LIVE, at(Spot.get(t, "pos")));
        });
        Net.toServer(EDIT, (player, t) -> {
            BlockPos pos = Spot.get(t, "pos");
            if (near(player, pos)) open(player, pos);
        });
        Net.toServer(SET, (player, t) -> {
            BlockPos pos = Spot.get(t, "pos");
            SignalWorld w = SignalWorld.of(player.serverLevel());
            SignalWorld.Knot k = near(player, pos) ? w.make(pos) : null;
            if (k == null) return;
            w.change(k, t.getString("set"));
            w.tidy(k);
        });
        Net.toServer(CUT, (player, t) -> {
            SignalWorld.Knot k = knot(player, t);
            if (k == null) return;
            SignalWorld w = SignalWorld.of(player.serverLevel());
            int[] n = w.cut(k);
            w.tidy(k);
            for (int c = 0; c < n.length; c++) {
                for (int left = player.hasInfiniteMaterials() ? 0 : n[c]; left > 0; left -= 64) {
                    player.getInventory().placeItemBackInInventory(new ItemStack(LogicContent.cable(c), Math.min(64, left)));
                }
            }
        });
        Net.toServer(DIVIDER_SET, (player, t) -> {
            BlockPos pos = Spot.get(t, "pos");
            if (!near(player, pos) || !(player.level().getBlockEntity(pos) instanceof BeltBlockEntity belt)) return;
            belt.setRules(Stacks.quietly(player.registryAccess(), t.getCompound("filter")), t.getByte("out"), t.getByte("sort"), t.getByte("in"));
        });
        Net.toServer(ASK_PAGE, (player, t) -> Net.send(player, PAGE, LedgerData.of(player.server, Teams.team(player)).page(t)));
        Net.toServer(ASK_MAP, WorksMap::answer);
        Net.toServer(STAMP, Stamp::asked);
    }

    // ------------------------------------------------------------------ from the server

    static void cables(ServerPlayer player, CompoundTag tag) {
        Net.send(player, CABLES, tag);
    }

    /** The end of a cable a player has in hand; pos null for none. */
    static void hold(ServerPlayer player, @Nullable BlockPos pos, int color, int knob) {
        CompoundTag t = new CompoundTag();
        if (pos != null) {
            Spot.put(t, "pos", pos);
            t.putInt("color", color);
            t.putInt("knob", knob);
        }
        Net.send(player, HOLD, t);
    }

    static void alert(ServerPlayer player, CompoundTag tag) {
        Net.send(player, ALERT, tag);
    }

    static void tiles(ServerPlayer player, CompoundTag tag) {
        Net.send(player, TILES, tag);
    }

    static void marks(ServerPlayer player, CompoundTag tag) {
        Net.send(player, MARKS, tag);
    }

    /** Opens the screen of whatever is on a cable here. */
    static void open(ServerPlayer player, BlockPos pos) {
        ServerLevel level = player.serverLevel();
        SignalWorld.Knot k = SignalWorld.of(level).make(pos);
        if (k == null) return;
        BlockState state = level.getBlockState(pos);
        CompoundTag t = live(level, k);
        t.putInt("kind", k.kind.ordinal());
        t.putString("set", k.set);
        t.putString("name", Component.Serializer.toJson(state.getBlock().getName(), RegistryAccess.EMPTY));
        Ties.Sort sort = Ties.sort(level, pos, state);
        SignalPort port = Ties.port(level, pos);
        if (sort != null) t.putInt("sort", sort.ordinal());
        t.putBoolean("condition", port != null && port.takesCondition());
        Net.send(player, OPEN, t);
        SignalWorld.of(level).tidy(k);
    }

    /** Opens the small screen of a divider. */
    public static void openDivider(ServerPlayer player, BlockPos pos, BeltBlockEntity belt) {
        CompoundTag t = new CompoundTag();
        Spot.put(t, "pos", pos);
        if (!belt.filter().isEmpty()) t.put("filter", belt.filter().save(player.registryAccess()));
        t.putByte("out", (byte) belt.firstOut());
        t.putByte("sort", (byte) belt.filterOut());
        t.putByte("in", (byte) belt.firstIn());
        Net.send(player, DIVIDER, t);
    }

    private static CompoundTag live(ServerLevel level, SignalWorld.Knot k) {
        SignalGraph g = SignalWorld.of(level).graph();
        CompoundTag t = new CompoundTag();
        Spot.put(t, "pos", k.pos);
        t.put("in", write(g.heard(k.node, SignalGraph.IN)));
        t.put("out", write(k.node.said()));
        if (k.kind == KnotKind.TIE) t.putString("set", k.set);
        t.putBoolean("met", k.tie != null ? SignalWorld.met(k) : !(k.node.brain() instanceof Comparer c) || c.on());
        t.putInt("cables", k.node.cables());
        BlockState own = level.getBlockState(k.pos);
        if (k.kind == KnotKind.SENSOR && own.getBlock() instanceof SensorBlock) {
            BlockPos at = k.pos.relative(own.getValue(SensorBlock.FACING));
            BlockState seen = Chunks.there(level, at) ? Chunks.state(level, BigBlock.resolve(level, at)) : null;
            if (seen != null && !seen.isAir()) {
                t.putString("sees", Component.Serializer.toJson(seen.getBlock().getName(), RegistryAccess.EMPTY));
                if (seen.getBlock().asItem() != Items.AIR) t.putString("picture", ModItems.id(seen.getBlock().asItem()));
            }
        }
        return t;
    }

    private static CompoundTag write(Signals s) {
        List<Integer> order = new ArrayList<>();
        for (int i = 0; i < s.size(); i++) order.add(i);
        if (order.size() > MOST) order.sort((a, b) -> Integer.compare(Math.abs(s.count(b)), Math.abs(s.count(a))));
        CompoundTag t = new CompoundTag();
        for (int i = 0; i < Math.min(MOST, order.size()); i++) t.putInt(s.signal(order.get(i)), s.count(order.get(i)));
        return t;
    }

    private static boolean near(ServerPlayer player, BlockPos pos) {
        return !player.isSpectator() && Chunks.there(player.level(), pos) && player.distanceToSqr(pos.getX() + 0.5, pos.getY() + 0.5, pos.getZ() + 0.5) < REACH * REACH
                && player.mayBuild() && player.level().mayInteract(player, pos);
    }

    @Nullable
    private static SignalWorld.Knot knot(ServerPlayer player, CompoundTag t) {
        BlockPos pos = Spot.get(t, "pos");
        return near(player, pos) ? SignalWorld.of(player.serverLevel()).knot(pos) : null;
    }

    // ------------------------------------------------------------------ from the client

    public static void ask(BlockPos pos) {
        Net.sendToServer(ASK, at(pos));
    }

    /** Asks for the screen of a block's condition, tied or not. */
    public static void edit(BlockPos pos) {
        Net.sendToServer(EDIT, at(pos));
    }

    public static void set(BlockPos pos, String set) {
        CompoundTag t = at(pos);
        t.putString("set", set);
        Net.sendToServer(SET, t);
    }

    public static void cut(BlockPos pos) {
        Net.sendToServer(CUT, at(pos));
    }

    public static void setDivider(CompoundTag t) {
        Net.sendToServer(DIVIDER_SET, t);
    }

    public static void askPage(CompoundTag t) {
        Net.sendToServer(ASK_PAGE, t);
    }

    /** Copies the settings of a block, or puts the copied ones on it. */
    public static void stamp(BlockPos pos, boolean paste) {
        CompoundTag t = at(pos);
        t.putBoolean("paste", paste);
        Net.sendToServer(STAMP, t);
    }

    public static void askMap(CompoundTag t) {
        Net.sendToServer(ASK_MAP, t);
    }

    private static CompoundTag at(BlockPos pos) {
        CompoundTag t = new CompoundTag();
        Spot.put(t, "pos", pos);
        return t;
    }

    private LogicNet() {}
}

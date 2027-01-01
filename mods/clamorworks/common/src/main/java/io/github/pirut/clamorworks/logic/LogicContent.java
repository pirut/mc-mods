package io.github.pirut.clamorworks.logic;

import io.github.pirut.clamorworks.Reg;
import io.github.pirut.clamorworks.core.ledger.Ledger;
import io.github.pirut.clamorworks.core.logic.SignalGraph;
import io.github.pirut.clamorworks.machine.Txt;
import io.github.pirut.clamorworks.skarn.SkarnEntity;
import io.github.pirut.clamorworks.team.Teams;
import io.github.pirut.clamorworks.world.Builder;
import io.github.pirut.clamorworks.world.SignalPort;
import io.github.pirut.clamorworks.world.Works;
import io.github.pirut.lib.ServerEvents;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Supplier;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.Item;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Mirror;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.level.block.SoundType;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.minecraft.world.level.material.MapColor;
import net.minecraft.world.level.material.PushReaction;

/** Signal cable, sensors, the ledger and the map. */
public final class LogicContent {
    /** For the creative tab, in order. */
    public static final List<Reg<? extends Item>> ITEMS = new ArrayList<>();

    private static final Reg<CableItem> BLUE_CABLE = item("blue_cable", () -> new CableItem(SignalGraph.BLUE, new Item.Properties()));
    private static final Reg<CableItem> YELLOW_CABLE = item("yellow_cable", () -> new CableItem(SignalGraph.YELLOW, new Item.Properties()));
    public static final Reg<SensorBlock> SENSOR = block("sensor", () -> new SensorBlock(desk()));
    public static final Reg<LogicBlock> COMPARER = block("comparer", () -> new LogicBlock(KnotKind.COMPARER, desk()));
    public static final Reg<LogicBlock> CALCULATOR = block("calculator", () -> new LogicBlock(KnotKind.CALCULATOR, desk()));
    public static final Reg<LogicBlock> CONSTANT_BOARD = block("constant_board", () -> new LogicBlock(KnotKind.CONSTANT, desk()));
    public static final Reg<LedgerBoardBlock> LEDGER_BOARD = block("ledger_board", () -> new LedgerBoardBlock(desk()));

    public static void init() {
        LogicNet.init();
        MapPlans.init();
        Cables.init();
        SignalPort.Hook.allowed = SignalWorld::allowed;
        SignalPort.Hook.rule = SignalWorld::rule;
        // Plans take the cables along, and what every block on them is set to
        Builder.extra("cables", new Builder.Extra() {
            @Override
            public void copy(ServerLevel level, BlockPos pos, CompoundTag out) {
                CompoundTag t = SignalWorld.copy(level, pos);
                if (t != null) out.merge(t);
            }

            @Override
            public void paste(ServerLevel level, BlockPos pos, CompoundTag in, Mirror mirror, Rotation rotation) {
                SignalWorld.paste(level, pos, in, p -> {
                    int[] t = Builder.turn(p.getX(), p.getZ(), mirror, rotation);
                    return new BlockPos(t[0], p.getY(), t[1]);
                });
            }
        });
        Works.hooks(new Works.Hooks() {
            @Override
            public void count(ServerLevel level, int team, String what, long n, boolean made) {
                LedgerData.of(level.getServer(), team).count(what, n, made);
            }

            @Override
            public void noise(ServerLevel level, BlockPos at, double amount) {
                LedgerData.of(level.getServer(), Teams.about(level, at)).stat(Ledger.NOISE, amount);
            }

            @Override
            public void alert(ServerLevel level, BlockPos at, Works.Alert kind, Component what, int team) {
                Alerts.raise(level, at, kind, what, team);
            }

            @Override
            public void runs(ServerLevel level, BlockPos at, Block block, int status, int arg, double rate) {
                Roster.say(level, at, block, status, arg, rate);
            }
        });
        ServerEvents.onTick(SignalWorld::tickAll);
        ServerEvents.onTick(Cables::tick);
        ServerEvents.onTick(Stamp::tidy);
        ServerEvents.onTick(LedgerData::tick);
        ServerEvents.onTick(Alerts::tick);
        ServerEvents.onTick(WorksMap::tick);
        ServerEvents.onTick(MapPlans::tick);
        ServerEvents.onTick(Roster::tick);
        Works.mapLayer("still", Txt.of("map.still", "Standing still"), "minecraft:clock", Roster::marks);
        ServerEvents.onDeath((entity, source) -> {
            if (!(entity instanceof SkarnEntity) || !(entity.level() instanceof ServerLevel level)) return;
            // That of whoever did it, or of the works whose turrets did
            int team = source.getEntity() instanceof ServerPlayer p ? Teams.team(p) : Teams.about(level, entity.blockPosition());
            LedgerData.of(level.getServer(), team).stat(Ledger.FELLED, 1);
        });
        ServerEvents.onStopped(server -> {
            SignalWorld.stopped(server);
            LedgerData.stopped(server);
            Cables.clear();
            Stamp.clear();
            Alerts.clear();
            WorksMap.clear();
            MapPlans.clear();
            Roster.clear();
        });
    }

    /** How many of something a team's machines have ever made, by its id. For the demo. */
    public static long made(net.minecraft.server.MinecraftServer server, int team, String id) {
        Ledger.Entry e = LedgerData.of(server, team).ledger.find(id);
        return e == null ? 0 : e.made.total();
    }

    /** The cable of a colour: {@link SignalGraph#BLUE} or YELLOW. */
    public static Item cable(int color) {
        return color == SignalGraph.BLUE ? BLUE_CABLE.get() : YELLOW_CABLE.get();
    }

    /** The name of a cable's colour. */
    public static Component color(int color) {
        return color == SignalGraph.BLUE ? Txt.of("cable.blue", "Blue") : Txt.of("cable.yellow", "Yellow");
    }

    private static BlockBehaviour.Properties desk() {
        return BlockBehaviour.Properties.of().mapColor(MapColor.DEEPSLATE).strength(1, 4).sound(SoundType.WOOD).noOcclusion().pushReaction(PushReaction.BLOCK);
    }

    private static <T extends Item> Reg<T> item(String id, Supplier<T> factory) {
        Reg<T> r = Reg.of(Registries.ITEM, id, factory);
        ITEMS.add(r);
        return r;
    }

    private static <B extends Block> Reg<B> block(String id, Supplier<B> factory) {
        Reg<B> r = Reg.of(Registries.BLOCK, id, factory);
        item(id, () -> new BlockItem(r.get(), new Item.Properties()));
        return r;
    }

    private LogicContent() {}
}

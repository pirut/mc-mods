package io.github.pirut.clamorworks.logic;

import io.github.pirut.clamorworks.Reg;
import io.github.pirut.clamorworks.core.ledger.Ledger;
import io.github.pirut.clamorworks.core.logic.SignalGraph;
import io.github.pirut.clamorworks.machine.Txt;
import io.github.pirut.clamorworks.skarn.SkarnEntity;
import io.github.pirut.clamorworks.world.SignalPort;
import io.github.pirut.clamorworks.world.Works;
import io.github.pirut.lib.ServerEvents;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Supplier;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.Item;
import net.minecraft.world.level.block.Block;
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
        Cables.init();
        SignalPort.Hook.allowed = SignalWorld::allowed;
        Works.hooks(new Works.Hooks() {
            @Override
            public void count(ServerLevel level, String what, long n, boolean made) {
                LedgerData.of(level.getServer()).count(what, n, made);
            }

            @Override
            public void noise(ServerLevel level, double amount) {
                LedgerData.of(level.getServer()).stat(Ledger.NOISE, amount);
            }

            @Override
            public void alert(ServerLevel level, BlockPos at, Works.Alert kind, Component what) {
                Alerts.raise(level, at, kind, what);
            }
        });
        ServerEvents.onTick(SignalWorld::tickAll);
        ServerEvents.onTick(Cables::tick);
        ServerEvents.onTick(LedgerData::tick);
        ServerEvents.onTick(Alerts::tick);
        ServerEvents.onTick(WorksMap::tick);
        ServerEvents.onDeath((entity, source) -> {
            if (entity instanceof SkarnEntity && entity.level() instanceof ServerLevel level) LedgerData.of(level.getServer()).stat(Ledger.FELLED, 1);
        });
        ServerEvents.onStopped(server -> {
            SignalWorld.stopped(server);
            LedgerData.stopped(server);
            Cables.clear();
            Alerts.clear();
            WorksMap.clear();
        });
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

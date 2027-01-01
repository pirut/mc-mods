package io.github.pirut.clamorworks.client;

import io.github.pirut.clamorworks.client.logic.AlertView;
import io.github.pirut.clamorworks.client.logic.CableView;
import io.github.pirut.clamorworks.client.logic.LedgerScreen;
import io.github.pirut.clamorworks.client.logic.LogicView;
import io.github.pirut.clamorworks.client.logic.MapScreen;
import io.github.pirut.clamorworks.client.logic.StampKeys;
import io.github.pirut.clamorworks.client.screen.MachineScreen;
import io.github.pirut.clamorworks.logic.LogicNet;
import io.github.pirut.clamorworks.logic.MapPlans;
import io.github.pirut.lib.ClientHooks;
import net.minecraft.client.Minecraft;

/** Signal cable, sensors, the ledger and the map: the client side. */
public final class LogicClient {
    public static void init() {
        LogicNet.onCables = CableView::cables;
        LogicNet.onHold = CableView::hold;
        LogicNet.onOpen = LogicView::open;
        LogicNet.onLive = LogicView::live;
        LogicNet.onDivider = LogicView::divider;
        LogicNet.onPage = LogicView::page;
        LogicNet.onAlert = AlertView::alert;
        LogicNet.onTiles = LogicView::tiles;
        LogicNet.onMarks = LogicView::marks;
        MapPlans.onAnswer = LogicView::built;
        LogicNet.openLedger = () -> Minecraft.getInstance().setScreen(new LedgerScreen(null));
        MachineScreen.condition = LogicView::condition;
        MachineScreen.editCondition = LogicView::edit;
        ClientHooks.key(AlertView.LEDGER, () -> Minecraft.getInstance().setScreen(new LedgerScreen(null)));
        ClientHooks.key(AlertView.MAP, () -> Minecraft.getInstance().setScreen(new MapScreen(null)));
        StampKeys.init();
        WorldDraw.solid(CableView::paint);
    }

    public static void register(ClientSink sink) {}

    public static void tick() {
        StampKeys.tick();
    }

    private LogicClient() {}
}

package io.github.pirut.clamorworks.client;

import io.github.pirut.clamorworks.client.logistics.ArmRenderer;
import io.github.pirut.clamorworks.client.logistics.BeltRenderer;
import io.github.pirut.clamorworks.client.logistics.GateRenderer;
import io.github.pirut.clamorworks.client.logistics.GateScreen;
import io.github.pirut.clamorworks.client.logistics.ItemDraw;
import io.github.pirut.clamorworks.client.logistics.PoleRange;
import io.github.pirut.clamorworks.client.logistics.PostRenderer;
import io.github.pirut.clamorworks.client.logistics.TankRenderer;
import io.github.pirut.clamorworks.logistics.ArmBlockEntity;
import io.github.pirut.clamorworks.logistics.BeltBlockEntity;
import io.github.pirut.clamorworks.logistics.BeltWorld;
import io.github.pirut.clamorworks.logistics.GateBlockEntity;
import io.github.pirut.clamorworks.logistics.GateNet;
import io.github.pirut.clamorworks.logistics.LogisticsContent;
import io.github.pirut.clamorworks.logistics.PostBlockEntity;
import io.github.pirut.clamorworks.logistics.TankBlockEntity;
import net.minecraft.client.Minecraft;
import net.minecraft.world.level.Level;

/** The client side of belts, arms, posts and pipes: renderers, and the client's own run of the belts. */
public final class LogisticsClient {
    private static final PoleRange POLES = new PoleRange();

    public static void init() {
        LogisticsContent.onBeltMessage(tag -> {
            Level level = Minecraft.getInstance().level;
            if (level != null) BeltWorld.receive(level, tag);
        });
        WorldDraw.seeThrough(POLES::draw);
        GateNet.client = GateScreen::heard;
    }

    public static void register(ClientSink sink) {
        sink.<BeltBlockEntity>blockEntity(LogisticsContent.BELT.get(), BeltRenderer::new);
        sink.<ArmBlockEntity>blockEntity(LogisticsContent.ARM.get(), ArmRenderer::new);
        sink.<PostBlockEntity>blockEntity(LogisticsContent.POST.get(), PostRenderer::new);
        sink.<TankBlockEntity>blockEntity(LogisticsContent.TANK.get(), TankRenderer::new);
        sink.<GateBlockEntity>blockEntity(LogisticsContent.GATE.get(), GateRenderer::new);
    }

    public static void tick() {
        Level level = Minecraft.getInstance().level;
        if (level == null) return;
        BeltWorld.keepClient(level);
        BeltWorld.of(level).clientTick();
        ItemDraw.tick();
        POLES.tick();
    }

    private LogisticsClient() {}
}

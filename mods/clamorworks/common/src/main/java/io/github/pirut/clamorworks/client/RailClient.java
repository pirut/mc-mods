package io.github.pirut.clamorworks.client;

import io.github.pirut.clamorworks.client.rail.CarRenderer;
import io.github.pirut.clamorworks.client.rail.StationRenderer;
import io.github.pirut.clamorworks.client.rail.StationScreen;
import io.github.pirut.clamorworks.client.rail.TrainListScreen;
import io.github.pirut.clamorworks.client.rail.TrainScreen;
import io.github.pirut.clamorworks.rail.BoxCarEntity;
import io.github.pirut.clamorworks.rail.CarEntity;
import io.github.pirut.clamorworks.rail.GunCarEntity;
import io.github.pirut.clamorworks.rail.RailContent;
import io.github.pirut.clamorworks.rail.RailMsg;
import io.github.pirut.clamorworks.rail.StationPostBlockEntity;
import io.github.pirut.clamorworks.rail.TrainMenu;
import io.github.pirut.clamorworks.rail.TrainView;
import io.github.pirut.clamorworks.rail.WagonEntity;
import net.minecraft.client.Minecraft;
import net.minecraft.world.level.Level;

/** Trains on vanilla rails: the client side. */
public final class RailClient {
    private static Level level;

    public static void init() {
        RailMsg.menu = (id, use) -> {
            Minecraft mc = Minecraft.getInstance();
            if (mc.player != null && mc.player.containerMenu instanceof TrainMenu m && m.containerId == id) use.accept(m);
        };
        RailMsg.station = StationScreen::heard;
        RailMsg.list = TrainListScreen::heard;
    }

    public static void register(ClientSink sink) {
        sink.<BoxCarEntity>entity(RailContent.ENGINE.get(), CarRenderer::new);
        sink.<BoxCarEntity>entity(RailContent.CARGO_CAR.get(), CarRenderer::new);
        sink.<CarEntity>entity(RailContent.TANK_CAR.get(), CarRenderer::new);
        sink.<GunCarEntity>entity(RailContent.GUN_CAR.get(), CarRenderer::new);
        sink.<WagonEntity>entity(RailContent.GUN_WAGON.get(), CarRenderer::new);
        sink.<BoxCarEntity>entity(RailContent.COUPLED_CART.get(), CarRenderer::new);
        sink.<StationPostBlockEntity>blockEntity(RailContent.STATION_POST_ENTITY.get(), StationRenderer::new);
        sink.<TrainMenu, TrainScreen>screen(RailContent.TRAIN_MENU.get(), TrainScreen::new);
    }

    public static void tick() {
        Level now = Minecraft.getInstance().level;
        if (now != level) {
            level = now;
            TrainView.forget();
        }
        TrainView.tick();
    }

    private RailClient() {}
}

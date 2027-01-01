package io.github.pirut.clamorworks.client;

import io.github.pirut.clamorworks.client.skarn.GeodeRenderer;
import io.github.pirut.clamorworks.client.skarn.ShotRenderer;
import io.github.pirut.clamorworks.client.skarn.SkarnRenderer;
import io.github.pirut.clamorworks.client.skarn.TurretRenderer;
import io.github.pirut.clamorworks.skarn.DinMap;
import io.github.pirut.clamorworks.skarn.GeodeBlockEntity;
import io.github.pirut.clamorworks.skarn.SkarnContent;
import io.github.pirut.clamorworks.skarn.SkarnEntity;
import io.github.pirut.clamorworks.skarn.SkarnKind;
import io.github.pirut.clamorworks.skarn.SkarnShot;
import io.github.pirut.clamorworks.skarn.TurretBlockEntity;
import io.github.pirut.lib.Net;
import javax.annotation.Nullable;
import net.minecraft.client.Minecraft;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.level.Level;

/** The client side of the Skarn: renderers, and the Din map the server sends on request. */
public final class SkarnClient {
    private static final int ASK_EVERY = 20;
    private static int askIn;
    @Nullable
    private static Level level;

    public static void init() {}

    public static void register(ClientSink sink) {
        sink.<SkarnEntity>entity(SkarnContent.CHIPPER.get(), c -> new SkarnRenderer(c, SkarnKind.CHIPPER));
        sink.<SkarnEntity>entity(SkarnContent.RAM.get(), c -> new SkarnRenderer(c, SkarnKind.RAM));
        sink.<SkarnEntity>entity(SkarnContent.LOBBER.get(), c -> new SkarnRenderer(c, SkarnKind.LOBBER));
        sink.<SkarnEntity>entity(SkarnContent.MONOLITH.get(), c -> new SkarnRenderer(c, SkarnKind.MONOLITH));
        sink.<SkarnShot>entity(SkarnContent.SHOT.get(), ShotRenderer::new);
        sink.<GeodeBlockEntity>blockEntity(SkarnContent.GEODE_ENTITY.get(), GeodeRenderer::new);
        sink.<TurretBlockEntity>blockEntity(SkarnContent.BOLT_TURRET_ENTITY.get(), TurretRenderer::new);
        sink.<TurretBlockEntity>blockEntity(SkarnContent.LENS_TURRET_ENTITY.get(), TurretRenderer::new);
    }

    public static void tick() {
        Level now = Minecraft.getInstance().level;
        if (now != level) {
            level = now;
            DinMap.forget();
            askIn = 0;
        }
        if (askIn > 0) askIn--;
    }

    /** Asks the server for a fresh map. Call it as often as you like while a map or a fork is in view; it asks once a second. */
    public static void askDinMap() {
        if (askIn > 0) return;
        askIn = ASK_EVERY;
        Net.sendToServer(DinMap.ASK, new CompoundTag());
    }

    /** The last map the server sent, or null before the first answer. */
    @Nullable
    public static DinMap dinMap() {
        return DinMap.latest();
    }

    /** Seconds since a wave was announced near the player; a large number if none was. */
    public static float waveSeconds() {
        DinMap.Wave w = DinMap.wave();
        return w == null ? 1e6f : (System.nanoTime() - w.nanos()) / 1e9f;
    }

    private SkarnClient() {}
}

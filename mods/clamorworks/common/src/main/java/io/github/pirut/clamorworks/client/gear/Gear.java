package io.github.pirut.clamorworks.client.gear;

import io.github.pirut.clamorworks.client.ClientSink;
import io.github.pirut.clamorworks.client.WorldDraw;
import io.github.pirut.clamorworks.core.gear.Rig;
import io.github.pirut.clamorworks.gear.DefenceBlockEntity;
import io.github.pirut.clamorworks.gear.GearContent;
import io.github.pirut.clamorworks.gear.GearNet;
import io.github.pirut.clamorworks.gear.Shell;
import io.github.pirut.clamorworks.gear.Spill;
import io.github.pirut.clamorworks.gear.TinHopper;
import io.github.pirut.clamorworks.gear.Vehicle;
import io.github.pirut.clamorworks.gear.Walker;
import net.minecraft.client.Minecraft;

/** Ties the client half of the gear together; called by {@code client.GearClient}. */
public final class Gear {
    public static void init() {
        GearNet.onHud = GearHud::told;
        GearNet.onShot = Fx::shot;
        GearNet.onHit = Feel::hit;
        GearNet.onArcs = Fx::arcs;
        GearNet.onLong = Fx::longShot;
        GearNet.onBoom = Fx::boom;
        GearNet.openPlugs = Gear::openPlugs;
        Vehicle.keys = Feel::drive;
        Vehicle.hum = EngineSound::hear;
        WorldDraw.seeThrough(Fx::paint);
    }

    public static void register(ClientSink sink) {
        sink.<Vehicle>entity(GearContent.BUGGY.get(), c -> new VehicleRenderer<>(c, Rig.BUGGY));
        sink.<Vehicle>entity(GearContent.CRAWLER.get(), c -> new VehicleRenderer<>(c, Rig.CRAWLER));
        sink.<Walker>entity(GearContent.WALKER.get(), c -> new VehicleRenderer<>(c, Rig.WALKER));
        sink.<Shell>entity(GearContent.SHELL.get(), ShellRenderer::new);
        sink.<Spill>entity(GearContent.SPILL.get(), SpillRenderer::new);
        sink.<TinHopper>entity(GearContent.TIN_HOPPER.get(), HopperRenderer::new);
        sink.<DefenceBlockEntity>blockEntity(GearContent.FLAME_TURRET_ENTITY.get(), DefenceRenderer::new);
        sink.<DefenceBlockEntity>blockEntity(GearContent.LONG_GUN_ENTITY.get(), DefenceRenderer::new);
        sink.<DefenceBlockEntity>blockEntity(GearContent.LISTENING_POST_ENTITY.get(), DefenceRenderer::new);
    }

    public static void tick() {
        Fx.tick();
        Feel.tick();
        Feel.takeOver();
    }

    public static void openPlugs() {
        Minecraft.getInstance().setScreen(new PlugScreen());
    }

    private Gear() {}
}

package io.github.pirut.clamorworks.client.gear;

import io.github.pirut.clamorworks.client.ClientSink;
import io.github.pirut.clamorworks.client.WorldDraw;
import io.github.pirut.clamorworks.core.gear.Plug;
import io.github.pirut.clamorworks.core.gear.PlugGrid;
import io.github.pirut.clamorworks.core.gear.Rig;
import io.github.pirut.clamorworks.gear.DefenceBlockEntity;
import io.github.pirut.clamorworks.gear.GearContent;
import io.github.pirut.clamorworks.gear.GearNet;
import io.github.pirut.clamorworks.gear.Lining;
import io.github.pirut.clamorworks.gear.Plugs;
import io.github.pirut.clamorworks.gear.Shell;
import io.github.pirut.clamorworks.gear.Skyship;
import io.github.pirut.clamorworks.gear.Spill;
import io.github.pirut.clamorworks.gear.TinHopper;
import io.github.pirut.clamorworks.gear.Vehicle;
import io.github.pirut.clamorworks.gear.WagonGun;
import io.github.pirut.clamorworks.gear.Walker;
import net.minecraft.client.Minecraft;
import net.minecraft.world.entity.player.Player;

/** Ties the client half of the gear together; called by {@code client.GearClient}. */
public final class Gear {
    public static void init() {
        GearNet.onHud = GearHud::told;
        GearNet.onShot = Fx::shot;
        GearNet.onHit = Feel::hit;
        GearNet.onArcs = Fx::arcs;
        GearNet.onLong = Fx::longShot;
        GearNet.onBoom = Fx::boom;
        GearNet.onEars = EarView::told;
        GearNet.openPlugs = Gear::openPlugs;
        Vehicle.keys = Feel::drive;
        Vehicle.hum = EngineSound::hear;
        WagonGun.find = id -> Minecraft.getInstance().level == null ? null : Minecraft.getInstance().level.getEntity(id);
        WagonGun.spark = Fx::bolt;
        WorldDraw.seeThrough(Fx::paint);
        WorldDraw.seeThrough(EchoView::paint);
        WorldDraw.seeThrough(SkyView::paint);
        Lining.client = p -> p == Minecraft.getInstance().player && GearHud.charge() > 2 && lined(p);
    }

    private static boolean lined(Player p) {
        for (PlugGrid.Piece piece : PlugGrid.Piece.values()) {
            for (PlugGrid.Spot s : Plugs.grid(Plugs.worn(p, piece)).spots()) if (s.plug() == Plug.CINDER && s.on()) return true;
        }
        return false;
    }

    public static void register(ClientSink sink) {
        sink.<Vehicle>entity(GearContent.BUGGY.get(), c -> new VehicleRenderer<>(c, Rig.BUGGY));
        sink.<Vehicle>entity(GearContent.CRAWLER.get(), c -> new VehicleRenderer<>(c, Rig.CRAWLER));
        sink.<Walker>entity(GearContent.WALKER.get(), c -> new VehicleRenderer<>(c, Rig.WALKER));
        sink.<Skyship>entity(GearContent.SKYSHIP.get(), SkyshipRenderer::new);
        sink.<Shell>entity(GearContent.SHELL.get(), ShellRenderer::new);
        sink.<Spill>entity(GearContent.SPILL.get(), SpillRenderer::new);
        sink.<TinHopper>entity(GearContent.TIN_HOPPER.get(), HopperRenderer::new);
        sink.<DefenceBlockEntity>blockEntity(GearContent.FLAME_TURRET_ENTITY.get(), DefenceRenderer::new);
        sink.<DefenceBlockEntity>blockEntity(GearContent.LONG_GUN_ENTITY.get(), DefenceRenderer::new);
        sink.<DefenceBlockEntity>blockEntity(GearContent.LISTENING_POST_ENTITY.get(), DefenceRenderer::new);
    }

    public static void tick() {
        Fx.tick();
        EchoView.tick();
        SkyView.tick();
        Feel.tick();
        Feel.takeOver();
    }

    public static void openPlugs() {
        Minecraft.getInstance().setScreen(new PlugScreen());
    }

    private Gear() {}
}

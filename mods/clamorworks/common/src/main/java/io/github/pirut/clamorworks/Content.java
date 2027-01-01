package io.github.pirut.clamorworks;

import io.github.pirut.clamorworks.access.Access;
import io.github.pirut.clamorworks.access.GameFluids;
import io.github.pirut.clamorworks.choir.ChoirContent;
import io.github.pirut.clamorworks.drone.DroneContent;
import io.github.pirut.clamorworks.gear.GearContent;
import io.github.pirut.clamorworks.heat.HeatContent;
import io.github.pirut.clamorworks.logic.LogicContent;
import io.github.pirut.clamorworks.logistics.LogisticsContent;
import io.github.pirut.clamorworks.machine.MachineContent;
import io.github.pirut.clamorworks.nether.NetherContent;
import io.github.pirut.clamorworks.rail.RailContent;
import io.github.pirut.clamorworks.skarn.SkarnContent;
import io.github.pirut.clamorworks.team.TeamNet;
import io.github.pirut.clamorworks.world.Awake;
import io.github.pirut.clamorworks.world.Sounds;
import io.github.pirut.lib.ServerEvents;

/** Declares everything the mod adds. Each area owns its own content class. */
public final class Content {
    static void init() {
        // Before anybody asks whether a level runs
        ServerEvents.onTick(Awake::tick);
        Sounds.init();
        ModItems.init();
        GameFluids.init();
        Access.init();
        LogisticsContent.init();
        MachineContent.init();
        SkarnContent.init();
        RailContent.init();
        DroneContent.init();
        LogicContent.init();
        GearContent.init();
        HeatContent.init();
        NetherContent.init();
        TeamNet.init();
        ChoirContent.init();
        DemoCommand.init();
    }

    private Content() {}
}

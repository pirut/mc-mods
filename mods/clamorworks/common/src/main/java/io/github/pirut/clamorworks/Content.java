package io.github.pirut.clamorworks;

import io.github.pirut.clamorworks.logistics.LogisticsContent;
import io.github.pirut.clamorworks.machine.MachineContent;
import io.github.pirut.clamorworks.skarn.SkarnContent;

/** Declares everything the mod adds. Each area owns its own content class. */
public final class Content {
    static void init() {
        ModItems.init();
        LogisticsContent.init();
        MachineContent.init();
        SkarnContent.init();
        DemoCommand.init();
    }

    private Content() {}
}

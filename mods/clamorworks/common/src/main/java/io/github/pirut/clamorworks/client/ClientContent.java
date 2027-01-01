package io.github.pirut.clamorworks.client;

import io.github.pirut.clamorworks.client.sound.Loops;
import io.github.pirut.clamorworks.client.screen.Handbook;
import io.github.pirut.clamorworks.client.settings.SettingsView;
import net.minecraft.client.gui.screens.Screen;

/** All client-side content. The loaders call these at the right moments. */
public final class ClientContent {
    /** At client setup, before the network bridge opens: message handlers, key mappings. */
    public static void init() {
        // First: others ask for them as they start
        SettingsView.init();
        Loops.init();
        LogisticsClient.init();
        MachineClient.init();
        SkarnClient.init();
        RailClient.init();
        DroneClient.init();
        LogicClient.init();
        GearClient.init();
        HeatClient.init();
        ChoirClient.init();
    }

    /** Renderers and menu screens. May be called more than once with sinks that take different parts. */
    public static void register(ClientSink sink) {
        LogisticsClient.register(sink);
        MachineClient.register(sink);
        SkarnClient.register(sink);
        RailClient.register(sink);
        DroneClient.register(sink);
        LogicClient.register(sink);
        GearClient.register(sink);
        HeatClient.register(sink);
        ChoirClient.register(sink);
    }

    /** A key pressed on any screen, before the screen hears of it. True if it was for us, and the screen shouldn't. */
    public static boolean key(Screen screen, int key, int scan) {
        return Handbook.key(screen, key, scan);
    }

    /** End of every client tick while a level is loaded and the game is not paused. */
    public static void tick() {
        LogisticsClient.tick();
        MachineClient.tick();
        SkarnClient.tick();
        RailClient.tick();
        DroneClient.tick();
        LogicClient.tick();
        GearClient.tick();
        HeatClient.tick();
        ChoirClient.tick();
        Loops.tick();
    }

    private ClientContent() {}
}

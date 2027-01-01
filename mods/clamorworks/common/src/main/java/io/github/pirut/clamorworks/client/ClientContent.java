package io.github.pirut.clamorworks.client;

/** All client-side content. The loaders call these at the right moments. */
public final class ClientContent {
    /** At client setup, before the network bridge opens: message handlers, key mappings. */
    public static void init() {
        LogisticsClient.init();
        MachineClient.init();
        SkarnClient.init();
        RailClient.init();
        DroneClient.init();
        LogicClient.init();
        GearClient.init();
        HeatClient.init();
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
    }

    private ClientContent() {}
}

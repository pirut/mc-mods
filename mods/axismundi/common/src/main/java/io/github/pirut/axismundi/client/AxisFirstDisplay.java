package io.github.pirut.axismundi.client;

import java.lang.ref.WeakReference;
import net.minecraft.network.PacketListener;

public final class AxisFirstDisplay {
    private static WeakReference<PacketListener> ready = new WeakReference<>(null);

    private AxisFirstDisplay() {}

    public static void landed(PacketListener connection) {
        ready = new WeakReference<>(connection);
    }

    public static boolean ready(PacketListener connection) {
        return connection != null && connection == ready.get();
    }

    /**
     * Whether a replay is playing (Flashback's, through its own server inside the client, or Replay Mod's). Its
     * server never lands anyone, so the loading screen must not wait for the landing: it waited forever. Named
     * as text, so Axis Mundi runs without either mod.
     */
    public static boolean replay(net.minecraft.client.Minecraft client) {
        if (client.player != null && client.player.getClass().getName().startsWith("com.replaymod.")) return true;
        var server = client.getSingleplayerServer();
        for (Class<?> type = server == null ? null : server.getClass(); type != null; type = type.getSuperclass())
            if ("com.moulberry.flashback.playback.ReplayServer".equals(type.getName())) return true;
        return false;
    }
}

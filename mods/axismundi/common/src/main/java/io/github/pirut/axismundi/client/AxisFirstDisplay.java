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
}

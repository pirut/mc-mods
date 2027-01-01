package io.github.pirut.clamorworks.client;

import com.mojang.blaze3d.platform.InputConstants;
import io.github.pirut.clamorworks.client.gear.Gear;
import io.github.pirut.lib.ClientHooks;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import org.lwjgl.glfw.GLFW;

/** Player weapons, armour plug-ins, vehicles and more turrets: the client side. */
public final class GearClient {
    /** Opens the plug-in screen. */
    public static final KeyMapping PLUGS = new KeyMapping("key.clamorworks.plugs", InputConstants.Type.KEYSYM, GLFW.GLFW_KEY_G, "key.categories.clamorworks");

    public static void init() {
        ClientHooks.key(PLUGS, () -> {
            if (Minecraft.getInstance().screen == null) Gear.openPlugs();
        });
        Gear.init();
    }

    public static void register(ClientSink sink) {
        Gear.register(sink);
    }

    public static void tick() {
        Gear.tick();
    }

    private GearClient() {}
}

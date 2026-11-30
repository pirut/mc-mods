package io.github.pirut.axismundi.fabric;

import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;

public final class AxisFabricClient implements ClientModInitializer {
    private static boolean ready;

    public static boolean ready() { return ready; }

    @Override public void onInitializeClient() {
        if (net.fabricmc.loader.api.FabricLoader.getInstance().isModLoaded("immersive_portals")) ImmersiveView.register();
        ClientPlayConnectionEvents.INIT.register((handler, client) -> ready = false);
        ClientPlayNetworking.registerGlobalReceiver(AxisMundiFabric.SpawnReady.TYPE, (packet, context) -> ready = true);
    }
    private static final class ImmersiveView {
        static void register() {
            io.github.pirut.chunks3.client.CubicClient.setPortalClipPlane(() -> {
                if (!qouteall.imm_ptl.core.render.context_management.PortalRendering.isRendering()) return null;
                var plane = qouteall.imm_ptl.core.render.context_management.PortalRendering.getActiveClippingPlane();
                if (plane == null) return null;
                var camera = net.minecraft.client.Minecraft.getInstance().gameRenderer.getMainCamera().getPosition();
                var normal = plane.normal();
                return new org.joml.Vector4f((float) normal.x, (float) normal.y, (float) normal.z,
                        (float) normal.dot(camera.subtract(plane.pos())));
            });
        }
    }
}

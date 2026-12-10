package io.github.pirut.compat;

import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientPacketListener;
import net.minecraft.core.HolderLookup;

/**
 * The registries a client has when no integrated server is running, that is on a multiplayer server. Only
 * loaded on the client: callers check {@code FMLEnvironment.dist} first.
 */
public final class ClientRegistries {
    private ClientRegistries() {}

    public static HolderLookup.Provider get() {
        Minecraft minecraft = Minecraft.getInstance();
        ClientPacketListener connection = minecraft.getConnection();
        if (connection != null) {
            return connection.registryAccess();
        }
        return minecraft.level == null ? null : minecraft.level.registryAccess();
    }
}

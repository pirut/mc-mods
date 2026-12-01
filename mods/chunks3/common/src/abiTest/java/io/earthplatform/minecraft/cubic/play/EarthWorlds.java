package io.earthplatform.minecraft.cubic.play;

import net.minecraft.server.MinecraftServer;

/**
 * Test fixture only, never part of a jar: the shape of Earth Platform's session holder that Blood Feud reads by reflection
 * (Earth.Api.find: {@code session}, then {@code server} and {@code landing} on its declared type). A copy of the stand-in
 * in Blood Feud's own tests; the contract is {@code Abi.EARTH_WORLDS}.
 */
public final class EarthWorlds {
    private static Session session;

    private static final class Session {
        MinecraftServer server;
        volatile int[] landing;
    }
}

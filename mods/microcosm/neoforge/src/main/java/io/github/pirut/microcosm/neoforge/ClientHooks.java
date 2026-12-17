package io.github.pirut.microcosm.neoforge;

import io.github.pirut.microcosm.client.GiantsClient;
import io.github.pirut.microcosm.net.GiantsPayload;

/** What arrives for the client, kept in a class of its own so a server never loads client code. */
final class ClientHooks {
    private ClientHooks() {}

    static void journal(io.github.pirut.microcosm.net.JournalPayload payload) { io.github.pirut.microcosm.client.JournalScreen.open(payload); }

    static void giants(GiantsPayload payload) { GiantsClient.handle(payload); }

    static void tinyBuild(io.github.pirut.microcosm.net.TinyBuildPayload payload) { io.github.pirut.microcosm.client.TinyBuilds.handle(payload); }

    static void seed(io.github.pirut.microcosm.net.SeedPayload payload) { io.github.pirut.microcosm.client.MiniWorlds.handle(payload.seed(), payload.extras(), payload.slots(), payload.zone()); }

    static void zoneLight(io.github.pirut.microcosm.net.ZoneLightPayload payload) { io.github.pirut.microcosm.client.ZoneLightClient.handle(payload); }
}

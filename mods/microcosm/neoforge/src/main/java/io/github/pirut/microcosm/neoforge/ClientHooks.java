package io.github.pirut.microcosm.neoforge;

import io.github.pirut.microcosm.client.GiantsClient;
import io.github.pirut.microcosm.net.GiantsPayload;

/** What arrives for the client, kept in a class of its own so a server never loads client code. */
final class ClientHooks {
    private ClientHooks() {}

    static void giants(GiantsPayload payload) { GiantsClient.handle(payload); }
}

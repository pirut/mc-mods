package io.github.pirut.clamorworks.client;

import io.github.pirut.clamorworks.choir.ChoirContent;
import io.github.pirut.clamorworks.choir.Colossus;
import io.github.pirut.clamorworks.choir.FallingPipe;
import io.github.pirut.clamorworks.choir.HowlerBlockEntity;
import io.github.pirut.clamorworks.choir.MotherSeamBlockEntity;
import io.github.pirut.clamorworks.client.choir.ColossusRenderer;
import io.github.pirut.clamorworks.client.choir.HowlerRenderer;
import io.github.pirut.clamorworks.client.choir.PipeRenderer;
import io.github.pirut.clamorworks.client.choir.SeamRenderer;

/** The Howler, the Mother Seam, the Colossus and the Stone Guard: the client side. */
public final class ChoirClient {
    public static void init() {}

    public static void register(ClientSink sink) {
        sink.<HowlerBlockEntity>blockEntity(ChoirContent.HOWLER_ENTITY.get(), HowlerRenderer::new);
        sink.<MotherSeamBlockEntity>blockEntity(ChoirContent.MOTHER_SEAM_ENTITY.get(), SeamRenderer::new);
        sink.<Colossus>entity(ChoirContent.COLOSSUS.get(), ColossusRenderer::new);
        sink.<FallingPipe>entity(ChoirContent.COLOSSUS_SHARD.get(), PipeRenderer::new);
    }

    public static void tick() {}

    private ChoirClient() {}
}

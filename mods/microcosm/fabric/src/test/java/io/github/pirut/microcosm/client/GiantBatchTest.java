package io.github.pirut.microcosm.client;

import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertSame;

import net.minecraft.SharedConstants;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.Sheets;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.Bootstrap;
import org.junit.jupiter.api.Test;

class GiantBatchTest {
    @Test void onlyBodiesGoIntoTheTerrainDepth() {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
        var texture = ResourceLocation.withDefaultNamespace("test");
        try (var batch = new GiantBatch()) {
            assertSame(batch.bodies, batch.source(RenderType.entityCutoutNoCull(texture), null));
            assertSame(batch.layers, batch.source(RenderType.entityTranslucent(texture), null));
            assertSame(batch.layers, batch.source(RenderType.eyes(texture), null));
            assertSame(batch.layers, batch.source(RenderType.glint(), null));
            var sheet = Sheets.translucentCullBlockSheet();
            var held = batch.source(sheet, null).getBuffer(sheet);
            var drop = batch.source(sheet, sheet).getBuffer(sheet);
            assertSame(batch.bodies.getBuffer(sheet), drop);
            assertSame(batch.layers.getBuffer(sheet), held);
            assertNotSame(held, drop);
        }
    }
}

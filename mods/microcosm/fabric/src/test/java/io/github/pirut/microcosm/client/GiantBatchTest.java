package io.github.pirut.microcosm.client;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.List;
import net.minecraft.SharedConstants;
import net.minecraft.client.model.TridentModel;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.Sheets;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.Bootstrap;
import net.minecraft.world.item.Items;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

class GiantBatchTest {
    @BeforeAll static void bootstrap() {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
    }

    @Test void onlyBodiesGoIntoTheTerrainDepth() {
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

    @Test void solidDropsOccludeTheLakeWhileGlassAndIceKeepTheirBlending() {
        assertTrue(GiantBatch.eligibleDrop(Items.DIAMOND));
        assertTrue(GiantBatch.eligibleDrop(Items.COBBLESTONE));
        assertTrue(GiantBatch.eligibleDrop(Items.OAK_LOG));
        assertFalse(GiantBatch.eligibleDrop(Items.PINK_STAINED_GLASS));
        assertFalse(GiantBatch.eligibleDrop(Items.ICE));
        assertFalse(GiantBatch.eligibleDrop(Items.SLIME_BLOCK));
        try (var batch = new GiantBatch()) {
            assertSame(batch.bodies, batch.source(Sheets.cutoutBlockSheet(), Sheets.translucentCullBlockSheet()));
        }
    }

    @Test void enchantedGearDrawsEachGlintAfterItsOwnBase() {
        try (var batch = new GiantBatch()) {
            var sheet = Sheets.translucentCullBlockSheet();
            var glint = RenderType.glint();
            assertSame(batch.layers, batch.source(glint, null));
            assertSame(batch.layers, batch.source(sheet, null));
            assertSame(batch.bodies, batch.source(RenderType.armorEntityGlint(), null));
            assertSame(batch.bodies, batch.source(glint, sheet));
            assertNotSame(batch.bodies.getBuffer(glint), batch.layers.getBuffer(glint));
            var order = new ArrayList<RenderType>();
            batch.drawLayers(order::add);
            assertEquals(List.of(sheet, glint), order);
        }
    }

    @Test void heldShieldAndTridentKeepTheirGlintInTheSamePassAsTheirModel() {
        var shield = RenderType.entitySolid(Sheets.SHIELD_SHEET);
        var trident = RenderType.entitySolid(TridentModel.TEXTURE);
        var skin = RenderType.entityTranslucent(ResourceLocation.withDefaultNamespace("test_skin"));
        for (var body : new RenderType[]{null, skin}) {
            try (var batch = new GiantBatch()) {
                // Vanilla requests the glint first, even when both hands carry enchanted gear.
                assertSame(batch.bodies, batch.source(RenderType.entityGlintDirect(), body));
                assertSame(batch.bodies, batch.source(trident, body));
                assertSame(batch.layers, batch.source(RenderType.glint(), body));
                assertSame(batch.layers, batch.source(shield, body));
                var order = new ArrayList<RenderType>();
                batch.drawLayers(order::add);
                assertEquals(List.of(shield, RenderType.glint()), order);

                var drop = Sheets.translucentCullBlockSheet();
                assertSame(batch.bodies, batch.source(RenderType.glint(), drop));
                assertSame(batch.bodies, batch.source(shield, drop));
            }
        }
    }
}

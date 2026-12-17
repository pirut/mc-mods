package io.github.pirut.microcosm.client;

import com.mojang.blaze3d.vertex.ByteBufferBuilder;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import io.github.pirut.chunks3.client.LevelPasses;
import java.util.LinkedHashMap;
import java.util.function.Consumer;
import net.minecraft.client.player.RemotePlayer;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.Sheets;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.Item;
import net.minecraft.world.level.EmptyBlockGetter;

/** Private buffers so drawing giants before terrain cannot flush another renderer's vertices or change their fog. */
final class GiantBatch implements AutoCloseable {
    final int pass = LevelPasses.current();
    private final ByteBufferBuilder solid = new ByteBufferBuilder(32768);
    private final LinkedHashMap<RenderType, ByteBufferBuilder> bodyGlints = new LinkedHashMap<>();
    private final LinkedHashMap<RenderType, ByteBufferBuilder> overlays = new LinkedHashMap<>();
    final MultiBufferSource.BufferSource bodies = MultiBufferSource.immediateWithBuffers(bodyGlints, solid);
    final MultiBufferSource.BufferSource layers = MultiBufferSource.immediateWithBuffers(overlays, solid);

    /** Leave custom content and non-solid blocks such as stained glass at the normal entity stage. */
    static boolean eligible(Entity entity) {
        if (entity.isInvisible() || !BuiltInRegistries.ENTITY_TYPE.getKey(entity.getType()).getNamespace().equals("minecraft")) return false;
        if (entity instanceof LivingEntity) return true;
        return entity instanceof ItemEntity drop && eligibleDrop(drop.getItem().getItem());
    }

    static boolean eligibleDrop(Item item) {
        if (!BuiltInRegistries.ITEM.getKey(item).getNamespace().equals("minecraft")) return false;
        return !(item instanceof BlockItem block)
                || block.getBlock().defaultBlockState().isSolidRender(EmptyBlockGetter.INSTANCE, BlockPos.ZERO);
    }

    /** Keep blended layers, labels and held items in fixed buffers until after entities. Ordinary item sprites
     * and player skins use a translucent sheet even for their solid faces. */
    MultiBufferSource forEntity(Entity entity) {
        RenderType body = entity instanceof ItemEntity ? Sheets.translucentCullBlockSheet()
                : entity instanceof RemotePlayer player ? RenderType.entityTranslucent(player.getSkin().texture()) : null;
        return type -> source(type, body).getBuffer(type);
    }

    MultiBufferSource source(RenderType type, RenderType body) {
        // Glint needs the exact depth written by its base. A fixed buffer flushes after the shared
        // body buffer, before the intervening far terrain pass can round the depth value.
        boolean drop = body == Sheets.translucentCullBlockSheet();
        // Tridents have a solid model and use the direct entity glint.
        if (type == RenderType.armorEntityGlint() || type == RenderType.entityGlintDirect() || drop && glint(type)) {
            bodyGlints.computeIfAbsent(type, key -> new ByteBufferBuilder(2048));
            return bodies;
        }
        // A held shield has a solid model too, but uses the same glint as a held item sprite.
        boolean heldShield = !drop && type == RenderType.entitySolid(Sheets.SHIELD_SHEET);
        if (type == body || !heldShield && type.format() == DefaultVertexFormat.NEW_ENTITY
                && !type.sortOnUpload() && type.outline().isPresent())
            return bodies;
        // Only the late source keeps the item sheet in a fixed buffer. A pending hand layer
        // cannot capture a dropped item that uses the same sheet.
        overlays.computeIfAbsent(type, key -> new ByteBufferBuilder(2048));
        return layers;
    }

    private static boolean glint(RenderType type) {
        return type == RenderType.glint() || type == RenderType.glintTranslucent()
                || type == RenderType.entityGlint() || type == RenderType.entityGlintDirect();
    }

    // Vanilla requests the glint buffer before the held item's sheet. Draw the sheet first.
    void drawLayers(Consumer<RenderType> draw) {
        for (RenderType type : overlays.keySet()) if (!glint(type)) draw.accept(type);
        for (RenderType type : overlays.keySet()) if (glint(type)) draw.accept(type);
    }

    @Override public void close() {
        solid.close();
        bodyGlints.values().forEach(ByteBufferBuilder::close);
        overlays.values().forEach(ByteBufferBuilder::close);
    }
}

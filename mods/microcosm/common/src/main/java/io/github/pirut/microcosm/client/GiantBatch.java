package io.github.pirut.microcosm.client;

import com.mojang.blaze3d.vertex.ByteBufferBuilder;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import io.github.pirut.chunks3.client.LevelPasses;
import java.util.LinkedHashMap;
import net.minecraft.client.player.RemotePlayer;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.Sheets;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.BlockItem;

/** Private buffers so drawing giants before terrain cannot flush another renderer's vertices or change their fog. */
final class GiantBatch implements AutoCloseable {
    final int pass = LevelPasses.current();
    private final ByteBufferBuilder solid = new ByteBufferBuilder(32768);
    private final LinkedHashMap<RenderType, ByteBufferBuilder> overlays = new LinkedHashMap<>();
    final MultiBufferSource.BufferSource bodies = MultiBufferSource.immediate(solid);
    final MultiBufferSource.BufferSource layers = MultiBufferSource.immediateWithBuffers(overlays, solid);

    /** Leave custom entities, custom items and blocks (which can be glass) at the normal entity stage. */
    static boolean eligible(Entity entity) {
        if (entity.isInvisible() || !BuiltInRegistries.ENTITY_TYPE.getKey(entity.getType()).getNamespace().equals("minecraft")) return false;
        if (entity instanceof LivingEntity) return true;
        return entity instanceof ItemEntity drop && !(drop.getItem().getItem() instanceof BlockItem)
                && BuiltInRegistries.ITEM.getKey(drop.getItem().getItem()).getNamespace().equals("minecraft");
    }

    /** Keep blended layers, labels and glint in fixed buffers until after entities. Ordinary item sprites
     * and player skins use a translucent sheet even for their solid faces. */
    MultiBufferSource forEntity(Entity entity) {
        RenderType body = entity instanceof ItemEntity ? Sheets.translucentCullBlockSheet()
                : entity instanceof RemotePlayer player ? RenderType.entityTranslucent(player.getSkin().texture()) : null;
        return type -> source(type, body).getBuffer(type);
    }

    MultiBufferSource source(RenderType type, RenderType body) {
        if (type == body || type.format() == DefaultVertexFormat.NEW_ENTITY && !type.sortOnUpload() && type.outline().isPresent())
            return bodies;
        // A held item and a drop can use the same sheet in different passes. Only the late source
        // has fixed buffers, so a pending hand layer never captures the drop too.
        overlays.computeIfAbsent(type, key -> new ByteBufferBuilder(2048));
        return layers;
    }

    @Override public void close() {
        solid.close();
        overlays.values().forEach(ByteBufferBuilder::close);
    }
}

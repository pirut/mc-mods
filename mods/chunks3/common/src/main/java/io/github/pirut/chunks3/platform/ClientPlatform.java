package io.github.pirut.chunks3.platform;

import com.mojang.blaze3d.platform.NativeImage;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import java.util.List;
import javax.annotation.Nullable;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.block.BlockRenderDispatcher;
import net.minecraft.client.renderer.block.model.BakedQuad;
import net.minecraft.client.renderer.texture.SpriteContents;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import net.minecraft.client.resources.model.BakedModel;
import net.minecraft.core.BlockPos;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.core.Direction;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.BlockAndTintGetter;
import io.github.pirut.chunks3.VerticalView;
import net.minecraft.client.renderer.blockentity.BlockEntityRenderer;
import net.minecraft.world.level.block.entity.BeaconBlockEntity;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.material.FluidState;

/**
 * Client calls that differ between NeoForge and Fabric: NeoForge's block models take extra model
 * data and choose their own render layers, and fluids name their textures and tints through
 * NeoForge's fluid types; on Fabric these are vanilla's (and Fabric API's fluid handlers).
 * Model data travels as a plain object, null for none.
 */
public interface ClientPlatform {
    ClientPlatform INSTANCE = Loader.load(ClientPlatform.class);

    /** A block entity's model data, or null when it has none. */
    @Nullable Object blockEntityModelData(BlockEntity entity);

    /** The model data a block model draws with at a spot, from what its block entity supplied (or null). */
    @Nullable Object modelData(BakedModel model, BlockAndTintGetter level, BlockPos pos, BlockState state, @Nullable Object fromEntity);

    /** The render layers a block model draws into. */
    Iterable<RenderType> renderTypes(BakedModel model, BlockState state, RandomSource random, @Nullable Object data);

    List<BakedQuad> quads(BakedModel model, BlockState state, @Nullable Direction side, RandomSource random, @Nullable Object data, @Nullable RenderType type);

    TextureAtlasSprite particleIcon(BakedModel model);

    /** Draws a block model into a builder, culling faces against neighbours. */
    void renderBatched(BlockRenderDispatcher blocks, BlockState state, BlockPos pos, BlockAndTintGetter level, PoseStack pose,
                       VertexConsumer builder, RandomSource random, @Nullable Object data, RenderType type);

    /** A fluid's colour multiplier at a spot (ARGB; -1 for none). */
    int fluidTint(FluidState fluid, BlockAndTintGetter level, BlockPos pos);

    /** A fluid's still texture on the block atlas. */
    TextureAtlasSprite fluidStill(FluidState fluid, BlockAndTintGetter level, BlockPos pos);

    /** A sprite's pixels as loaded, before mipmaps. */
    NativeImage originalImage(SpriteContents contents);

    /** Whether the connected server advertised support for an optional serverbound channel. */
    default boolean canSendToServer(CustomPacketPayload.Type<?> type) { return true; }

    /**
     * Whether a block entity's render bounding box overlaps {@code view}. Tall visuals such as beacon beams keep
     * rendering whenever their beam extends into the visible window; NeoForge overrides this to query
     * {@code BlockEntityRenderer#getRenderBoundingBox}.
     */
    default <T extends BlockEntity> boolean blockEntityVisible(VerticalView view, T entity, BlockEntityRenderer<T> renderer) {
        BlockPos pos = entity.getBlockPos();
        if (entity instanceof BeaconBlockEntity beacon) {
            return view.anySeen(pos.getY(), io.github.pirut.chunks3.client.ViewHeights.beaconBeamMaxY(beacon));
        }
        if (renderer.shouldRenderOffScreen(entity)) {
            return view.anySeen(Double.NEGATIVE_INFINITY, Double.POSITIVE_INFINITY);
        }
        return view.anySeen(pos.getY(), pos.getY() + 1.0);
    }

}

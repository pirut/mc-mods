package io.github.pirut.clamorworks.client.gear;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import io.github.pirut.clamorworks.gear.Spill;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.block.BlockRenderDispatcher;
import net.minecraft.client.renderer.entity.EntityRenderer;
import net.minecraft.client.renderer.entity.EntityRendererProvider;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;
import net.minecraft.world.inventory.InventoryMenu;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;

/** Burning oil as a handful of the game's own flames, goo as flat slabs of the game's own honey. */
public final class SpillRenderer extends EntityRenderer<Spill> {
    private final BlockRenderDispatcher blocks;

    public SpillRenderer(EntityRendererProvider.Context context) {
        super(context);
        blocks = context.getBlockRenderDispatcher();
    }

    @Override
    public void render(Spill s, float entityYaw, float partial, PoseStack ps, MultiBufferSource buf, int light) {
        float size = s.size(partial);
        if (size > 0.02f) {
            if (s.kind() == Spill.Kind.FIRE) fire(s, size, ps, buf);
            else goo(s, size, ps, buf, light);
        }
        super.render(s, entityYaw, partial, ps, buf, light);
    }

    private void fire(Spill s, float size, PoseStack ps, MultiBufferSource buf) {
        BlockState flame = Blocks.FIRE.defaultBlockState();
        int n = Math.max(3, Mth.ceil(s.radius() * 3));
        for (int i = 0; i < n; i++) {
            // The same spots every frame, different ones for each spill
            double a = (i * 0.618 + s.getId() * 0.37) * Math.PI * 2, far = Math.sqrt((i + 0.4) / n) * s.radius() * 0.85 * size;
            float k = (0.55f + 0.3f * ((i * 7 + s.getId()) % 5) / 5f) * size;
            ps.pushPose();
            ps.translate(Math.cos(a) * far, 0, Math.sin(a) * far);
            ps.mulPose(Axis.YP.rotationDegrees((i * 67 + s.getId() * 31) % 360));
            ps.scale(k, k, k);
            ps.translate(-0.5, 0, -0.5);
            blocks.renderSingleBlock(flame, ps, buf, LightTexture.FULL_BRIGHT, OverlayTexture.NO_OVERLAY);
            ps.popPose();
        }
    }

    private void goo(Spill s, float size, PoseStack ps, MultiBufferSource buf, int light) {
        BlockState honey = Blocks.HONEY_BLOCK.defaultBlockState();
        Level level = s.level();
        double r = s.radius() * size;
        int x0 = Mth.floor(s.getX() - r), x1 = Mth.floor(s.getX() + r), z0 = Mth.floor(s.getZ() - r), z1 = Mth.floor(s.getZ() + r), y = Mth.floor(s.getY() + 0.1);
        BlockPos.MutableBlockPos at = new BlockPos.MutableBlockPos();
        for (int x = x0; x <= x1; x++) {
            for (int z = z0; z <= z1; z++) {
                double dx = x + 0.5 - s.getX(), dz = z + 0.5 - s.getZ();
                if (dx * dx + dz * dz > r * r) continue;
                // It follows the ground up and down a step
                for (int up = 1; up >= -1; up--) {
                    at.set(x, y + up, z);
                    if (!level.getBlockState(at).getCollisionShape(level, at).isEmpty()) break;
                    at.move(Direction.DOWN);
                    if (!level.getBlockState(at).isFaceSturdy(level, at, Direction.UP)) continue;
                    ps.pushPose();
                    ps.translate(x - s.getX(), y + up - s.getY() + 0.002, z - s.getZ());
                    // Still one texel to a pixel across: only its height is squeezed
                    ps.scale(1, 0.07f, 1);
                    blocks.renderSingleBlock(honey, ps, buf, light, OverlayTexture.NO_OVERLAY);
                    ps.popPose();
                    break;
                }
            }
        }
    }

    @Override
    public ResourceLocation getTextureLocation(Spill entity) {
        return InventoryMenu.BLOCK_ATLAS;
    }
}

package io.github.pirut.clamorworks.client.choir;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import io.github.pirut.clamorworks.choir.FallingPipe;
import io.github.pirut.clamorworks.client.PartModel;
import io.github.pirut.clamorworks.core.choir.Giant;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.entity.EntityRenderer;
import net.minecraft.client.renderer.entity.EntityRendererProvider;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;
import net.minecraft.world.inventory.InventoryMenu;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

/** A pipe on its way, and on the ground the place where it will come down: a ring that closes. When it has closed, one had better not stand there. */
public final class PipeRenderer extends EntityRenderer<FallingPipe> {
    private final PartModel model = PartModel.get("colossus_shard");

    public PipeRenderer(EntityRendererProvider.Context context) {
        super(context);
        shadowRadius = 0;
    }

    @Override
    public void render(FallingPipe e, float entityYaw, float partial, PoseStack ps, MultiBufferSource buf, int light) {
        float way = e.way(partial);
        ps.pushPose();
        // On the way up it points up, and turns over at the top
        float tip = Mth.clamp((way - 0.3f) / 0.3f, 0, 1);
        ps.translate(0, 1, 0);
        ps.mulPose(Axis.YP.rotationDegrees(e.getId() * 47 % 360));
        ps.mulPose(Axis.XP.rotationDegrees(180 * (1 - tip * tip * (3 - 2 * tip))));
        ps.translate(-0.5, -0.5, -0.5);
        model.render(ps, buf, LightTexture.FULL_BRIGHT, OverlayTexture.NO_OVERLAY, "idle", e.tickCount / 20f, null);
        ps.popPose();

        Vec3 mark = e.mark().subtract(e.getPosition(partial)).add(0, 0.06, 0);
        double out = Giant.PIPE_WIDE, in = out * (1 - way);
        float glow = 0.35f + 0.45f * way;
        Hoops.ring(ps, buf, mark, out - 0.14, out, Hoops.EMBER, glow);
        Hoops.ring(ps, buf, mark.add(0, 0.01, 0), Math.max(0, in - 0.25), Math.max(0.05, in), Hoops.EMBER, glow);
    }

    /** The mark has to be seen when the pipe isn't. */
    @Override
    public boolean shouldRender(FallingPipe e, net.minecraft.client.renderer.culling.Frustum frustum, double x, double y, double z) {
        return super.shouldRender(e, frustum, x, y, z) || frustum.isVisible(AABB.ofSize(e.mark(), 6, 1, 6));
    }

    @Override
    public ResourceLocation getTextureLocation(FallingPipe entity) {
        return InventoryMenu.BLOCK_ATLAS;
    }
}

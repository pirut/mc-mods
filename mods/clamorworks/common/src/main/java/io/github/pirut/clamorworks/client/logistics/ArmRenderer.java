package io.github.pirut.clamorworks.client.logistics;

import com.mojang.blaze3d.vertex.PoseStack;
import io.github.pirut.clamorworks.client.PartModel;
import io.github.pirut.clamorworks.logistics.ArmBlock;
import io.github.pirut.clamorworks.logistics.ArmBlockEntity;
import io.github.pirut.clamorworks.logistics.ArmKind;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.blockentity.BlockEntityRenderer;
import net.minecraft.client.renderer.blockentity.BlockEntityRendererProvider;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.AABB;

/** A loader arm and what it carries. */
public final class ArmRenderer implements BlockEntityRenderer<ArmBlockEntity> {
    private final PartModel[] models = new PartModel[ArmKind.values().length];
    private final PartModel.Options options = new PartModel.Options();
    private final Brush brush = new Brush();

    public ArmRenderer(BlockEntityRendererProvider.Context context) {
        for (ArmKind k : ArmKind.values()) models[k.ordinal()] = PartModel.get(k.id);
    }

    @Override
    public void render(ArmBlockEntity be, float partialTick, PoseStack ps, MultiBufferSource buf, int light, int overlay) {
        PartModel model = models[be.kind().ordinal()];
        Direction facing = be.getBlockState().getValue(ArmBlock.FACING);
        float swing = be.swing(partialTick);
        ItemStack item = be.shownItem();
        ps.pushPose();
        BeltRenderer.turn(ps, facing.get2DDataValue() + 2 & 3);
        options.glow = be.activity(partialTick);
        model.render(ps, buf, light, overlay, "swing", swing, options);
        if (!item.isEmpty() && model.bone("swing", swing, "hold", ps, null)) {
            // The bone is turned so that a picture on it is seen from the sides of the arm
            ItemDraw.reloads();
            ItemDraw.held(item, ItemDraw.look(item), brush.begin(ps, buf, light, overlay), ps, buf);
        }
        ps.popPose();
    }

    @Override
    public int getViewDistance() {
        return 80;
    }

    /** NeoForge asks for this before drawing; Fabric has no such method. */
    public AABB getRenderBoundingBox(ArmBlockEntity be) {
        BlockPos p = be.getBlockPos();
        // The elbow of the long arm goes up to 2.6 blocks, and the hands reach a little over what they pick from
        double r = be.kind().reach + 0.25;
        return new AABB(p.getX() - r, p.getY(), p.getZ() - r, p.getX() + 1 + r, p.getY() + 2.75, p.getZ() + 1 + r);
    }
}

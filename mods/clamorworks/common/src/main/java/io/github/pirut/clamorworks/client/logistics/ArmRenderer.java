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
    /** Where the heap in a scoop lies: one bone more for every third of it that is full without research. */
    private static final String[] HEAP = {"hold", "hold_2", "hold_3"};
    /** Where the second and the third thing hang in an ordinary hand, in pixels from the first. */
    private static final float[][] BESIDE = {{0, 0, 0}, {2, -1.25f, 1.5f}, {-2, -1.75f, -1.5f}};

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
        if (!item.isEmpty()) {
            ItemDraw.reloads();
            ItemDraw.Look look = ItemDraw.look(item);
            boolean heap = be.kind().hand(0) > 1;
            int n = Math.min(3, heap ? 1 + (item.getCount() - 1) * 3 / be.kind().hand(0) : item.getCount());
            for (int i = 0; i < n; i++) {
                ps.pushPose();
                // The bone is turned so that a picture on it is seen from the sides of the arm
                if (model.bone("swing", swing, heap ? HEAP[i] : HEAP[0], ps, null)) {
                    if (!heap && i > 0) ps.translate(BESIDE[i][0] / 16, BESIDE[i][1] / 16, BESIDE[i][2] / 16);
                    ItemDraw.held(item, look, brush.begin(ps, buf, light, overlay), ps, buf);
                }
                ps.popPose();
            }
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

package io.github.pirut.clamorworks.client.choir;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import io.github.pirut.clamorworks.choir.HowlerBlockEntity;
import io.github.pirut.clamorworks.client.PartModel;
import io.github.pirut.clamorworks.core.choir.Howl;
import io.github.pirut.clamorworks.gear.DefenceBlock;
import java.util.Map;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.blockentity.BlockEntityRenderer;
import net.minecraft.client.renderer.blockentity.BlockEntityRendererProvider;
import net.minecraft.util.Mth;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

/** The horn, turned by code; the bellows and the glass, as full as it is; and the shout, as hoops that run down its cone. */
public final class HowlerRenderer implements BlockEntityRenderer<HowlerBlockEntity> {
    /** Seconds the shout takes to the end of the cone; how many hoops, and by how much each one is behind the one before. */
    private static final float FLIGHT = 0.45f, BEHIND = 0.07f;
    private static final int HOOPS = 5;

    private final PartModel model = PartModel.get("howler");
    private final PartModel.Options options = new PartModel.Options();
    private final float[] yaw = new float[3], pitch = new float[3], bellows = {1, 1, 1}, charge = {1, 1, 1};

    public HowlerRenderer(BlockEntityRendererProvider.Context context) {
        options.extraRot = Map.of("yaw", yaw, "pitch", pitch);
        options.extraScale = Map.of("bellows", bellows, "charge", charge);
    }

    @Override
    public void render(HowlerBlockEntity be, float partial, PoseStack ps, MultiBufferSource buf, int light, int overlay) {
        BlockState state = be.getBlockState();
        if (!state.hasProperty(DefenceBlock.FACING)) return;
        float facing = 180 - state.getValue(DefenceBlock.FACING).toYRot(), fill = be.fill(partial), shout = be.shoutSeconds(partial);
        yaw[1] = be.yaw(partial) - facing;
        pitch[0] = be.pitch(partial);
        bellows[2] = 0.4f + 0.6f * fill;
        charge[1] = Math.max(0.01f, fill);
        boolean fires = shout >= 0 && shout < model.length("fire");
        ps.pushPose();
        ps.translate(0.5, 0, 0.5);
        ps.mulPose(Axis.YP.rotationDegrees(facing));
        ps.translate(-0.5, 0, -0.5);
        model.render(ps, buf, light, overlay, fires ? "fire" : be.drinks() ? "drink" : "idle", fires ? shout : be.seconds(partial), options);
        ps.popPose();
        if (shout >= 0 && shout < FLIGHT + HOOPS * BEHIND) shout(be, shout, ps, buf);
    }

    private static void shout(HowlerBlockEntity be, float seconds, PoseStack ps, MultiBufferSource buf) {
        Vec3 from = be.pivot().subtract(Vec3.atLowerCornerOf(be.getBlockPos())), way = be.way();
        for (int i = 0; i < HOOPS; i++) {
            float t = (seconds - i * BEHIND) / FLIGHT;
            if (t <= 0 || t >= 1) continue;
            double far = 1.25 + (Howl.RANGE - 1.25) * t, half = 0.5 + far * Math.tan(Math.toRadians(Howl.HALF)) * 0.62;
            Hoops.hoop(ps, buf, from.add(way.scale(far)), way, half, 0.1 + 0.22 * t, Hoops.COPPER, Mth.square(1 - t) * (0.75f - 0.1f * i));
        }
    }

    /** The shout reaches far out of the block's own section. */
    @Override
    public boolean shouldRenderOffScreen(HowlerBlockEntity be) {
        return true;
    }

    @Override
    public int getViewDistance() {
        return 128;
    }

    /** NeoForge asks for this before drawing; Fabric has no such method. */
    public AABB getRenderBoundingBox(HowlerBlockEntity be) {
        return new AABB(be.getBlockPos()).inflate(Howl.RANGE + 2);
    }
}

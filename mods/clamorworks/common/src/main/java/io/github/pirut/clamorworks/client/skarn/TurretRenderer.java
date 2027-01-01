package io.github.pirut.clamorworks.client.skarn;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import io.github.pirut.clamorworks.client.PartModel;
import io.github.pirut.clamorworks.skarn.BoltTurretBlockEntity;
import io.github.pirut.clamorworks.skarn.LensTurretBlockEntity;
import io.github.pirut.clamorworks.skarn.TurretBlock;
import io.github.pirut.clamorworks.skarn.TurretBlockEntity;
import java.util.HashMap;
import java.util.Map;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.blockentity.BlockEntityRenderer;
import net.minecraft.client.renderer.blockentity.BlockEntityRendererProvider;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

/** Both turrets: the head turned by code, then white tracers or one white beam. */
public final class TurretRenderer implements BlockEntityRenderer<TurretBlockEntity> {
    /** Seconds a tracer is in the air, whatever the distance, and its length in blocks. */
    private static final float FLIGHT = 0.09f, STREAK = 2.6f;
    /** From a bore's pivot to its mouth, and from the lens turret's pivot to its eye, in blocks: as in the art. */
    private static final float MOUTH = 0.45f, EYE = 0.36f;

    private final PartModel bolt = PartModel.get("bolt_turret"), lens = PartModel.get("lens_turret");
    private final PartModel.Options options = new PartModel.Options();
    private final float[] yaw = new float[3], pitch = new float[3];

    public TurretRenderer(BlockEntityRendererProvider.Context context) {
        Map<String, float[]> turn = new HashMap<>();
        turn.put("yaw", yaw);
        turn.put("pitch", pitch);
        options.extraRot = turn;
    }

    @Override
    public void render(TurretBlockEntity be, float partialTick, PoseStack ps, MultiBufferSource buf, int light, int overlay) {
        BlockState state = be.getBlockState();
        if (!state.hasProperty(TurretBlock.FACING)) return;
        float facing = 180 - state.getValue(TurretBlock.FACING).toYRot();
        // The base turns with the block, so the head turns only by the rest
        yaw[1] = be.yaw(partialTick) - facing;
        pitch[0] = be.pitch(partialTick);
        options.mixAnim = null;
        options.mix = 0;
        ps.pushPose();
        ps.translate(0.5, 0, 0.5);
        ps.mulPose(Axis.YP.rotationDegrees(facing));
        ps.translate(-0.5, 0, -0.5);
        if (be instanceof BoltTurretBlockEntity b) bolts(b, partialTick, ps, buf, light, overlay);
        else if (be instanceof LensTurretBlockEntity l) head(l, partialTick, ps, buf, light, overlay);
        ps.popPose();
        // The beam goes to where the target is, in plain block space
        if (be instanceof LensTurretBlockEntity l) beam(l, partialTick, ps, buf);
    }

    private void bolts(BoltTurretBlockEntity be, float partialTick, PoseStack ps, MultiBufferSource buf, int light, int overlay) {
        float fired = be.firedSeconds(partialTick);
        boolean firing = fired >= 0 && fired < bolt.length("fire");
        String anim = firing ? "fire" : "idle";
        float time = firing ? fired : be.idleSeconds(partialTick);
        bolt.render(ps, buf, light, overlay, anim, time, options);
        if (!firing) return;
        for (int i = 0; i < BoltTurretBlockEntity.SHOTS.length; i++) {
            float t = (fired - BoltTurretBlockEntity.SHOTS[i] / 20f) / FLIGHT;
            if (t < 0 || t >= 1) continue;
            String bore = "tube" + (i + 1);
            ps.pushPose();
            // A bone's space turns with it: its front is -z
            if (bolt.bone(anim, time, bolt.hasBone(bore) ? bore : "pitch", ps, options)) {
                float far = be.firedDistance(), head = Math.max(0.8f, far * t), tail = Math.max(MOUTH, head - STREAK);
                Light.bar(ps, buf, new Vec3(0, 0, -tail), new Vec3(0, 0, -head), 0.03f, 0.9f);
                if (t < 0.5f) Light.bar(ps, buf, new Vec3(0, 0, -MOUTH), new Vec3(0, 0, -MOUTH - 0.03), 0.11f, 0.9f);
            }
            ps.popPose();
        }
    }

    private void head(LensTurretBlockEntity be, float partialTick, PoseStack ps, MultiBufferSource buf, int light, int overlay) {
        float glow = be.glow(partialTick), seconds = be.seconds(partialTick);
        if (glow > 0 && glow < 1) {
            options.mixAnim = "fire";
            options.mixTime = seconds;
            options.mix = glow;
        }
        lens.render(ps, buf, light, overlay, glow >= 1 ? "fire" : "idle", seconds, options);
    }

    private void beam(LensTurretBlockEntity be, float partialTick, PoseStack ps, MultiBufferSource buf) {
        float glow = be.glow(partialTick);
        Vec3 aim = be.aim(partialTick);
        if (glow <= 0 || aim == null) return;
        Vec3 from = new Vec3(0.5, be.pivotHeight(), 0.5), to = aim.subtract(Vec3.atLowerCornerOf(be.getBlockPos())), way = to.subtract(from);
        if (way.length() < 1) return;
        // Through whoever it aims at, to the first wall
        to = from.add(way.normalize().scale(Math.max(way.length(), be.beamLength())));
        from = from.add(way.normalize().scale(EYE));
        float wide = 0.05f + 0.05f * be.heat();
        Light.bar(ps, buf, from, to, wide * 2.6f, 0.16f * glow);
        Light.bar(ps, buf, from, to, wide, glow);
    }

    /** Beams and tracers reach out of the block's own section. */
    @Override
    public boolean shouldRenderOffScreen(TurretBlockEntity be) {
        return true;
    }

    @Override
    public int getViewDistance() {
        return 128;
    }

    /** NeoForge asks for this before drawing; Fabric has no such method. */
    public AABB getRenderBoundingBox(TurretBlockEntity be) {
        return new AABB(be.getBlockPos()).inflate(be.range() + 2);
    }
}

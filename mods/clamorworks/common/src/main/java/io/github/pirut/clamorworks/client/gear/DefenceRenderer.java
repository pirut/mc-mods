package io.github.pirut.clamorworks.client.gear;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import io.github.pirut.clamorworks.client.PartModel;
import io.github.pirut.clamorworks.gear.DefenceBlock;
import io.github.pirut.clamorworks.gear.DefenceBlockEntity;
import io.github.pirut.clamorworks.gear.FlameTurretBlockEntity;
import io.github.pirut.clamorworks.gear.ListeningPostBlockEntity;
import io.github.pirut.clamorworks.gear.LongGunBlockEntity;
import java.util.HashMap;
import java.util.Map;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.blockentity.BlockEntityRenderer;
import net.minecraft.client.renderer.blockentity.BlockEntityRendererProvider;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;

/** The moving parts of the flame turret, the long gun and the listening post. The chunk draws their feet. */
public final class DefenceRenderer implements BlockEntityRenderer<DefenceBlockEntity> {
    private static final int UNLIT = 0x4A3A30;

    private final PartModel flame = PartModel.get("flame_turret"), gun = PartModel.get("long_gun"), post = PartModel.get("listening_post");
    private final PartModel.Options options = new PartModel.Options();
    private final float[] yaw = new float[3], pitch = new float[3], fill = {1, 1, 1}, pilot = {1, 1, 1};
    private final Map<String, float[]> turn = new HashMap<>(), scale = new HashMap<>();
    private final Map<String, Integer> tint = new HashMap<>();

    public DefenceRenderer(BlockEntityRendererProvider.Context context) {
        turn.put("yaw", yaw);
        turn.put("pitch", pitch);
        scale.put("window", fill);
        scale.put("pilot", pilot);
    }

    @Override
    public void render(DefenceBlockEntity be, float partial, PoseStack ps, MultiBufferSource buf, int light, int overlay) {
        BlockState state = be.getBlockState();
        if (!state.hasProperty(DefenceBlock.FACING)) return;
        float facing = 180 - state.getValue(DefenceBlock.FACING).toYRot();
        yaw[1] = be.yaw(partial) - facing;
        pitch[0] = be.pitch(partial);
        options.extraRot = turn;
        options.extraScale = null;
        options.boneTint = null;
        options.glow = 1;
        ps.pushPose();
        ps.translate(0.5, 0, 0.5);
        ps.mulPose(Axis.YP.rotationDegrees(facing));
        ps.translate(-0.5, 0, -0.5);
        if (be instanceof FlameTurretBlockEntity f) {
            float flare = f.flare(partial);
            // A window with nothing behind it would show as a hairline
            fill[1] = Math.max(0.01f, f.fill());
            pilot[0] = pilot[1] = pilot[2] = f.fill() <= 0 ? 0.01f : 1 + flare;
            tint.clear();
            if (f.kind() != null) tint.put("window", f.kind().color() & 0xFFFFFF);
            options.extraScale = scale;
            options.boneTint = tint;
            flame.render(ps, buf, light, overlay, flare > 0.5f ? "fire" : "idle", f.seconds(partial), options);
        } else if (be instanceof LongGunBlockEntity l) {
            tint.clear();
            if (!l.gun.ready()) tint.put("lamp", UNLIT);
            options.boneTint = tint;
            float fired = l.gun.firedSeconds(partial);
            boolean firing = fired >= 0 && fired < gun.length("fire");
            gun.render(ps, buf, light, overlay, firing ? "fire" : "idle", firing ? fired : l.seconds(partial), options);
        } else if (be instanceof ListeningPostBlockEntity p) {
            // Its animation turns it
            options.extraRot = null;
            options.glow = p.working() ? 1 : 0;
            post.render(ps, buf, light, overlay, "work", p.horn(partial) / 20, options);
        }
        ps.popPose();
    }

    /** The long gun's barrel and the post's horn reach out of their own section. */
    @Override
    public boolean shouldRenderOffScreen(DefenceBlockEntity be) {
        return !(be instanceof FlameTurretBlockEntity);
    }

    @Override
    public int getViewDistance() {
        return 160;
    }

    /** NeoForge asks for this before drawing; Fabric has no such method. */
    public AABB getRenderBoundingBox(DefenceBlockEntity be) {
        return new AABB(be.getBlockPos()).inflate(5);
    }
}

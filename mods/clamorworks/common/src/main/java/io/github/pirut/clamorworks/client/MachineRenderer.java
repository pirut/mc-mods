package io.github.pirut.clamorworks.client;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import io.github.pirut.clamorworks.core.Fluid;
import io.github.pirut.clamorworks.core.MachineSpec;
import io.github.pirut.clamorworks.machine.BigBlock;
import io.github.pirut.clamorworks.machine.MachineBlockEntity;
import io.github.pirut.clamorworks.machine.MachineClientState;
import java.util.HashMap;
import java.util.Map;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.blockentity.BlockEntityRenderer;
import net.minecraft.client.renderer.blockentity.BlockEntityRendererProvider;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.AABB;

/** Draws the moving parts of every machine; the still ones are in the chunk as a block model. */
public final class MachineRenderer implements BlockEntityRenderer<MachineBlockEntity> {
    /** The bone that holds a fluid behind glass, in models that have one. Its pivot is at the bottom. */
    private static final String WINDOW = "fluid";

    /** Reused for every machine: only the render thread draws, one machine after another. */
    private final PartModel.Options options = new PartModel.Options();
    private final Map<String, float[]> scales = new HashMap<>();
    private final Map<String, Integer> tints = new HashMap<>();
    private final float[] windowScale = {1, 1, 1};

    public MachineRenderer(BlockEntityRendererProvider.Context context) {
        scales.put(WINDOW, windowScale);
        options.extraScale = scales;
        options.boneTint = tints;
    }

    @Override
    public void render(MachineBlockEntity be, float partial, PoseStack ps, MultiBufferSource buffers, int light, int overlay) {
        MachineSpec spec = be.spec();
        PartModel model = PartModel.get(spec.id());
        MachineClientState s = be.client();
        float activity = s.activity(partial), time = s.time(partial), ring = s.ring(partial);

        ps.pushPose();
        ps.translate(0.5, 0, 0.5);
        ps.mulPose(Axis.YP.rotationDegrees(180 - be.facing().toYRot()));
        ps.translate(-0.5, 0, -0.5);

        // Light means working: the slit is dark while it stands still
        options.glow = activity <= 0.02f ? 0 : Math.min(1, 0.35f + activity);
        String anim = "work";
        options.mixAnim = null;
        options.mix = 0;
        if (ring >= 0 && model.hasAnim("ring")) {
            anim = "ring";
            time = ring;
            options.glow = 1;
        } else if (!model.hasAnim("work")) {
            anim = "idle";
        } else if (model.hasAnim("idle") && activity < 1) {
            options.mixAnim = "idle";
            options.mixTime = time;
            options.mix = 1 - Math.min(1, activity * 2);
        }

        Fluid fluid = s.fluid();
        windowScale[1] = fluid == null ? 0 : Math.max(0.04f, s.level(partial));
        tints.clear();
        if (fluid != null) tints.put(WINDOW, fluid.color() & 0xFFFFFF);

        model.render(ps, buffers, lightOf(be, light), overlay, anim, time, options);
        ps.popPose();
    }

    /** The brightest of the spot itself and the one over the machine, so a tall one half in the dark isn't drawn black. */
    private static int lightOf(MachineBlockEntity be, int light) {
        Level level = be.getLevel();
        if (level == null) return light;
        BlockPos top = be.getBlockPos().above(be.spec().height());
        int up = LevelRenderer.getLightColor(level, top);
        return LightTexture.pack(Math.max(LightTexture.block(light), LightTexture.block(up)), Math.max(LightTexture.sky(light), LightTexture.sky(up)));
    }

    @Override
    public boolean shouldRenderOffScreen(MachineBlockEntity be) {
        // Otherwise the parts of a big machine vanish with the chunk section its middle is in
        return be.spec().radius() > 0 || be.spec().height() > 2;
    }

    @Override
    public int getViewDistance() {
        return 96;
    }

    /** NeoForge culls block entities by this box. Not an override in common code: Fabric has no such method. */
    public AABB getRenderBoundingBox(MachineBlockEntity be) {
        return BigBlock.box(be.getBlockPos(), be.spec().radius(), be.spec().height()).inflate(0.5);
    }
}

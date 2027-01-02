package io.github.pirut.clamorworks.client;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import io.github.pirut.clamorworks.client.choir.TunerBody;
import io.github.pirut.clamorworks.core.Category;
import io.github.pirut.clamorworks.core.Fluid;
import io.github.pirut.clamorworks.core.MachineSpec;
import io.github.pirut.clamorworks.machine.BigBlock;
import io.github.pirut.clamorworks.machine.MachineBlockEntity;
import io.github.pirut.clamorworks.machine.MachineClientState;
import java.util.HashMap;
import java.util.Map;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.blockentity.BlockEntityRenderer;
import net.minecraft.client.renderer.blockentity.BlockEntityRendererProvider;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.core.BlockPos;
import net.minecraft.world.item.ItemDisplayContext;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.joml.Matrix3f;

/** Draws the moving parts of every machine; the still ones are in the chunk as a block model. */
public final class MachineRenderer implements BlockEntityRenderer<MachineBlockEntity> {
    /** The bone that holds a fluid behind glass, in models that have one. Its pivot is at the bottom. */
    private static final String WINDOW = "fluid";

    /** The bone that grows with what a machine has stored, from its pivot up. */
    private static final String CHARGE = "charge";
    /** Bones without quads of their own: what is being made hangs flat on one, what is being worked on in the other. */
    private static final String SIGN = "sign", ITEM = "item";
    /** Items are drawn up to this far off. */
    private static final double NEAR = 24;
    private static final float SIGN_SIZE = 9 / 16f, FLAT_SIZE = 9 / 16f, CUBE_SIZE = 14 / 16f;

    /** Reused for every machine: only the render thread draws, one machine after another. */
    private final PartModel.Options options = new PartModel.Options();
    private final Map<String, float[]> scales = new HashMap<>();
    private final Map<String, Integer> tints = new HashMap<>();
    private final float[] windowScale = {1, 1, 1}, chargeScale = {1, 1, 1};
    private final Matrix3f normals = new Matrix3f();

    public MachineRenderer(BlockEntityRendererProvider.Context context) {
        scales.put(WINDOW, windowScale);
        scales.put(CHARGE, chargeScale);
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

        // A flywheel runs as fast as it is full
        // and a reactor's thermometer says how hot it is
        chargeScale[1] = s.gauge() >= 0 ? s.gauge() : activity;

        int lit = lightOf(be, light);
        model.render(ps, buffers, lit, overlay, anim, time, options);
        if (near(be)) {
            if (!be.product().isEmpty() && model.hasBone(SIGN)) sign(be, model, anim, time, ps, buffers, lit);
            boolean working = activity > 0.05f || spec.category() == Category.SMELT;
            if (working && !be.workpiece().isEmpty() && model.hasBone(ITEM)) {
                // In a kiln it sits in the fire
                int glow = spec.category() == Category.SMELT && activity > 0.05f ? LightTexture.pack(15, LightTexture.sky(lit)) : lit;
                item(be, model, anim, time, ps, buffers, glow);
            }
            if (working && spec.category() == Category.TUNE) {
                ps.pushPose();
                if (model.bone(anim, time, TunerBody.BONE, ps, options)) TunerBody.draw(be.product(), time, ps, buffers, lit);
                ps.popPose();
            }
        }
        ps.popPose();
    }

    private static boolean near(MachineBlockEntity be) {
        Vec3 eye = Minecraft.getInstance().gameRenderer.getMainCamera().getPosition();
        return be.getBlockPos().distToCenterSqr(eye.x, eye.y, eye.z) < NEAR * NEAR;
    }

    /** The product as its inventory picture, pressed flat against the sign and facing out of the front. */
    private void sign(MachineBlockEntity be, PartModel model, String anim, float time, PoseStack ps, MultiBufferSource buffers, int light) {
        ps.pushPose();
        if (model.bone(anim, time, SIGN, ps, options)) {
            ps.translate(0, 0, -0.012);
            ps.mulPose(Axis.YP.rotationDegrees(180));
            // Flattening would turn every face's normal the same way, and with them go the shades that make a block a block
            normals.set(ps.last().normal());
            ps.scale(SIGN_SIZE, SIGN_SIZE, 0.01f);
            ps.last().normal().set(normals);
            draw(be, be.product(), ItemDisplayContext.GUI, ps, buffers, light);
        }
        ps.popPose();
    }

    /** What is being worked on, standing at the bone with its face to the front. */
    private void item(MachineBlockEntity be, PartModel model, String anim, float time, PoseStack ps, MultiBufferSource buffers, int light) {
        ItemStack stack = be.workpiece();
        ps.pushPose();
        if (model.bone(anim, time, ITEM, ps, options)) {
            boolean cube = Minecraft.getInstance().getItemRenderer().getModel(stack, be.getLevel(), null, 0).isGui3d();
            float size = cube ? CUBE_SIZE : FLAT_SIZE;
            ps.scale(size, size, size);
            draw(be, stack, ItemDisplayContext.FIXED, ps, buffers, light);
        }
        ps.popPose();
    }

    private static void draw(MachineBlockEntity be, ItemStack stack, ItemDisplayContext as, PoseStack ps, MultiBufferSource buffers, int light) {
        Minecraft.getInstance().getItemRenderer().renderStatic(stack, as, light, OverlayTexture.NO_OVERLAY, ps, buffers, be.getLevel(), 0);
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
        return BigBlock.box(be.getBlockPos(), be.spec().radius(), be.spec().height()).inflate(1);
    }
}

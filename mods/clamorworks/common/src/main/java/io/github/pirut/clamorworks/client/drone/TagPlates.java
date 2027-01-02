package io.github.pirut.clamorworks.client.drone;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import io.github.pirut.clamorworks.client.PartModel;
import io.github.pirut.clamorworks.core.drone.Role;
import io.github.pirut.clamorworks.drone.ChunkFeed;
import io.github.pirut.clamorworks.drone.DroneContent;
import io.github.pirut.clamorworks.drone.TagUse;
import it.unimi.dsi.fastutil.ints.Int2IntLinkedOpenHashMap;
import it.unimi.dsi.fastutil.ints.Int2IntMap;
import it.unimi.dsi.fastutil.longs.Long2ObjectMap;
import net.minecraft.client.Camera;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.item.ItemDisplayContext;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.VoxelShape;

/** The plates of tagged chests, lying against the side they were stuck on. */
final class TagPlates {
    private static final double VIEW = 56;
    private final ChunkFeed.Mirror tags;
    private final PartModel.Options options = new PartModel.Options();

    TagPlates(ChunkFeed.Mirror tags) {
        this.tags = tags;
        options.skipBaked = false;
    }

    void draw(PoseStack ps, MultiBufferSource buffers, Camera camera, float partial) {
        Level level = Minecraft.getInstance().level;
        if (tags.isEmpty() || level == null) return;
        Vec3 eye = camera.getPosition();
        BlockPos.MutableBlockPos at = new BlockPos.MutableBlockPos();
        for (Long2ObjectMap.Entry<Int2IntLinkedOpenHashMap> chunk : tags.chunks().long2ObjectEntrySet()) {
            int x0 = ChunkPos.getX(chunk.getLongKey()) * 16, z0 = ChunkPos.getZ(chunk.getLongKey()) * 16;
            if (Math.abs(x0 + 8 - eye.x) > VIEW + 8 || Math.abs(z0 + 8 - eye.z) > VIEW + 8) continue;
            for (Int2IntMap.Entry e : chunk.getValue().int2IntEntrySet()) {
                int p = e.getIntKey();
                at.set(x0 + ChunkFeed.unpackX(p), ChunkFeed.unpackY(p), z0 + ChunkFeed.unpackZ(p));
                double dx = at.getX() + 0.5 - eye.x, dy = at.getY() + 0.5 - eye.y, dz = at.getZ() + 0.5 - eye.z;
                Direction face = TagUse.face(e.getIntValue());
                // Seen from behind there is a chest in the way
                if (dx * dx + dy * dy + dz * dz > VIEW * VIEW || dx * face.getStepX() + dy * face.getStepY() + dz * face.getStepZ() > 0) continue;
                ps.pushPose();
                ps.translate(dx, dy, dz);
                plate(level, at, TagUse.role(e.getIntValue()), face, ps, buffers);
                ps.popPose();
            }
        }
    }

    private void plate(Level level, BlockPos at, Role role, Direction face, PoseStack ps, MultiBufferSource buffers) {
        BlockState state = level.getBlockState(at);
        VoxelShape shape = state.getShape(level, at);
        // A chest is a little smaller than its block
        double in = shape.isEmpty() ? 0 : face.getAxisDirection() == Direction.AxisDirection.POSITIVE ? 1 - shape.max(face.getAxis()) : shape.min(face.getAxis());
        int light = LevelRenderer.getLightColor(level, at.relative(face));
        // The model lies against the north side
        switch (face) {
            case UP -> ps.mulPose(Axis.XP.rotationDegrees(90));
            case DOWN -> ps.mulPose(Axis.XP.rotationDegrees(-90));
            default -> ps.mulPose(Axis.YP.rotationDegrees(180 - face.toYRot()));
        }
        ps.translate(-0.5, -0.5, -0.5 + in);
        PartModel model = PartModel.get("tag_" + role.id);
        if (model.hasBone("plate")) {
            model.render(ps, buffers, light, OverlayTexture.NO_OVERLAY, null, 0, options);
            return;
        }
        ps.translate(0.5, 0.5, -0.02);
        ps.mulPose(Axis.YP.rotationDegrees(180));
        ps.scale(0.5f, 0.5f, 0.5f);
        Minecraft.getInstance().getItemRenderer().renderStatic(new ItemStack(DroneContent.tag(role)), ItemDisplayContext.FIXED, light, OverlayTexture.NO_OVERLAY, ps, buffers, level, 0);
    }
}

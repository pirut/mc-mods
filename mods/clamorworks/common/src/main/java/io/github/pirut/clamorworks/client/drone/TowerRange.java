package io.github.pirut.clamorworks.client.drone;

import com.mojang.blaze3d.vertex.PoseStack;
import io.github.pirut.clamorworks.drone.DroneContent;
import io.github.pirut.clamorworks.drone.TagItem;
import io.github.pirut.clamorworks.drone.TowerBlock;
import io.github.pirut.clamorworks.drone.TowerBlockEntity;
import io.github.pirut.clamorworks.machine.BigBlock;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.client.Camera;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.core.BlockPos;
import net.minecraft.util.Mth;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;

/** The squares drone towers reach: of the one looked at, or, with a tower or a tag in hand, of all near and of the one about to be placed. */
final class TowerRange {
    private static final int COLOR = 0xFFFFD070, NEW = 0xFF8FC8FF, LINK = 0xFF6FB093;
    private static final int CHUNKS = 7;

    private final List<BlockPos> towers = new ArrayList<>();
    private BlockPos placing;
    private int age;

    void clear() {
        towers.clear();
        placing = null;
    }

    void tick() {
        LocalPlayer p = Minecraft.getInstance().player;
        if (p == null || ++age % 5 != 0) return;
        boolean tower = holds(p, true), all = tower || holds(p, false);
        HitResult hit = p.pick(all ? 24 : 8, 1, false);
        BlockHitResult block = hit instanceof BlockHitResult b && hit.getType() == HitResult.Type.BLOCK ? b : null;
        placing = tower && block != null ? block.getBlockPos().relative(block.getDirection()) : null;
        if (all) {
            if (age % 20 != 0 && !towers.isEmpty()) return;
            towers.clear();
            int cx = p.blockPosition().getX() >> 4, cz = p.blockPosition().getZ() >> 4;
            for (int x = cx - CHUNKS; x <= cx + CHUNKS; x++) {
                for (int z = cz - CHUNKS; z <= cz + CHUNKS; z++) {
                    LevelChunk c = p.level().getChunkSource().getChunkNow(x, z);
                    if (c == null) continue;
                    for (BlockEntity be : c.getBlockEntities().values()) if (be instanceof TowerBlockEntity) towers.add(be.getBlockPos());
                }
            }
            return;
        }
        towers.clear();
        if (block == null) return;
        BlockPos at = BigBlock.resolve(p.level(), block.getBlockPos());
        if (p.level().getBlockEntity(at) instanceof TowerBlockEntity) towers.add(at.immutable());
    }

    private static boolean holds(LocalPlayer p, boolean tower) {
        for (ItemStack s : List.of(p.getMainHandItem(), p.getOffhandItem())) if (tower ? s.is(DroneContent.TOWER_ITEM.get()) : s.getItem() instanceof TagItem) return true;
        return false;
    }

    void draw(PoseStack ps, MultiBufferSource buffers, Camera camera, float partial) {
        if (towers.isEmpty() && placing == null) return;
        Vec3 eye = camera.getPosition();
        for (BlockPos t : towers) square(ps, buffers, eye, t, COLOR);
        if (placing != null) square(ps, buffers, eye, placing, NEW);
        for (int i = 0; i < towers.size(); i++) {
            for (int k = i + 1; k < towers.size(); k++) link(ps, buffers, eye, towers.get(i), towers.get(k));
            if (placing != null) link(ps, buffers, eye, towers.get(i), placing);
        }
    }

    /** A low wall along the border, at the height of the eye, so that it can be seen in a valley as on a hill. */
    private static void square(PoseStack ps, MultiBufferSource buffers, Vec3 eye, BlockPos t, int color) {
        int r = TowerBlock.RANGE;
        double y = Mth.floor(eye.y) - 2;
        Boxed.sides(ps, buffers, eye, t.getX() - r, y, t.getZ() - r, t.getX() + r + 1, y + 4, t.getZ() + r + 1, color & 0xFFFFFF | 0x30000000, false);
        Boxed.edges(ps, buffers, eye, t.getX() - r, y, t.getZ() - r, t.getX() + r + 1, y + 4, t.getZ() + r + 1, color);
    }

    private static void link(PoseStack ps, MultiBufferSource buffers, Vec3 eye, BlockPos a, BlockPos b) {
        int r = 2 * TowerBlock.RANGE + 1;
        if (Math.abs(a.getX() - b.getX()) > r || Math.abs(a.getZ() - b.getZ()) > r) return;
        Boxed.line(ps, buffers, eye, Vec3.atBottomCenterOf(a).add(0, TowerBlock.HEIGHT, 0), Vec3.atBottomCenterOf(b).add(0, TowerBlock.HEIGHT, 0), LINK);
    }
}

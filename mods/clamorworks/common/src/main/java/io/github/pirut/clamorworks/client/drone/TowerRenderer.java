package io.github.pirut.clamorworks.client.drone;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import io.github.pirut.clamorworks.client.PartModel;
import io.github.pirut.clamorworks.core.drone.DroneGrid;
import io.github.pirut.clamorworks.drone.TowerBlock;
import io.github.pirut.clamorworks.drone.TowerBlockEntity;
import io.github.pirut.clamorworks.machine.BigBlock;
import java.util.HashSet;
import java.util.Set;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.blockentity.BlockEntityRenderer;
import net.minecraft.client.renderer.blockentity.BlockEntityRendererProvider;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.AABB;

/** The moving parts of a Drone Tower, and drones at rest on the pads that are free. Those on the move, and those charging, are {@link Drones}. */
public final class TowerRenderer implements BlockEntityRenderer<TowerBlockEntity> {
    private final PartModel model = PartModel.get("drone_tower"), carrier = PartModel.get("carrier_drone"), builder = PartModel.get("builder_drone");
    private final PartModel.Options options = new PartModel.Options(), resting = new PartModel.Options(), lamps = new PartModel.Options();
    private final Set<String> lampsOff = new HashSet<>(), lampsOn = new HashSet<>(Set.of("root", "upper", "glow", "mast", "hatch"));

    public TowerRenderer(BlockEntityRendererProvider.Context context) {
        resting.skipBaked = false;
        resting.glow = 0;
        options.hidden = lampsOff;
        lamps.hidden = lampsOn;
        lamps.glow = 0;
    }

    @Override
    public void render(TowerBlockEntity be, float partial, PoseStack ps, MultiBufferSource buffers, int light, int overlay) {
        Level level = be.getLevel();
        if (level == null) return;
        int up = LevelRenderer.getLightColor(level, be.getBlockPos().above(TowerBlock.HEIGHT));
        light = LightTexture.pack(Math.max(LightTexture.block(light), LightTexture.block(up)), Math.max(LightTexture.sky(light), LightTexture.sky(up)));
        float time = be.powered() ? ((level.getGameTime() + (be.getBlockPos().asLong() & 255)) % 24000 + partial) / 20 : 0;
        // Lamps of pads in use are lit; the others are drawn dark in a second go
        lampsOff.clear();
        int turned = be.getBlockState().getValue(TowerBlock.FACING).get2DDataValue() + 2;
        for (int i = 0; i < DroneGrid.PADS; i++) {
            String lamp = "lamp_" + i;
            lampsOn.remove(lamp);
            // The model's pads turn with it, the grid's don't
            (be.padInUse(i + turned & DroneGrid.PADS - 1) && be.powered() ? lampsOn : lampsOff).add(lamp);
        }
        options.glow = be.powered() ? 1 : 0;
        ps.pushPose();
        ps.translate(0.5, 0, 0.5);
        ps.mulPose(Axis.YP.rotationDegrees(180 - be.getBlockState().getValue(TowerBlock.FACING).toYRot()));
        ps.translate(-0.5, 0, -0.5);
        model.render(ps, buffers, light, overlay, "work", time, options);
        model.render(ps, buffers, light, overlay, "work", time, lamps);
        ps.popPose();

        // Pads are where the grid puts drones: by the compass, not by the way the tower faces
        int carriers = be.seenCarriers(), builders = be.seenBuilders();
        for (int i = 0; i < DroneGrid.PADS && carriers + builders > 0; i++) {
            if (be.padInUse(i)) continue;
            boolean b = carriers == 0 || builders > 0 && i % 2 == 1;
            if (b) builders--;
            else carriers--;
            ps.pushPose();
            ps.translate(0.5 + (i == 0 || i == 3 ? -0.875 : 0.875), TowerBlock.DECK, 0.5 + (i < 2 ? -0.875 : 0.875));
            ps.mulPose(Axis.YP.rotationDegrees(45 + 90 * (3 - i)));
            ps.translate(-0.5, 0, -0.5);
            (b ? builder : carrier).render(ps, buffers, light, overlay, "idle", time + i, resting);
            ps.popPose();
        }
    }

    @Override
    public boolean shouldRenderOffScreen(TowerBlockEntity be) {
        return true;
    }

    @Override
    public int getViewDistance() {
        return 128;
    }

    /** NeoForge culls by this box. Not an override in common code: Fabric has no such method. */
    public AABB getRenderBoundingBox(TowerBlockEntity be) {
        return BigBlock.box(be.getBlockPos(), TowerBlock.RADIUS, TowerBlock.HEIGHT).inflate(1);
    }
}

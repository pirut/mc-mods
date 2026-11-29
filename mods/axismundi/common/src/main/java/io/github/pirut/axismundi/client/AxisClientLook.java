package io.github.pirut.axismundi.client;

import io.github.pirut.axismundi.AxisAtmosphere;
import io.github.pirut.axismundi.AxisWorlds;
import javax.annotation.Nullable;
import net.minecraft.client.Camera;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.DimensionSpecialEffects;
import net.minecraft.world.level.Level;

/** Client side of {@link AxisAtmosphere}: the camera's height and vanilla's per-dimension looks. */
public final class AxisClientLook {
    private static final DimensionSpecialEffects NETHER = new DimensionSpecialEffects.NetherEffects();
    private static final DimensionSpecialEffects END = new DimensionSpecialEffects.EndEffects();

    private AxisClientLook() {}

    public static boolean active(@Nullable Level level) {
        return level != null && level.isClientSide() && AxisWorlds.isAxisWorld(level);
    }

    /** The camera's Y, or the player's eyes before the camera is set up. */
    public static double cameraY() {
        Minecraft mc = Minecraft.getInstance();
        Camera camera = mc.gameRenderer == null ? null : mc.gameRenderer.getMainCamera();
        if (camera != null && camera.isInitialized()) return camera.getPosition().y;
        if (mc.player != null) return mc.player.getEyeY();
        return 64.0;
    }

    /** Vanilla's effects for a far layer's look (the Overworld look gives null). */
    @Nullable
    public static DimensionSpecialEffects effectsOf(AxisAtmosphere.Look look) {
        return switch (look) {
            case NETHER -> NETHER;
            case END -> END;
            case OVERWORLD -> null;
        };
    }

    /** Vanilla's Nether or End effects inside those bands, the level's own (Overworld) effects elsewhere. */
    public static DimensionSpecialEffects effects(DimensionSpecialEffects own) {
        return switch (AxisAtmosphere.look(cameraY())) {
            case NETHER -> NETHER;
            case END -> END;
            case OVERWORLD -> own;
        };
    }
}

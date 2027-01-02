package io.github.pirut.clamorworks.client.logic;

import com.mojang.blaze3d.platform.NativeImage;
import com.mojang.blaze3d.systems.RenderSystem;
import io.github.pirut.clamorworks.Clamorworks;
import io.github.pirut.clamorworks.core.plan.PlanShape;
import io.github.pirut.clamorworks.core.plan.TopView;
import io.github.pirut.clamorworks.core.plan.Turn;
import io.github.pirut.clamorworks.machine.BigBlock;
import io.github.pirut.clamorworks.plan.PlanShapes;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.material.MapColor;
import org.jetbrains.annotations.Nullable;

/** A plan from above, in the colours the map would show it in once it is built. There is one picture, of the plan that was asked for last. */
final class Footprint {
    private static final ResourceLocation PICTURE = Clamorworks.id("works_map/footprint");
    /** What has no colour on a map, like glass and wire: a light mist. ABGR, as pictures have it. */
    private static final int PALE = 0x90E8F0F0;

    @Nullable
    private static Footprint last;

    private final PlanShape shape;
    private final Turn turn;
    private final TopView view;

    static Footprint of(PlanShape shape, Turn turn) {
        if (last == null || last.shape != shape || !last.turn.equals(turn)) last = new Footprint(shape, turn);
        return last;
    }

    static void forget() {
        if (last != null) Minecraft.getInstance().getTextureManager().release(PICTURE);
        last = null;
    }

    private Footprint(PlanShape shape, Turn turn) {
        this.shape = shape;
        this.turn = turn;
        BlockState[] states = PlanShapes.states(shape);
        view = TopView.of(shape, turn, i -> states[i] == null ? -1 : states[i].getBlock() instanceof BigBlock b ? b.footRadius() : 0,
                i -> states[i] != null && states[i].getBlock() instanceof BigBlock b ? b.footHeight() : 1);
        Minecraft mc = Minecraft.getInstance();
        NativeImage picture = new NativeImage(view.width, view.depth, true);
        for (int z = 0; z < view.depth; z++) {
            for (int x = 0; x < view.width; x++) {
                int s = view.state(x, z);
                if (s < 0 || mc.level == null) continue;
                MapColor c = states[s].getMapColor(mc.level, BlockPos.ZERO);
                int step = view.step(x, z);
                MapColor.Brightness light = step > 0 ? MapColor.Brightness.HIGH : step < 0 ? MapColor.Brightness.LOW : MapColor.Brightness.NORMAL;
                picture.setPixelRGBA(x, z, c == MapColor.NONE ? PALE : MapColor.getColorFromPackedId(c.getPackedId(light) & 255));
            }
        }
        // Takes the place of the one before, which the texture manager closes; the picture is sent to the graphics card at once
        mc.getTextureManager().register(PICTURE, new DynamicTexture(picture));
    }

    int width() {
        return turn.width(shape.sx, shape.sz);
    }

    int depth() {
        return turn.depth(shape.sx, shape.sz);
    }

    /** @param sx where the north western corner of the plan is on the screen. @param scale pixels for a block */
    void draw(GuiGraphics g, double sx, double sy, float scale) {
        g.flush();
        RenderSystem.enableBlend();
        RenderSystem.defaultBlendFunc();
        g.pose().pushPose();
        g.pose().translate(sx + view.x0 * scale, sy + view.z0 * scale, 0);
        g.pose().scale(scale, scale, 1);
        g.blit(PICTURE, 0, 0, 0, 0, view.width, view.depth, view.width, view.depth);
        g.pose().popPose();
        RenderSystem.disableBlend();
    }
}

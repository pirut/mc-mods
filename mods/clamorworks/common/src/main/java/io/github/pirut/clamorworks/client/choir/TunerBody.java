package io.github.pirut.clamorworks.client.choir;

import com.mojang.blaze3d.vertex.PoseStack;
import io.github.pirut.clamorworks.choir.ChoirContent;
import io.github.pirut.clamorworks.client.PartModel;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.util.Mth;
import net.minecraft.world.item.ItemStack;

/** What lies on the slab of a Tuning Stand: the guard that is being woken, small, and trembling with the fork. */
public final class TunerBody {
    /** The bone of the stand it lies at. */
    public static final String BONE = "body";

    /** With the PoseStack at the bone. */
    public static void draw(ItemStack makes, float seconds, PoseStack ps, MultiBufferSource buf, int light) {
        boolean monolith = makes.is(ChoirContent.TUNED_MONOLITH.get());
        if (!monolith && !makes.is(ChoirContent.TUNED_RAM.get())) return;
        float size = monolith ? 0.38f : 0.75f, shiver = Mth.sin(seconds * 40) * 0.006f;
        ps.pushPose();
        ps.translate(shiver, 0, 0);
        ps.scale(size, size, size);
        ps.translate(-0.5, 0, -0.5);
        PartModel.get(monolith ? "guard_monolith" : "guard_ram").render(ps, buf, light, OverlayTexture.NO_OVERLAY, "idle", 0, null);
        ps.popPose();
    }

    private TunerBody() {}
}

package io.github.pirut.microcosm.client;

import io.github.pirut.chunks3.client.LevelPasses;
import io.github.pirut.microcosm.Microcosm;
import io.github.pirut.microcosm.SailItem;
import net.minecraft.client.Minecraft;
import net.minecraft.client.model.PlayerModel;
import net.minecraft.client.player.AbstractClientPlayer;
import net.minecraft.client.renderer.item.ItemProperties;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.Item;

public final class SailModels {
    private SailModels() {}

    public static void register(Item sail) {
        ItemProperties.register(sail, Microcosm.id("open"), (stack, level, holder, seed) ->
                holder != null && holder.isUsingItem() && holder.getUseItem() == stack ? 1F : 0F);
        ItemProperties.register(sail, Microcosm.id("pilot"), (stack, level, holder, seed) ->
                piloting(holder) && holder.getUseItem() == stack ? 1F : 0F);
    }

    // The inventory doll and first-person hand also call PlayerModel.setupAnim.
    public static boolean piloting(LivingEntity holder) {
        if (!(holder instanceof AbstractClientPlayer player) || !player.isUsingItem()
                || !(player.getUseItem().getItem() instanceof SailItem) || player.onGround() || !player.isAlive()
                || player.getItemInHand(player.getUsedItemHand()) != player.getUseItem() || !LevelPasses.renderingLevel())
            return false;
        Minecraft mc = Minecraft.getInstance();
        return player != mc.getCameraEntity() || !mc.options.getCameraType().isFirstPerson();
    }

    public static void pose(PlayerModel<?> model, boolean slim) {
        // translateToHand shifts a slim pivot half a pixel inward. Both grips need the same 5 px anchor.
        float shoulder = slim ? 5.5F : 5F;
        model.body.yRot = 0;
        model.rightArm.setPos(-shoulder, model.rightArm.y, 0);
        model.leftArm.setPos(shoulder, model.leftArm.y, 0);
        // Reach 25 degrees up and 30 out. The pilot model cancels these rotations after vanilla's -90/+180.
        float pitch = (float) Math.toRadians(-115), spread = (float) Math.toRadians(30);
        model.rightArm.setRotation(pitch, spread, 0);
        model.leftArm.setRotation(pitch, -spread, 0);
        model.rightLeg.setRotation(0.24F, 0, 0.04F);
        model.leftLeg.setRotation(0.24F, 0, -0.04F);
    }
}

package io.github.pirut.microcosm.client;

import static org.junit.jupiter.api.Assertions.*;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import net.minecraft.client.model.HumanoidModel;
import net.minecraft.client.model.PlayerModel;
import net.minecraft.client.model.geom.builders.CubeDeformation;
import net.minecraft.client.renderer.block.model.BlockModel;
import net.minecraft.world.entity.HumanoidArm;
import net.minecraft.world.phys.Vec3;
import org.joml.Vector3f;
import org.junit.jupiter.api.Test;

class SailPoseTest {
    private static JsonObject model(String name) throws IOException {
        try (var input = SailPoseTest.class.getResourceAsStream("/assets/microcosm/models/item/" + name + ".json")) {
            assertNotNull(input, name);
            return JsonParser.parseReader(new InputStreamReader(input, StandardCharsets.UTF_8)).getAsJsonObject();
        }
    }

    @Test void onlyThePilotOverrideUsesShorterLinesAndTheCanopyMatchesTheOriginal() throws IOException {
        for (String sail : new String[]{"petal_sail", "sun_sail"}) {
            var overrides = model(sail).getAsJsonArray("overrides");
            var pilot = overrides.get(1).getAsJsonObject();
            assertEquals("microcosm:item/" + sail + "_open", overrides.get(0).getAsJsonObject().get("model").getAsString());
            assertEquals("microcosm:item/" + sail + "_pilot", pilot.get("model").getAsString());
            assertEquals(1, pilot.getAsJsonObject("predicate").get("microcosm:pilot").getAsInt());
        }
        assertEquals("microcosm:item/petal_sail_pilot", model("sun_sail_pilot").get("parent").getAsString());
        // Vanilla replaces the entire parent element list when the child supplies its own rigging.
        var canopy = model("petal_sail_open").getAsJsonArray("elements").asList().stream()
                .filter(e -> e.getAsJsonObject().getAsJsonArray("from").get(1).getAsFloat() >= 15).toList();
        assertEquals(canopy, model("petal_sail_pilot").getAsJsonArray("elements").asList().subList(0, canopy.size()));
    }

    @Test void eitherHandCentersBothGripsAndBothWakeTipsOnBothSkins() throws IOException {
        var sail = BlockModel.fromString(model("petal_sail_pilot").toString());
        for (boolean slim : new boolean[]{true, false}) {
            checkPose(sail, slim, false);
            checkPose(sail, slim, true);
        }
    }

    private static void checkPose(BlockModel sail, boolean slim, boolean crouching) {
        var player = new PlayerModel<>(PlayerModel.createMesh(CubeDeformation.NONE, slim).getRoot().bake(64, 64), slim);
        player.rightArm.y = player.leftArm.y = crouching ? 5.2F : 2;
        player.rightLeg.xRot = 1;
        player.leftLeg.xRot = -1;
        SailModels.pose(player, slim);
        assertEquals(player.rightLeg.xRot, player.leftLeg.xRot);
        assertTrue(player.leftLeg.xRot > 0 && player.leftLeg.xRot < 0.4F);
        var armor = new HumanoidModel<>(HumanoidModel.createMesh(new CubeDeformation(1), 0).getRoot().bake(64, 32));
        player.copyPropertiesTo(armor);
        assertEquals(player.rightArm.xRot, armor.rightArm.xRot);
        assertEquals(player.leftArm.x, armor.leftArm.x);
        assertEquals(player.leftLeg.xRot, armor.leftLeg.xRot);
        for (HumanoidArm arm : HumanoidArm.values()) {
            // ItemInHandLayer's transform, then the real left/right item display transform.
            boolean left = arm == HumanoidArm.LEFT;
            var pose = new PoseStack();
            player.translateToHand(arm, pose);
            pose.mulPose(Axis.XP.rotationDegrees(-90));
            pose.mulPose(Axis.YP.rotationDegrees(180));
            pose.translate((left ? -1 : 1) / 16F, 0.125F, -0.625F);
            var transforms = sail.getTransforms();
            (left ? transforms.thirdPersonLeftHand : transforms.thirdPersonRightHand).apply(left, pose);
            pose.translate(-0.5F, -0.5F, -0.5F);
            for (int side : new int[]{-1, 1}) {
                var hand = new PoseStack();
                (side > 0 ? player.rightArm : player.leftArm).translateAndRotate(hand);
                var palm = new Vector3f(-side * (slim ? 0.5F : 1F), 8.25F, 0).div(16).mulPosition(hand.last().pose());
                int rig = side > 0 ? 27 : 32;
                var line = sail.getElements().get(rig);
                var grip = new Vector3f(line.from).lerp(line.to, 0.5F);
                grip.y = line.from.y;
                grip.div(16);
                assertEquals(0, grip.distance(sail.getElements().get(rig + 1).rotation.origin()), 1e-6);
                grip.mulPosition(pose.last().pose());
                assertEquals(0, grip.distance(palm) * 16, 0.25, "grip error in skin pixels");
                var wing = sail.getElements().get(side > 0 ? 15 : 26);
                var pivot = wing.rotation.origin();
                var tip = new Vector3f(side > 0 ? wing.to.x : wing.from.x, (wing.from.y + wing.to.y) / 2, wing.from.z)
                        .div(16).sub(pivot).rotateZ((float) Math.toRadians(wing.rotation.angle())).add(pivot)
                        .mulPosition(pose.last().pose());
                var world = new Vec3(tip.x, 1.501 - tip.y, -tip.z).scale(0.9375);
                if (crouching) world = world.add(0, -2.0 / 16, 0);
                assertEquals(0, world.distanceTo(SailControls.tip(Vec3.ZERO, 0, -side, crouching)), 0.001);
            }
        }
    }
}

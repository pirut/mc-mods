package io.github.pirut.microcosm;

import static org.junit.jupiter.api.Assertions.*;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import io.github.pirut.microcosm.BellStalkBlock.Part;
import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import net.minecraft.SharedConstants;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.Bootstrap;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.BooleanOp;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

class BellStalkBlockTest {
    @BeforeAll static void registries() {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
    }

    @Test void matchingJointsAndALowLandingInEveryOrientation() {
        for (boolean sun : new boolean[]{false, true}) {
            var shapes = BellStalkBlock.shapes(sun);
            for (var facing : Direction.Plane.HORIZONTAL) {
                int i = facing.get2DDataValue();
                var root = shapes[Part.ROOT.ordinal()][i];
                var leaf = shapes[Part.LEAF.ordinal()][i];
                var shaft = shapes[Part.SHAFT.ordinal()][i];
                var bend = shapes[Part.BEND.ordinal()][i];
                var neck = shapes[Part.NECK.ordinal()][i];
                assertEquals(0, root.min(Direction.Axis.Y));
                assertEquals(11 / 16.0, leaf.max(Direction.Axis.Y, 0.5, 0.5));
                assertTrue(leaf.max(Direction.Axis.Y) < 1);
                join(root, facing, leaf);
                join(bend, facing, neck);
                join(root, Direction.UP, bend);
                join(neck, Direction.UP, shaft);
                join(shaft, Direction.UP, bend);
                for (var part : Part.values()) {
                    var shape = shapes[part.ordinal()][i];
                    assertFalse(Shapes.joinIsNotEmpty(shape, Shapes.block(), BooleanOp.ONLY_FIRST));
                    assertTrue(Shapes.joinIsNotEmpty(Shapes.block(), shape, BooleanOp.ONLY_FIRST));
                }
            }
        }
    }

    private static void join(VoxelShape first, Direction direction, VoxelShape second) {
        var a = Shapes.getFaceShape(first, direction);
        var b = Shapes.getFaceShape(second, direction.getOpposite());
        assertFalse(a.isEmpty());
        assertFalse(Shapes.joinIsNotEmpty(a, b, BooleanOp.NOT_SAME));
    }

    @Test void theTallestHeadsAreInSightAndInReachFromTheLeaf() {
        for (boolean sun : new boolean[]{false, true}) {
            var shapes = BellStalkBlock.shapes(sun);
            for (var lean : Direction.Plane.HORIZONTAL) {
                for (var side : new Direction[]{lean.getClockWise(), lean.getCounterClockWise()}) {
                    var turn = sun ? side.getOpposite() : lean;
                    var first = BlockPos.ZERO.above().relative(lean);
                    var second = first.above(2).relative(turn);
                    var target = Vec3.atCenterOf(second.above(2));
                    var leaf = shapes[Part.LEAF.ordinal()][side.get2DDataValue()];
                    var eyes = Vec3.atBottomCenterOf(BlockPos.ZERO.relative(side))
                            .add(0, leaf.max(Direction.Axis.Y, 0.5, 0.5) + 1.62, 0);
                    assertTrue(eyes.distanceTo(target) < 4.5);
                    assertNull(shapes[Part.NECK.ordinal()][lean.get2DDataValue()].clip(eyes, target, first));
                    assertNull(shapes[Part.SHAFT.ordinal()][side.getOpposite().get2DDataValue()].clip(eyes, target, first.above()));
                    assertNull(shapes[Part.BEND.ordinal()][turn.get2DDataValue()].clip(eyes, target, first.above(2)));
                    assertNull(shapes[Part.NECK.ordinal()][turn.get2DDataValue()].clip(eyes, target, second));
                    assertNull(shapes[Part.SHAFT.ordinal()][side.get2DDataValue()].clip(eyes, target, second.above()));
                }
            }
        }
    }

    @Test void allStalkStatesRotateTheMatchingCutoutModelAndHaveNoLoot() throws IOException {
        for (String id : new String[]{"dewbell_stalk", "sunbell_stalk"}) {
            assertNull(getClass().getResource("/data/microcosm/loot_table/blocks/" + id + ".json"));
            assertNull(getClass().getResource("/assets/microcosm/models/item/" + id + ".json"));
            var variants = asset("blockstates/" + id).getAsJsonObject("variants");
            assertEquals(20, variants.size());
            for (var part : Part.values()) {
                String name = id + "_" + part.getSerializedName();
                var model = asset("models/block/" + name);
                assertEquals("minecraft:cutout", model.get("render_type").getAsString());
                assertFalse(model.get("ambientocclusion").getAsBoolean());
                assertFalse(model.getAsJsonArray("elements").isEmpty());
                Direction facing = Direction.NORTH;
                for (int angle = 0; angle < 360; angle += 90) {
                    var variant = variants.getAsJsonObject("facing=" + facing + ",part=" + part.getSerializedName());
                    assertEquals("microcosm:block/" + name, variant.get("model").getAsString());
                    assertEquals(angle, variant.get("y").getAsInt());
                    facing = facing.getClockWise();
                }
            }
        }
    }

    private static JsonObject asset(String name) throws IOException {
        try (var stream = BellStalkBlockTest.class.getResourceAsStream("/assets/microcosm/" + name + ".json")) {
            assertNotNull(stream, name);
            return JsonParser.parseReader(new InputStreamReader(stream, StandardCharsets.UTF_8)).getAsJsonObject();
        }
    }
}

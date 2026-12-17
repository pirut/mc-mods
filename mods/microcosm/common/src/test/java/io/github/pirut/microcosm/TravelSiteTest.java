package io.github.pirut.microcosm;

import static org.junit.jupiter.api.Assertions.*;

import io.github.pirut.chunks3.CubeKey;
import io.github.pirut.chunks3.CubeWorld;
import io.github.pirut.microcosm.TravelSite.Search;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashSet;
import java.util.Set;
import net.minecraft.SharedConstants;
import net.minecraft.core.BlockPos;
import net.minecraft.server.Bootstrap;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.material.FluidState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class TravelSiteTest {
    @BeforeAll static void boot() {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
    }

    private interface Scene extends BlockGetter {
        Block at(int x, int y, int z);
        @Override default BlockState getBlockState(BlockPos p) { return at(p.getX(), p.getY(), p.getZ()).defaultBlockState(); }
        @Override default FluidState getFluidState(BlockPos p) { return getBlockState(p).getFluidState(); }
        @Override default BlockEntity getBlockEntity(BlockPos p) { return null; }
        @Override default int getMinBuildHeight() { return CubeWorld.MIN_Y; }
        @Override default int getHeight() { return CubeWorld.MAX_Y - CubeWorld.MIN_Y + 1; }

        default boolean free(AABB body) {
            for (BlockPos pos : BlockPos.betweenClosed(BlockPos.containing(body.minX, body.minY - 1, body.minZ),
                    BlockPos.containing(body.maxX, body.maxY, body.maxZ))) {
                for (AABB part : getBlockState(pos).getCollisionShape(this, pos).toAabbs())
                    if (part.move(pos).intersects(body)) return false;
            }
            return true;
        }

        default Vec3 find(TravelSite site) { return site.find(this, this::free, false); }
    }

    @Test void entryAndCrossMapEveryRequestedCornerBeforeLoading() {
        for (Search search : new Search[]{Search.ENTRY, Search.CROSS}) {
            for (double x : new double[]{-0.01, 0.01}) for (double z : new double[]{-0.01, 0.01}) {
                Slots slots = new Slots(null);
                int y = search == Search.ENTRY ? 86 : 192;
                var home = slots.give((int) Math.floor(x), y, (int) Math.floor(z));
                TravelSite site = TravelSite.inSlot(slots, home, x, y, z, search);
                assertNotNull(site);
                assertEquals(4, slots.version());
                assertTrue(site.ready(key -> {
                    int rx = CubeKey.x(key) << 4, rz = CubeKey.z(key) << 4;
                    var expected = slots.of(home.normalX(rx), y, home.normalZ(rz));
                    assertNotNull(expected);
                    assertEquals(expected, slots.atReal(rx, rz));
                    return true;
                }));
            }
        }
    }

    @Test void failedNeighbourSavePreventsTheRequestAndKeepsExistingMappings(@TempDir Path folder) throws Exception {
        Slots slots = Slots.load(folder);
        var home = slots.give(1024, 86, 0);
        Files.createDirectory(folder.resolve("microcosm-slots.txt.tmp"));
        assertNull(TravelSite.inSlot(slots, home, 1024, 86, 0, Search.ENTRY));
        assertEquals(1, slots.version());
        assertEquals(home, Slots.load(folder).of(1024, 86, 0));
        assertNotNull(TravelSite.inSlot(slots, home, 1024, 86, 1024, Search.ENTRY));
    }

    @Test void requestsAllSearchCubesAndClipsAtVerticalBoundaries() {
        for (Search search : Search.values()) {
            for (int y : new int[]{CubeWorld.MIN_Y + 1, -1, CubeWorld.MAX_Y - 2}) {
                TravelSite site = new TravelSite(new Vec3(0.05, y, -0.01), search);
                Set<Long> asked = new HashSet<>();
                assertTrue(site.ready(asked::add));
                assertTrue(asked.contains(CubeKey.ofBlock(0, y - 1, -1)));
                assertTrue(asked.contains(CubeKey.ofBlock(-1, y + 1, 0)));
                if (search == Search.ENTRY && y == -1) assertTrue(asked.contains(CubeKey.ofBlock(0, y + 30, 0)));
                for (long key : asked) {
                    assertTrue(CubeWorld.inRange(CubeKey.y(key) << 4));
                    assertFalse(site.ready(other -> other != key));
                }
            }
        }
    }

    @Test void usesTheLocalFloorUnderARoofAndNeverJumpsThroughIt() {
        TravelSite entry = new TravelSite(new Vec3(0.5, 0, 0.5), Search.ENTRY);
        Scene room = (x, y, z) -> y <= 12 || y == 15 ? Blocks.STONE : Blocks.AIR;
        assertEquals(new Vec3(0.5, 13, 0.5), room.find(entry));
        Scene low = (x, y, z) -> y <= 12 || y == 14 ? Blocks.STONE : Blocks.AIR;
        assertNull(low.find(entry));
        TravelSite growth = new TravelSite(new Vec3(0.5, 13.2, 0.5), Search.GROW);
        assertNull(low.find(growth));
        assertNull(growth.find(low, low::free, true));
    }

    @Test void standsOnActualSlabsAndMovesJustClearOfWalls() {
        TravelSite growth = new TravelSite(new Vec3(0.09, 0.7, 0.5), Search.GROW);
        Scene ledge = (x, y, z) -> x < 0 ? Blocks.STONE : y == 0 ? Blocks.OAK_SLAB : Blocks.AIR;
        Vec3 feet = ledge.find(growth);
        assertNotNull(feet);
        assertEquals(0.34, feet.x, 1.0E-6);
        assertEquals(0.5, feet.y);
        assertEquals(0.5, feet.z);
    }

    @Test void refusesWaterLavaHazardsAndFloodingAtHeadHeight() {
        for (Search search : Search.values()) {
            TravelSite site = new TravelSite(new Vec3(1, 0, 1), search);
            for (Block hazard : new Block[]{Blocks.WATER, Blocks.LAVA, Blocks.FIRE, Blocks.POWDER_SNOW}) {
                Scene wet = (x, y, z) -> y < 0 ? Blocks.STONE : y == 1 ? hazard : Blocks.AIR;
                assertNull(wet.find(site));
                assertNull(site.find(wet, wet::free, true));
            }
            Scene shore = (x, y, z) -> y < 0 ? Blocks.STONE : y == 0 && x == 0 ? Blocks.WATER : Blocks.AIR;
            assertTrue(shore.find(site).x >= 1.3);
        }
    }

    @Test void refusesHolesWithoutBreakingFlightOrHidingReadFailures() {
        Scene air = (x, y, z) -> Blocks.AIR;
        TravelSite crossing = new TravelSite(new Vec3(0.5, 8.25, 0.5), Search.CROSS);
        assertNull(air.find(crossing));
        assertEquals(crossing.at, crossing.find(air, air::free, true));
        assertThrows(IllegalStateException.class, () -> crossing.find(air, box -> { throw new IllegalStateException(); }, true));
        TravelSite ceiling = new TravelSite(new Vec3(0, CubeWorld.MAX_Y, 0), Search.CROSS);
        assertNull(ceiling.find(air, air::free, true));
    }

    @Test void onlySurvivalAndAdventureGetTheLostRayHintAndGesture() {
        for (GameType mode : GameType.values()) {
            boolean eligible = LostRay.survival(mode);
            boolean expected = mode == GameType.SURVIVAL || mode == GameType.ADVENTURE;
            DiscoveryTrail trail = new DiscoveryTrail();
            for (int i = 0; i < 3; i++) assertEquals(DiscoveryTrail.Cue.NONE, trail.cue(eligible, false));
            assertEquals(expected ? DiscoveryTrail.Cue.RESCUE : DiscoveryTrail.Cue.NONE,
                    trail.cue(eligible, false), mode.getName());
            boolean pose = LostRay.pose(eligible, true, true, -90, true);
            LostRay gesture = new LostRay();
            for (int i = 1; i <= LostRay.LENGTH; i++) assertEquals(expected ? i : 0, gesture.tick(pose, false), mode.getName());
            assertEquals(expected, gesture.complete(), mode.getName());
        }
    }

    @Test void lostRayRequiresACompleteUninterruptedGesture() {
        assertTrue(LostRay.pose(true, true, true, -90, true));
        assertFalse(LostRay.pose(false, true, true, -90, true));
        assertFalse(LostRay.pose(true, false, true, -90, true));
        assertFalse(LostRay.pose(true, true, false, -90, true));
        assertFalse(LostRay.pose(true, true, true, -80, true));
        assertFalse(LostRay.pose(true, true, true, -90, false));
        LostRay gesture = new LostRay();
        for (int i = 1; i < 60; i++) assertEquals(i, gesture.tick(true, false));
        assertEquals(0, gesture.tick(false, false));
        assertEquals(1, gesture.tick(true, false));
        assertEquals(0, gesture.tick(true, true));
        for (int i = 1; i <= 60; i++) assertEquals(i, gesture.tick(true, false));
        assertEquals(60, LostRay.LENGTH);
    }

    @Test void refusedGrowthNeedsAReleaseBeforeAnotherCountdown() {
        LostRay gesture = new LostRay();
        for (int attempt = 0; attempt < 2; attempt++) {
            for (int i = 1; i <= LostRay.LENGTH; i++) assertEquals(i, gesture.tick(true, false));
            // A cold landing can pause gesture ticks until the server refuses it.
            assertTrue(gesture.complete());
            for (int i = 0; i <= LostRay.LENGTH; i++) assertEquals(LostRay.HELD, gesture.tick(true, false));
            assertEquals(0, gesture.tick(false, false));
            assertFalse(gesture.complete());
        }
    }
}

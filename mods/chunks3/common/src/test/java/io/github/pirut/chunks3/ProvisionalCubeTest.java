package io.github.pirut.chunks3;

import static org.junit.jupiter.api.Assertions.*;

import io.github.pirut.chunks3.gen.CubeExtras;
import io.github.pirut.chunks3.gen.CubePending;
import io.github.pirut.chunks3.gen.SurfacePacketFixtures;
import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.function.BooleanSupplier;
import net.minecraft.core.BlockPos;
import net.minecraft.core.RegistryAccess;
import net.minecraft.data.registries.VanillaRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.ChestBlockEntity;
import net.minecraft.world.level.chunk.LevelChunkSection;
import net.minecraft.world.level.material.Fluids;
import net.minecraft.world.ticks.SavedTick;
import net.minecraft.world.ticks.TickPriority;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class ProvisionalCubeTest {
    private static final long KEY = CubeKey.pack(0, 4, 0);
    private static CubeCodec codec;

    @BeforeAll static void boot() { codec = new CubeCodec(SurfacePacketFixtures.biomes()); }

    /** A missing map supplies a low stand-in. A cache hit must tell its own worker about the gap too. */
    private static class Maps extends SurfacePacketFixtures.Country {
        volatile boolean missing = true;
        final ThreadLocal<long[]> lacks = ThreadLocal.withInitial(() -> new long[1]);

        Maps() { super(5); }
        @Override protected void ground(int x, int z, int[] out) {
            out[0] = missing ? 66 : 72;
            out[1] = DRY;
            if (missing) lacks.get()[0]++;
        }
        @Override protected long lackMark() { return lacks.get()[0]; }
        @Override protected BooleanSupplier lackedSince(long mark) {
            return mark == lackMark() ? null : () -> {
                if (!missing) return false;
                lacks.get()[0]++;
                return true;
            };
        }
        ServerCubeWorld.Ready visit() { return ServerCubeWorld.Ready.generate(this, KEY, 0, 4, 0, null); }
        ServerCubeWorld.Ready pregen() { return ServerCubeWorld.Ready.generate(this, KEY, 0, 4, 0, new int[]{3, 5}); }
    }

    @Test void saveAndUnloadLeaveRoomForRealGround(@TempDir Path folder) throws Exception {
        Maps maps = new Maps();
        CubeStorage storage = new CubeStorage(folder);
        Cube cube = maps.visit().withBaseline(new int[256]).cube();
        assertTrue(cube.get(8, 72, 8).isAir());
        if (ServerCubeWorld.needsStore(cube)) storage.put(KEY, codec.write(cube, RegistryAccess.EMPTY));
        storage.close();
        maps.missing = false;
        storage = new CubeStorage(folder);
        assertNull(storage.read(KEY), "saved the stand-in permanently");
        Cube whole = maps.visit().cube();
        assertFalse(whole.get(8, 72, 8).isAir());
        assertTrue(ServerCubeWorld.needsStore(whole));
        assertTrue(ServerCubeWorld.storesLater(whole, false));
        storage.close();
    }

    @Test void pregenSkipsEvenACachedStandIn() {
        Maps maps = new Maps();
        maps.highestSurface(0, 0);
        var made = CompletableFuture.supplyAsync(maps::pregen).join();
        maps.missing = false;
        assertNull(made.pregeneratedTag(codec), "the file arriving after generation cannot repair this section");
        assertNotNull(maps.pregen().pregeneratedTag(codec));
    }

    @Test void bookkeepingCannotQueueAStandInOrPinItInMemory() {
        Cube cube = new Maps().visit().cube();
        cube.markUnsaved();
        assertFalse(ServerCubeWorld.needsStore(cube));
        assertFalse(ServerCubeWorld.storesLater(cube, false));
        assertEquals(1, CubeEviction.evict(List.of(cube), c -> false, ServerCubeWorld::unstored, c -> {}, c -> {}));
    }

    @Test void breakingABlockMakesTheStandInPermanent(@TempDir Path folder) throws Exception {
        Cube cube = new Maps().visit().cube();
        var air = Blocks.AIR.defaultBlockState();
        var old = cube.set(8, 2, 8, air, false);
        assertFalse(old.isAir());
        CubeWorld.markChanged(cube, old, air);
        assertTrue(ServerCubeWorld.needsStore(cube));
        assertFalse(ServerCubeWorld.storesLater(cube, false));
        assertTrue(ServerCubeWorld.unstored(cube), "a failed synchronous save must prevent eviction");
        CubeStorage storage = new CubeStorage(folder);
        storage.put(KEY, codec.write(cube, RegistryAccess.EMPTY));
        storage.close();
        storage = new CubeStorage(folder);
        var tag = storage.read(KEY);
        assertFalse(tag.getBoolean(CubeCodec.UNTOUCHED));
        assertTrue(codec.read(tag).section().getBlockState(8, 2, 8).isAir());
        storage.close();
    }

    @Test void inventoryEditSavesTheChestAndStillOwedTicksAndEntities(@TempDir Path folder) throws Exception {
        BlockPos pos = new BlockPos(8, 69, 8);
        var registries = VanillaRegistries.createLookup();
        Maps maps = new Maps() {
            @Override public LevelChunkSection generate(int x, int y, int z, List<CompoundTag> blocks, List<CompoundTag> entities, CubeExtras extras) {
                var section = super.generate(x, y, z, blocks, entities, extras);
                section.setBlockState(8, 5, 8, Blocks.CHEST.defaultBlockState());
                extras.blockTicks().add(new SavedTick<>(Blocks.CHEST, pos, 2, TickPriority.NORMAL));
                extras.fluidTicks().add(new SavedTick<>(Fluids.WATER, pos.above(), 5, TickPriority.LOW));
                CompoundTag cart = new CompoundTag();
                cart.putString("id", "minecraft:minecart");
                entities.add(cart);
                return section;
            }
        };
        var made = maps.visit();
        Cube cube = made.cube();
        assertTrue(cube.provisional);
        assertFalse(ServerCubeWorld.needsStore(cube));
        CubeWorld world = new CubeWorld(null) {
            @Override protected int baselineTop(int x, int z) { return 66; }
            @Override public void blockChanged(BlockPos changed) {}
        };
        world.adopt(cube);
        var chest = new ChestBlockEntity(pos, cube.get(8, 69, 8));
        cube.blockEntities.put(pos, chest);
        chest.setItem(0, new ItemStack(Items.DIAMOND, 3));
        world.blockEntityChanged(pos);
        assertFalse(cube.provisional);
        assertTrue(ServerCubeWorld.needsStore(cube));
        var tag = codec.write(cube, registries);
        ServerCubeWorld.writeOwed(tag, made.surface(), made.entities(), made.extras());
        CubeStorage storage = new CubeStorage(folder);
        storage.put(KEY, tag);
        storage.close();
        storage = new CubeStorage(folder);
        var saved = storage.read(KEY);
        assertFalse(saved.getBoolean(CubeCodec.UNTOUCHED));
        assertTrue(saved.getBoolean(CubeCodec.UNPOPULATED));
        assertEquals(made.entities(), CubeCodec.tags(saved, CubeCodec.ENTITIES));
        assertEquals(made.extras().save(), ServerCubeWorld.savedExtras(saved).save());
        var decoded = codec.read(saved);
        var restored = (ChestBlockEntity) ServerCubeWorld.blockEntity(pos, decoded.section().getBlockState(8, 5, 8),
                decoded.blockEntities().getFirst(), registries);
        assertTrue(restored.getItem(0).is(Items.DIAMOND));
        assertEquals(3, restored.getItem(0).getCount());
        storage.close();
    }

    @Test void pendingRetryStartsWithAFreshMarkAndFreshExtras() {
        Maps maps = new Maps() {
            @Override public LevelChunkSection generate(int x, int y, int z, List<CompoundTag> blocks, List<CompoundTag> entities, CubeExtras extras) {
                if (missing) {
                    lacks.get()[0]++;
                    missing = false;
                    extras.postProcess(new BlockPos(0, 64, 0));
                    entities.add(new CompoundTag());
                    throw CubePending.until(CompletableFuture.completedFuture(null));
                }
                return super.generate(x, y, z, blocks, entities, extras);
            }
        };
        var made = ServerCubeWorld.untilReady(maps::pregen, () -> true);
        var tag = made.pregeneratedTag(codec);
        assertNotNull(tag);
        assertFalse(tag.contains(CubeCodec.ENTITIES));
        assertFalse(tag.contains(CubeCodec.EXTRAS));
    }
}

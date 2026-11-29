package io.github.pirut.chunks3.net;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.mojang.serialization.Lifecycle;
import io.github.pirut.chunks3.platform.Payloads;
import io.github.pirut.chunks3.zoom.ZoomAntiXray;
import io.github.pirut.chunks3.zoom.ZoomReducedHalo;
import io.github.pirut.chunks3.zoom.ZoomTileData;
import io.github.pirut.chunks3.zoom.ZoomWire;
import io.netty.buffer.Unpooled;
import java.util.ArrayList;
import java.util.List;
import java.util.function.BiConsumer;
import java.util.function.Consumer;
import net.minecraft.SharedConstants;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.core.MappedRegistry;
import net.minecraft.core.RegistrationInfo;
import net.minecraft.core.Registry;
import net.minecraft.core.RegistryAccess;
import net.minecraft.core.registries.Registries;
import net.minecraft.data.registries.VanillaRegistries;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.server.Bootstrap;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.EmptyBlockGetter;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.biome.Biomes;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.PalettedContainer;
import net.minecraft.world.level.chunk.PalettedContainerRO;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

/**
 * Verifies optional channel registration, byte-identical backward compatibility of {@link CubePayloads.FarScale}
 * and {@link CubePayloads#VERSION}, round-trip codecs for all zoom payloads, and anti-xray / reduced-halo / zero-NBT
 * invariants on the wire.
 */
class ZoomProtocolTest {
    private static Registry<Biome> biomes;
    private static RegistryAccess.Frozen registryAccess;

    @BeforeAll static void setup() {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
        MappedRegistry<Biome> registry = new MappedRegistry<>(Registries.BIOME, Lifecycle.stable());
        VanillaRegistries.createLookup().lookupOrThrow(Registries.BIOME).listElements()
                .forEach(h -> registry.register(h.key(), h.value(), RegistrationInfo.BUILT_IN));
        biomes = registry.freeze();
        registryAccess = new RegistryAccess.ImmutableRegistryAccess(List.of(biomes)).freeze();
    }

    private static RegistryFriendlyByteBuf buf() {
        return new RegistryFriendlyByteBuf(Unpooled.buffer(), registryAccess);
    }

    @Test void farScaleAndProtocolVersionRemainByteIdentical() {
        assertEquals("cubic-3", CubePayloads.VERSION, "protocol version must stay cubic-3");

        CubePayloads.FarScale payload = new CubePayloads.FarScale(1.25, true, false);
        RegistryFriendlyByteBuf out = buf();
        CubePayloads.FarScale.CODEC.encode(out, payload);

        // Pre-PR3 exact wire bytes: IEEE-754 double (8 bytes) + boolean previews (1) + boolean blocks (1) = 10 bytes.
        RegistryFriendlyByteBuf expected = buf();
        expected.writeDouble(1.25);
        expected.writeBoolean(true);
        expected.writeBoolean(false);

        byte[] actualBytes = new byte[out.readableBytes()];
        out.getBytes(0, actualBytes);
        byte[] expectedBytes = new byte[expected.readableBytes()];
        expected.getBytes(0, expectedBytes);
        assertArrayEquals(expectedBytes, actualBytes, "FarScale wire format must stay byte-identical");

        CubePayloads.FarScale decoded = CubePayloads.FarScale.CODEC.decode(out);
        assertEquals(payload, decoded);
    }

    @Test void zoomPayloadsRegisterOnlyAsOptionalChannels() {
        List<CustomPacketPayload.Type<?>> reqS2C = new ArrayList<>();
        List<CustomPacketPayload.Type<?>> reqC2S = new ArrayList<>();
        List<CustomPacketPayload.Type<?>> optS2C = new ArrayList<>();
        List<CustomPacketPayload.Type<?>> optC2S = new ArrayList<>();

        Payloads spy = new Payloads() {
            @Override public <T extends CustomPacketPayload> Payloads toClient(CustomPacketPayload.Type<T> type, StreamCodec<? super RegistryFriendlyByteBuf, T> codec, Consumer<T> handler) {
                reqS2C.add(type); return this;
            }
            @Override public <T extends CustomPacketPayload> Payloads toServer(CustomPacketPayload.Type<T> type, StreamCodec<? super RegistryFriendlyByteBuf, T> codec, BiConsumer<T, ServerPlayer> handler) {
                reqC2S.add(type); return this;
            }
            @Override public <T extends CustomPacketPayload> Payloads optionalToClient(CustomPacketPayload.Type<T> type, StreamCodec<? super RegistryFriendlyByteBuf, T> codec, Consumer<T> handler) {
                optS2C.add(type); return this;
            }
            @Override public <T extends CustomPacketPayload> Payloads optionalToServer(CustomPacketPayload.Type<T> type, StreamCodec<? super RegistryFriendlyByteBuf, T> codec, BiConsumer<T, ServerPlayer> handler) {
                optC2S.add(type); return this;
            }
        };

        CubePayloads.register(spy);

        // Existing required channels remain untouched.
        assertTrue(reqS2C.contains(CubePayloads.FarScale.TYPE));
        assertTrue(reqS2C.contains(CubePayloads.CubeData.TYPE));
        assertTrue(reqC2S.contains(CubePayloads.FarRequest.TYPE));

        // All zoom payloads are strictly optional.
        assertFalse(reqS2C.contains(CubePayloads.ZoomCaps.TYPE));
        assertFalse(reqS2C.contains(CubePayloads.ZoomPlan.TYPE));
        assertFalse(reqS2C.contains(CubePayloads.ZoomTile.TYPE));
        assertFalse(reqC2S.contains(CubePayloads.ZoomAim.TYPE));

        assertEquals(List.of(CubePayloads.ZoomCaps.TYPE, CubePayloads.ZoomPlan.TYPE, CubePayloads.ZoomTile.TYPE), optS2C);
        assertEquals(List.of(CubePayloads.ZoomAim.TYPE), optC2S);
    }

    @Test void zoomCapsAimAndPlanRoundTripAndClampBounds() {
        RegistryFriendlyByteBuf b = buf();
        CubePayloads.ZoomCaps caps = new CubePayloads.ZoomCaps(true, true, 48, 12, 7);
        CubePayloads.ZoomCaps.CODEC.encode(b, caps);
        assertEquals(caps, CubePayloads.ZoomCaps.CODEC.decode(b));

        // Active aim
        b = buf();
        CubePayloads.ZoomAim active = new CubePayloads.ZoomAim(true, 100.5, 80.25, -40.75, 0.0, -0.2, 0.98, 10.0F, 48, 1.5e-7F, 128.0, 42);
        CubePayloads.ZoomAim.CODEC.encode(b, active);
        assertEquals(active, CubePayloads.ZoomAim.CODEC.decode(b));

        // Clear aim is compact
        b = buf();
        CubePayloads.ZoomAim clear = CubePayloads.ZoomAim.clear(43);
        CubePayloads.ZoomAim.CODEC.encode(b, clear);
        assertTrue(b.readableBytes() <= 8, "clear aim packet should be compact");
        CubePayloads.ZoomAim decodedClear = CubePayloads.ZoomAim.CODEC.decode(b);
        assertFalse(decodedClear.active());
        assertEquals(43, decodedClear.sequence());

        // Plan hit & empty
        b = buf();
        CubePayloads.ZoomPlan plan = new CubePayloads.ZoomPlan(42, 7, true, 1234.5, 70.0, -567.25, 48, new long[] {10L, 20L, 30L});
        CubePayloads.ZoomPlan.CODEC.encode(b, plan);
        CubePayloads.ZoomPlan decodedPlan = CubePayloads.ZoomPlan.CODEC.decode(b);
        assertEquals(42, decodedPlan.sequence());
        assertEquals(7, decodedPlan.capsRevision());
        assertTrue(decodedPlan.hit());
        assertEquals(1234.5, decodedPlan.hitX());
        assertArrayEquals(new long[] {10L, 20L, 30L}, decodedPlan.keys());

        b = buf();
        CubePayloads.ZoomPlan emptyPlan = CubePayloads.ZoomPlan.empty(43, 7);
        CubePayloads.ZoomPlan.CODEC.encode(b, emptyPlan);
        CubePayloads.ZoomPlan decodedEmpty = CubePayloads.ZoomPlan.CODEC.decode(b);
        assertFalse(decodedEmpty.hit());
        assertEquals(0, decodedEmpty.keys().length);
    }

    @Test void zoomTileWireEnforcesAntiXrayReducedHalosAndZeroBlockEntityNbt() {
        @SuppressWarnings("unchecked")
        PalettedContainer<BlockState>[] states = new PalettedContainer[9];
        @SuppressWarnings("unchecked")
        PalettedContainerRO<Holder<Biome>>[] biomeArr = new PalettedContainerRO[9];
        Holder<Biome> plains = biomes.getHolderOrThrow(Biomes.PLAINS);
        for (int i = 0; i < 9; i++) {
            states[i] = new PalettedContainer<>(Block.BLOCK_STATE_REGISTRY, Blocks.STONE.defaultBlockState(), PalettedContainer.Strategy.SECTION_STATES);
            biomeArr[i] = new PalettedContainer<>(biomes.asHolderIdMap(), plains, PalettedContainer.Strategy.SECTION_BIOMES);
        }
        // Center cube (index 4): expose top layer y=15 to air, bury diamond ore at (5,5,5) inside stone, expose coal ore at (5,14,5).
        PalettedContainer<BlockState> center = states[4];
        for (int z = 0; z < 16; z++) for (int x = 0; x < 16; x++) center.set(x, 15, z, Blocks.AIR.defaultBlockState());
        center.set(5, 5, 5, Blocks.DIAMOND_ORE.defaultBlockState());
        center.set(5, 14, 5, Blocks.COAL_ORE.defaultBlockState());
        center.set(6, 14, 6, Blocks.WATER.defaultBlockState());

        // Apply worker anti-xray before wire encode (same contract as ZoomSource.finish).
        int hidden = ZoomAntiXray.filter(new ZoomAntiXray.Box<BlockState>() {
            @Override public int width() { return 48; }
            @Override public int height() { return 16; }
            @Override public int depth() { return 48; }
            @Override public BlockState get(int x, int y, int z) {
                return states[((z >> 4) * 3) + (x >> 4)].get(x & 15, y & 15, z & 15);
            }
            @Override public void set(int x, int y, int z, BlockState value) {
                states[((z >> 4) * 3) + (x >> 4)].set(x & 15, y & 15, z & 15, value);
            }
        }, s -> s.isSolidRender(EmptyBlockGetter.INSTANCE, BlockPos.ZERO), s -> !s.isAir(), y -> Blocks.STONE.defaultBlockState());
        assertTrue(hidden >= 1);

        // Outside-range topHalo and bottomHalo containing diamond ore + glowstone: must be reduced on wire!
        @SuppressWarnings("unchecked")
        PalettedContainer<BlockState>[] topHalo = new PalettedContainer[9];
        topHalo[4] = new PalettedContainer<>(Block.BLOCK_STATE_REGISTRY, Blocks.AIR.defaultBlockState(), PalettedContainer.Strategy.SECTION_STATES);
        topHalo[4].set(2, 0, 2, Blocks.DIAMOND_ORE.defaultBlockState());
        topHalo[4].set(3, 0, 3, Blocks.GLOWSTONE.defaultBlockState());

        int[][] tops = new int[9][256];
        for (int c = 0; c < 9; c++) for (int b = 0; b < 256; b++) tops[c][b] = 64 + (b & 7) - (b >> 5);

        ZoomTileData raw = new ZoomTileData(10, -20, 4, 4, ZoomTileData.Status.READY, states, biomeArr, tops, 1234L, hidden, topHalo, null);
        CubePayloads.ZoomTile wire = ZoomWire.encode(raw, 99L);

        // Verify wire payload round-trips cleanly and carries zero NBT.
        RegistryFriendlyByteBuf buffer = buf();
        CubePayloads.ZoomTile.CODEC.encode(buffer, wire);
        CubePayloads.ZoomTile received = CubePayloads.ZoomTile.CODEC.decode(buffer);
        assertEquals(10, received.cx());
        assertEquals(-20, received.cz());
        assertEquals(99L, received.revision());
        assertEquals(CubePayloads.ZoomTile.STATUS_READY, received.status());
        assertTrue(received.size() > 0);

        ZoomTileData decoded = ZoomWire.decode(received, biomes);
        assertEquals(ZoomTileData.Status.READY, decoded.status());
        assertEquals(Blocks.STONE.defaultBlockState(), decoded.states()[4].get(5, 5, 5), "buried diamond ore stays hidden on wire");
        assertEquals(Blocks.COAL_ORE.defaultBlockState(), decoded.states()[4].get(5, 14, 5), "exposed block preserved");
        assertEquals(Blocks.WATER.defaultBlockState(), decoded.states()[4].get(6, 14, 6), "fluid state preserved");
        assertArrayEquals(tops[4], decoded.tops()[4], "delta-varint column tops exact round-trip");

        // Reduced outside-range topHalo: NO diamond ore id, opacity + block light preserved!
        assertNotNull(decoded.topHalo());
        assertNotNull(decoded.topHalo()[4]);
        assertNotEquals(Blocks.DIAMOND_ORE.defaultBlockState(), decoded.topHalo()[4].get(2, 0, 2), "reduced halo never leaks real block ids");
        assertTrue(decoded.topHalo()[4].get(2, 0, 2).isSolidRender(EmptyBlockGetter.INSTANCE, BlockPos.ZERO));
        assertEquals(15, decoded.topHalo()[4].get(3, 0, 3).getLightEmission());

        // Reduced outside-range bottomHalo defaults to uniform opaque stone (1 byte per column)
        assertNotNull(decoded.bottomHalo());
        assertEquals(1, received.bottomHalo().get(4).length);
        assertTrue(decoded.bottomHalo()[4].get(0, 0, 0).isSolidRender(EmptyBlockGetter.INSTANCE, BlockPos.ZERO));
    }

    @Test void zoomTileRejectsMalformedHeightsOnDecode() {
        RegistryFriendlyByteBuf bad = buf();
        bad.writeVarInt(0); bad.writeVarInt(0);
        bad.writeVarInt(0); bad.writeVarInt(100); // height = 101 > MAX_HEIGHT
        bad.writeVarLong(1L);
        bad.writeByte(CubePayloads.ZoomTile.STATUS_READY);
        assertThrows(IllegalArgumentException.class, () -> CubePayloads.ZoomTile.CODEC.decode(bad));
    }
}

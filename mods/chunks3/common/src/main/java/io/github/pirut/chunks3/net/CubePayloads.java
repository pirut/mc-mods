package io.github.pirut.chunks3.net;

import io.github.pirut.chunks3.Cubic;
import io.github.pirut.chunks3.CubicLevel;
import io.github.pirut.chunks3.ServerCubeWorld;
import io.github.pirut.chunks3.far.Far;
import io.github.pirut.chunks3.platform.Loader;
import io.github.pirut.chunks3.platform.Payloads;
import java.util.ArrayList;
import java.util.List;
import javax.annotation.Nullable;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;

/**
 * Cube traffic. Positions travel as separate ints, never BlockPos.asLong, whose 12-bit Y would
 * wrap above Y 2047.
 */
public final class CubePayloads {
    private CubePayloads() {}

    private static ResourceLocation id(String path) { return ResourceLocation.fromNamespaceAndPath(Cubic.MOD_ID, path); }

    /** One full cube: vanilla section bytes plus block entity update tags. */
    public record CubeData(int x, int y, int z, byte[] section, List<CompoundTag> blockEntities) implements CustomPacketPayload {
        public static final Type<CubeData> TYPE = new Type<>(id("cube_data"));
        public static final StreamCodec<RegistryFriendlyByteBuf, CubeData> CODEC = StreamCodec.of((buf, p) -> {
            buf.writeVarInt(p.x); buf.writeVarInt(p.y); buf.writeVarInt(p.z);
            buf.writeByteArray(p.section);
            buf.writeVarInt(p.blockEntities.size());
            for (CompoundTag tag : p.blockEntities) buf.writeNbt(tag);
        }, buf -> {
            int x = buf.readVarInt(), y = buf.readVarInt(), z = buf.readVarInt();
            byte[] section = buf.readByteArray(1 << 20);
            int count = buf.readVarInt();
            List<CompoundTag> tags = new ArrayList<>(count);
            for (int i = 0; i < count; i++) tags.add(buf.readNbt());
            return new CubeData(x, y, z, section, tags);
        });
        /** Rough size on the wire, for pacing. */
        public int size() { return 16 + section.length + 256 * blockEntities.size(); }
        @Override public Type<CubeData> type() { return TYPE; }
    }

    public record CubeUnload(long[] keys) implements CustomPacketPayload {
        public static final Type<CubeUnload> TYPE = new Type<>(id("cube_unload"));
        public static final StreamCodec<RegistryFriendlyByteBuf, CubeUnload> CODEC = StreamCodec.of(
                (buf, p) -> buf.writeLongArray(p.keys), buf -> new CubeUnload(buf.readLongArray()));
        @Override public Type<CubeUnload> type() { return TYPE; }
    }

    public record Change(int x, int y, int z, int state, @Nullable CompoundTag blockEntity) {}

    /** Block changes inside cubes the receiver already holds. */
    public record BlockChanges(List<Change> changes) implements CustomPacketPayload {
        public static final Type<BlockChanges> TYPE = new Type<>(id("cube_changes"));
        public static final StreamCodec<RegistryFriendlyByteBuf, BlockChanges> CODEC = StreamCodec.of((buf, p) -> {
            buf.writeVarInt(p.changes.size());
            for (Change c : p.changes) {
                buf.writeVarInt(c.x); buf.writeVarInt(c.y); buf.writeVarInt(c.z); buf.writeVarInt(c.state);
                buf.writeBoolean(c.blockEntity != null);
                if (c.blockEntity != null) buf.writeNbt(c.blockEntity);
            }
        }, buf -> {
            int count = buf.readVarInt();
            List<Change> changes = new ArrayList<>(count);
            for (int i = 0; i < count; i++) {
                int x = buf.readVarInt(), y = buf.readVarInt(), z = buf.readVarInt(), state = buf.readVarInt();
                changes.add(new Change(x, y, z, state, buf.readBoolean() ? buf.readNbt() : null));
            }
            return new BlockChanges(changes);
        });
        @Override public Type<BlockChanges> type() { return TYPE; }
    }

    /** Sky tops for one 16x16 cube column. */
    public record ColumnTops(int cubeX, int cubeZ, int[] tops) implements CustomPacketPayload {
        public static final Type<ColumnTops> TYPE = new Type<>(id("cube_column_tops"));
        public static final StreamCodec<RegistryFriendlyByteBuf, ColumnTops> CODEC = StreamCodec.of((buf, p) -> {
            buf.writeVarInt(p.cubeX); buf.writeVarInt(p.cubeZ); buf.writeVarIntArray(p.tops);
        }, buf -> new ColumnTops(buf.readVarInt(), buf.readVarInt(), buf.readVarIntArray(256)));
        @Override public Type<ColumnTops> type() { return TYPE; }
    }

    /** Far-terrain columns the client is missing, by {@link Far} key. */
    public record FarRequest(long[] keys) implements CustomPacketPayload {
        public static final int MAX_KEYS = 512;
        public static final Type<FarRequest> TYPE = new Type<>(id("far_request"));
        public static final StreamCodec<RegistryFriendlyByteBuf, FarRequest> CODEC = StreamCodec.of(
                (buf, p) -> buf.writeLongArray(p.keys), buf -> new FarRequest(buf.readLongArray(null, MAX_KEYS)));
        @Override public Type<FarRequest> type() { return TYPE; }
    }

    /**
     * Columns of the coarsest far levels the client holds nothing for, by {@link Far} key, to be
     * sent quick stand-ins for at once: a server whose generator makes them says so with its
     * {@link EarthScale}. The real columns are asked for with {@link FarRequest} as ever.
     */
    public record FarPreviewRequest(long[] keys) implements CustomPacketPayload {
        public static final int MAX_KEYS = 4096;
        public static final Type<FarPreviewRequest> TYPE = new Type<>(id("far_preview_request"));
        public static final StreamCodec<RegistryFriendlyByteBuf, FarPreviewRequest> CODEC = StreamCodec.of(
                (buf, p) -> buf.writeLongArray(p.keys), buf -> new FarPreviewRequest(buf.readLongArray(null, MAX_KEYS)));
        @Override public Type<FarPreviewRequest> type() { return TYPE; }
    }

    /**
     * One far-terrain column: its lowest section's Y in level units, then each section's vanilla
     * section bytes (voxels as blocks, plus biomes) from the bottom up, empty for an all-air
     * section, then each voxel column's drop (see {@link io.github.pirut.chunks3.gen.FarColumn#drops}).
     * A column sent as runs has no sections and its runs in {@code packet} (see
     * {@link io.github.pirut.chunks3.gen.FarSurfacePacket#encode}), which is empty otherwise.
     * {@code preview} marks a quick stand-in (see {@link FarPreviewRequest}), which the client shows
     * and goes on asking for the real column in place of.
     */
    public record FarColumnData(long key, int bottom, List<byte[]> sections, short[] drops, byte[] packet, boolean preview) implements CustomPacketPayload {
        private static final byte[] NONE = new byte[0];
        /** In place of the section count, which never passes {@link Far#MAX_SECTIONS}: runs follow, not sections. */
        private static final int RUNS = 0x7FFF;
        public FarColumnData(long key, int bottom, List<byte[]> sections, short[] drops) { this(key, bottom, sections, drops, NONE, false); }
        public FarColumnData(long key, int bottom, List<byte[]> sections, short[] drops, byte[] packet) { this(key, bottom, sections, drops, packet, false); }
        public FarColumnData(long key, int bottom, List<byte[]> sections, short[] drops, boolean preview) { this(key, bottom, sections, drops, NONE, preview); }
        public boolean compact() { return packet.length > 0; }
        public static final Type<FarColumnData> TYPE = new Type<>(id("far_column"));
        public static final StreamCodec<RegistryFriendlyByteBuf, FarColumnData> CODEC = StreamCodec.of((buf, p) -> {
            buf.writeLong(p.key);
            buf.writeInt(p.bottom);
            if (p.compact()) {
                buf.writeVarInt(RUNS);
                buf.writeByteArray(p.packet);
            } else {
                buf.writeVarInt(p.sections.size());
                for (byte[] section : p.sections) buf.writeByteArray(section);
            }
            for (short drop : p.drops) buf.writeShort(drop);
            buf.writeBoolean(p.preview);
        }, buf -> {
            long key = buf.readLong();
            int bottom = buf.readInt(), sent = buf.readVarInt(), count = sent == RUNS ? 0 : Math.min(sent, Far.MAX_SECTIONS);
            byte[] packet = sent == RUNS ? buf.readByteArray(io.github.pirut.chunks3.gen.FarSurfacePacket.MAX_BYTES) : NONE;
            List<byte[]> sections = new ArrayList<>(count);
            for (int i = 0; i < count; i++) sections.add(buf.readByteArray(1 << 20));
            short[] drops = new short[256];
            for (int i = 0; i < 256; i++) drops[i] = buf.readShort();
            return new FarColumnData(key, bottom, sections, drops, packet, buf.readBoolean());
        });
        /** Rough size on the wire, for pacing. */
        public int size() {
            int size = 528 + packet.length;
            for (byte[] section : sections) size += 4 + section.length;
            return size;
        }
        @Override public Type<FarColumnData> type() { return TYPE; }
    }

    /**
     * What the server's far terrain offers, sent when a player's far terrain starts. A Mercator world's map scale
     * (such as the Earth's): how many metres a block spans at the equator. Map stretch grows toward the poles, so the client measures its haze in
     * ground metres rather than blocks; 0 for a world that is not one. {@code previews} says the server answers
     * {@link FarPreviewRequest}, and {@code blocks} that it makes the one-block far level zoomed views ask for.
     */
    public record FarScale(double metresPerBlock, boolean previews, boolean blocks) implements CustomPacketPayload {
        public static final Type<FarScale> TYPE = new Type<>(id("far_scale"));
        public static final StreamCodec<RegistryFriendlyByteBuf, FarScale> CODEC = StreamCodec.of(
                (buf, p) -> { buf.writeDouble(p.metresPerBlock); buf.writeBoolean(p.previews); buf.writeBoolean(p.blocks); },
                buf -> new FarScale(buf.readDouble(), buf.readBoolean(), buf.readBoolean()));
        @Override public Type<FarScale> type() { return TYPE; }
    }


    // Optional zoom patch payloads (registered on optional channels; FarScale and VERSION stay byte-identical) -----

    /**
     * Server zoom capabilities, sent on join, dimension change, or config change only when the client
     * advertises the optional zoom channel. Clients must not send {@link ZoomAim} until enabled here.
     */
    public record ZoomCaps(boolean enabled, boolean offThreadSupported, int maxPatchRadius, int maxTileHeight, int revision) implements CustomPacketPayload {
        public static final Type<ZoomCaps> TYPE = new Type<>(id("zoom_caps"));
        public static final StreamCodec<RegistryFriendlyByteBuf, ZoomCaps> CODEC = StreamCodec.of((buf, p) -> {
            buf.writeBoolean(p.enabled);
            buf.writeBoolean(p.offThreadSupported);
            buf.writeVarInt(p.maxPatchRadius);
            buf.writeVarInt(p.maxTileHeight);
            buf.writeVarInt(p.revision);
        }, buf -> new ZoomCaps(
                buf.readBoolean(),
                buf.readBoolean(),
                Math.clamp(buf.readVarInt(), 0, 128),
                Math.clamp(buf.readVarInt(), 1, 32),
                buf.readVarInt()));
        @Override public Type<ZoomCaps> type() { return TYPE; }
    }

    /**
     * Client's current zoom aim only — never arbitrary tile coordinates. When {@code active} is false,
     * tells the server that zoom ended so it cancels any pending snapshot jobs for the player.
     */
    public record ZoomAim(boolean active, double eyeX, double eyeY, double eyeZ,
                          double lookX, double lookY, double lookZ,
                          float fovFactor, int requestedRadius, float curvature,
                          double nearReach, int sequence) implements CustomPacketPayload {
        public static final Type<ZoomAim> TYPE = new Type<>(id("zoom_aim"));
        public static final StreamCodec<RegistryFriendlyByteBuf, ZoomAim> CODEC = StreamCodec.of((buf, p) -> {
            buf.writeBoolean(p.active);
            buf.writeVarInt(p.sequence);
            if (p.active) {
                buf.writeDouble(p.eyeX); buf.writeDouble(p.eyeY); buf.writeDouble(p.eyeZ);
                buf.writeDouble(p.lookX); buf.writeDouble(p.lookY); buf.writeDouble(p.lookZ);
                buf.writeFloat(p.fovFactor);
                buf.writeVarInt(p.requestedRadius);
                buf.writeFloat(p.curvature);
                buf.writeDouble(p.nearReach);
            }
        }, buf -> {
            boolean active = buf.readBoolean();
            int seq = buf.readVarInt();
            if (!active) return clear(seq);
            return new ZoomAim(true,
                    buf.readDouble(), buf.readDouble(), buf.readDouble(),
                    buf.readDouble(), buf.readDouble(), buf.readDouble(),
                    buf.readFloat(), buf.readVarInt(), buf.readFloat(), buf.readDouble(), seq);
        });

        public static ZoomAim clear(int sequence) {
            return new ZoomAim(false, 0, 0, 0, 0, 0, 1, 1.0f, 0, 0.0f, 0, sequence);
        }

        @Override public Type<ZoomAim> type() { return TYPE; }
    }

    /**
     * Server-authoritative zoom patch plan resolved from a validated {@link ZoomAim}: the ray hit point,
     * effective clamped radius, and spiral-ordered tile column keys ({@link io.github.pirut.chunks3.CubeKey#column}).
     */
    public record ZoomPlan(int sequence, int capsRevision, boolean hit, double hitX, double hitY, double hitZ,
                           int effectiveRadius, long[] keys) implements CustomPacketPayload {
        public static final int MAX_KEYS = 256;
        private static final long[] EMPTY = new long[0];
        public static final Type<ZoomPlan> TYPE = new Type<>(id("zoom_plan"));
        public static final StreamCodec<RegistryFriendlyByteBuf, ZoomPlan> CODEC = StreamCodec.of((buf, p) -> {
            buf.writeVarInt(p.sequence);
            buf.writeVarInt(p.capsRevision);
            buf.writeBoolean(p.hit);
            if (p.hit) {
                buf.writeDouble(p.hitX); buf.writeDouble(p.hitY); buf.writeDouble(p.hitZ);
                buf.writeVarInt(p.effectiveRadius);
                buf.writeLongArray(p.keys);
            }
        }, buf -> {
            int seq = buf.readVarInt(), capsRev = buf.readVarInt();
            boolean hit = buf.readBoolean();
            if (!hit) return empty(seq, capsRev);
            return new ZoomPlan(seq, capsRev, true,
                    buf.readDouble(), buf.readDouble(), buf.readDouble(),
                    Math.clamp(buf.readVarInt(), 0, 128),
                    buf.readLongArray(null, MAX_KEYS));
        });

        public static ZoomPlan empty(int sequence, int capsRevision) {
            return new ZoomPlan(sequence, capsRevision, false, 0, 0, 0, 0, EMPTY);
        }

        /** Rough size on the wire, for pacing. */
        public int size() { return hit ? 40 + keys.length * 8 : 16; }

        @Override public Type<ZoomPlan> type() { return TYPE; }
    }

    /**
     * One server-selected zoom patch tile: anti-xray-filtered served and lateral halo sections for
     * {@code [minY, maxY]} (never carrying block-entity NBT), reduced outside-range halo sections at
     * {@code maxY + 1} ({@code topHalo}) and {@code minY - 1} ({@code bottomHalo}) carrying opacity and
     * block light only, authoritative 3x3 column sky tops, and a monotonic tile revision.
     */
    public record ZoomTile(int cx, int cz, int minY, int maxY, long revision, byte status,
                           List<byte[]> sections, List<byte[]> topHalo, List<byte[]> bottomHalo,
                           int[][] tops, int hidden) implements CustomPacketPayload {
        public static final byte STATUS_READY = 0;
        public static final byte STATUS_TALL = 1;
        public static final byte STATUS_INVALIDATED = 2;
        public static final byte STATUS_FAILED = 3;
        public static final int MAX_HEIGHT = 32;
        private static final int MAX_SECTION_BYTES = 256 * 1024;
        private static final int MAX_REDUCED_HALO_BYTES = 8192;
        private static final List<byte[]> NO_BYTES = List.of();
        private static final int[][] NO_TOPS = new int[0][];

        public static final Type<ZoomTile> TYPE = new Type<>(id("zoom_tile"));
        public static final StreamCodec<RegistryFriendlyByteBuf, ZoomTile> CODEC = StreamCodec.of((buf, p) -> {
            buf.writeVarInt(p.cx);
            buf.writeVarInt(p.cz);
            buf.writeVarInt(p.minY);
            buf.writeVarInt(p.maxY);
            buf.writeVarLong(p.revision);
            buf.writeByte(p.status);
            if (p.status == STATUS_READY) {
                buf.writeVarInt(p.sections.size());
                for (byte[] section : p.sections) buf.writeByteArray(section);
                buf.writeVarInt(p.topHalo.size());
                for (byte[] halo : p.topHalo) buf.writeByteArray(halo);
                buf.writeVarInt(p.bottomHalo.size());
                for (byte[] halo : p.bottomHalo) buf.writeByteArray(halo);
                for (int c = 0; c < 9; c++) writeTops(buf, p.tops[c]);
                buf.writeVarInt(p.hidden);
            }
        }, buf -> {
            int cx = buf.readVarInt(), cz = buf.readVarInt();
            int minY = buf.readVarInt(), maxY = buf.readVarInt();
            long revision = buf.readVarLong();
            byte status = buf.readByte();
            if (status != STATUS_READY) return new ZoomTile(cx, cz, minY, maxY, revision, status, NO_BYTES, NO_BYTES, NO_BYTES, NO_TOPS, 0);
            int height = maxY - minY + 1;
            if (height < 1 || height > MAX_HEIGHT) throw new IllegalArgumentException("ZoomTile height out of bounds: " + height);
            int sectionCount = buf.readVarInt();
            if (sectionCount != height * 9) throw new IllegalArgumentException("ZoomTile section count mismatch: " + sectionCount + " != " + (height * 9));
            List<byte[]> sections = new ArrayList<>(sectionCount);
            for (int i = 0; i < sectionCount; i++) sections.add(buf.readByteArray(MAX_SECTION_BYTES));
            int topCount = buf.readVarInt();
            if (topCount != 0 && topCount != 9) throw new IllegalArgumentException("ZoomTile topHalo count: " + topCount);
            List<byte[]> topHalo = new ArrayList<>(topCount);
            for (int i = 0; i < topCount; i++) topHalo.add(buf.readByteArray(MAX_REDUCED_HALO_BYTES));
            int bottomCount = buf.readVarInt();
            if (bottomCount != 0 && bottomCount != 9) throw new IllegalArgumentException("ZoomTile bottomHalo count: " + bottomCount);
            List<byte[]> bottomHalo = new ArrayList<>(bottomCount);
            for (int i = 0; i < bottomCount; i++) bottomHalo.add(buf.readByteArray(MAX_REDUCED_HALO_BYTES));
            int[][] tops = new int[9][];
            for (int c = 0; c < 9; c++) tops[c] = readTops(buf);
            int hidden = buf.readVarInt();
            return new ZoomTile(cx, cz, minY, maxY, revision, status, sections, topHalo, bottomHalo, tops, hidden);
        });

        public static ZoomTile statusOnly(int cx, int cz, int minY, int maxY, long revision, byte status) {
            return new ZoomTile(cx, cz, minY, maxY, revision, status, NO_BYTES, NO_BYTES, NO_BYTES, NO_TOPS, 0);
        }

        private static void writeTops(RegistryFriendlyByteBuf buf, int[] column) {
            int prev = column[0];
            buf.writeVarInt(zigzagEncode(prev));
            for (int i = 1; i < 256; i++) {
                int v = column[i];
                buf.writeVarInt(zigzagEncode(v - prev));
                prev = v;
            }
        }

        private static int[] readTops(RegistryFriendlyByteBuf buf) {
            int[] column = new int[256];
            int prev = zigzagDecode(buf.readVarInt());
            column[0] = prev;
            for (int i = 1; i < 256; i++) {
                prev += zigzagDecode(buf.readVarInt());
                column[i] = prev;
            }
            return column;
        }

        private static int zigzagEncode(int v) { return (v << 1) ^ (v >> 31); }
        private static int zigzagDecode(int v) { return (v >>> 1) ^ -(v & 1); }

        /** Rough size on the wire, for server pacing and byte caps. */
        public int size() {
            int bytes = 32;
            if (status != STATUS_READY) return bytes;
            for (byte[] s : sections) bytes += 4 + s.length;
            for (byte[] h : topHalo) bytes += 2 + h.length;
            for (byte[] h : bottomHalo) bytes += 2 + h.length;
            bytes += 9 * 320; // delta-varint 3x3 column tops estimate
            return bytes;
        }

        @Override public Type<ZoomTile> type() { return TYPE; }
    }

    /** Version of this group of payloads; NeoForge refuses a connection whose two sides differ. */
    public static final String VERSION = "cubic-3";

    public static void register(Payloads registrar) {
        registrar.toClient(CubeData.TYPE, CubeData.CODEC, p -> { if (Loader.INSTANCE.isClient()) CubicClientReceiver.cube(p); });
        registrar.toClient(CubeUnload.TYPE, CubeUnload.CODEC, p -> { if (Loader.INSTANCE.isClient()) CubicClientReceiver.unload(p); });
        registrar.toClient(BlockChanges.TYPE, BlockChanges.CODEC, p -> { if (Loader.INSTANCE.isClient()) CubicClientReceiver.changes(p); });
        registrar.toClient(ColumnTops.TYPE, ColumnTops.CODEC, p -> { if (Loader.INSTANCE.isClient()) CubicClientReceiver.tops(p); });
        registrar.toClient(FarColumnData.TYPE, FarColumnData.CODEC, p -> { if (Loader.INSTANCE.isClient()) CubicClientReceiver.far(p); });
        registrar.toClient(FarScale.TYPE, FarScale.CODEC, p -> { if (Loader.INSTANCE.isClient()) CubicClientReceiver.scale(p); });
        registrar.toServer(FarRequest.TYPE, FarRequest.CODEC, (p, player) -> {
            if (CubicLevel.of(player.serverLevel()) instanceof ServerCubeWorld world) world.far().request(player, p.keys());
        });
        registrar.toServer(FarPreviewRequest.TYPE, FarPreviewRequest.CODEC, (p, player) -> {
            if (CubicLevel.of(player.serverLevel()) instanceof ServerCubeWorld world) world.far().requestPreviews(player, p.keys());
        });
        // Optional zoom patch channels: clients or servers without them connect normally and stay LOD.
        registrar.optionalToClient(ZoomCaps.TYPE, ZoomCaps.CODEC, p -> { if (Loader.INSTANCE.isClient()) CubicClientReceiver.zoomCaps(p); });
        registrar.optionalToClient(ZoomPlan.TYPE, ZoomPlan.CODEC, p -> { if (Loader.INSTANCE.isClient()) CubicClientReceiver.zoomPlan(p); });
        registrar.optionalToClient(ZoomTile.TYPE, ZoomTile.CODEC, p -> { if (Loader.INSTANCE.isClient()) CubicClientReceiver.zoomTile(p); });
        registrar.optionalToServer(ZoomAim.TYPE, ZoomAim.CODEC, (p, player) -> {
            if (CubicLevel.of(player.serverLevel()) instanceof ServerCubeWorld world) world.zoom().handleAim(player, p);
        });
    }
}

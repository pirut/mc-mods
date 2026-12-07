package io.github.pirut.chunks3.net;

import io.github.pirut.chunks3.util.Java17;

import io.github.pirut.chunks3.Cubic;
import io.github.pirut.chunks3.CubicLevel;
import io.github.pirut.chunks3.ServerCubeWorld;
import io.github.pirut.chunks3.far.Far;
import io.github.pirut.chunks3.platform.Loader;
import io.github.pirut.chunks3.platform.Payloads;
import net.minecraft.network.FriendlyByteBuf;
import java.util.ArrayList;
import java.util.List;
import javax.annotation.Nullable;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtIo;
import java.io.DataOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.io.UncheckedIOException;
import io.github.pirut.chunks3.platform.Payloads.Payload;
import io.github.pirut.chunks3.platform.Payloads.Type;
import io.github.pirut.chunks3.platform.Payloads.Codec;
import net.minecraft.resources.ResourceLocation;
import io.netty.buffer.Unpooled;
import io.netty.handler.codec.DecoderException;
import io.netty.handler.codec.EncoderException;
import java.util.function.BiConsumer;
import java.util.function.Function;

/**
 * Cube traffic. Positions travel as separate ints, never BlockPos.asLong, whose 12-bit Y would
 * wrap above Y 2047.
 */
public final class CubePayloads {
    private CubePayloads() {}

    private static ResourceLocation id(String path) { return new ResourceLocation(Cubic.MOD_ID, path); }

    /** 1.20.1 custom payload data limits (the channel id is outside this data). */
    public static final int CLIENTBOUND_LIMIT = 1 << 20;
    public static final int SERVERBOUND_LIMIT = 32767;

    /** Encode into a bounded scratch buffer so an oversized payload never reaches the transport. */
    private static <T> Codec<T> bounded(int limit, BiConsumer<FriendlyByteBuf, T> write, Function<FriendlyByteBuf, T> read) {
        return new Codec<>((destination, value) -> {
            // Forge prefixes its channel discriminator; Fabric starts at zero. Count either prefix.
            int available = limit - destination.writerIndex();
            if (available < 0) throw new EncoderException("Cubic payload exceeds " + limit + " bytes");
            FriendlyByteBuf scratch = new FriendlyByteBuf(Unpooled.buffer(Math.min(256, available), available));
            try {
                write.accept(scratch, value);
                destination.writeBytes(scratch);
            } catch (IndexOutOfBoundsException oversized) {
                throw new EncoderException("Cubic payload exceeds " + limit + " bytes", oversized);
            } finally {
                scratch.release();
            }
        }, source -> {
            if (source.readableBytes() > limit) throw new DecoderException("Cubic payload exceeds " + limit + " bytes");
            return read.apply(source);
        });
    }

    private static void writeKeys(FriendlyByteBuf buf, long[] keys, int max) {
        if (keys.length > max) throw new EncoderException("Too many far keys: " + keys.length);
        buf.writeLongArray(keys);
    }

    /** One full cube: vanilla section bytes plus block entity update tags. */
    public record CubeData(int x, int y, int z, byte[] section, List<CompoundTag> blockEntities) implements Payload {
        public static final Type<CubeData> TYPE = new Type<>(id("cube_data"));
        public static final Codec<CubeData> CODEC = bounded(CLIENTBOUND_LIMIT, (buf, p) -> {
            if (p.blockEntities.size() > 4096) throw new EncoderException("Too many cube block entities");
            buf.writeVarInt(p.x); buf.writeVarInt(p.y); buf.writeVarInt(p.z);
            buf.writeByteArray(p.section);
            buf.writeVarInt(p.blockEntities.size());
            for (CompoundTag tag : p.blockEntities) buf.writeNbt(tag);
        }, buf -> {
            int x = buf.readVarInt(), y = buf.readVarInt(), z = buf.readVarInt();
            byte[] section = buf.readByteArray(1 << 20);
            int count = buf.readVarInt();
            if (count < 0 || count > 4096) throw new DecoderException("Invalid cube block entity count: " + count);
            List<CompoundTag> tags = new ArrayList<>(count);
            for (int i = 0; i < count; i++) {
                CompoundTag tag = buf.readNbt();
                if (tag == null) throw new DecoderException("Missing cube block entity tag");
                tags.add(tag);
            }
            return new CubeData(x, y, z, section, tags);
        });
        /** Rough size on the wire, for pacing. */
        public int size() { return 16 + section.length + 256 * blockEntities.size(); }
        @Override public Type<CubeData> type() { return TYPE; }
    }

    public record CubeUnload(long[] keys) implements Payload {
        public static final Type<CubeUnload> TYPE = new Type<>(id("cube_unload"));
        public static final Codec<CubeUnload> CODEC = new Codec<>(
                (buf, p) -> buf.writeLongArray(p.keys), buf -> new CubeUnload(buf.readLongArray()));
        @Override public Type<CubeUnload> type() { return TYPE; }
    }

    public record Change(int x, int y, int z, int state, @Nullable CompoundTag blockEntity) {}

    /**
     * Block changes inside cubes the receiver already holds. A tick can change far more blocks than
     * one packet carries (a WorldEdit fill, an explosion chain), so senders split them with
     * {@link #batches}.
     */
    public record BlockChanges(List<Change> changes) implements Payload {
        /** Bytes one batch may take, well under {@link #CLIENTBOUND_LIMIT} for the loader's prefix and estimate slack. */
        public static final int MAX_BATCH_BYTES = 900_000;
        /** Changes one batch may hold, so the client applies a big edit over several packets. */
        public static final int MAX_BATCH_CHANGES = 16_384;
        /** Four varints, at most five bytes each, and the block entity flag. */
        private static final int CHANGE_BYTES = 4 * 5 + 1;

        public static final Type<BlockChanges> TYPE = new Type<>(id("cube_changes"));
        public static final Codec<BlockChanges> CODEC = bounded(CLIENTBOUND_LIMIT, (buf, p) -> {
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

        /**
         * Splits changes into payloads that each stay under {@link #MAX_BATCH_BYTES} and
         * {@link #MAX_BATCH_CHANGES}, in order. A change whose block entity tag alone is too big to
         * send goes without its tag, so the client still gets the block.
         */
        public static List<BlockChanges> batches(List<Change> changes) {
            List<BlockChanges> batches = new ArrayList<>();
            List<Change> batch = new ArrayList<>();
            long bytes = 5;
            for (Change change : changes) {
                int size = size(change);
                if (5 + size > MAX_BATCH_BYTES) {
                    Cubic.LOGGER.warn("Earth Platform: block entity at {} {} {} has a {} byte update tag, too big to send; sending the block without it",
                            change.x, change.y, change.z, size);
                    change = new Change(change.x, change.y, change.z, change.state, null);
                    size = CHANGE_BYTES;
                }
                if (!batch.isEmpty() && (bytes + size > MAX_BATCH_BYTES || batch.size() >= MAX_BATCH_CHANGES)) {
                    batches.add(new BlockChanges(List.copyOf(batch)));
                    batch.clear();
                    bytes = 5;
                }
                batch.add(change);
                bytes += size;
            }
            if (!batch.isEmpty()) batches.add(new BlockChanges(List.copyOf(batch)));
            return batches;
        }

        /** Most bytes one change takes on the wire: its varints and flag, plus its tag exactly as writeNbt writes it. */
        static int size(Change change) {
            if (change.blockEntity == null) return CHANGE_BYTES;
            DataOutputStream out = new DataOutputStream(OutputStream.nullOutputStream());
            try {
                NbtIo.write(change.blockEntity, out);
            } catch (IOException impossible) {
                throw new UncheckedIOException(impossible);
            }
            return CHANGE_BYTES + out.size();
        }
    }

    /** Sky tops for one 16x16 cube column. */
    public record ColumnTops(int cubeX, int cubeZ, int[] tops) implements Payload {
        public static final Type<ColumnTops> TYPE = new Type<>(id("cube_column_tops"));
        public static final Codec<ColumnTops> CODEC = new Codec<>((buf, p) -> {
            buf.writeVarInt(p.cubeX); buf.writeVarInt(p.cubeZ); buf.writeVarIntArray(p.tops);
        }, buf -> new ColumnTops(buf.readVarInt(), buf.readVarInt(), buf.readVarIntArray(256)));
        @Override public Type<ColumnTops> type() { return TYPE; }
    }

    /** Far-terrain columns the client is missing, by {@link Far} key. */
    public record FarRequest(long[] keys) implements Payload {
        public static final int MAX_KEYS = 512;
        public static final Type<FarRequest> TYPE = new Type<>(id("far_request"));
        public static final Codec<FarRequest> CODEC = new Codec<>(
                (buf, p) -> writeKeys(buf, p.keys, MAX_KEYS), buf -> new FarRequest(buf.readLongArray(null, MAX_KEYS)));
        @Override public Type<FarRequest> type() { return TYPE; }
    }

    /**
     * Columns of the coarsest far levels the client holds nothing for, by {@link Far} key, to be
     * sent quick stand-ins for at once: a server whose generator makes them says so with its
     * {@link EarthScale}. The real columns are asked for with {@link FarRequest} as ever.
     */
    public record FarPreviewRequest(long[] keys) implements Payload {
        public static final int MAX_KEYS = 4000;
        public static final Type<FarPreviewRequest> TYPE = new Type<>(id("far_preview_request"));
        public static final Codec<FarPreviewRequest> CODEC = new Codec<>(
                (buf, p) -> writeKeys(buf, p.keys, MAX_KEYS), buf -> new FarPreviewRequest(buf.readLongArray(null, MAX_KEYS)));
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
    public record FarColumnData(long key, int bottom, List<byte[]> sections, short[] drops, byte[] packet, boolean preview) implements Payload {
        private static final byte[] NONE = new byte[0];
        /** In place of the section count, which never passes {@link Far#MAX_SECTIONS}: runs follow, not sections. */
        private static final int RUNS = 0x7FFF;
        public FarColumnData(long key, int bottom, List<byte[]> sections, short[] drops) { this(key, bottom, sections, drops, NONE, false); }
        public FarColumnData(long key, int bottom, List<byte[]> sections, short[] drops, byte[] packet) { this(key, bottom, sections, drops, packet, false); }
        public FarColumnData(long key, int bottom, List<byte[]> sections, short[] drops, boolean preview) { this(key, bottom, sections, drops, NONE, preview); }
        public boolean compact() { return packet.length > 0; }
        public static final Type<FarColumnData> TYPE = new Type<>(id("far_column"));
        public static final Codec<FarColumnData> CODEC = bounded(CLIENTBOUND_LIMIT, (buf, p) -> {
            if (p.drops.length != 256 || p.sections.size() > Far.MAX_SECTIONS) throw new EncoderException("Invalid far column shape");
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
            int bottom = buf.readInt(), sent = buf.readVarInt();
            if (sent != RUNS && (sent < 0 || sent > Far.MAX_SECTIONS)) throw new DecoderException("Invalid far section count: " + sent);
            int count = sent == RUNS ? 0 : sent;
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
    public record FarScale(double metresPerBlock, boolean previews, boolean blocks) implements Payload {
        public static final Type<FarScale> TYPE = new Type<>(id("far_scale"));
        public static final Codec<FarScale> CODEC = new Codec<>(
                (buf, p) -> { buf.writeDouble(p.metresPerBlock); buf.writeBoolean(p.previews); buf.writeBoolean(p.blocks); },
                buf -> new FarScale(buf.readDouble(), buf.readBoolean(), buf.readBoolean()));
        @Override public Type<FarScale> type() { return TYPE; }
    }


    // Optional zoom patch payloads (registered on optional channels; FarScale and VERSION stay byte-identical) -----

    private static int varIntSize(int v) {
        int n = 1;
        while ((v & ~0x7F) != 0) { v >>>= 7; n++; }
        return n;
    }

    private static int varLongSize(long v) {
        int n = 1;
        while ((v & ~0x7FL) != 0L) { v >>>= 7; n++; }
        return n;
    }

    /**
     * Server zoom capabilities, sent on join, dimension change, or config change only when the client
     * advertises the optional zoom channel. Clients must not send {@link ZoomAim} until enabled here.
     */
    public record ZoomCaps(boolean enabled, boolean offThreadSupported, int maxPatchRadius, int maxTileHeight, int revision) implements Payload {
        public static final Type<ZoomCaps> TYPE = new Type<>(id("zoom_caps"));
        public static final Codec<ZoomCaps> CODEC = new Codec<>((buf, p) -> {
            buf.writeBoolean(p.enabled);
            buf.writeBoolean(p.offThreadSupported);
            buf.writeVarInt(p.maxPatchRadius);
            buf.writeVarInt(p.maxTileHeight);
            buf.writeVarInt(p.revision);
        }, buf -> new ZoomCaps(
                buf.readBoolean(),
                buf.readBoolean(),
                Java17.clamp(buf.readVarInt(), 0, 128),
                Java17.clamp(buf.readVarInt(), 1, 32),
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
                          double nearReach, int sequence) implements Payload {
        public static final Type<ZoomAim> TYPE = new Type<>(id("zoom_aim"));
        public static final Codec<ZoomAim> CODEC = new Codec<>((buf, p) -> {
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
     * Rate-limited client retry/nack for columns within the server's active {@link ZoomPlan} that were
     * dropped due to decode/memory/mesh/upload failure. The server strictly intersects with its active plan
     * so clients can never request arbitrary coordinates.
     */
    public record ZoomRetry(int planSequence, long[] columns) implements Payload {
        public static final int MAX_COLUMNS = 16;
        public static final Type<ZoomRetry> TYPE = new Type<>(id("zoom_retry"));
        public static final Codec<ZoomRetry> CODEC = new Codec<>((buf, p) -> {
            buf.writeVarInt(p.planSequence);
            int n = Math.min(p.columns.length, MAX_COLUMNS);
            buf.writeVarInt(n);
            for (int i = 0; i < n; i++) buf.writeLong(p.columns[i]);
        }, buf -> {
            int seq = buf.readVarInt();
            int n = buf.readVarInt();
            if (n < 0 || n > MAX_COLUMNS) throw new IllegalArgumentException("ZoomRetry column count out of bounds: " + n);
            long[] cols = new long[n];
            for (int i = 0; i < n; i++) cols[i] = buf.readLong();
            return new ZoomRetry(seq, cols);
        });
        @Override public Type<ZoomRetry> type() { return TYPE; }
    }

    /**
     * Server-selected spiral of tile columns for the player's latest validated {@link ZoomAim}.
     * Tells the client which tiles are wanted (and where the server ray hit) without letting the client choose coordinates.
     */
    public record ZoomPlan(int sequence, int capsRevision, boolean active,
                           double hitX, double hitY, double hitZ, int effectiveRadius,
                           long[] columns) implements Payload {
        public static final int MAX_COLUMNS = 256;
        public static final int PACKET_OVERHEAD = 24;
        public static final Type<ZoomPlan> TYPE = new Type<>(id("zoom_plan"));
        public static final Codec<ZoomPlan> CODEC = new Codec<>((buf, p) -> {
            buf.writeVarInt(p.sequence);
            buf.writeVarInt(p.capsRevision);
            buf.writeBoolean(p.active);
            if (p.active) {
                buf.writeDouble(p.hitX); buf.writeDouble(p.hitY); buf.writeDouble(p.hitZ);
                buf.writeVarInt(p.effectiveRadius);
                int n = Math.min(p.columns.length, MAX_COLUMNS);
                buf.writeVarInt(n);
                for (int i = 0; i < n; i++) buf.writeLong(p.columns[i]);
            }
        }, buf -> {
            int seq = buf.readVarInt(), capsRev = buf.readVarInt();
            boolean active = buf.readBoolean();
            if (!active) return empty(seq, capsRev);
            double hx = buf.readDouble(), hy = buf.readDouble(), hz = buf.readDouble();
            int radius = Java17.clamp(buf.readVarInt(), 0, 128);
            int n = buf.readVarInt();
            if (n < 0 || n > MAX_COLUMNS) throw new IllegalArgumentException("ZoomPlan column count out of bounds: " + n);
            long[] cols = new long[n];
            for (int i = 0; i < n; i++) cols[i] = buf.readLong();
            if (!Double.isFinite(hx) || !Double.isFinite(hy) || !Double.isFinite(hz)) {
                throw new IllegalArgumentException("ZoomPlan hit coordinates must be finite");
            }
            return new ZoomPlan(seq, capsRev, true, hx, hy, hz, radius, cols);
        });

        public static ZoomPlan empty(int sequence, int capsRevision) {
            return new ZoomPlan(sequence, capsRevision, false, 0, 0, 0, 0, new long[0]);
        }

        /** Exact encoded wire bytes including packet framing overhead, for strict pacing. */
        public int wireSize() {
            int bytes = PACKET_OVERHEAD + varIntSize(sequence) + varIntSize(capsRevision) + 1;
            if (!active) return bytes;
            int n = Math.min(columns.length, MAX_COLUMNS);
            return bytes + 24 + varIntSize(effectiveRadius) + varIntSize(n) + n * 8;
        }

        @Override public Type<ZoomPlan> type() { return TYPE; }
    }

    /**
     * Server-selected framed zoom tile payload. Large ready tiles are split into bounded frames
     * ({@code partIndex} of {@code partCount}) so no single packet ever overshoots the per-player or
     * world per-tick wire cap. Status-only notifications ({@link #STATUS_TALL}, {@link #STATUS_INVALIDATED})
     * carry {@code partCount == 0} and empty {@code data}. Never carries block-entity NBT.
     */
    public record ZoomTile(int cx, int cz, long revision, byte status,
                           int partIndex, int partCount, byte[] data) implements Payload {
        public static final byte STATUS_READY = 0;
        public static final byte STATUS_TALL = 1;
        public static final byte STATUS_INVALIDATED = 2;
        public static final byte STATUS_FAILED = 3;
        public static final int MAX_HEIGHT = 32;
        public static final int MAX_COORD = 2_000_000;
        /** Absolute cube-Y bound well within CubeKey's 20-bit signed Y and block-Y shift (Integer.MAX_VALUE >> 4). */
        public static final int MAX_CUBE_Y = 500_000;
        /** Matches MAX_TILE_WIRE_BYTES (2 MiB) at the minimum 2 KiB frame cap (~1976 payload bytes/frame => <= 1062 parts). */
        public static final int MAX_PARTS = 1100;
        public static final int MAX_PART_BYTES = 48 * 1024;
        public static final int MAX_TILE_WIRE_BYTES = 2 * 1024 * 1024;
        public static final int FRAME_OVERHEAD = 36;
        private static final byte[] EMPTY = new byte[0];

        public static final Type<ZoomTile> TYPE = new Type<>(id("zoom_tile"));
        public static final Codec<ZoomTile> CODEC = new Codec<>((buf, p) -> {
            buf.writeVarInt(p.cx);
            buf.writeVarInt(p.cz);
            buf.writeVarLong(p.revision);
            buf.writeByte(p.status);
            if (p.status == STATUS_READY) {
                buf.writeVarInt(p.partIndex);
                buf.writeVarInt(p.partCount);
                buf.writeByteArray(p.data);
            }
        }, buf -> {
            int cx = buf.readVarInt(), cz = buf.readVarInt();
            if (cx < -MAX_COORD || cx > MAX_COORD || cz < -MAX_COORD || cz > MAX_COORD) {
                throw new IllegalArgumentException("ZoomTile coords out of bounds: " + cx + "," + cz);
            }
            long revision = buf.readVarLong();
            byte status = buf.readByte();
            if (status < STATUS_READY || status > STATUS_FAILED) {
                throw new IllegalArgumentException("ZoomTile status out of bounds: " + status);
            }
            if (status != STATUS_READY) {
                return new ZoomTile(cx, cz, revision, status, 0, 0, EMPTY);
            }
            int partIndex = buf.readVarInt();
            int partCount = buf.readVarInt();
            if (partCount < 1 || partCount > MAX_PARTS || partIndex < 0 || partIndex >= partCount) {
                throw new IllegalArgumentException("ZoomTile framing out of bounds: " + partIndex + "/" + partCount);
            }
            byte[] data = buf.readByteArray(MAX_PART_BYTES);
            return new ZoomTile(cx, cz, revision, status, partIndex, partCount, data);
        });

        public static ZoomTile statusOnly(int cx, int cz, long revision, byte status) {
            return new ZoomTile(cx, cz, revision, status, 0, 0, EMPTY);
        }

        /** Exact encoded wire bytes including packet framing overhead, for strict pacing. */
        public int wireSize() {
            int bytes = FRAME_OVERHEAD + varIntSize(cx) + varIntSize(cz) + varLongSize(revision) + 1;
            if (status != STATUS_READY) return bytes;
            return bytes + varIntSize(partIndex) + varIntSize(partCount) + varIntSize(data.length) + data.length;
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
        registrar.optionalToServer(ZoomRetry.TYPE, ZoomRetry.CODEC, (p, player) -> {
            if (CubicLevel.of(player.serverLevel()) instanceof ServerCubeWorld world) world.zoom().handleRetry(player, p);
        });
    }
}

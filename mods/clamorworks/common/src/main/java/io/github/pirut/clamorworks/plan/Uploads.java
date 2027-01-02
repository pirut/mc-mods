package io.github.pirut.clamorworks.plan;

import io.github.pirut.clamorworks.core.plan.PlanShape;
import io.github.pirut.clamorworks.core.plan.PlanText;
import io.github.pirut.clamorworks.machine.Txt;
import java.io.ByteArrayOutputStream;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.WeakHashMap;
import java.util.concurrent.CompletableFuture;
import net.minecraft.Util;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.ItemStack;
import org.jetbrains.annotations.Nullable;

/**
 * Plans that come from a player's own library, and not from an item: brought into the world's {@link PlanStore}, so that the map can build
 * them, and written onto blank ones. (Belongs to the logic package, which has the library; it is here for the store.)
 */
public final class Uploads {
    /** Bytes in one message: the game takes no more than 32 KB at once from a client. */
    private static final int PART = 24_000, MOST_PARTS = 32;
    /** Milliseconds between two plans from one player, and what a client keeps between them to be on the safe side. */
    private static final long REST = 2_000;
    public static final long CLIENT_REST = 2_600;

    /** What became of one. {@code id} is its number in the store, 0 if it was not taken, and then {@code why} says so. */
    public interface Then {
        void got(long id, @Nullable Component why);
    }

    private static final class Upload {
        int next;
        final ByteArrayOutputStream bytes = new ByteArrayOutputStream();
    }

    private static final Map<ServerPlayer, Upload> RUNNING = new WeakHashMap<>();
    private static final Map<ServerPlayer, Long> READY = new WeakHashMap<>();

    public static boolean known(MinecraftServer server, long id) {
        return PlanStore.get(server).packed(id) != null;
    }

    /** A name as somebody typed it, cut to length and without anything odd. */
    public static String name(String typed) {
        return PlanRef.name(typed);
    }

    /** Null if nobody has used it for so long that it was forgotten. */
    @Nullable
    public static PlanShape shape(MinecraftServer server, long id) {
        return PlanStore.get(server).shape(id);
    }

    /** Keeps a plan that was made here; 0 if it is too big. */
    public static long keep(MinecraftServer server, PlanShape shape, UUID by) {
        return PlanStore.get(server).put(shape, by);
    }

    /** One part of a plan: {part, parts, bytes}. They come in order; {@code then} hears of it after the last, on the server thread. */
    public static void take(ServerPlayer p, CompoundTag tag, Then then) {
        int part = tag.getInt("part"), parts = tag.getInt("parts");
        byte[] bytes = tag.getByteArray("bytes");
        if (part == 0) RUNNING.put(p, new Upload());
        Upload up = RUNNING.get(p);
        if (up == null || part != up.next || parts < 1 || parts > MOST_PARTS || bytes.length > PART) {
            RUNNING.remove(p);
            return;
        }
        up.bytes.writeBytes(bytes);
        if (++up.next < parts) return;
        RUNNING.remove(p);
        long now = Util.getMillis();
        if (now < READY.getOrDefault(p, 0L)) {
            then.got(0, Txt.of("plan.import_wait", "One at a time. Try again in a few seconds"));
            return;
        }
        READY.put(p, now + REST);
        // Beside the game: a big plan from somewhere takes a while to unpack
        byte[] all = up.bytes.toByteArray();
        CompletableFuture.supplyAsync(() -> read(all), Util.backgroundExecutor()).whenCompleteAsync((packed, e) -> {
            if (p.hasDisconnected()) return;
            if (packed == null) then.got(0, Txt.of("plan.bad_text", "That is no plan"));
            else then.got(PlanStore.get(p.server).put(packed, p.getUUID()), null);
        }, p.server);
    }

    @Nullable
    private static PlanStore.Packed read(byte[] bytes) {
        try {
            List<PlanText.Named> in = PlanText.unpack(bytes);
            return in.isEmpty() ? null : PlanStore.pack(in.get(0).shape());
        } catch (PlanText.Bad e) {
            return null;
        }
    }

    /** Writes a plan from the store onto a blank one in the player's pockets. Answers with a line for them. */
    public static Component blank(ServerPlayer p, long id, String name, String icon) {
        PlanShape shape = shape(p.server, id);
        if (shape == null) return Txt.of("plan.lost", "This plan has faded: nobody used it for too long");
        Inventory in = p.getInventory();
        for (int k = 0; k < in.getContainerSize(); k++) {
            ItemStack s = in.getItem(k);
            if (!s.is(PlanContent.PLAN.get()) || PlanRef.of(s) != null) continue;
            ItemStack one = s.split(1);
            PlanRef.ground(one, false);
            PlanRef.write(one, PlanRef.of(id, name, icon, shape));
            in.placeItemBackInInventory(one);
            return Txt.of("plan.page_out", "Copied onto a blank plan");
        }
        return Txt.of("plan.no_blank", "You need a blank plan for that");
    }

    // ------------------------------------------------------------------ on the client

    /** The number a plan most likely has in every store, and its bytes in parts for {@link #take}; null if it is too big to send. On any thread. */
    @Nullable
    public static Parcel parcel(PlanShape shape) {
        PlanStore.Packed p = PlanStore.pack(shape);
        if (p == null || p.bytes().length > PART * MOST_PARTS) return null;
        List<byte[]> parts = new ArrayList<>();
        for (int at = 0; at < p.bytes().length; at += PART) parts.add(Arrays.copyOfRange(p.bytes(), at, Math.min(p.bytes().length, at + PART)));
        return new Parcel(p.id(), parts);
    }

    public record Parcel(long id, List<byte[]> parts) {}

    private Uploads() {}
}

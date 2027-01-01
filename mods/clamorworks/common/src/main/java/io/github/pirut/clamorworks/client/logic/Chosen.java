package io.github.pirut.clamorworks.client.logic;

import io.github.pirut.clamorworks.client.drone.PlanClient;
import io.github.pirut.clamorworks.core.plan.PlanShape;
import io.github.pirut.clamorworks.core.plan.PlanText;
import io.github.pirut.clamorworks.logic.MapPlans;
import io.github.pirut.clamorworks.machine.Txt;
import io.github.pirut.clamorworks.plan.PlanRef;
import io.github.pirut.clamorworks.plan.Uploads;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import net.minecraft.Util;
import net.minecraft.client.Minecraft;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import org.jetbrains.annotations.Nullable;

/**
 * A plan that was picked to be built or copied. One from an item is known to the server and its blocks come from there; one from the
 * library is the other way round: the server has to get it first, if it doesn't have it by chance. Render thread only.
 */
final class Chosen {
    final String name, icon;
    final boolean clear;
    private long id;
    @Nullable
    private PlanShape shape;
    private Uploads.Parcel parcel;
    private boolean packing, sent;
    private long next;
    @Nullable
    private Component trouble;

    /** What this server calls the plans that were asked about, by the number we have for them; those it doesn't have; and what it didn't like. */
    private static final Map<Long, Long> THERE = new HashMap<>();
    private static final Set<Long> MISSING = new HashSet<>();
    private static final Map<Long, Component> REFUSED = new HashMap<>();
    private static long nextSend;

    private Chosen(String name, String icon, boolean clear) {
        this.name = name;
        this.icon = icon;
        this.clear = clear;
    }

    static Chosen of(PlanRef r) {
        Chosen c = new Chosen(r.name(), r.icon(), r.clear());
        c.id = r.id();
        return c;
    }

    static Chosen of(PlanText.Named n) {
        Chosen c = new Chosen(n.name(), n.icon(), false);
        c.shape = n.shape();
        return c;
    }

    /** Null while it is on the way. */
    @Nullable
    PlanShape shape() {
        if (shape == null) shape = PlanClient.shape(id);
        return shape;
    }

    /** Its number on the server; 0 as long as it isn't there. */
    long id() {
        return id;
    }

    /** Why nothing will come of it, or null. */
    @Nullable
    Component trouble() {
        if (shape == null && id != 0 && PlanClient.lost(id)) return Txt.of("plan.faded", "This plan has faded");
        return trouble;
    }

    Component title() {
        return name.isEmpty() ? Txt.of("book.unnamed", "Without a name") : Component.literal(name);
    }

    /** Sees to it that the server gets the plan. Call it every tick while that is wanted. */
    void tick() {
        if (id != 0 || trouble != null || shape == null) return;
        if (parcel == null) {
            if (packing) return;
            packing = true;
            PlanShape s = shape;
            CompletableFuture.supplyAsync(() -> Uploads.parcel(s), Util.backgroundExecutor()).whenCompleteAsync((p, e) -> {
                parcel = p;
                if (p == null) trouble = Txt.of("plan.text_long", "That is too long to send");
            }, Minecraft.getInstance());
            return;
        }
        long mine = parcel.id(), now = Util.getMillis();
        id = THERE.getOrDefault(mine, 0L);
        trouble = REFUSED.remove(mine);
        if (id != 0 || trouble != null) return;
        if (MISSING.contains(mine) && !sent) {
            if (now < nextSend) return;
            nextSend = now + Uploads.CLIENT_REST;
            next = now + 15_000;
            sent = true;
            for (int i = 0; i < parcel.parts().size(); i++) {
                CompoundTag t = new CompoundTag();
                t.putLong("plan", mine);
                t.putInt("part", i);
                t.putInt("parts", parcel.parts().size());
                t.putByteArray("bytes", parcel.parts().get(i));
                MapPlans.ask("part", t);
            }
        } else if (now >= next) {
            // The first question, or an answer got lost
            next = now + 3_000;
            sent = false;
            MISSING.remove(mine);
            CompoundTag t = new CompoundTag();
            t.putLong("plan", mine);
            MapPlans.ask("have", t);
        }
    }

    /** The server's answer: see {@link MapPlans}. */
    static void have(CompoundTag t) {
        long mine = t.getLong("as"), there = t.getLong("id");
        if (there != 0) THERE.put(mine, there);
        else if (!t.contains("sent")) MISSING.add(mine);
        else REFUSED.put(mine, MapBuild.read(t, "sent"));
    }

    /** This is another world now. */
    static void forget() {
        THERE.clear();
        MISSING.clear();
        REFUSED.clear();
    }
}

package io.github.pirut.clamorworks.client.screen;

import io.github.pirut.clamorworks.client.ClientHands;
import io.github.pirut.clamorworks.client.ClientTech;
import io.github.pirut.clamorworks.core.Category;
import io.github.pirut.clamorworks.core.Recipe;
import io.github.pirut.clamorworks.core.Tech;
import io.github.pirut.clamorworks.core.TechTree;
import io.github.pirut.clamorworks.core.Ways;
import io.github.pirut.clamorworks.core.craft.Deed;
import io.github.pirut.clamorworks.core.craft.Deeds;
import io.github.pirut.clamorworks.core.craft.Handiwork;
import io.github.pirut.clamorworks.machine.Hands;
import io.github.pirut.clamorworks.machine.Txt;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import net.minecraft.Util;
import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;
import org.jetbrains.annotations.Nullable;

/** What making one thing by hand would come to, for its page: worked out again whenever what is in the pockets changes. */
final class ByHand {
    /** One, five, as many as there is stuff for. */
    static final int CHOICES = 3;
    private static final int EVERY = 200;

    private final String item;
    private final Deeds deeds;
    private final boolean any;
    private Map<String, Integer> stock;
    private int tech = -1;
    private boolean free;
    private long looked;
    private final int[] counts = new int[CHOICES];
    private final Handiwork.Plan[] plans = new Handiwork.Plan[CHOICES];

    ByHand(String item) {
        this.item = item;
        Minecraft mc = Minecraft.getInstance();
        deeds = mc.level == null ? Deeds.OURS : Hands.deeds(mc.level);
        any = !deeds.making(item).isEmpty();
        look();
    }

    /** Whether hands can make it at all. */
    boolean any() {
        return any;
    }

    /** Call while it is on the screen. */
    void look() {
        Minecraft mc = Minecraft.getInstance();
        long now = Util.getMillis();
        if (!any || mc.player == null || plans[0] != null && now - looked < EVERY) return;
        looked = now;
        Map<String, Integer> have = ClientHands.spare(mc.player);
        boolean nothing = mc.player.hasInfiniteMaterials();
        if (have.equals(stock) && tech == ClientTech.version() && free == nothing) return;
        stock = have;
        tech = ClientTech.version();
        free = nothing;
        counts[0] = 1;
        counts[1] = 5;
        counts[2] = free ? 64 : Handiwork.most(deeds, ClientTech::has, have, item);
        for (int i = 0; i < CHOICES; i++) {
            plans[i] = free ? Handiwork.free(deeds, ClientTech::has, item, counts[i]) : Handiwork.plan(deeds, ClientTech::has, have, item, counts[i]);
        }
    }

    int count(int choice) {
        return counts[choice];
    }

    Handiwork.Plan plan(int choice) {
        return plans[choice];
    }

    /** The research without which it can't be made; null if none is missing. */
    @Nullable
    Tech needs() {
        Tech first = null;
        for (Deed d : deeds.making(item)) {
            if (ClientTech.has(d.tech())) return null;
            if (first == null) first = TechTree.byId(d.tech());
        }
        return first;
    }

    void make(int choice) {
        Hands.make(item, counts[choice]);
    }

    /** Why hands can't make something that machines can; null if there is nothing to say. */
    @Nullable
    static Component why(String id) {
        List<Recipe> ours = new ArrayList<>();
        for (Ways.Way w : Ways.making(id)) if (w.recipe() != null) ours.add(w.recipe());
        if (ours.isEmpty()) return null;
        for (Recipe r : ours) if (r.category() == Category.SMELT) return Txt.of("hands.heat", "Not by hand: it takes heat");
        for (Recipe r : ours) if (r.category() == Category.ECHO) return Txt.of("hands.echo", "Not by hand: it takes an echo chamber");
        for (Recipe r : ours) if (!r.fluidIn().isEmpty() || r.fluidOut() != null) return Txt.of("hands.fluid", "Not by hand: it takes a fluid");
        return Txt.of("hands.machine", "Not by hand: it takes a machine");
    }
}

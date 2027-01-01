package io.github.pirut.clamorworks.machine;

import io.github.pirut.clamorworks.ModItems;
import io.github.pirut.clamorworks.core.Research;
import io.github.pirut.clamorworks.core.Tech;
import io.github.pirut.clamorworks.core.TechTree;
import io.github.pirut.clamorworks.team.Teams;
import io.github.pirut.clamorworks.world.Works;
import java.util.List;
import java.util.Map;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import org.jetbrains.annotations.Nullable;

/** The reckoner: eats one set of punch cards, works on it for a while, and adds that to what the world is researching. */
final class ResearchWork extends Work {
    /** One slot for each kind of card, in this order. */
    static final List<String> CARDS = List.of("clamorworks:brass_card", "clamorworks:verdigris_card", "clamorworks:iron_card",
            "clamorworks:tar_card", "clamorworks:volt_card", "clamorworks:star_card", "clamorworks:echo_card");

    /** How much of a unit is still in the machine. */
    private double left;
    private boolean ready;

    ResearchWork(MachineBlockEntity m) {
        super(m);
    }

    @Override
    void tick(ServerLevel level) {
        ready = false;
        TechState state = Teams.research(m);
        Research research = state.research();
        Tech now = research.current == null ? null : TechTree.byId(research.current);
        if (now == null) {
            m.halt(Status.NO_TECH, 0);
            return;
        }
        if (left <= 0) {
            Item missing = missing(now);
            if (missing != null) {
                m.halt(Status.NEEDS_ITEM, Item.getId(missing));
                return;
            }
        }
        ready = true;
        double power = m.power();
        if (power <= 0) {
            m.haltForPower();
            return;
        }
        if (left <= 0) {
            for (Map.Entry<String, Integer> e : now.cards().entrySet()) {
                ItemStack card = m.input(CARDS.indexOf(e.getKey()));
                Works.used(level, card.getItem(), e.getValue());
                card.shrink(e.getValue());
            }
            m.setChanged();
            left = 1;
        }
        double step = Math.min(left, m.speed() * power / now.ticks());
        left -= step;
        if (left < 1e-6) left = 0;
        m.run(power);
        // If another tech was picked meanwhile, what is left of these cards counts for that one
        state.work(level.getServer(), step * (1 + m.extra()));
    }

    @Nullable
    private Item missing(Tech t) {
        for (Map.Entry<String, Integer> e : t.cards().entrySet()) {
            int slot = CARDS.indexOf(e.getKey());
            if (slot < 0 || m.input(slot).getCount() < e.getValue()) return ModItems.item(e.getKey());
        }
        return null;
    }

    @Override
    boolean takes(int input, ItemStack stack) {
        return input < CARDS.size() && stack.is(ModItems.item(CARDS.get(input)));
    }

    @Override
    int wants(int input, ItemStack stack) {
        return 6;
    }

    @Override
    boolean wantsPower() {
        return ready;
    }

    @Override
    float progress() {
        return left <= 0 ? 0 : (float) (1 - left);
    }

    @Override
    void save(CompoundTag tag) {
        tag.putDouble("left", left);
    }

    @Override
    void load(CompoundTag tag) {
        left = tag.getDouble("left");
    }
}

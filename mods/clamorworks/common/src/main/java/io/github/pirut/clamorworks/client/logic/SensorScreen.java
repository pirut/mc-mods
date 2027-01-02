package io.github.pirut.clamorworks.client.logic;

import io.github.pirut.clamorworks.ModItems;
import io.github.pirut.clamorworks.client.screen.Theme;
import io.github.pirut.clamorworks.client.screen.Ui;
import io.github.pirut.clamorworks.core.logic.Sense;
import io.github.pirut.clamorworks.core.logic.Term;
import io.github.pirut.clamorworks.logic.Names;
import io.github.pirut.clamorworks.machine.Txt;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.core.RegistryAccess;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.ItemStack;
import org.jetbrains.annotations.Nullable;

/** What it is on, what it tells of that, and the numbers as they are right now. */
final class SensorScreen extends LogicScreen {
    private Sense set;
    /** The block it looks at; null for air. */
    @Nullable
    private Component sees;
    private ItemStack picture = ItemStack.EMPTY;

    SensorScreen(CompoundTag tag) {
        super(tag, 169);
        Sense s = Sense.parse(tag.getString("set"));
        set = s == null ? Sense.NEW : s;
        look(tag);
    }

    @Override
    void live(CompoundTag tag) {
        super.live(tag);
        look(tag);
    }

    private void look(CompoundTag tag) {
        sees = tag.contains("sees") ? Component.Serializer.fromJson(tag.getString("sees"), RegistryAccess.EMPTY) : null;
        picture = tag.contains("picture") ? ModItems.stack(tag.getString("picture"), 1) : ItemStack.EMPTY;
    }

    @Override
    String text() {
        return set.text();
    }

    private static Component explain(Sense.Mode m) {
        return switch (m) {
            case ALL -> Txt.of("sense.all_is", "A number for each thing in it");
            case FULL -> Txt.of("sense.full_is", "0 is empty, 100 is full");
            case REDSTONE -> Txt.of("sense.redstone_is", "From 0 to 15");
            case PASSING -> Txt.of("sense.passing_is", "Each item on a belt, once");
        };
    }

    @Override
    void build() {
        for (Sense.Mode m : Sense.Mode.values()) {
            int i = m.ordinal();
            Button b = button(8 + i % 2 * 92, 39 + i / 2 * 18, 90, Names.of(m), () -> {
                set = new Sense(m, set.as());
                send();
                rebuild();
            });
            b.active = m != set.mode();
        }
        spot(W - 25, 91, PickScreen.SIGNAL | PickScreen.NOTHING, () -> set.as() == null ? null : Term.of(set.as()),
                t -> set = new Sense(set.mode(), t == null ? null : t.signal()), Txt.of("sense.hint_as", "Adds it all up and says it as this one signal"));
    }

    @Override
    void paint(GuiGraphics g, int mx, int my) {
        Ui.item(g, picture, 9, 19);
        Ui.clipped(g, sees == null ? Txt.of("sense.sees_nothing", "There is nothing in front of it") : Txt.of("sense.sees", "Looks at: %s", sees), picture.isEmpty() ? 8 : 29, 24, W - 38,
                sees == null ? Theme.ALERT : Theme.LABEL);
        Ui.clipped(g, explain(set.mode()), 8, 78, W - 16, Theme.SOFT);
        Ui.clipped(g, set.as() == null ? Txt.of("sense.each", "Each by its own name. Or all as") : Txt.of("sense.as", "All added up, called %s", Names.of(set.as())), 8, 95, W - 36, Theme.SOFT);
        Ui.text(g, Txt.of("sense.now", "Right now"), 8, 113, Theme.SOFT);
        grid(g, out, 9, 124, 2, mx, my, Txt.of("sense.none", "Nothing to tell"));
    }
}

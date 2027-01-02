package io.github.pirut.clamorworks.client.logic;

import io.github.pirut.clamorworks.client.screen.MachineScreen;
import io.github.pirut.clamorworks.core.logic.Tie;
import io.github.pirut.clamorworks.logic.KnotKind;
import io.github.pirut.clamorworks.logic.LogicNet;
import io.github.pirut.clamorworks.logic.MapPlans;
import io.github.pirut.clamorworks.logic.Names;
import io.github.pirut.clamorworks.machine.MachineBlockEntity;
import io.github.pirut.clamorworks.machine.MachineMenu;
import io.github.pirut.clamorworks.machine.Txt;
import io.github.pirut.clamorworks.world.Spot;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.core.BlockPos;
import net.minecraft.core.RegistryAccess;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.ItemStack;
import org.jetbrains.annotations.Nullable;

/** Opens the screens of things on a cable, keeps them fresh, and knows the condition of the machine whose screen is open. */
public final class LogicView {
    static Component name(CompoundTag tag) {
        Component c = tag.contains("name") ? Component.Serializer.fromJson(tag.getString("name"), RegistryAccess.EMPTY) : null;
        return c == null ? Component.empty() : c;
    }

    /** The largest numbers first, then by name. */
    static List<String> sorted(CompoundTag signals) {
        List<String> keys = new ArrayList<>(signals.getAllKeys());
        keys.sort(Comparator.<String>comparingLong(k -> -Math.abs((long) signals.getInt(k))).thenComparing(k -> k));
        return keys;
    }

    public static void open(CompoundTag tag) {
        KnotKind[] kinds = KnotKind.values();
        int k = tag.getInt("kind");
        if (k < 0 || k >= kinds.length) return;
        LogicScreen s = switch (kinds[k]) {
            case TIE -> new TieScreen(tag);
            case SENSOR -> new SensorScreen(tag);
            case CALCULATOR -> new CalculatorScreen(tag);
            case COMPARER -> new ComparerScreen(tag);
            case CONSTANT -> new ConstantScreen(tag);
        };
        Minecraft mc = Minecraft.getInstance();
        Screen now = mc.screen;
        // From a machine's screen it goes back there, where the slots are still the same
        if (now instanceof MachineScreen) s.back = now;
        mc.setScreen(s);
    }

    public static void live(CompoundTag tag) {
        BlockPos pos = Spot.get(tag, "pos");
        if (pos.equals(machine)) {
            Tie.Settings set = tag.contains("set") ? Tie.Settings.parse(tag.getString("set")) : null;
            when = set == null || set.when() == null ? null : Txt.of("screen.runs_while", "Runs while %s", Names.of(set.when()));
        }
        Screen now = Minecraft.getInstance().screen;
        LogicScreen s = now instanceof LogicScreen l ? l : now instanceof PickScreen p && p.back instanceof LogicScreen b ? b : null;
        if (s != null && s.pos.equals(pos)) s.live(tag);
    }

    public static void divider(CompoundTag tag) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.level != null) mc.setScreen(new DividerScreen(tag, ItemStack.parseOptional(mc.level.registryAccess(), tag.getCompound("filter"))));
    }

    public static void page(CompoundTag tag) {
        if (Minecraft.getInstance().screen instanceof LedgerScreen s) s.page(tag);
    }

    public static void tiles(CompoundTag tag) {
        MapStore.tiles(tag);
    }

    public static void marks(CompoundTag tag) {
        MapStore.marks(tag);
    }

    /** About building from the map, and the library: see {@link MapPlans}. */
    public static void built(CompoundTag tag) {
        Screen now = Minecraft.getInstance().screen;
        switch (tag.getString("do")) {
            case "have" -> Chosen.have(tag);
            case "look" -> MapBuild.look(tag);
            case "said" -> {
                if (now instanceof LibraryScreen s) s.said(MapBuild.read(tag, "text"));
                else MapBuild.said(MapBuild.read(tag, "text"));
            }
            default -> {
            }
        }
    }

    // ------------------------------------------------------------------ the line on a machine's screen

    private static BlockPos machine;
    @Nullable
    private static Component when;
    private static long asked;

    /** In a few words; null if it always runs. Asked for every frame: the answer comes from the server now and then. */
    @Nullable
    public static Component condition(MachineMenu menu) {
        if (!MachineBlockEntity.takesCondition(menu.spec)) return Component.empty();
        BlockPos pos = menu.pos();
        long now = System.nanoTime();
        if (!pos.equals(machine)) {
            machine = pos;
            when = null;
            asked = now - 1_000_000_000L;
        }
        if (now - asked > 700_000_000L) {
            asked = now;
            LogicNet.ask(pos);
        }
        return when;
    }

    public static void edit(MachineMenu menu) {
        LogicNet.edit(menu.pos());
    }

    private LogicView() {}
}

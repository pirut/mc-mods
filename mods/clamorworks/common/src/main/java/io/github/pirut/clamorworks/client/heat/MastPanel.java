package io.github.pirut.clamorworks.client.heat;

import io.github.pirut.clamorworks.client.screen.Theme;
import io.github.pirut.clamorworks.client.screen.Ui;
import io.github.pirut.clamorworks.core.MachineSpec;
import io.github.pirut.clamorworks.core.plate.Plate;
import io.github.pirut.clamorworks.core.plate.Tuning;
import io.github.pirut.clamorworks.heat.Masts;
import io.github.pirut.clamorworks.heat.Plates;
import io.github.pirut.clamorworks.machine.MachineBlockEntity;
import io.github.pirut.clamorworks.machine.MachineMenu;
import io.github.pirut.clamorworks.machine.Status;
import io.github.pirut.clamorworks.machine.Txt;
import io.github.pirut.clamorworks.world.Chunks;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.core.BlockPos;
import net.minecraft.core.SectionPos;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.BlockEntity;

/** The tuning mast: its three plates, and a little map of the machines they reach. */
final class MastPanel extends HeatPanel {
    private static final int TEXT_Y = 20, FIELD_X = 88, FIELD_Y = 17, CELL = 3;
    /** Blocks from the middle of the map to its edge: the mast itself and its reach. */
    private static final int AROUND = Tuning.REACH + 1;
    private static final int FIELD = CELL * (2 * AROUND + 1);

    /** A machine in reach: steps from the mast, its radius, its name. */
    private record Near(int dx, int dz, int radius, Component name) {}

    private final List<Near> near = new ArrayList<>();

    MastPanel(MachineMenu menu) {
        super(menu);
    }

    @Override
    public void tick() {
        // The position comes with the first numbers, a moment after the screen opens
        if (ticks % 20 == 2) look();
        super.tick();
    }

    private void look() {
        Level level = Minecraft.getInstance().level;
        if (level == null) return;
        near.clear();
        BlockPos at = menu.pos();
        int far = AROUND + 2;
        for (int cx = SectionPos.blockToSectionCoord(at.getX() - far); cx <= SectionPos.blockToSectionCoord(at.getX() + far); cx++) {
            for (int cz = SectionPos.blockToSectionCoord(at.getZ() - far); cz <= SectionPos.blockToSectionCoord(at.getZ() + far); cz++) {
                for (BlockEntity be : Chunks.things(level, cx, cz, at.getY(), far + 8)) if (be instanceof MachineBlockEntity m) add(at, m.getBlockPos(), m.spec(), m.getDisplayName());
            }
        }
    }

    private void add(BlockPos mast, BlockPos at, MachineSpec spec, Component name) {
        if (spec.plates() == 0 || spec == MachineSpec.TUNING_MAST || !Masts.reaches(mast, at, spec.radius())) return;
        near.add(new Near(at.getX() - mast.getX(), at.getZ() - mast.getZ(), spec.radius(), name));
    }

    @Override
    void draw(GuiGraphics g) {
        boolean on = menu.status() == Status.WORKING;
        Ui.text(g, Txt.of("mast.gives_part", "Gives %s%% of", Math.round(Tuning.SHARE * 100)), 8, TEXT_Y, Theme.SOFT);
        Ui.text(g, Txt.of("mast.within", "within %s blocks", Tuning.REACH), 8, TEXT_Y + 34, Theme.SOFT);

        Ui.sunken(g, FIELD_X, FIELD_Y, FIELD + 2, FIELD + 2, Theme.WELL);
        // A dot every third block, to count by
        for (int x = 1; x <= 2 * AROUND; x += 3) for (int z = 1; z <= 2 * AROUND; z += 3) Ui.fill(g, FIELD_X + 2 + CELL * x, FIELD_Y + 2 + CELL * z, 1, 1, Theme.DIM_DARK);
        Near hovered = null;
        for (Near n : near) {
            int[] r = rect(n.dx, n.dz, n.radius);
            if (r == null) continue;
            Ui.raised(g, r[0], r[1], r[2], r[3], on ? Theme.COPPER : Theme.DIM, on ? Theme.COPPER_LIGHT : Theme.DIM_LIGHT, on ? Theme.COPPER_DARK : Theme.DIM_DARK);
            if (in(r[0], r[1], r[2], r[3])) hovered = n;
        }
        int[] mast = rect(0, 0, 1);
        Ui.raised(g, mast[0], mast[1], mast[2], mast[3], Theme.PLATE, Theme.PLATE_LIGHT, Theme.PLATE_DARK);
        Ui.fill(g, mast[0] + 2, mast[1] + 2, 1, 5, Theme.LABEL);
        Ui.fill(g, mast[0] + 6, mast[1] + 2, 1, 5, Theme.LABEL);
        Ui.fill(g, mast[0] + 2, mast[1] + 6, 5, 1, Theme.LABEL);

        if (hovered != null) {
            int[] r = rect(hovered.dx, hovered.dz, hovered.radius);
            Ui.outline(g, r[0], r[1], r[2], r[3], Theme.WHITE);
            note = List.of(hovered.name, on ? Txt.of("mast.tuned", "Tuned by this mast") : Txt.of("mast.not_yet", "In reach"));
        } else if (in(FIELD_X, FIELD_Y, FIELD + 2, FIELD + 2)) {
            note = List.of(Txt.of("mast.map", "%s machines in reach", near.size()), Txt.of("mast.map_north", "North is up"));
        } else if (in(8, TEXT_Y, 78, 42)) {
            note = gives();
        }
    }

    /** A footprint on the map, cut off at its edge; null if it is all outside. */
    private static int[] rect(int dx, int dz, int radius) {
        int x0 = Math.max(-AROUND, dx - radius), x1 = Math.min(AROUND, dx + radius), z0 = Math.max(-AROUND, dz - radius), z1 = Math.min(AROUND, dz + radius);
        return x0 > x1 || z0 > z1 ? null
                : new int[] {FIELD_X + 1 + CELL * (x0 + AROUND), FIELD_Y + 1 + CELL * (z0 + AROUND), CELL * (x1 - x0 + 1), CELL * (z1 - z0 + 1)};
    }

    /** What a machine in reach gets from the plates in it. */
    private List<Component> gives() {
        List<ItemStack> held = new ArrayList<>();
        for (int i = 0; i < menu.plateCount(); i++) held.add(menu.slots.get(menu.firstPlate() + i).getItem());
        List<Plate> plates = Plates.of(held);
        if (plates.isEmpty()) return List.of(Txt.of("mast.empty", "Put tuning plates in"), Txt.of("mast.next", "The next mast counts half as much"));
        Tuning t = Tuning.of(List.of(), List.of(plates), 0);
        List<Component> out = new ArrayList<>(List.of(Txt.of("mast.gives", "A machine in reach gets")));
        line(out, t.extra(), Txt.of("plate.extra", "extra output"));
        line(out, t.speed() - 1, Txt.of("plate.speed", "speed"));
        line(out, t.power() - 1, Txt.of("plate.power", "power or fuel"));
        line(out, t.noise() - 1, Txt.of("plate.noise", "noise"));
        return out;
    }

    private static void line(List<Component> out, double by, Component what) {
        long percent = Math.round(by * 100);
        if (percent != 0) out.add(Component.literal((percent > 0 ? "+" : "") + percent + "% ").append(what));
    }

    @Override
    Component status(Status s) {
        return s != Status.WORKING ? super.status(s) : menu.count() == 1 ? Txt.of("mast.tunes_one", "Tuning 1 machine") : Txt.of("mast.tunes", "Tuning %s machines", menu.count());
    }
}

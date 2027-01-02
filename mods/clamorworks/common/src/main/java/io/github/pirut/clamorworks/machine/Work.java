package io.github.pirut.clamorworks.machine;

import io.github.pirut.clamorworks.core.Fluid;
import io.github.pirut.clamorworks.core.MachineSpec;
import io.github.pirut.clamorworks.core.Recipe;
import java.util.List;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import org.jetbrains.annotations.Nullable;

/** What one kind of machine does. Each {@link MachineBlockEntity} has its own; there is one class per category or two alike. */
abstract class Work {
    static final Tank[] NO_TANKS = {};

    protected final MachineBlockEntity m;
    protected final MachineSpec spec;

    protected Work(MachineBlockEntity machine) {
        m = machine;
        spec = machine.spec();
    }

    static Work of(MachineBlockEntity m) {
        return switch (m.spec().category()) {
            case DRILL -> new DrillWork(m);
            case SMELT -> new SmeltWork(m);
            case CRAFT, CHEM, REFINE, ECHO, DEEP, TUNE -> new RecipeWork(m);
            case PUMP, SEEP -> new PumpWork(m);
            case BOIL -> new BoilWork(m);
            case ENGINE, LAVA -> new EngineWork(m);
            case SUN -> new SunWork(m);
            case FLYWHEEL -> new FlywheelWork(m);
            case RESEARCH -> new ResearchWork(m);
            case BELL -> new BellWork(m);
            case MAST -> new MastWork(m);
            case MOVE -> new MoveWork(m);
            case REACTOR -> new ReactorWork(m);
            case EXCHANGE -> new ExchangeWork(m);
            case TURBINE -> new TurbineWork(m);
            case HUSH -> new HushWork(m);
            case DYNAMO -> new DynamoWork(m);
            case NONE -> new IdleWork(m);
        };
    }

    /** One server tick: do the work, then say how it went with {@link MachineBlockEntity#run} or {@link MachineBlockEntity#halt}. */
    abstract void tick(ServerLevel level);

    /** 0..1, for the row of pipes. */
    float progress() {
        return 0;
    }

    /** Whether the power it uses would do anything right now. */
    boolean wantsPower() {
        return false;
    }

    double supply() {
        return 0;
    }

    double stored() {
        return 0;
    }

    void addStored(double delta) {}

    double capacity() {
        return spec.store();
    }

    /** With {@link Status#WORKING}, of an engine or a turbine: it would make more if it had more steam. */
    static final int SHORT = 1;

    /** Noise per tick at full pace. */
    double din() {
        return spec.din();
    }

    /** 0..1, how close the next thing for nothing is: the bar under the plates. */
    double bonus() {
        return 0;
    }

    /** Up to {@link MachineBlockEntity#DIALS} numbers of its own for the screen, each within 16 bits. */
    int dial(int i) {
        return 0;
    }

    /** The screen turned something: the reactor's drive. */
    void turn(int to) {}

    /** What a player has set on it, but for the recipe: see {@link io.github.pirut.clamorworks.world.Builder}. Leave out what is at its default. */
    void copySettings(CompoundTag out) {}

    /** Any tag may come in. Called for every machine of that kind, also with nothing in it. */
    void pasteSettings(CompoundTag in) {}

    /** The machine is being taken out of the world, broken or unloaded. May be back. */
    void removed() {}

    /** The whole number on the screen: stored power, castings. */
    int count() {
        return (int) stored();
    }

    Tank[] tanks() {
        return NO_TANKS;
    }

    /** Whether an input slot takes this item at all. Also asked on the client, where research isn't known: lean to yes there. */
    boolean takes(int input, ItemStack stack) {
        return false;
    }

    /** How many of it an arm stacks up in that slot before it stops, so one machine doesn't swallow a whole belt. */
    int wants(int input, ItemStack stack) {
        return 8;
    }

    /** The chosen recipe, or the one being worked on. */
    @Nullable
    Recipe recipe() {
        return null;
    }

    /** One of what it makes, for the sign on its front; EMPTY if that isn't an item or isn't known. Both sides. */
    ItemStack product() {
        return ItemStack.EMPTY;
    }

    /** One of what it is working on right now, to be seen in the machine; EMPTY for nothing. Both sides. */
    ItemStack workpiece() {
        return ItemStack.EMPTY;
    }

    /** Picks a recipe (null for none). {@code player} gets back what no longer fits. False if this machine can't make it. */
    boolean choose(@Nullable Recipe recipe, @Nullable Player player) {
        return false;
    }

    /** 0..15. */
    int signal() {
        return -1;
    }

    /**
     * What is in it besides its slots and can be had as things again; it is gone from here afterwards. Castings always come out.
     * {@code broken}: it wasn't the spanner, so what {@link #keep} would have kept comes out too, if it can.
     */
    List<ItemStack> spill(boolean broken) {
        return List.of();
    }

    /**
     * What stays in it when it becomes an item, written as {@link #save} does: its wear always, what is in it only if the spanner picked it
     * up ({@code whole}). Leave out what is at its default, or new machines and used ones don't stack. Tanks are seen to already.
     */
    void keep(CompoundTag out, boolean whole) {}

    void save(CompoundTag tag) {}

    void load(CompoundTag tag) {}

    /** For the client, on top of what every machine sends. Keep it small; call {@link MachineBlockEntity#changed} when it changes. */
    void writeSync(CompoundTag tag) {}

    void readSync(CompoundTag tag) {}

    /** The fluid seen through the glass, if there is any. */
    @Nullable
    Tank window() {
        for (Tank t : tanks()) if (t.fluid != null && t.amount > 0) return t;
        return null;
    }

    protected static int arg(Fluid f) {
        return f.ordinal();
    }

    /** A machine with no job. */
    private static final class IdleWork extends Work {
        IdleWork(MachineBlockEntity m) {
            super(m);
        }

        @Override
        void tick(ServerLevel level) {
            m.halt(Status.IDLE, 0);
        }
    }
}

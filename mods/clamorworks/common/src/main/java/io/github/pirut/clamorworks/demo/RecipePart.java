package io.github.pirut.clamorworks.demo;

import io.github.pirut.clamorworks.Clamorworks;
import io.github.pirut.clamorworks.ModItems;
import io.github.pirut.clamorworks.core.Category;
import io.github.pirut.clamorworks.core.Fluid;
import io.github.pirut.clamorworks.core.FluidAmount;
import io.github.pirut.clamorworks.core.FluidNet;
import io.github.pirut.clamorworks.core.Ing;
import io.github.pirut.clamorworks.core.MachineSpec;
import io.github.pirut.clamorworks.core.Recipe;
import io.github.pirut.clamorworks.core.Recipes;
import io.github.pirut.clamorworks.core.echo.Echo;
import io.github.pirut.clamorworks.machine.Crafts;
import io.github.pirut.clamorworks.machine.MachineBlockEntity;
import io.github.pirut.clamorworks.machine.TechState;
import io.github.pirut.clamorworks.skarn.Din;
import io.github.pirut.clamorworks.world.Nether;
import io.github.pirut.clamorworks.world.PowerNode;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import net.minecraft.core.BlockPos;
import net.minecraft.world.Container;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.crafting.AbstractCookingRecipe;
import net.minecraft.world.item.crafting.RecipeHolder;
import net.minecraft.world.item.crafting.RecipeType;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.levelgen.structure.BoundingBox;

/**
 * For tests, and not among the parts of {@code demo all}: every recipe is made once, in a machine of its own. A barrel holds exactly what the
 * recipe asks for, an arm carries that in, pipes hold exactly the fluids, and another arm carries away what comes out. Then there has to be
 * exactly what the recipe promises, and nothing left over. It finishes the research that the recipes need.
 *
 * <p>Fabricators take turns, so all four tiers have their share; what takes long goes to the fastest. Our furnace recipes are made in furnaces.
 */
final class RecipePart extends Part {
    private static final int ACROSS = 16, LEFT_EDGE = -30;
    /** Ticks an arm takes for one item, and a recipe may take longer than it should before it counts as stuck. */
    private static final int SWING = 14, PATIENCE = 400;
    /** What is done stands for a moment before it is counted: nothing more may come. */
    private static final int SETTLE = 40;
    /** Ticks of work that only a diamond fabricator should be bothered with. */
    private static final int LONG = 400;
    /** A few of the crafting table's recipes, which fabricators know too. */
    private static final List<String> TABLE = List.of("minecraft:piston", "minecraft:hopper", "minecraft:rail", "minecraft:chest");

    /** One recipe and where it is being made. */
    private static final class Job {
        final String name;
        final List<Ing> in, out;
        final List<FluidAmount> fluidIn;
        final FluidAmount fluidOut;
        BlockPos machine, from, to;
        /** One pipe of every run at the machine. */
        final List<BlockPos> pipes = new ArrayList<>();
        int until, settled = -1;
        boolean made;
        String wrong;

        Job(String name, List<Ing> in, List<FluidAmount> fluidIn, List<Ing> out, FluidAmount fluidOut) {
            this.name = name;
            this.in = in;
            this.fluidIn = fluidIn;
            this.out = out;
            this.fluidOut = fluidOut;
        }

        boolean open() {
            return !made && wrong == null;
        }
    }

    private final List<Job> jobs = new ArrayList<>();
    private final List<BlockPos> batteries = new ArrayList<>(), chambers = new ArrayList<>();

    RecipePart(Site site) {
        super(site);
    }

    @Override
    public String id() {
        return "recipes";
    }

    @Override
    protected void build() {
        TechState state = TechState.get(level.getServer());
        List<Recipe> dry = new ArrayList<>(), wet = new ArrayList<>(), deep = new ArrayList<>();
        for (Recipe r : Recipes.all()) {
            if (r.tech() != null) DemoTech.learn(state, r.tech());
            (r.category() == Category.DEEP ? deep : r.category() == Category.CHEM || r.category() == Category.REFINE || r.category() == Category.ECHO ? wet : dry).add(r);
        }
        for (String id : TABLE) {
            Recipe r = Crafts.recipe(level, id);
            if (r == null) throw new IllegalStateException("fabricators don't know " + id);
            dry.add(r);
        }
        List<RecipeHolder<? extends AbstractCookingRecipe>> cooked = new ArrayList<>();
        ours(cooked, RecipeType.SMELTING);
        ours(cooked, RecipeType.BLASTING);
        ours(cooked, RecipeType.SMOKING);

        // Deep drills are five across: eight in a row, ten apart
        int dryRows = (dry.size() + ACROSS - 1) / ACROSS, wetRows = (wet.size() + ACROSS - 1) / ACROSS, deepRows = (deep.size() + ACROSS / 2 - 1) / (ACROSS / 2);
        int wetZ = 3 + 6 * dryRows, deepZ = wetZ + 7 * wetRows + 1, lastZ = deepZ + 10 * deepRows;
        floor(LEFT_EDGE - 3, -LEFT_EDGE + 3, -2, lastZ + 6, 8);
        // For the echo chambers, which would take four times as long anywhere else
        Nether.pretend(level, BoundingBox.fromCorners(site.at(LEFT_EDGE - 3, -2, -2), site.at(-LEFT_EDGE + 3, 8, lastZ + 6)));
        for (int r = 0; r < dryRows; r += 2) pylons(3 + 6 * r + 2);
        for (int r = 0; r < wetRows; r++) pylons(wetZ + 7 * r + 2);
        int turn = 0;
        for (int i = 0; i < dry.size(); i++) {
            Recipe r = dry.get(i);
            int x = LEFT_EDGE + 4 * (i % ACROSS), z = 3 + 6 * (i / ACROSS);
            MachineSpec spec = r.category() == Category.TUNE ? MachineSpec.TUNER : MachineSpec.ARC_KILN;
            if (r.category() == Category.CRAFT) {
                MachineSpec[] tiers = {MachineSpec.STONE_FABRICATOR, MachineSpec.IRON_FABRICATOR, MachineSpec.DIAMOND_FABRICATOR, MachineSpec.NETHERITE_FABRICATOR};
                spec = r.ticks() > LONG ? tiers[2 + turn++ % 2] : tiers[turn++ % 4];
                if (r.in().size() > spec.inputs()) spec = MachineSpec.IRON_FABRICATOR;
            }
            make(r, spec, x, z);
        }
        for (int i = 0; i < wet.size(); i++) {
            Recipe r = wet.get(i);
            MachineSpec spec = r.category() == Category.CHEM ? MachineSpec.MIXER : r.category() == Category.ECHO ? MachineSpec.ECHO_CHAMBER : MachineSpec.STILL;
            make(r, spec, LEFT_EDGE + 4 * (i % ACROSS), wetZ + 7 * (i / ACROSS));
            if (spec == MachineSpec.ECHO_CHAMBER) chambers.add(machines.get(r.id() + "@" + spec.id()));
        }
        for (int i = 0; i < deep.size(); i++) {
            int x = LEFT_EDGE + 1 + 8 * (i % (ACROSS / 2)), z = deepZ + 3 + 10 * (i / (ACROSS / 2));
            put(x, -2, z, Blocks.BEDROCK.defaultBlockState());
            make(deep.get(i), MachineSpec.DEEP_DRILL, x, z);
            if (i % 2 == 0) pylon(x + 4, z);
        }
        for (int i = 0; i < cooked.size(); i++) cook(cooked.get(i), LEFT_EDGE + 6 * i, lastZ);
        for (int x = LEFT_EDGE + 3; x < LEFT_EDGE + 6 * cooked.size(); x += 12) pylon(x, lastZ + 2);
        // The power comes from nowhere: these are filled again every tick
        for (int i = 0; i < 4; i++) {
            machine("flywheel", "battery_" + i, 12 + 5 * i, lastZ + 3, BACK);
            batteries.add(machines.get("battery_" + i));
        }
        pylon(14, lastZ);
        pylon(25, lastZ);
        pylon(-2, lastZ + 2);
    }

    private <T extends AbstractCookingRecipe> void ours(List<RecipeHolder<? extends AbstractCookingRecipe>> out, RecipeType<T> type) {
        for (RecipeHolder<T> h : level.getRecipeManager().getAllRecipesFor(type)) if (h.id().getNamespace().equals(Clamorworks.MOD_ID)) out.add(h);
    }

    private void pylons(int z) {
        for (int i = 0; i < ACROSS; i += 2) pylon(LEFT_EDGE + 4 * i + 2, z);
    }

    /** A machine with its barrel, arms and pipes: items come and go at the front, fluids come in behind and go out in the middle of the front. */
    private void make(Recipe r, MachineSpec spec, int x, int z) {
        String name = r.id() + "@" + spec.id();
        Job j = job(new Job(name, r.in(), r.fluidIn(), r.out(), r.fluidOut()), (int) (r.ticks() / spec.speed()));
        MachineBlockEntity m = machine(spec.id(), name, x, z, BACK);
        j.machine = machines.get(name);
        if (spec.category() != Category.SMELT && !m.choose(r.id())) {
            fail(j, "the machine doesn't take the recipe");
            return;
        }
        // The arms stand right before it, the pipes right behind
        int side = spec.radius() + 1;
        if (!r.in().isEmpty()) {
            j.from = box(x - 1, z - side - 1);
            for (Ing i : r.in()) stock(j.from, ModItems.item(i.item()), i.count());
            arm("quick_arm", x - 1, z - side, AHEAD);
        }
        if (!r.out().isEmpty()) {
            arm("quick_arm", x + 1, z - side, BACK);
            j.to = box(x + 1, z - side - 1);
        }
        for (int i = 0; i < r.fluidIn().size(); i++) {
            List<BlockPos> run = run("pipe", x - 1 + 2 * i, z + side, x - 1 + 2 * i, z + side + 1);
            FluidAmount f = r.fluidIn().get(i);
            if (f.amount() > run.size() * FluidNet.PIPE) throw new IllegalStateException(name + " needs more " + f.fluid() + " than fits its pipes");
            pour(f.fluid(), f.amount(), run);
            j.pipes.add(run.get(0));
        }
        if (r.fluidOut() != null) j.pipes.add(run("pipe", x, z - side, x, z - side - 1).get(0));
    }

    private void cook(RecipeHolder<? extends AbstractCookingRecipe> h, int x, int z) {
        AbstractCookingRecipe r = h.value();
        Block furnace = r.getType() == RecipeType.BLASTING ? Blocks.BLAST_FURNACE : r.getType() == RecipeType.SMOKING ? Blocks.SMOKER : Blocks.FURNACE;
        ItemStack in = r.getIngredients().get(0).getItems()[0], out = r.getResultItem(level.registryAccess());
        Job j = job(new Job(h.id().getPath() + "@" + furnace.getDescriptionId(), List.of(new Ing(ModItems.id(in), 1)), List.of(),
                List.of(new Ing(ModItems.id(out), out.getCount())), null), r.getCookingTime());
        j.machine = put(x, 0, z, face(furnace, BACK));
        j.from = box(x - 2, z);
        stock(j.from, in.getItem(), 1);
        stock(j.from, Items.COAL, 1);
        arm("quick_arm", x - 1, z, RIGHT);
        arm("quick_arm", x + 1, z, RIGHT);
        j.to = box(x + 2, z);
    }

    private Job job(Job j, int ticks) {
        int items = 1;
        for (Ing i : j.in) items += i.count();
        for (Ing i : j.out) items += i.count();
        j.until = level.getServer().getTickCount() + items * SWING + ticks + PATIENCE;
        jobs.add(j);
        return j;
    }

    private void fail(Job j, String why) {
        j.wrong = why;
        Clamorworks.LOG.warn("Recipe failed: {}: {}", j.name, why);
    }

    // ------------------------------------------------------------------ counting

    @Override
    protected void watch() {
        for (BlockPos p : batteries) if (level.getBlockEntity(p) instanceof PowerNode n) n.addStored(n.capacity() - n.stored());
        int now = level.getServer().getTickCount();
        // As loud as it gets: echo chambers work at their fastest then
        if (now % 20 == 0) for (BlockPos p : chambers) Din.emit(level, p, Echo.FULL - Din.at(level, p));
        if (now % 5 != 0) return;
        for (Job j : jobs) {
            if (!j.open()) continue;
            if (j.settled < 0 && enough(j)) j.settled = now + SETTLE;
            if (j.settled >= 0 ? now < j.settled : now < j.until) continue;
            String wrong = wrong(j);
            if (wrong == null) j.made = true;
            else fail(j, wrong);
        }
    }

    private boolean enough(Job j) {
        for (Ing i : j.out) if (count(j.to, ModItems.item(i.item())) < i.count()) return false;
        return j.fluidOut == null || fluids(j.machine, j.pipes).getOrDefault(j.fluidOut.fluid(), 0) >= j.fluidOut.amount();
    }

    /** What is not as the recipe says, or null. */
    private String wrong(Job j) {
        Map<String, Integer> off = new TreeMap<>();
        // Made, less promised
        for (Ing i : j.out) off.merge(i.item(), -i.count(), Integer::sum);
        if (j.to != null) items(j.to, off);
        // And everything that is still there, but for the coal in a furnace
        if (j.from != null) items(j.from, off);
        items(j.machine, off);
        Map<Fluid, Integer> left = fluids(j.machine, j.pipes);
        if (j.fluidOut != null) left.merge(j.fluidOut.fluid(), -j.fluidOut.amount(), Integer::sum);
        StringBuilder b = new StringBuilder();
        off.forEach((item, n) -> say(b, n, item));
        left.forEach((fluid, n) -> say(b, n, fluid.id()));
        return b.isEmpty() ? null : b.toString();
    }

    private static void say(StringBuilder b, int n, String what) {
        if (n != 0) b.append(b.isEmpty() ? "" : ", ").append(Math.abs(n)).append(' ').append(what).append(n < 0 ? " missing" : " too many");
    }

    private void items(BlockPos p, Map<String, Integer> out) {
        if (!(level.getBlockEntity(p) instanceof Container box)) return;
        boolean furnace = !(box instanceof MachineBlockEntity) && !boxes.contains(p);
        for (int i = 0; i < box.getContainerSize(); i++) {
            ItemStack s = box.getItem(i);
            if (!s.isEmpty() && !(furnace && s.is(Items.COAL))) out.merge(ModItems.id(s), s.getCount(), Integer::sum);
        }
    }

    @Override
    protected void facts(Facts f) {
        int made = 0;
        List<String> failed = new ArrayList<>(), waiting = new ArrayList<>();
        for (Job j : jobs) {
            if (j.made) made++;
            else (j.wrong != null ? failed : waiting).add(j.name);
        }
        f.put("recipes", jobs.size()).put("made", made).put("failed", failed.size()).put("waiting", waiting.size()).put("power_satisfied", Math.round(power().satisfaction() * 100) + "%")
                .put("first_failed", failed.isEmpty() ? "none" : String.join(",", failed.subList(0, Math.min(8, failed.size()))))
                .put("first_waiting", waiting.isEmpty() ? "none" : String.join(",", waiting.subList(0, Math.min(4, waiting.size()))));
        f.need("all_made", made == jobs.size()).need("none_failed", failed.isEmpty());
    }
}

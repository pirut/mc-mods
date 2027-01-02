package io.github.pirut.clamorworks.machine;

import io.github.pirut.clamorworks.Clamorworks;
import io.github.pirut.clamorworks.ModItems;
import io.github.pirut.clamorworks.core.Fluid;
import io.github.pirut.clamorworks.core.MachineSpec;
import io.github.pirut.clamorworks.core.Recipe;
import io.github.pirut.clamorworks.core.Research;
import io.github.pirut.clamorworks.core.Tech;
import io.github.pirut.clamorworks.core.TechTree;
import io.github.pirut.clamorworks.drone.TagUse;
import io.github.pirut.clamorworks.drone.TowerBlockEntity;
import io.github.pirut.clamorworks.gear.DefenceBlockEntity;
import io.github.pirut.clamorworks.heat.HeatGrid;
import io.github.pirut.clamorworks.heat.HeatPipeBlock;
import io.github.pirut.clamorworks.heat.PipeDiveBlock;
import io.github.pirut.clamorworks.logistics.ArmBlockEntity;
import io.github.pirut.clamorworks.logistics.BeltBlockEntity;
import io.github.pirut.clamorworks.logistics.BeltTier;
import io.github.pirut.clamorworks.logistics.DiveBlock;
import io.github.pirut.clamorworks.logistics.FlowBlock;
import io.github.pirut.clamorworks.logistics.FluidGrid;
import io.github.pirut.clamorworks.logistics.GateBlockEntity;
import io.github.pirut.clamorworks.logistics.PipeBlockEntity;
import io.github.pirut.clamorworks.logistics.PostBlockEntity;
import io.github.pirut.clamorworks.logistics.PowerGrid;
import io.github.pirut.clamorworks.nether.RelayBlockEntity;
import io.github.pirut.clamorworks.plan.Ghosts;
import io.github.pirut.clamorworks.rail.RailWorld;
import io.github.pirut.clamorworks.skarn.BoltTurretBlockEntity;
import io.github.pirut.clamorworks.skarn.Din;
import io.github.pirut.clamorworks.skarn.GeodeBlockEntity;
import io.github.pirut.clamorworks.skarn.LodeBlock;
import io.github.pirut.clamorworks.skarn.SkarnWorld;
import io.github.pirut.clamorworks.skarn.TurretBlockEntity;
import io.github.pirut.clamorworks.team.Teams;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.Mth;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.AbstractFurnaceBlockEntity;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import org.jetbrains.annotations.Nullable;

/**
 * What a block is for and how it is doing, each in one plain line: the label beside the crosshair and the first line of
 * every block item's tooltip. Lines that ask the player to do something are yellow.
 */
public final class Look {
    /** What the block with this id (a bare name of ours) does; null if it has nothing to say. */
    @Nullable
    public static MutableComponent what(String id) {
        return switch (id) {
            case "stone_belt" -> Txt.of("look.stone_belt", "Carries items the way its arrow points");
            case "iron_belt" -> Txt.of("look.iron_belt", "Carries items the way its arrow points, twice as fast");
            case "diamond_belt" -> Txt.of("look.diamond_belt", "Carries items the way its arrow points, four times as fast");
            case "netherite_belt" -> Txt.of("look.netherite_belt", "Carries items the way its arrow points, eight times as fast");
            case "stone_dive" -> Txt.of("look.stone_dive", "Takes a belt underground and up again");
            case "iron_dive" -> Txt.of("look.iron_dive", "Takes an iron belt underground and up again");
            case "diamond_dive" -> Txt.of("look.diamond_dive", "Takes a diamond belt underground and up again");
            case "netherite_dive" -> Txt.of("look.netherite_dive", "Takes a netherite belt underground and up again");
            case "stone_divider" -> Txt.of("look.stone_divider", "Splits one belt into three");
            case "iron_divider" -> Txt.of("look.iron_divider", "Splits one iron belt into three");
            case "diamond_divider" -> Txt.of("look.diamond_divider", "Splits one diamond belt into three");
            case "echo_gate" -> Txt.of("look.echo_gate", "Walk or ride through it, and come out of another one of your team's");
            case "netherite_divider" -> Txt.of("look.netherite_divider", "Splits one netherite belt into three");
            case "burner_arm" -> Txt.of("look.burner_arm", "Moves items from behind it to in front of it. Burns fuel");
            case "swing_arm" -> Txt.of("look.swing_arm", "Moves items from behind it to in front of it");
            case "long_arm" -> Txt.of("look.long_arm", "Moves items from two blocks behind it to two blocks in front");
            case "quick_arm" -> Txt.of("look.quick_arm", "Moves items from behind it to in front of it, fast");
            case "bulk_arm" -> Txt.of("look.bulk_arm", "Moves a whole armful from behind it to in front of it. Good for trains");
            case "line_post" -> Txt.of("look.line_post", "Brings power to the machines around it");
            case "pylon" -> Txt.of("look.pylon", "Carries power over long distances");
            case "high_speed_rail" -> Txt.of("look.high_speed_rail", "Trains go more than twice as fast while all of the train is on it");
            case "station_post" -> Txt.of("look.station_post", "Trains stop here. Use it to name the station");
            case "rail_signal" -> Txt.of("look.rail_signal", "Lets one train at a time onto the track behind it");
            case "chain_signal" -> Txt.of("look.chain_signal", "Lets a train in only if it can get out again. Put it before crossings");
            case "pipe" -> Txt.of("look.pipe", "Carries water, steam and other fluids");
            case "tank" -> Txt.of("look.tank", "Stores a lot of one fluid");
            case "burner_drill" -> Txt.of("look.burner_drill", "Mines the ore below it. Burns fuel");
            case "bore" -> Txt.of("look.bore", "Mines the ore below it, fast");
            case "arc_kiln" -> Txt.of("look.arc_kiln", "Smelts what arms put in, on power");
            case "stone_fabricator" -> Txt.of("look.stone_fabricator", "Crafts the recipe you pick from what arms put in");
            case "iron_fabricator" -> Txt.of("look.iron_fabricator", "Crafts the recipe you pick, at twice the pace of stone");
            case "diamond_fabricator" -> Txt.of("look.diamond_fabricator", "Crafts the recipe you pick, at four times the pace of stone");
            case "mixer" -> Txt.of("look.mixer", "Mixes items with fluids");
            case "still" -> Txt.of("look.still", "Boils oil down into tar and heavy oil, light oil or vapor");
            case "intake_pump" -> Txt.of("look.intake_pump", "Pumps the water or lava beside it into pipes");
            case "seep_jack" -> Txt.of("look.seep_jack", "Pumps oil up from the oil seep below it");
            case "boiler" -> Txt.of("look.boiler", "Boils water into steam. Burns fuel");
            case "steam_engine" -> Txt.of("look.steam_engine", "Turns steam into power");
            case "sunplate" -> Txt.of("look.sunplate", "Makes power while the sun shines");
            case "flywheel" -> Txt.of("look.flywheel", "A battery: stores power for later");
            case "reckoner" -> Txt.of("look.reckoner", "Turns punch cards into new recipes");
            case "great_bell" -> Txt.of("look.great_bell", "Ring it, and the Skarn sleep for days");
            case "bolt_turret" -> Txt.of("look.bolt_turret", "Shoots Skarn with the clips you put in");
            case "lens_turret" -> Txt.of("look.lens_turret", "Burns Skarn with light. Needs power");
            case "flame_turret" -> Txt.of("look.flame_turret", "Burns whole crowds of Skarn. Needs oil from a pipe");
            case "howler" -> Txt.of("look.howler", "Drinks the noise around it and shouts it back at packs of Skarn. Needs power");
            case "long_gun" -> Txt.of("look.long_gun", "Shells Skarn nests far away. Needs long shells and power");
            case "blast_charge" -> Txt.of("look.blast_charge", "Goes off when a Skarn steps near. Use it with an empty hand to take it out");
            case "listening_post" -> Txt.of("look.listening_post", "Hears Skarn coming from far off and warns you. Needs power");
            case "tuning_mast" -> Txt.of("look.tuning_mast", "Shares its tuning plates with the machines around it");
            case "pump" -> Txt.of("look.pump", "Pushes fluid one way, from the pipe behind it to the one in front");
            case "pipe_dive" -> Txt.of("look.pipe_dive", "Takes a pipe underground and up again");
            case "heat_pipe" -> Txt.of("look.heat_pipe", "Carries heat from a reactor to heat exchangers");
            case "ember_reactor" -> Txt.of("look.ember_reactor", "Burns ember cells to make heat, for heat exchangers and turbines");
            case "heat_exchanger" -> Txt.of("look.heat_exchanger", "Turns water into dry steam with heat from a reactor");
            case "turbine" -> Txt.of("look.turbine", "Turns dry steam into a lot of power");
            case "lode_ember" -> Txt.of("look.lode_ember", "Ember. Put a powered drill on top and pipe acid to it");
            case "lava_engine" -> Txt.of("look.lava_engine", "Turns lava into power. Very loud");
            case "echo_chamber" -> Txt.of("look.echo_chamber", "Makes things by sound: the louder it is around it, the faster it works");
            case "hush_post" -> Txt.of("look.hush_post", "Swallows the noise around it. Needs echo crystals and power");
            case "din_dynamo" -> Txt.of("look.din_dynamo", "Makes power out of the noise around it");
            case "deep_drill" -> Txt.of("look.deep_drill", "Brings any ore up through bedrock, without end. Needs grease and a lot of power");
            case "netherite_fabricator" -> Txt.of("look.netherite_fabricator", "Crafts the recipe you pick, at twice the pace of diamond");
            case "echo_relay" -> Txt.of("look.echo_relay", "Passes a signal cable's numbers on to its twin, in any world");
            case "lode_quartz" -> Txt.of("look.lode_quartz", "Quartz. Put a drill on top");
            case "lode_glow" -> Txt.of("look.lode_glow", "Glowstone. Put a drill on top");
            case "lode_ancient" -> Txt.of("look.lode_ancient", "Ancient scrap. Put a powered drill on top, and be patient");
            case "mother_seam" -> Txt.of("look.mother_seam", "Something large sleeps under it. It gets up when this is hurt");
            case "tuner" -> Txt.of("look.tuner", "Makes Skarn that are on your side. Needs power");
            case "geode" -> Txt.of("look.geode", "Skarn sleep inside. Noise wakes them");
            case "lode_iron" -> Txt.of("look.lode_iron", "Iron ore. Put a drill on top");
            case "lode_copper" -> Txt.of("look.lode_copper", "Copper ore. Put a drill on top");
            case "lode_coal" -> Txt.of("look.lode_coal", "Coal. Put a drill on top");
            case "lode_stone" -> Txt.of("look.lode_stone", "Stone. Put a drill on top");
            case "drone_tower" -> Txt.of("look.drone_tower", "Home of drones. They serve tagged chests in its square");
            case "sensor" -> Txt.of("look.sensor", "Tells a signal cable what is in the block it is on");
            case "comparer" -> Txt.of("look.comparer", "Compares numbers on a signal cable. Gives redstone when it is so");
            case "calculator" -> Txt.of("look.calculator", "Does sums with the numbers on a signal cable");
            case "constant_board" -> Txt.of("look.constant_board", "Puts the numbers you write on it on a signal cable");
            case "ledger_board" -> Txt.of("look.ledger_board", "Shows what the works make and use, and the map");
            case "seep" -> Txt.of("look.seep", "Oil wells up here. Put an oil pump on top");
            default -> null;
        };
    }

    /** The same by block; null for other mods' blocks. */
    @Nullable
    public static MutableComponent what(BlockState state) {
        ResourceLocation id = BuiltInRegistries.BLOCK.getKey(state.getBlock());
        return id.getNamespace().equals(Clamorworks.MOD_ID) ? what(id.getPath()) : null;
    }

    /** The same for a block in the world, which takes in the game's own blocks that are part of a line. */
    @Nullable
    public static MutableComponent what(BlockGetter level, BlockPos pos, BlockState state) {
        // A tag says more about a chest than its name does
        MutableComponent tag = level instanceof Level l && state.hasBlockEntity() ? TagUse.what(l, pos) : null;
        if (tag != null) return tag;
        if (state.is(Blocks.RAIL)) return Txt.of("look.rail", "Trains and minecarts run on it");
        return Furnaces.inWorks(level, pos, state) ? Furnaces.what(state) : what(state);
    }

    /** How it is doing, as far as the block itself tells on either side; null if that takes the server to say. */
    @Nullable
    public static Component still(BlockState state) {
        if (state.getBlock() instanceof LodeBlock lode) {
            return Txt.of("look.now.lode", "About %s %s left", (state.getValue(LodeBlock.RICHNESS) + 1) * LodeBlock.UNITS_PER_STEP, lode.item().getDescription());
        }
        if (!(state.getBlock() instanceof FlowBlock flow)) return null;
        BeltTier tier = flow.tier;
        if (state.hasProperty(DiveBlock.EXIT)) {
            return state.getValue(DiveBlock.EXIT) ? Txt.of("look.now.dive_out", "Comes up here")
                    : Txt.of("look.now.dive_in", "Goes under here, for up to %s blocks", tier.reach);
        }
        // Two lanes of four items a block
        return Txt.of("look.now.belt", "%s items a second", Math.round(tier.blocksPerTick() * 20 * 8));
    }

    /** How the thing at a position (a controller, not a filler) is doing. Null if there is nothing to add. */
    @Nullable
    static Component now(ServerLevel level, BlockPos pos) {
        // Where something is planned the label is about that, not about what is in its place
        Component plan = Ghosts.why(level, pos);
        if (plan != null) return plan;
        BlockState state = level.getBlockState(pos);
        BlockEntity be = level.getBlockEntity(pos);
        if (be instanceof TowerBlockEntity tower) return tower.describe(level);
        Component tag = be == null ? null : TagUse.now(level, pos);
        if (tag != null) return tag;
        if (be instanceof MachineBlockEntity m) return machine(level, m);
        if (be instanceof ArmBlockEntity arm) return arm(level, arm);
        if (be instanceof BeltBlockEntity belt && !belt.filter().isEmpty()) {
            Component item = belt.filter().getHoverName();
            return switch (belt.filterOut()) {
                case 1 -> Txt.of("look.now.filter_left", "Sends %s to the left", item);
                case 2 -> Txt.of("look.now.filter_right", "Sends %s to the right", item);
                default -> Txt.of("look.now.filter", "Sends %s straight on", item);
            };
        }
        if (be instanceof AbstractFurnaceBlockEntity furnace) return Furnaces.now(level, furnace);
        if (be instanceof RelayBlockEntity relay) return relay.describe();
        if (state.getBlock() instanceof PipeDiveBlock) return PipeDiveBlock.describe(level, pos, state);
        if (state.getBlock() instanceof HeatPipeBlock) return HeatLook.degrees(HeatGrid.at(level, pos));
        if (be instanceof PipeBlockEntity) return FluidGrid.of(level).describe(pos);
        Component rail = RailWorld.describe(level, pos, state);
        if (rail != null) return rail;
        if (be instanceof GateBlockEntity gate) return gate.describe(level);
        if (be instanceof PostBlockEntity post) return post.whyOff() != null ? post.whyOff() : post(PowerGrid.statsAt(level, pos));
        if (be instanceof BoltTurretBlockEntity turret && turret.shotsLeft() <= 0) return todo(Txt.of("look.now.no_bolts", "Empty. Put clips in"));
        if (be instanceof TurretBlockEntity turret) return turret.status();
        if (be instanceof DefenceBlockEntity d) return d.status();
        if (be instanceof GeodeBlockEntity) {
            return Txt.of("look.now.geode", "Noise here: %s. They wake at %s", Mth.floor(Din.heard(level, pos)), Mth.ceil(SkarnWorld.at(level, pos).stirsAt()));
        }
        if (state.getBlock() instanceof DiveBlock dive && dive.alone(level, pos)) {
            return todo(Txt.of("look.now.dive_alone", "Leads nowhere yet. Put the other end in line, with up to %s blocks between", dive.tier.reach));
        }
        return still(state);
    }

    // ------------------------------------------------------------------ machines

    private static Component machine(ServerLevel level, MachineBlockEntity m) {
        Status s = m.status();
        MachineSpec spec = m.spec();
        Component heavy = HeatLook.now(level, m);
        if (heavy != null) return heavy;
        int arg = m.statusArg(), percent = Mth.floor(Mth.clamp(m.work().progress(), 0, 1) * 100);
        return switch (s) {
            case WORKING -> {
                MutableComponent line = working(level, m, percent);
                yield spec.powerUse() > 0 && m.power() < 0.9 ? todo(Txt.of("look.now.slow", "%s. Slow: too little power", line)) : line;
            }
            case IDLE -> switch (spec.category()) {
                case SMELT -> Txt.of("look.now.smelt_idle", "Waiting for something to smelt");
                case ENGINE -> Txt.of("look.now.engine_idle", "Ready. Nothing needs its power");
                case FLYWHEEL -> working(level, m, 0);
                default -> s.text(arg);
            };
            case NO_WIRE -> todo(Txt.of("look.now.no_wire", "Needs power. Put a power pole near it"));
            case NO_POWER -> todo(Txt.of("look.now.no_power", "Needs power. Its wire has none"));
            case NEEDS_ITEM -> todo(Txt.of("look.now.needs_item", "Waiting for %s", Item.byId(arg).getDescription()));
            case NO_FUEL -> todo(Txt.of("look.now.no_fuel", "Needs fuel, such as coal"));
            case FULL -> todo(Txt.of("look.now.full", "Full. Take %s out", arg == 0 ? m.output(0).getHoverName() : Item.byId(arg).getDescription()));
            case CHOOSE -> todo(Txt.of("look.now.choose", "Open it to choose a recipe"));
            case NO_TECH -> todo(Txt.of("look.now.no_tech", "Open it to choose what to research"));
            case BELL_TUNING -> Txt.of("look.now.tuning", "Tuning: %s%%", percent);
            case BELL_READY -> Txt.of("look.now.bell_ready", "Ready. Open it and ring");
            case BELL_RINGING -> s.text(arg);
            default -> todo(s.text(arg).copy());
        };
    }

    private static MutableComponent working(ServerLevel level, MachineBlockEntity m, int percent) {
        MachineSpec spec = m.spec();
        return switch (spec.category()) {
            case CRAFT, CHEM, REFINE, ECHO, DEEP, TUNE -> Txt.of("look.now.making", "Making %s: %s%%", product(m.recipe()), percent);
            case SMELT -> Txt.of("look.now.smelting", "Smelting %s: %s%%", m.workpiece().isEmpty() ? "" : m.workpiece().getHoverName(), percent);
            case DRILL -> m.product().isEmpty() ? Txt.of("look.now.mining_any", "Mining: %s%%", percent)
                    : Txt.of("look.now.mining", "Mining %s: %s%%", m.product().getHoverName(), percent);
            case PUMP -> m.work().dial(0) == Fluid.LAVA.ordinal() ? Txt.of("look.now.pump_lava", "Pumping lava") : Txt.of("look.now.pump", "Pumping water");
            case SEEP -> Txt.of("look.now.seep_jack", "Pumping oil");
            case BOIL -> Txt.of("look.now.boil", "Making steam");
            case SUN -> Txt.of("look.now.power", "Making %s of %s power", Math.round(m.supply()), Math.round(spec.powerMake()));
            case FLYWHEEL -> Txt.of("look.now.stored", "Holds %s of %s power", Math.round(m.stored()), Math.round(m.capacity()));
            case RESEARCH -> {
                Research r = Teams.research(m).research();
                Tech t = r.current == null ? null : TechTree.byId(r.current);
                yield t == null ? Txt.of("look.now.thinking", "Thinking")
                        : Txt.of("look.now.research", "Researching %s: %s%%", t.name(), Mth.floor(r.fraction() * 100));
            }
            default -> Txt.of("status.working", "Working");
        };
    }

    private static Component product(@Nullable Recipe r) {
        if (r == null) return Component.empty();
        if (!r.out().isEmpty()) return ModItems.stack(r.out().get(0).item(), 1).getHoverName();
        return r.fluidOut() == null ? Component.empty() : Status.fluid(r.fluidOut().fluid());
    }

    // ------------------------------------------------------------------ the rest

    private static Component arm(ServerLevel level, ArmBlockEntity arm) {
        CompoundTag saved = arm.saveCustomOnly(level.registryAccess());
        ItemStack held = ItemStack.parseOptional(level.registryAccess(), saved.getCompound("item"));
        if (level.hasNeighborSignal(arm.getBlockPos())) return todo(Txt.of("look.now.arm_stopped", "Stopped by redstone"));
        if (!arm.allowed()) return Txt.of("arm.held", "Held by its signal cable");
        if (arm.kind().burns()) {
            if (saved.getInt("fuel") <= 0 && held.isEmpty()) return todo(Txt.of("look.now.no_fuel", "Needs fuel, such as coal"));
        } else {
            PowerGrid.Stats s = PowerGrid.statsAt(level, arm.getBlockPos());
            if (!s.connected()) return todo(Txt.of("look.now.no_wire", "Needs power. Put a power pole near it"));
            if (s.satisfaction() < 0.1) return todo(Txt.of("look.now.no_power", "Needs power. Its wire has none"));
        }
        return arm.doing(level);
    }

    private static Component post(PowerGrid.Stats s) {
        if (s.machines() == 0) return todo(Txt.of("look.now.post_idle", "No machine near its wires"));
        if (s.supply() <= 0 && s.stored() <= 0) return todo(Txt.of("look.now.post_dead", "Nothing on this wire makes power"));
        MutableComponent line = Txt.of("look.now.post", "%s power wanted, %s made", Math.round(s.demand()), Math.round(s.supply()));
        return s.satisfaction() < 0.99 ? todo(line) : line;
    }

    /** Something the player should see to. */
    static MutableComponent todo(MutableComponent line) {
        return line.withStyle(ChatFormatting.YELLOW);
    }

    private Look() {}
}

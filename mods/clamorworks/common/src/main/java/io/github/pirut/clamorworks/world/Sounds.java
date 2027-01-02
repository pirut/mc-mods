package io.github.pirut.clamorworks.world;

import io.github.pirut.clamorworks.Clamorworks;
import io.github.pirut.clamorworks.Reg;
import io.github.pirut.clamorworks.core.MachineSpec;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Supplier;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.RandomSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import org.jetbrains.annotations.Nullable;

/**
 * Every sound of this mod. Each one knows which volume slider it belongs to and how many blocks away it can still be heard, and its files are
 * as loud as they should be next to the others: play it at volume 1, and only go below that for a smaller one of the same.
 *
 * <pre>
 * Sounds.TOOL_SPANNER.at(level, pos);                 // from either side: on the server everybody near hears it
 * Sounds.TRAIN_HIT.from(car);                         // where an entity is
 * Sounds.BELL_FAR.to(player);                         // only this player
 * </pre>
 *
 * A pitch that isn't given varies a little by itself. <b>Loops</b> are not for these methods: {@code client/sound/Loops} starts and stops them, for
 * machines and belts without anybody asking, for everything else see {@link Hum}.
 *
 * <p>The files are made by {@code tools/gen/sounds.py}, which has the same list with the subtitles; {@code docs/art/sound.md} says what each is for.
 * An event added here needs a line there.
 */
public final class Sounds {
    private static final List<Sound> ALL = new ArrayList<>();

    // ------------------------------------------------------------------ machines at work

    /** Loop: on top of its rumble while it is in tune. */
    public static final Sound REACTOR_SONG = loop("reactor.song", SoundSource.BLOCKS, 28);

    // ------------------------------------------------------------------ machines, moments

    /** It comes in tune. */
    public static final Sound REACTOR_TUNE = sound("reactor.tune", SoundSource.BLOCKS, 32);
    /** Too hot, every 16 ticks. */
    public static final Sound REACTOR_ALARM = sound("reactor.alarm", SoundSource.BLOCKS, 48);
    public static final Sound REACTOR_CRACK = sound("reactor.crack", SoundSource.BLOCKS, 96);
    /** Every 30 ticks while mended. */
    public static final Sound REACTOR_MEND = sound("reactor.mend", SoundSource.BLOCKS, 18);
    /** One stroke. */
    public static final Sound BELL_RING = sound("bell.ring", SoundSource.BLOCKS, 192);
    /** To players who are out of reach of the stroke. */
    public static final Sound BELL_FAR = sound("bell.far", SoundSource.BLOCKS, 32);
    /** The echo crystal clapper, in the other world. */
    public static final Sound BELL_ECHO = sound("bell.echo", SoundSource.BLOCKS, 32);
    /** A casting goes into the bell. */
    public static final Sound BELL_CAST = sound("bell.cast", SoundSource.BLOCKS, 20);
    /** An Echo Chamber has finished something; an echo crystal is used. */
    public static final Sound ECHO_RING = sound("echo.ring", SoundSource.BLOCKS, 20);
    /** A signal comes through from the other world. */
    public static final Sound ECHO_SEND = sound("echo.send", SoundSource.BLOCKS, 18);

    // ------------------------------------------------------------------ moving things

    /** Loop, by itself. */
    public static final Sound BELT_RUN = loop("belt.run", SoundSource.BLOCKS, 9);
    /** Loop, by itself: the fourth tier. */
    public static final Sound BELT_RUSH = loop("belt.rush", SoundSource.BLOCKS, 12);
    public static final Sound BELT_PUT = sound("belt.put", SoundSource.BLOCKS, 10);
    public static final Sound BELT_TAKE = sound("belt.take", SoundSource.BLOCKS, 10);
    /** One swing. */
    public static final Sound ARM_BURNER = sound("arm.burner", SoundSource.BLOCKS, 18);
    /** One swing. */
    public static final Sound ARM_SWING = sound("arm.swing", SoundSource.BLOCKS, 12);
    /** One swing. */
    public static final Sound ARM_LONG = sound("arm.long", SoundSource.BLOCKS, 14);
    /** One swing. */
    public static final Sound ARM_QUICK = sound("arm.quick", SoundSource.BLOCKS, 11);
    /** One swing. */
    public static final Sound ARM_BULK = sound("arm.bulk", SoundSource.BLOCKS, 16);
    public static final Sound POLE_ON = sound("pole.on", SoundSource.BLOCKS, 14);
    public static final Sound POLE_OFF = sound("pole.off", SoundSource.BLOCKS, 14);
    /** Power wires and signal cables. */
    public static final Sound WIRE_JOIN = sound("wire.join", SoundSource.BLOCKS, 12);
    /** Power wires and signal cables. */
    public static final Sound WIRE_CUT = sound("wire.cut", SoundSource.BLOCKS, 12);
    public static final Sound SEEP_BUBBLE = sound("seep.bubble", SoundSource.BLOCKS, 10);

    // ------------------------------------------------------------------ tools, plans, notices

    /** Machines, cars and vehicles. */
    public static final Sound TOOL_PLACE = sound("tool.place", SoundSource.BLOCKS, 16);
    public static final Sound TOOL_SPANNER = sound("tool.spanner", SoundSource.BLOCKS, 14);
    public static final Sound TOOL_COPY = sound("tool.copy", SoundSource.PLAYERS, 8);
    public static final Sound TOOL_PASTE = sound("tool.paste", SoundSource.BLOCKS, 12);
    /** Something is refused: no room, wrong thing. */
    public static final Sound TOOL_REFUSE = sound("tool.refuse", SoundSource.PLAYERS, 8);
    public static final Sound TOOL_PLATE = sound("tool.plate", SoundSource.BLOCKS, 12);
    /** Repair kit on walls, vehicles and train cars. */
    public static final Sound TOOL_REPAIR = sound("tool.repair", SoundSource.PLAYERS, 18);
    /** Pitch by the noise here. */
    public static final Sound TOOL_FORK = sound("tool.fork", SoundSource.PLAYERS, 14);
    public static final Sound PLAN_RUSTLE = sound("plan.rustle", SoundSource.PLAYERS, 8);
    public static final Sound TAG_ON = sound("tag.on", SoundSource.BLOCKS, 10);
    public static final Sound TAG_OFF = sound("tag.off", SoundSource.BLOCKS, 10);
    public static final Sound NOTICE_RESEARCH = sound("notice.research", SoundSource.MASTER, 16);
    /** The whole queue of hand crafting is through. */
    public static final Sound NOTICE_CRAFT = sound("notice.craft", SoundSource.MASTER, 16);
    /** One piece of it is done. */
    public static final Sound NOTICE_CRAFT_STEP = sound("notice.craft_step", SoundSource.MASTER, 16);
    /** Something wants a look. */
    public static final Sound NOTICE_ALERT = sound("notice.alert", SoundSource.MASTER, 16);
    /** The works are under attack. */
    public static final Sound NOTICE_ALARM = sound("notice.alarm", SoundSource.MASTER, 16);

    // ------------------------------------------------------------------ turrets and the long gun

    public static final Sound TURRET_SHOOT = sound("turret.shoot", SoundSource.BLOCKS, 32);
    public static final Sound TURRET_LOAD = sound("turret.load", SoundSource.BLOCKS, 14);
    /** Loop: pitch by its heat. */
    public static final Sound TURRET_BEAM = loop("turret.beam", SoundSource.BLOCKS, 24);
    public static final Sound TURRET_BEAM_START = sound("turret.beam_start", SoundSource.BLOCKS, 24);
    public static final Sound TURRET_FLAME = loop("turret.flame", SoundSource.BLOCKS, 24);
    public static final Sound TURRET_WAGON = sound("turret.wagon", SoundSource.NEUTRAL, 40);
    public static final Sound LONG_GUN_LOAD = sound("long_gun.load", SoundSource.BLOCKS, 24);
    public static final Sound LONG_GUN_FIRE = sound("long_gun.fire", SoundSource.BLOCKS, 160);
    /** A second before it lands. */
    public static final Sound LONG_GUN_FALL = sound("long_gun.fall", SoundSource.BLOCKS, 80);
    /** On top of blast.big. */
    public static final Sound LONG_GUN_LAND = sound("long_gun.land", SoundSource.BLOCKS, 96);
    public static final Sound POST_WARN = sound("post.warn", SoundSource.BLOCKS, 64);

    // ------------------------------------------------------------------ guns, charges, armour

    public static final Sound GUN_REPEATER = sound("gun.repeater", SoundSource.PLAYERS, 32);
    public static final Sound GUN_SCATTER = sound("gun.scatter", SoundSource.PLAYERS, 48);
    public static final Sound GUN_LAUNCHER = sound("gun.launcher", SoundSource.PLAYERS, 40);
    public static final Sound GUN_LANCE = sound("gun.lance", SoundSource.PLAYERS, 20);
    public static final Sound GUN_EMPTY = sound("gun.empty", SoundSource.PLAYERS, 10);
    public static final Sound GUN_LOAD = sound("gun.load", SoundSource.PLAYERS, 12);
    public static final Sound HIT_MARK = sound("hit.mark", SoundSource.PLAYERS, 8);
    public static final Sound HIT_KILL = sound("hit.kill", SoundSource.PLAYERS, 8);
    public static final Sound CHARGE_THROW = sound("charge.throw", SoundSource.PLAYERS, 14);
    public static final Sound CHARGE_SET = sound("charge.set", SoundSource.PLAYERS, 14);
    public static final Sound CHARGE_TAKE = sound("charge.take", SoundSource.PLAYERS, 10);
    public static final Sound GOO_SPLASH = sound("goo.splash", SoundSource.PLAYERS, 22);
    public static final Sound BLAST_SMALL = sound("blast.small", SoundSource.PLAYERS, 48);
    public static final Sound BLAST_BIG = sound("blast.big", SoundSource.PLAYERS, 80);
    public static final Sound BLAST_EMBER = sound("blast.ember", SoundSource.PLAYERS, 192);
    public static final Sound SUIT_ZAP = sound("suit.zap", SoundSource.PLAYERS, 18);
    public static final Sound SUIT_PULSE = sound("suit.pulse", SoundSource.PLAYERS, 24);
    /** A step on lava with the Cinder Lining. */
    public static final Sound SUIT_LAVA_STEP = sound("suit.lava_step", SoundSource.PLAYERS, 14);
    /** The tuning fork is struck and answers through rock. */
    public static final Sound SUIT_ECHO_SIGHT = sound("suit.echo_sight", SoundSource.PLAYERS, 24);
    public static final Sound SUIT_SHIELD = sound("suit.shield", SoundSource.PLAYERS, 16);
    public static final Sound SUIT_SHIELD_BREAK = sound("suit.shield_break", SoundSource.PLAYERS, 20);
    public static final Sound SUIT_PLUG_IN = sound("suit.plug_in", SoundSource.PLAYERS, 10);
    public static final Sound SUIT_PLUG_OUT = sound("suit.plug_out", SoundSource.PLAYERS, 10);
    public static final Sound HOPPER_BUTT = sound("hopper.butt", SoundSource.PLAYERS, 12);
    public static final Sound HOPPER_DONE = sound("hopper.done", SoundSource.PLAYERS, 12);

    // ------------------------------------------------------------------ vehicles

    public static final Sound VEHICLE_BUGGY = loop("vehicle.buggy", SoundSource.NEUTRAL, 32);
    public static final Sound VEHICLE_CRAWLER = loop("vehicle.crawler", SoundSource.NEUTRAL, 40);
    public static final Sound VEHICLE_WALKER = loop("vehicle.walker", SoundSource.NEUTRAL, 28);
    public static final Sound VEHICLE_GET_IN = sound("vehicle.get_in", SoundSource.NEUTRAL, 14);
    public static final Sound VEHICLE_STOW = sound("vehicle.stow", SoundSource.NEUTRAL, 14);
    public static final Sound VEHICLE_START = sound("vehicle.start", SoundSource.NEUTRAL, 20);
    public static final Sound VEHICLE_STALL = sound("vehicle.stall", SoundSource.NEUTRAL, 20);
    public static final Sound VEHICLE_SKID = sound("vehicle.skid", SoundSource.NEUTRAL, 18);
    public static final Sound VEHICLE_BUMP = sound("vehicle.bump", SoundSource.NEUTRAL, 24);
    public static final Sound VEHICLE_HIT = sound("vehicle.hit", SoundSource.NEUTRAL, 22);
    public static final Sound VEHICLE_BREAK = sound("vehicle.break", SoundSource.NEUTRAL, 36);
    /** Vehicles and trains that run over Skarn. */
    public static final Sound VEHICLE_CRUSH = sound("vehicle.crush", SoundSource.NEUTRAL, 24);
    public static final Sound VEHICLE_CANNON = sound("vehicle.cannon", SoundSource.NEUTRAL, 80);
    public static final Sound VEHICLE_STEP = sound("vehicle.step", SoundSource.NEUTRAL, 28);

    // ------------------------------------------------------------------ trains

    public static final Sound TRAIN_ROLL = loop("train.roll", SoundSource.NEUTRAL, 40);
    /** Loop: high speed. */
    public static final Sound TRAIN_RUSH = loop("train.rush", SoundSource.NEUTRAL, 56);
    public static final Sound TRAIN_BRAKE = loop("train.brake", SoundSource.NEUTRAL, 32);
    /** Loop: a badly hurt car smokes. */
    public static final Sound TRAIN_BURN = loop("train.burn", SoundSource.NEUTRAL, 22);
    /** One beat of its pistons, in time with the wheels. */
    public static final Sound TRAIN_CHUFF = sound("train.chuff", SoundSource.NEUTRAL, 40);
    /** A pair of wheels goes over a joint. */
    public static final Sound TRAIN_CLACK = sound("train.clack", SoundSource.NEUTRAL, 24);
    /** It sets off or has stopped. */
    public static final Sound TRAIN_STEAM = sound("train.steam", SoundSource.NEUTRAL, 24);
    /** Crossings, portals, leaving a station. */
    public static final Sound TRAIN_WHISTLE = sound("train.whistle", SoundSource.NEUTRAL, 128);
    public static final Sound TRAIN_COUPLE = sound("train.couple", SoundSource.NEUTRAL, 18);
    public static final Sound TRAIN_UNCOUPLE = sound("train.uncouple", SoundSource.NEUTRAL, 18);
    public static final Sound TRAIN_HIT = sound("train.hit", SoundSource.NEUTRAL, 26);
    public static final Sound TRAIN_BREAK = sound("train.break", SoundSource.NEUTRAL, 64);
    /** Once for each car, both sides. */
    public static final Sound TRAIN_PORTAL = sound("train.portal", SoundSource.NEUTRAL, 40);
    public static final Sound RAIL_SIGNAL = sound("rail.signal", SoundSource.BLOCKS, 14);
    public static final Sound RAIL_SWITCH = sound("rail.switch", SoundSource.BLOCKS, 14);

    // ------------------------------------------------------------------ drones

    /** Loop, by itself. */
    public static final Sound DRONE_FLY = loop("drone.fly", SoundSource.NEUTRAL, 20);
    /** Loop, by itself. */
    public static final Sound DRONE_TOWER = loop("drone.tower", SoundSource.BLOCKS, 18);
    /** Takes up or puts down. */
    public static final Sound DRONE_CLAW = sound("drone.claw", SoundSource.NEUTRAL, 12);
    /** To a player. */
    public static final Sound DRONE_GIVE = sound("drone.give", SoundSource.PLAYERS, 12);
    public static final Sound DRONE_TOWER_PUT = sound("drone.tower_put", SoundSource.BLOCKS, 12);

    // ------------------------------------------------------------------ the Skarn

    /** On top of the kind's own voice. */
    public static final Sound SKARN_CINDER_IDLE = sound("skarn.cinder.idle", SoundSource.HOSTILE, 20);
    /** On top of land, when what it hits is set alight. */
    public static final Sound SKARN_CINDER_STRIKE = sound("skarn.cinder.strike", SoundSource.HOSTILE, 26);
    /** On top of death. */
    public static final Sound SKARN_CINDER_DEATH = sound("skarn.cinder.death", SoundSource.HOSTILE, 28);
    public static final Sound SKARN_CRUMBLE = sound("skarn.crumble", SoundSource.HOSTILE, 24);
    public static final Sound SKARN_SHARD = sound("skarn.shard", SoundSource.HOSTILE, 36);
    public static final Sound SKARN_GROW = sound("skarn.grow", SoundSource.HOSTILE, 36);
    /** While a column comes up, every 40 ticks. */
    public static final Sound SKARN_QUAKE = sound("skarn.quake", SoundSource.HOSTILE, 72);
    public static final Sound SKARN_RISE = sound("skarn.rise", SoundSource.HOSTILE, 112);
    /** An attack sets out. */
    public static final Sound SKARN_HORN = sound("skarn.horn", SoundSource.HOSTILE, 192);
    /** The first nest is half full. */
    public static final Sound SKARN_HEARD = sound("skarn.heard", SoundSource.HOSTILE, 64);
    /** Loop, by itself: many of them, far off or near. */
    public static final Sound SKARN_HORDE = loop("skarn.horde", SoundSource.HOSTILE, 96);
    /** Loop, by itself. */
    public static final Sound NEST_HUM = loop("nest.hum", SoundSource.HOSTILE, 18);
    /** It wakes, or takes in a lot of noise. */
    public static final Sound NEST_STIR = sound("nest.stir", SoundSource.HOSTILE, 32);
    public static final Sound NEST_HIT = sound("nest.hit", SoundSource.HOSTILE, 24);
    public static final Sound NEST_BREAK = sound("nest.break", SoundSource.HOSTILE, 56);
    public static final Sound NEST_GROW = sound("nest.grow", SoundSource.HOSTILE, 32);
    /** The last nest of a field is gone. */
    public static final Sound NEST_BEATEN = sound("nest.beaten", SoundSource.HOSTILE, 64);

    // ------------------------------------------------------------------ the Echo Gate

    /** Somebody stands in it: it winds up and the veil is there. 1.1 seconds. */
    public static final Sound GATE_OPEN = sound("gate.open", SoundSource.BLOCKS, 32);
    public static final Sound GATE_CLOSE = sound("gate.close", SoundSource.BLOCKS, 24);
    /** At both ends. */
    public static final Sound GATE_PASS = sound("gate.pass", SoundSource.BLOCKS, 40);
    /** Loop: while the veil is up. */
    public static final Sound GATE_VEIL = loop("gate.veil", SoundSource.BLOCKS, 18);

    // ------------------------------------------------------------------ the Howler

    /** Loop: pitch by how fast it fills. */
    public static final Sound HOWL_DRINK = loop("howl.drink", SoundSource.BLOCKS, 16);
    /** Once, when it is ready. */
    public static final Sound HOWL_FULL = sound("howl.full", SoundSource.BLOCKS, 16);
    /** 1.2 seconds. */
    public static final Sound HOWL_SHOUT = sound("howl.shout", SoundSource.BLOCKS, 160);

    // ------------------------------------------------------------------ the Mother Seam and the Colossus

    /** One beat, every 4 seconds; faster when it is hurt. */
    public static final Sound SEAM_BEAT = sound("seam.beat", SoundSource.HOSTILE, 48);
    public static final Sound SEAM_HIT = sound("seam.hit", SoundSource.HOSTILE, 32);
    public static final Sound SEAM_SHUT = sound("seam.shut", SoundSource.HOSTILE, 48);
    public static final Sound SEAM_BREAK = sound("seam.break", SoundSource.HOSTILE, 96);
    /** 6 seconds, in one piece. */
    public static final Sound COLOSSUS_RISE = sound("colossus.rise", SoundSource.HOSTILE, 192);
    public static final Sound COLOSSUS_STEP = sound("colossus.step", SoundSource.HOSTILE, 64);
    /** The warning. */
    public static final Sound COLOSSUS_STOMP_UP = sound("colossus.stomp_up", SoundSource.HOSTILE, 48);
    public static final Sound COLOSSUS_STOMP = sound("colossus.stomp", SoundSource.HOSTILE, 96);
    /** The warning. */
    public static final Sound COLOSSUS_SWEEP_UP = sound("colossus.sweep_up", SoundSource.HOSTILE, 48);
    public static final Sound COLOSSUS_SWEEP = sound("colossus.sweep", SoundSource.HOSTILE, 72);
    /** The warning: one after the other within 1.4 seconds. */
    public static final Sound COLOSSUS_RAIN_UP = sound("colossus.rain_up", SoundSource.HOSTILE, 64);
    /** One shard lands. */
    public static final Sound COLOSSUS_RAIN = sound("colossus.rain", SoundSource.HOSTILE, 48);
    /** The warning: seven notes that climb within 1.9 seconds. */
    public static final Sound COLOSSUS_ROAR_UP = sound("colossus.roar_up", SoundSource.HOSTILE, 96);
    /** 1.4 seconds. */
    public static final Sound COLOSSUS_ROAR = sound("colossus.roar", SoundSource.HOSTILE, 192);
    public static final Sound COLOSSUS_STAGGER = sound("colossus.stagger", SoundSource.HOSTILE, 72);
    public static final Sound COLOSSUS_SINK = sound("colossus.sink", SoundSource.HOSTILE, 64);
    public static final Sound COLOSSUS_GATHER = sound("colossus.gather", SoundSource.HOSTILE, 64);
    public static final Sound COLOSSUS_HURT = sound("colossus.hurt", SoundSource.HOSTILE, 32);
    /** 7 seconds, in one piece. */
    public static final Sound COLOSSUS_DEATH = sound("colossus.death", SoundSource.HOSTILE, 192);

    // ------------------------------------------------------------------ the Stone Guard

    public static final Sound GUARD_WAKE = sound("guard.wake", SoundSource.NEUTRAL, 24);
    /** A short fork note; three pitches for three orders. */
    public static final Sound GUARD_ORDER = sound("guard.order", SoundSource.NEUTRAL, 16);
    /** Now and then. */
    public static final Sound GUARD_IDLE = sound("guard.idle", SoundSource.NEUTRAL, 20);
    /** On top of land(). */
    public static final Sound GUARD_STRIKE = sound("guard.strike", SoundSource.NEUTRAL, 28);

    // ------------------------------------------------------------------ the Skyship

    /** Loop: while it rises. */
    public static final Sound SHIP_BURNER = loop("ship.burner", SoundSource.NEUTRAL, 40);
    /** Loop: by its speed. */
    public static final Sound SHIP_PROPS = loop("ship.props", SoundSource.NEUTRAL, 56);
    /** Loop: for those on board, by its speed. */
    public static final Sound SHIP_WIND = loop("ship.wind", SoundSource.NEUTRAL, 16);
    /** Now and then, and when it turns hard. */
    public static final Sound SHIP_CREAK = sound("ship.creak", SoundSource.NEUTRAL, 20);
    /** It takes hold of the mast, and lets go. */
    public static final Sound SHIP_MOOR = sound("ship.moor", SoundSource.NEUTRAL, 36);
    /** A charge or a shell leaves the rack. */
    public static final Sound SHIP_DROP = sound("ship.drop", SoundSource.NEUTRAL, 28);

    // ------------------------------------------------------------------ machines at work, by machine

    private static final Map<String, Sound> MACHINES = new HashMap<>();

    static {
        machine("burner_drill", 20);
        machine("bore", 28);
        machine("arc_kiln", 18);
        machine("stone_fabricator", 16);
        machine("iron_fabricator", 20);
        machine("diamond_fabricator", 24);
        machine("mixer", 20);
        machine("still", 22);
        machine("intake_pump", 10);
        machine("seep_jack", 24);
        machine("boiler", 18);
        machine("steam_engine", 22);
        machine("flywheel", 12);
        machine("reckoner", 12);
        machine("tuning_mast", 16);
        machine("pump", 11);
        machine("ember_reactor", 24);
        machine("heat_exchanger", 16);
        machine("turbine", 32);
        machine("great_bell", 40);
        machine("lava_engine", 32);
        machine("echo_chamber", 24);
        machine("hush_post", 16);
        machine("echo_relay", 12);
        machine("netherite_fabricator", 28);
        machine("din_dynamo", 22);
        machine("deep_drill", 48);
        machine("tuner", 20);
    }

    /** The loop of a machine at work, or null for a silent one. */
    @Nullable
    public static Sound machine(MachineSpec spec) {
        return MACHINES.get(spec.id());
    }

    /** The same by the id of its block, for those that are no {@link MachineSpec}. */
    @Nullable
    public static Sound machine(String id) {
        return MACHINES.get(id);
    }

    // ------------------------------------------------------------------ the Skarn, by kind

    /**
     * The voice of one kind of Skarn.
     *
     * @param step   null for the spire, which doesn't walk
     * @param strike it starts its blow: the ram sets off, the lobber winds up
     * @param land   the blow lands, or the stone flies
     */
    public record Voice(@Nullable Sound step, Sound idle, Sound strike, Sound land, Sound hurt, Sound death) {}

    public static final Voice CHIPPER = voice("chipper", 14, 16, 16, 16, 18, 20);
    public static final Voice RAM = voice("ram", 24, 24, 32, 36, 26, 32);
    public static final Voice LOBBER = voice("lobber", 20, 24, 24, 28, 24, 28);
    public static final Voice MONOLITH = voice("monolith", 56, 48, 56, 72, 36, 72);
    public static final Voice SPIRE = voice("spire", 0, 24, 40, 48, 28, 56);
    public static final Voice COLOSSUS = new Voice(COLOSSUS_STEP, COLOSSUS_GATHER, COLOSSUS_STOMP_UP, COLOSSUS_STOMP, COLOSSUS_HURT, COLOSSUS_DEATH);

    // ------------------------------------------------------------------ one sound

    /** A sound, which slider it belongs to, and from how far it can be heard. */
    public static final class Sound implements Supplier<SoundEvent> {
        public final String id;
        public final SoundSource source;
        /** Blocks. */
        public final int range;
        public final boolean loops;
        private final Reg<SoundEvent> event;

        private Sound(String id, SoundSource source, int range, boolean loops) {
            this.id = id;
            this.source = source;
            this.range = range;
            this.loops = loops;
            event = Reg.of(Registries.SOUND_EVENT, id, () -> SoundEvent.createFixedRangeEvent(Clamorworks.id(id), range));
            ALL.add(this);
        }

        @Override
        public SoundEvent get() {
            return event.get();
        }

        /** In the middle of a block. On the client only for what the client alone knows of. */
        public void at(Level level, BlockPos pos) {
            at(level, pos, 1, vary(level.random));
        }

        public void at(Level level, BlockPos pos, float volume, float pitch) {
            at(level, pos.getX() + 0.5, pos.getY() + 0.5, pos.getZ() + 0.5, volume, pitch);
        }

        public void at(Level level, double x, double y, double z) {
            at(level, x, y, z, 1, vary(level.random));
        }

        public void at(Level level, double x, double y, double z, float volume, float pitch) {
            if (level.isClientSide) level.playLocalSound(x, y, z, get(), source, volume, pitch, false);
            else level.playSound(null, x, y, z, get(), source, volume, pitch);
        }

        public void from(Entity e) {
            from(e, 1, vary(e.level().random));
        }

        public void from(Entity e, float volume, float pitch) {
            if (!e.isSilent()) at(e.level(), e.getX(), e.getY() + e.getBbHeight() * 0.5, e.getZ(), volume, pitch);
        }

        /** For everybody but one, whose own client has played it already. */
        public void butFor(@Nullable Player heard, Level level, double x, double y, double z, float volume, float pitch) {
            level.playSound(heard, x, y, z, get(), source, volume, pitch);
        }

        /** For one player alone, where they stand. From either side. */
        public void to(Player p) {
            to(p, 1, 1);
        }

        public void to(Player p, float volume, float pitch) {
            p.playNotifySound(get(), source, volume, pitch);
        }

        private static float vary(RandomSource r) {
            return 0.94f + 0.12f * r.nextFloat();
        }
    }

    /** Every sound there is, in the order of this file. */
    public static List<Sound> all() {
        return List.copyOf(ALL);
    }

    /** Loading the class declares them. */
    public static void init() {}

    private static Sound sound(String id, SoundSource source, int range) {
        return new Sound(id, source, range, false);
    }

    private static Sound loop(String id, SoundSource source, int range) {
        return new Sound(id, source, range, true);
    }

    private static void machine(String id, int range) {
        MACHINES.put(id, loop("machine." + id, SoundSource.BLOCKS, range));
    }

    private static Voice voice(String kind, int step, int idle, int strike, int land, int hurt, int death) {
        String k = "skarn." + kind + ".";
        return new Voice(step == 0 ? null : sound(k + "step", SoundSource.HOSTILE, step), sound(k + "idle", SoundSource.HOSTILE, idle),
                sound(k + "strike", SoundSource.HOSTILE, strike), sound(k + "land", SoundSource.HOSTILE, land),
                sound(k + "hurt", SoundSource.HOSTILE, hurt), sound(k + "death", SoundSource.HOSTILE, death));
    }

    private Sounds() {}
}

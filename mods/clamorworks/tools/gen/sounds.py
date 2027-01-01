"""Every sound of the mod, made from nothing: python3 sounds.py [part of a name ...]

Writes assets/clamorworks/sounds/**.ogg, sounds.json and names/sound.json (the subtitles, which data.py puts into the language file). What the
sounds are made of is in soundkit.py. Nothing here comes from a recording or from anywhere else. check_sounds.py measures the result.

Not part of a plain build_all.py on purpose: another version of ffmpeg writes other bytes for the same sound, and the git history shouldn't grow by
all of them every time. Run it after changing a sound. Needs numpy, scipy and ffmpeg with libvorbis.

How loud things are is in one place: LOUD below, in LUFS, for volume 1 right beside it. Machines follow their Din (core/MachineSpec.java).
"""
import json
import math
import os
import re
import sys

import numpy as np

from cwlib import ASSETS, HERE
from soundkit import *

# id | volume slider (Blocks, Hostile, Players, N = friendly creatures, Master) | how many blocks away it is just gone | subtitle | when.
# The same ids, sliders and distances are in world/Sounds.java.
TABLE = """
## Machines at work (loops; the client starts and stops them by itself for every machine whose id is here)
machine.burner_drill        | B |  20 | Burner drill grinds                 | loop
machine.bore                | B |  28 | Ore drill grinds                    | loop
machine.arc_kiln            | B |  18 | Arc kiln crackles                   | loop
machine.stone_fabricator    | B |  16 | Stone fabricator hammers            | loop
machine.iron_fabricator     | B |  20 | Iron fabricator hammers             | loop
machine.diamond_fabricator  | B |  24 | Diamond fabricator hammers          | loop
machine.mixer               | B |  20 | Chemical mixer churns               | loop
machine.still               | B |  22 | Oil still bubbles                   | loop
machine.intake_pump         | B |  10 | Water pump splashes                 | loop
machine.seep_jack           | B |  24 | Oil pump clanks                     | loop
machine.boiler              | B |  18 | Boiler simmers                      | loop
machine.steam_engine        | B |  22 | Steam engine beats                  | loop
machine.flywheel            | B |  12 | Battery hums                        | loop
machine.reckoner            | B |  12 | Research desk ticks                 | loop
machine.tuning_mast         | B |  16 | Tuning mast hums                    | loop
machine.pump                | B |  11 | Pump whirs                          | loop
machine.ember_reactor       | B |  24 | Ember reactor rumbles               | loop
machine.heat_exchanger      | B |  16 | Heat exchanger hisses               | loop
machine.turbine             | B |  32 | Turbine howls                       | loop
machine.great_bell          | B |  40 | Great bell is tuned                 | loop: while it takes power
machine.lava_engine         | B |  32 | Lava engine thuds                   | loop
machine.echo_chamber        | B |  24 | Echo chamber rings                  | loop: louder and higher the faster it goes
machine.hush_post           | B |  16 | Hush post draws breath              | loop
machine.echo_relay          | B |  12 | Echo relay murmurs                  | loop
machine.netherite_fabricator| B |  28 | Netherite fabricator hammers        | loop
machine.din_dynamo          | B |  22 | Din dynamo thrums                   | loop: higher and louder the more noise it hears
machine.deep_drill          | B |  48 | Deep drill gnaws at the bedrock     | loop: the loudest but the bell
machine.tuner               | B |  20 | Tuning stand hums                   | loop
reactor.song                | B |  28 | Ember reactor sings                 | loop: on top of its rumble while it is in tune
## Machines, moments
reactor.tune                | B |  32 | Ember reactor finds its note        | it comes in tune
reactor.alarm               | B |  48 | Reactor alarm rings                 | too hot, every 16 ticks
reactor.crack               | B |  96 | Ember reactor cracks                |
reactor.mend                | B |  18 | Reactor is mended                   | every 30 ticks while mended
bell.ring                   | B | 192 | Great bell rings                    | one stroke
bell.far                    | B |  32 | A bell rings far away               | to players who are out of reach of the stroke
bell.echo                   | B |  32 | The bell answers from the other world| the echo crystal clapper, in the other world
bell.cast                   | B |  20 | Casting is hung                     | a casting goes into the bell
echo.ring                   | B |  20 | Echo crystal rings                  | an Echo Chamber has finished something; an echo crystal is used
echo.send                   | B |  18 | Echo relay answers                  | a signal comes through from the other world
## Moving things
belt.run                    | B |   9 | Belt hums                           | loop, by itself
belt.rush                   | B |  12 | Netherite belt rushes               | loop, by itself: the fourth tier
belt.put                    | B |  10 | Item laid on a belt                 |
belt.take                   | B |  10 | Item taken off a belt               |
arm.burner                  | B |  18 | Burner arm creaks                   | one swing (the client does it)
arm.swing                   | B |  12 | Swing arm turns                     | one swing
arm.long                    | B |  14 | Long arm turns                      | one swing
arm.quick                   | B |  11 | Quick arm snaps                     | one swing
arm.bulk                    | B |  16 | Bulk arm heaves                     | one swing
pole.on                     | B |  14 | Power pole switched on              |
pole.off                    | B |  14 | Power pole switched off             |
wire.join                   | B |  12 | Wire joined                         | power wires and signal cables
wire.cut                    | B |  12 | Wire cut                            | power wires and signal cables
seep.bubble                 | B |  10 | Oil bubbles                         |
## Tools, plans, notices
tool.place                  | B |  16 | Heavy thing set down                | machines, cars and vehicles
tool.spanner                | B |  14 | Spanner turns                       |
tool.copy                   | P |   8 | Settings copied                     |
tool.paste                  | B |  12 | Settings put on                     |
tool.refuse                 | P |   8 | Won't go                            | something is refused: no room, wrong thing
tool.plate                  | B |  12 | Tuning plate put in                 |
tool.repair                 | P |  18 | Something is mended                 | repair kit on walls, vehicles and train cars
tool.fork                   | P |  14 | Tuning fork rings                   | pitch by the noise here
plan.rustle                 | P |   8 | Plan rustles                        |
tag.on                      | B |  10 | Tag stuck on                        |
tag.off                     | B |  10 | Tag pulled off                      |
notice.research             | M |  16 | Research done                       |
notice.craft                | M |  16 | Crafting done                       | the whole queue of hand crafting is through
notice.craft_step           | M |  16 | Something is put together           | one piece of it is done
notice.alert                | M |  16 | Alert                               | something wants a look
notice.alarm                | M |  16 | Alarm                               | the works are under attack
## Turrets and the long gun
turret.shoot                | B |  32 | Crossbow turret shoots              |
turret.load                 | B |  14 | Clips put in                        |
turret.beam                 | B |  24 | Beam turret burns                   | loop: pitch by its heat
turret.beam_start           | B |  24 | Beam turret lights up               |
turret.flame                | B |  24 | Flame turret roars                  | loop
turret.wagon                | N |  40 | Gun wagon fires                     |
long_gun.load               | B |  24 | Long gun loads                      |
long_gun.fire               | B | 160 | Long gun fires                      |
long_gun.fall               | B |  80 | Shell howls down                    | a second before it lands
long_gun.land               | B |  96 | Shell lands                         | on top of blast.big
post.warn                   | B |  64 | Listening post warns                |
## Guns, charges, armour
gun.repeater                | P |  32 | Repeater fires                      |
gun.scatter                 | P |  48 | Scatter gun fires                   |
gun.launcher                | P |  40 | Blast launcher fires                |
gun.lance                   | P |  20 | Flame lance spits                   |
gun.empty                   | P |  10 | Gun clicks                          |
gun.load                    | P |  12 | Gun is loaded                       |
hit.mark                    | P |   8 | Shot hits                           |
hit.kill                    | P |   8 | Skarn falls                         |
charge.throw                | P |  14 | Something is thrown                 |
charge.set                  | P |  14 | Charge is set                       |
charge.take                 | P |  10 | Charge is taken up                  |
goo.splash                  | P |  22 | Goo splashes                        |
blast.small                 | P |  48 | Blast                               |
blast.big                   | P |  80 | Big blast                           |
blast.ember                 | P | 192 | Ember shell goes off                |
suit.zap                    | P |  18 | Zapper crackles                     |
suit.pulse                  | P |  24 | Pulse thuds                         |
suit.lava_step              | P |  14 | Lava crusts over                    | a step on lava with the Cinder Lining
suit.echo_sight             | P |  24 | Echo sight rings                    | the tuning fork is struck and answers through rock
suit.shield                 | P |  16 | Shield holds                        |
suit.shield_break           | P |  20 | Shield gives out                    |
suit.plug_in                | P |  10 | Plug-in goes in                     |
suit.plug_out               | P |  10 | Plug-in comes out                   |
hopper.butt                 | P |  12 | Tin hopper butts                    |
hopper.done                 | P |  12 | Tin hopper runs down                |
## Vehicles
vehicle.buggy               | N |  32 | Buggy rattles                       | loop
vehicle.crawler             | N |  40 | Crawler growls                      | loop
vehicle.walker              | N |  28 | Walker hums                         | loop
vehicle.get_in              | N |  14 | Hatch closes                        |
vehicle.stow                | N |  14 | Vehicle folds up                    |
vehicle.start               | N |  20 | Engine starts                       |
vehicle.stall               | N |  20 | Engine dies                         |
vehicle.skid                | N |  18 | Wheels slide                        |
vehicle.bump                | N |  24 | Vehicle bumps                       |
vehicle.hit                 | N |  22 | Vehicle is hit                      |
vehicle.break               | N |  36 | Vehicle breaks down                 |
vehicle.crush               | N |  24 | Stone is crushed                    | vehicles and trains that run over Skarn
vehicle.cannon              | N |  80 | Crawler cannon fires                |
vehicle.step                | N |  28 | Walker steps                        |
## Trains
train.roll                  | N |  40 | Train rolls                         | loop
train.rush                  | N |  56 | Train rushes                        | loop: high speed
train.brake                 | N |  32 | Train brakes                        | loop
train.burn                  | N |  22 | Train car burns                     | loop: a badly hurt car smokes
train.chuff                 | N |  40 | Engine puffs                        | one beat of its pistons, in time with the wheels
train.clack                 | N |  24 | Wheels clack                        | a pair of wheels goes over a joint
train.steam                 | N |  24 | Engine lets off steam               | it sets off or has stopped
train.whistle               | N | 128 | Train whistles                      | crossings, portals, leaving a station
train.couple                | N |  18 | Cars are coupled                    |
train.uncouple              | N |  18 | Cars are uncoupled                  |
train.hit                   | N |  26 | Train car is hit                    |
train.break                 | N |  64 | Train car breaks up                 |
train.portal                | N |  40 | Train goes through a portal         | once for each car, both sides
rail.signal                 | B |  14 | Rail signal drops                   |
rail.switch                 | B |  14 | Rails are switched                  |
## Drones
drone.fly                   | N |  20 | Drone buzzes                        | loop, by itself
drone.tower                 | B |  18 | Drone tower charges                 | loop, by itself
drone.claw                  | N |  12 | Drone grabs                         | takes up or puts down
drone.give                  | P |  12 | Drone delivers                      | to a player
drone.tower_put             | B |  12 | Drone put into its tower            |
## The Skarn
skarn.chipper.step          | H |  14 | Chipper skitters                    |
skarn.chipper.idle          | H |  16 | Chipper chitters                    |
skarn.chipper.strike        | H |  16 | Chipper winds up                    | starts its blow
skarn.chipper.land          | H |  16 | Chipper bites                       | the blow lands, the stone flies
skarn.chipper.hurt          | H |  18 | Chipper chips                       |
skarn.chipper.death         | H |  20 | Chipper falls apart                 |
skarn.ram.step              | H |  24 | Ram stamps                          |
skarn.ram.idle              | H |  24 | Ram grumbles                        |
skarn.ram.strike            | H |  32 | Ram charges                         | starts its blow
skarn.ram.land              | H |  36 | Ram slams                           | the blow lands, the stone flies
skarn.ram.hurt              | H |  26 | Ram cracks                          |
skarn.ram.death             | H |  32 | Ram falls apart                     |
skarn.lobber.step           | H |  20 | Lobber treads                       |
skarn.lobber.idle           | H |  24 | Lobber mutters                      |
skarn.lobber.strike         | H |  24 | Lobber winds up                     | starts its blow
skarn.lobber.land           | H |  28 | Lobber throws                       | the blow lands, the stone flies
skarn.lobber.hurt           | H |  24 | Lobber cracks                       |
skarn.lobber.death          | H |  28 | Lobber falls apart                  |
skarn.monolith.step         | H |  56 | Monolith treads                     |
skarn.monolith.idle         | H |  48 | Monolith groans                     |
skarn.monolith.strike       | H |  56 | Monolith lifts its foot             | starts its blow
skarn.monolith.land         | H |  72 | Monolith stamps                     | the blow lands, the stone flies
skarn.monolith.hurt         | H |  36 | Monolith cracks                     |
skarn.monolith.death        | H |  72 | Monolith comes down                 |
skarn.spire.idle            | H |  24 | Spire hums                          |
skarn.spire.strike          | H |  40 | Spire winds up                      |
skarn.spire.land            | H |  48 | Spire throws                        |
skarn.spire.hurt            | H |  28 | Spire cracks                        |
skarn.spire.death           | H |  56 | Spire comes down                    |
skarn.cinder.idle           | H |  20 | Cinder Skarn smoulders              | on top of the kind's own voice
skarn.cinder.strike         | H |  26 | Cinder Skarn flares up              | on top of land, when what it hits is set alight
skarn.cinder.death          | H |  28 | Cinder Skarn goes out               | on top of death
skarn.crumble               | H |  24 | Skarn goes back to rubble           |
skarn.shard                 | H |  36 | Thrown stone shatters               |
skarn.grow                  | H |  36 | Spire pushes out of the ground      |
skarn.quake                 | H |  72 | The ground shakes                   | while a column comes up, every 40 ticks
skarn.rise                  | H | 112 | Skarn break out of the ground       |
skarn.horn                  | H | 192 | A horn of stone                     | an attack sets out
skarn.heard                 | H |  64 | Something has heard you             | the first nest is half full
skarn.horde                 | H |  96 | The ground rumbles                  | loop, by itself: many of them, far off or near
nest.hum                    | H |  18 | Nest hums                           | loop, by itself
nest.stir                   | H |  32 | Nest stirs                          | it wakes, or takes in a lot of noise
nest.hit                    | H |  24 | Nest chips                          |
nest.break                  | H |  56 | Nest bursts                         |
nest.grow                   | H |  32 | A new nest grows                    |
nest.beaten                 | H |  64 | The land falls quiet                | the last nest of a field is gone

## Echo Gate
gate.open                   | B |  32 | Echo gate charges                   | somebody stands in it: it winds up and the veil is there. 1.1 seconds
gate.close                  | B |  24 | Echo gate goes dark                 |
gate.pass                   | B |  40 | Somebody goes through the gate      | at both ends
gate.veil                   | B |  18 | Echo gate shimmers                  | loop: while the veil is up

## The Howler
howl.drink                  | B |  16 | Howler draws breath                 | loop: pitch by how fast it fills
howl.full                   | B |  16 | Howler is full                      | once, when it is ready
howl.shout                  | B | 160 | Howler shouts                       | 1.2 seconds

## The Mother Seam and the Colossus
seam.beat                   | H |  48 | Something beats in the rock         | one beat, every 4 seconds; faster when it is hurt
seam.hit                    | H |  32 | Mother Seam chips                   |
seam.shut                   | H |  48 | Mother Seam grinds shut             |
seam.break                  | H |  96 | Mother Seam breaks open             |
colossus.rise               | H | 192 | Colossus stands up                  | 6 seconds, in one piece
colossus.step               | H |  64 | Colossus treads                     |
colossus.stomp_up           | H |  48 | Colossus lifts its foot             | the warning
colossus.stomp              | H |  96 | Colossus stomps                     |
colossus.sweep_up           | H |  48 | Colossus draws back its arm         | the warning
colossus.sweep              | H |  72 | Colossus sweeps                     |
colossus.rain_up            | H |  64 | Seven pipes ring                    | the warning: one after the other within 1.4 seconds
colossus.rain               | H |  48 | Basalt shatters                     | one shard lands
colossus.roar_up            | H |  96 | Colossus draws breath               | the warning: seven notes that climb within 1.9 seconds
colossus.roar               | H | 192 | Colossus roars                      | 1.4 seconds
colossus.stagger            | H |  72 | Colossus staggers                   |
colossus.sink               | H |  64 | Colossus sinks into the lava        |
colossus.gather             | H |  64 | Colossus gathers stone              |
colossus.hurt               | H |  32 | Colossus cracks                     |
colossus.death              | H | 192 | Colossus comes down                 | 7 seconds, in one piece

## The Stone Guard (step, hurt and death: RAM and MONOLITH a little higher)
guard.wake                  | N |  24 | Stone guard wakes                   |
guard.order                 | N |  16 | Stone guard listens                 | a short fork note; three pitches for three orders
guard.idle                  | N |  20 | Stone guard hums                    | now and then
guard.strike                | N |  28 | Stone guard strikes                 | on top of land()

## The Skyship
ship.burner                 | N |  40 | Burner roars                        | loop: while it rises
ship.props                  | N |  56 | Propellers beat                     | loop: by its speed
ship.wind                   | N |  16 | Wind in the ropes                   | loop: for those on board, by its speed
ship.creak                  | N |  20 | Ropes creak                         | now and then, and when it turns hard
ship.moor                   | N |  36 | Skyship is moored                   | it takes hold of the mast, and lets go
ship.drop                   | N |  28 | Something is dropped                | a charge or a shell leaves the rack
"""

SUBTITLE, RANGE, SLIDER = {}, {}, {}
for _l in TABLE.strip().split('\n'):
    if not _l.strip() or _l.startswith('##'): continue
    _f = [c.strip() for c in _l.split('|')]
    SLIDER[_f[0]], RANGE[_f[0]], SUBTITLE[_f[0]] = _f[1], int(_f[2]), _f[3]

LOUD, MAKE, FILES, LOOPS = {}, {}, {}, set()


def loop(id, lufs):
    """A recipe that fills a Ring (or gives back an array made from it)."""
    def keep(make):
        LOUD[id], MAKE[id], FILES[id] = lufs, make, 1
        LOOPS.add(id)
        return make
    return keep


def sound(id, lufs, files=3):
    """A recipe make(r, i): r the chance of file number i."""
    def keep(make):
        LOUD[id], MAKE[id], FILES[id] = lufs, make, files
        return make
    return keep


def _specs():
    """Din of every machine, from the one place where it stands."""
    with open(os.path.join(HERE, '../../common/src/main/java/io/github/pirut/clamorworks/core/MachineSpec.java'), encoding='utf-8') as f: text = f.read()
    return {m[1].lower(): float(m[2]) for m in re.finditer(r'^ {4}([A-Z_]+)\s*\((?:[^,()]+,){4}\s*([\d.]+),', text, re.M)}


DIN = _specs()


def din(d):
    """How loud a machine is: by its id, or by so much Din if it has none that is written down."""
    return round(-20.5 + 8 * math.log10((DIN[d] if isinstance(d, str) else d) / 1.1), 1)


# ================================================================================================================ machines at work

@loop('machine.burner_drill', din('burner_drill'))
def _(name):
    # One fat iron screw turning into the ground, slowly, over a small fire
    o = Ring(3.2, name)
    turn = o.wave(1 / 0.8, 0.75, power=1.4)
    o.add(o.noise(260, 1500) * turn * o.slow(9, 0.7), 0.55)
    o.add(unit(gravel(o.r, 3.2, 420, 700, 5200, 0.003)) * turn, 2.2)
    o.add(o.noise(60, 240) * o.slow(7, 0.9), 0.4)
    squeal = o.tone(410, [0, 1, 0.3, 0.7, 0.2], 0.02, 6) * np.maximum(0, o.wave(1 / 0.8, 1, 2.2, 6)) * o.slow(12, 0.8)
    o.add(squeal, 0.28)
    for k in range(4):
        o.put(stone(o.r, 0.25, 105 * o.r.uniform(0.9, 1.1), 0.05, 0.5, 1), 0.1 + k * 0.8, 2.0 * o.r.uniform(0.7, 1))
        o.put(metal(o.r, 0.18, 620 * o.r.uniform(0.97, 1.03), 0.05, 0.5), 0.5 + k * 0.8, 0.4)
    return o


@loop('machine.bore', din('bore'))
def _(name):
    # Heavy: a gear box that whines, rock that gives way piece by piece, and every two seconds the whole point comes down
    o = Ring(4.0, name)
    down = o.wave(0.5, 0.8, 1.0, 1.4)
    whine = 1 + 0.5 * down
    o.add(o.tone(52, [0.9, 1, 0.8, 0.9, 0.45, 0.6, 0.25, 0.4, 0.2, 0.25, 0.1, 0.16], 0.006, 4) * whine, 0.95)
    o.add(o.tone(312, [0.8, 0.5, 0.35, 0.2, 0.1], 0.006, 5) * whine * o.slow(3, 0.4), 0.42)
    o.add(o.noise(90, 420) * down * o.slow(11, 0.9), 0.42)
    o.add(o.noise(500, 2600) * down * o.slow(18, 1.2), 0.15)
    o.add(unit(gravel(o.r, 4.0, 170, 420, 3600, 0.006)) * down, 2.6)
    o.often(7, lambda r: stone(r, 0.2, 190 * 2 ** r.uniform(-0.6, 0.9), 0.03, 1.0, 0.5), gain=(0.5, 2.2))
    for k in range(2):
        o.put(stone(o.r, 0.4, 84, 0.10, 0.6, 1.3), 1.0 + k * 2, 5.5)
        o.put(metal(o.r, 0.4, 236, 0.11, 0.6), 1.01 + k * 2, 2.6)
        o.put(metal(o.r, 0.25, 330, 0.05, 0.5), 1.62 + k * 2, 1.0)
    return soft(unit(o.x), 1.2)


@loop('machine.arc_kiln', din('arc_kiln'))
def _(name):
    # A lightning arc: a torn buzz, twice as fast as the mains, that spits
    o = Ring(3.6, name)
    gate = np.clip(o.slow(14, 1.6) - 0.35, 0, 2)
    f = o.whole(100)
    saw = 2 * ((f * o.t) % 1) - 1
    o.add(around(np.sign(saw) * np.abs(saw) ** 6, 180, 5200) * gate, 2.2)
    o.add(o.noise(1600, 7000) * gate * (0.35 + 0.65 * np.abs(saw) ** 5), 0.32)
    o.add(o.tone(100, [1, 0.6, 0.3, 0.2], 0), 0.25)
    o.add(o.noise(50, 330) * o.slow(5, 0.6), 0.45)
    o.often(7, lambda r: unit(hiss(r, 0.05, 900, 9000) * decay(0.05, r.uniform(0.002, 0.008), 0.0002)), gain=(0.4, 2.2))
    return o


def hammer(name, period, hits, metalled, pitch, ring, bright, body, saw, tick):
    """A fabricator: a hammer that comes down once a turn on what lies on the table, a saw at its side, gears."""
    o = Ring(period * hits, name)
    o.add(o.noise(70, 300) * o.slow(4, 0.4), 0.10)
    o.add(o.tone(saw[0], [1, 0.5, 0.4, 0.2, 0.15], 0.01, 5), 0.08)
    for k in range(hits):
        at, hit = k * period, period * 0.42
        v = o.r.uniform(0.8, 1)
        if metalled: o.put(metal(o.r, ring * 4, pitch * o.r.uniform(0.985, 1.015), ring, bright, hit=0.7), at + hit, 1.5 * v)
        o.put(stone(o.r, 0.3, body, 0.05, 0.6, 1.2) if not metalled else thump(0.25, body * 1.6, body * 0.8, 0.045), at + hit, 2.2 * v)
        # The hand lets go and the thing is turned over
        o.put(wood(o.r, 0.15, 420 * o.r.uniform(0.9, 1.1), 0.02), at + hit + period * 0.16, 0.45 * v)
        stroke = period * 0.24
        o.put(sweep(o.r, stroke, saw[1], saw[1] * 1.7, 0.5) * swell(stroke, stroke * 0.4, 0, stroke * 0.5), at + period * 0.68, saw[2])
        for j in range(tick): o.put(metal(o.r, 0.06, 1900 * o.r.uniform(0.95, 1.05), 0.008, 0.5), at + period * (j + 0.3) / tick, 0.16 * o.r.uniform(0.5, 1))
    return o


@loop('machine.stone_fabricator', din('stone_fabricator'))
def _(name): return hammer(name, 2.4, 2, False, 0, 0, 0, 190, (48, 1100, 0.10), 4)


@loop('machine.iron_fabricator', din('iron_fabricator'))
def _(name): return hammer(name, 1.8, 2, True, 455, 0.11, 0.55, 88, (60, 1700, 0.13), 6)


@loop('machine.diamond_fabricator', din('diamond_fabricator'))
def _(name): return hammer(name, 1.2, 3, True, 760, 0.17, 0.75, 104, (95, 2800, 0.16), 8)


@loop('machine.mixer', din('mixer'))
def _(name):
    # A paddle through a full copper cauldron: slop, suds, and the rim that answers
    o = Ring(3.0, name)
    push = o.wave(1 / 0.75, 0.8, power=1.5)
    o.add(o.noise(170, 750) * push * o.slow(7, 0.9), 0.75)
    o.add(o.noise(900, 3600) * push ** 2 * o.slow(16, 1.1), 0.22)
    o.add(o.tone(46, [1, 0.7, 0.3, 0.3, 0.1], 0.01, 3), 0.42)
    o.often(13, lambda r: bubble(0.14, r.uniform(150, 620), 0.7, r.uniform(0.015, 0.04)), gain=(0.2, 1.1))
    for k in range(4): o.put(metal(o.r, 0.4, 208, 0.09, 0.4, hit=0.3), 0.3 + k * 0.75, 0.55 * o.r.uniform(0.6, 1))
    return o


@loop('machine.still', din('still'))
def _(name):
    # Fat bubbles in a closed kettle, slow and hollow, a fire under it, and the drip into the barrel
    o = Ring(4.5, name)
    o.add(o.noise(70, 300) * o.slow(8, 1.0), 0.28)
    o.often(9, lambda r: band(bubble(0.26, r.uniform(95, 260), 0.8, r.uniform(0.035, 0.07)), None, 1100), gain=(0.8, 2.6))
    o.often(9, lambda r: bubble(0.1, r.uniform(330, 620), 0.6, 0.02), gain=(0.1, 0.5))
    o.often(5, lambda r: unit(hiss(r, 0.03, 700, 6000) * decay(0.03, 0.003, 0.0002)), gain=(0.1, 0.5))
    for k in range(3):
        o.put(mix(bubble(0.14, 900 * o.r.uniform(0.9, 1.15), 0.9, 0.022), (bubble(0.12, 560, 0.5, 0.024), 0.03)), 1.4 + k * 1.5, 1.8)
        o.put(unit(hiss(o.r, 0.5, 1500, 6000) * swell(0.5, 0.15, 0.05)), 0.7 + k * 1.5, 0.22)
    return o


@loop('machine.intake_pump', din('intake_pump'))
def _(name):
    # A village pump: the handle creaks, the water falls into the trough
    o = Ring(3.2, name)
    pour = o.wave(1 / 1.6, 0.85, 0.4, 1.3)
    o.add(o.noise(500, 3800) * pour * o.slow(25, 0.9), 0.5)
    o.often(34, lambda r: bubble(0.07, r.uniform(420, 1700), 0.6, r.uniform(0.006, 0.016)), gain=(0.1, 0.8))
    for k in range(2):
        o.put(wood(o.r, 0.16, 240, 0.03), 0.05 + k * 1.6, 1.3)
        t = axis(0.28)
        creak = np.sign(np.sin(TAU * (34 * t + 60 * t * t))) * swell(0.28, 0.08, 0.05)
        o.put(band(creak, 500, 1900), 0.55 + k * 1.6, 0.5)
    return o


@loop('machine.seep_jack', din('seep_jack'))
def _(name):
    # A bucket chain out of a well of oil: links over an iron wheel, a groan, thick gulps
    o = Ring(4.0, name)
    o.add(o.noise(60, 380) * o.slow(6, 0.8), 0.16)
    groan = o.tone(128, [1, 0.6, 0.8, 0.3, 0.4, 0.1, 0.2], 0.03, 2) * o.wave(0.5, 1, 1.2, 3)
    o.add(groan, 0.5)
    for k in range(24):
        o.put(metal(o.r, 0.14, 540 * o.r.uniform(0.9, 1.12), 0.028, 0.55), k / 6 + o.r.uniform(-0.012, 0.012), o.r.uniform(0.5, 1.2))
    for k in range(8):
        o.put(band(bubble(0.32, o.r.uniform(85, 140), 1.1, 0.08), None, 800), 0.2 + k / 2, o.r.uniform(1.4, 2.4))
        o.put(metal(o.r, 0.3, 265 * o.r.uniform(0.96, 1.04), 0.07, 0.5), 0.02 + k / 2, 1.3)
    return o


@loop('machine.boiler', din('boiler'))
def _(name):
    # A fire under a great deal of water
    o = Ring(4.2, name)
    o.add(o.noise(60, 260) * o.slow(9, 1.3), 0.6)
    o.add(o.noise(300, 1200) * o.slow(14, 1.3), 0.12)
    o.often(34, lambda r: band(bubble(0.1, r.uniform(200, 900), 0.5, r.uniform(0.008, 0.02)), None, 2200), gain=(0.1, 0.7))
    o.often(6, lambda r: unit(hiss(r, 0.04, 800, 7000) * decay(0.04, r.uniform(0.002, 0.006), 0.0002)), gain=(0.2, 1.1))
    o.add(o.noise(2800, 7500) * o.wave(1 / 1.05, 0.9, power=3), 0.2)
    return o


@loop('machine.steam_engine', din('steam_engine'))
def _(name):
    # Two beats of steam to a turn of the wheel, the rod that knocks at each end
    o = Ring(4.0, name)
    o.add(o.noise(50, 190), 0.16)
    for k in range(4):
        v = 1 if k % 2 == 0 else 0.8
        puff = hiss(o.r, 0.42, 180, 2100) * points(0.42, [(0, 0), (0.02, 1), (0.1, 0.5), (0.42, 0)]) ** 1.3
        o.put(unit(puff), k + 0.08, 1.9 * v)
        o.put(hiss(o.r, 0.3, 2500, 7000) * swell(0.3, 0.02, 0.02), k + 0.09, 0.10 * v)
        o.put(thump(0.3, 120, 52, 0.07), k + 0.06, 1.8 * v)
        o.put(metal(o.r, 0.2, 340 * (1 if k % 2 else 1.12), 0.04, 0.5), k + 0.55, 0.6)
        o.put(wood(o.r, 0.12, 300, 0.02), k + 0.62, 0.3)
    return o


@loop('machine.flywheel', din('flywheel'))
def _(name):
    # Glass cells full of charge: a mains hum that swims, and now and then a tick
    o = Ring(4.0, name)
    o.add(o.tone(100, [1, 0.7, 0.28, 0.4, 0.1, 0.22, 0.05, 0.12], 0.002, 2) * o.slow(1.5, 0.25), 0.8)
    o.add(o.tone(101, [0.5, 0.4, 0, 0.3, 0, 0.14], 0.002, 2), 0.5)
    o.add(o.noise(1200, 5200) * np.abs(np.sin(TAU * o.whole(50) * o.t)) ** 3, 0.12)
    o.often(1.5, lambda r: metal(r, 0.1, 1500, 0.012, 0.5), gain=(0.2, 0.5))
    return o


@loop('machine.reckoner', din('reckoner'))
def _(name):
    # A clockwork over a big book: ticks, the card that is punched, the page that turns
    o = Ring(6.0, name)
    o.add(o.noise(90, 400), 0.02)
    for k in range(24):
        f = 2300 if k % 2 == 0 else 1850
        o.put(mix((metal(o.r, 0.05, f * o.r.uniform(0.985, 1.015), 0.006, 0.45), 0, 1), (wood(o.r, 0.05, f / 3, 0.008), 0, 0.7)), k / 4, o.r.uniform(0.4, 0.6))
    for k in range(2):
        for j in range(4): o.put(mix(wood(o.r, 0.08, 640, 0.012), (metal(o.r, 0.06, 980, 0.01, 0.4), 0.004, 0.6)), 0.5 + k * 3 + j * 0.11, 0.9)
        o.put(sweep(o.r, 0.34, 1400, 3600, 0.9) * points(0.34, [(0, 0), (0.05, 0.5), (0.16, 0.25), (0.25, 1), (0.34, 0)]), 1.5 + k * 3, 0.42)
    return o


@loop('machine.tuning_mast', din('tuning_mast'))
def _(name):
    # A tuning fork as tall as a house, always just struck: two tones a little apart
    o = Ring(4.0, name)
    for f, a in ((147, 0.6), (147.75, 0.6), (294, 0.5), (295, 0.35), (588, 0.13), (441, 0.25), (441.5, 0.2), (1838, 0.05)):
        o.add(np.sin(TAU * o.whole(f) * o.t + o.r.uniform(0, TAU)) * o.wave(0.5, 0.35, o.r.uniform(0, TAU)), a)
    o.add(o.noise(250, 1300) * o.wave(0.5, 0.6), 0.07)
    for k in range(2): o.put(metal(o.r, 1.2, 588, 0.3, 0.5, (1, 6.27, 17.5), 0.1), k * 2, 0.14)
    return o


@loop('machine.pump', din('pump'))
def _(name):
    # A small motor and the water it pushes
    o = Ring(3.0, name)
    o.add(o.tone(96, [0.7, 1, 0.45, 0.5, 0.2, 0.22, 0.1, 0.08], 0.006, 6), 0.55)
    o.add(o.tone(576, [1, 0.3, 0.1], 0.005, 6) * o.slow(5, 0.3), 0.13)
    o.add(o.noise(350, 1500) * o.slow(12, 0.8), 0.34)
    for k in range(6): o.put(wood(o.r, 0.08, 330, 0.014), k / 2, 0.28)
    return o


@loop('machine.ember_reactor', din(0.45))
def _(name):
    # Heat that can be heard: a slow throb under stone, coals that tick and settle
    o = Ring(5.0, name)
    throb = o.wave(1.2, 0.85, power=1.8)
    o.add(o.noise(40, 160) * throb, 0.7)
    o.add(o.tone(49, [0.8, 1, 0.9, 0.6, 0.55, 0.25, 0.25, 0.12], 0.006, 2) * throb, 1.0)
    o.add(o.noise(260, 900) * o.slow(6, 1.2), 0.07)
    o.often(9, lambda r: unit(hiss(r, 0.05, 500, 5200) * decay(0.05, r.uniform(0.002, 0.009), 0.0002)), gain=(0.1, 1.1))
    o.often(0.8, lambda r: crystal(r, 0.5, r.uniform(900, 1500), 0.12), gain=(0.1, 0.35))
    return o


@loop('reactor.song', din(0.60))
def _(name):
    # Its note: a low D with the fifth and the octaves over it, like glasses that are stroked; each voice is two that beat
    o = Ring(6.0, name)
    for f, a in ((73.42, 0.55), (146.83, 1.0), (220.0, 0.7), (293.66, 0.75), (440, 0.34), (587.33, 0.3), (880, 0.14), (1174.7, 0.10), (1760, 0.05)):
        for d in (-1, 1):
            g = o.whole(f * (1 + d * 0.0013))
            o.add(np.sin(TAU * g * o.t + o.r.uniform(0, TAU)) * o.wave(o.r.integers(1, 4) / 6, 0.45, o.r.uniform(0, TAU)), a * 0.5)
    o.add(o.noise(280, 1200) * o.wave(1 / 3, 0.7), 0.10)
    return o


@loop('machine.heat_exchanger', din('heat_exchanger'))
def _(name):
    # Water that touches something far too hot, behind a valve
    o = Ring(4.0, name)
    o.add(o.noise(1100, 5200) * o.slow(7, 0.7) * o.wave(0.5, 0.5), 0.42)
    o.add(o.noise(120, 520) * o.slow(11, 0.9), 0.5)
    o.often(20, lambda r: bubble(0.06, r.uniform(350, 1300), 0.5, r.uniform(0.006, 0.014)), gain=(0.1, 0.6))
    o.often(1.25, lambda r: metal(r, 0.35, r.uniform(700, 1250), 0.06, 0.55, BAR, 0.2), gain=(0.25, 0.6))
    return o


@loop('machine.turbine', din('turbine'))
def _(name):
    # A great wheel at full speed: a howl with the wind of its blades in it
    o = Ring(4.0, name)
    o.add(o.tone(93, [1, 0.5, 0.35, 0.5, 0.2, 0.15, 0.25], 0.002, 2), 0.55)
    o.add(o.tone(372, [1, 0.55, 0.3, 0.2, 0.12, 0.06], 0.003, 3) * o.slow(2, 0.3), 0.6)
    o.add(o.tone(1209, [1, 0.25], 0.003, 3) * o.slow(4, 0.5), 0.13)
    o.add(o.noise(300, 2400) * o.slow(3, 0.4), 0.55)
    o.add(o.noise(60, 220), 0.5)
    o.add(o.noise(3000, 8000), 0.07)
    return soft(unit(o.x), 1.3)


@loop('machine.great_bell', din('great_bell'))
def _(name):
    # The bell is stroked until it is in tune: its own partials, growing and fading against each other
    o = Ring(6.0, name)
    for f, a in ((65.4, 1), (130.8, 1), (155.6, 0.8), (196, 0.45), (261.6, 0.9), (328, 0.3), (392, 0.35), (545, 0.25), (710, 0.16), (1046, 0.07)):
        for d in (-1, 1): o.add(np.sin(TAU * o.whole(f * (1 + d * 0.0016)) * o.t + o.r.uniform(0, TAU)) * o.wave(o.r.integers(1, 5) / 6, 0.6, o.r.uniform(0, TAU)), a * 0.5)
    rub = o.wave(1 / 2, 0.85, power=2)
    o.add(o.noise(700, 3200) * rub * o.slow(20, 0.8), 0.16)
    o.add(o.noise(60, 260) * rub, 0.5)
    return soft(unit(o.x), 1.2)


@loop('machine.lava_engine', din('lava_engine'))
def _(name):
    # A slow heavy beat: lava is swallowed, something the size of a cow is thrown up and falls back
    o = Ring(4.0, name)
    o.add(o.noise(45, 210) * o.slow(7, 0.8), 0.35)
    o.add(o.noise(300, 1300) * o.slow(12, 1.2), 0.08)
    for k in range(4):
        o.put(thump(0.5, 130, 52, 0.12), k, 3.0)
        o.put(metal(o.r, 0.5, 168, 0.12, 0.55), k + 0.01, 1.7)
        o.put(unit(hiss(o.r, 0.45, 120, 1500) * points(0.45, [(0, 0), (0.03, 1), (0.13, 0.35), (0.45, 0)])), k + 0.05, 1.7)
        for j in range(3): o.put(band(bubble(0.3, o.r.uniform(80, 170), 1.3, 0.07), None, 800), k + 0.47 + j * 0.16, o.r.uniform(1.0, 1.9))
    o.often(4, lambda r: unit(hiss(r, 0.06, 500, 5000) * decay(0.06, r.uniform(0.003, 0.01), 0.0002)), gain=(0.1, 0.6))
    return soft(unit(o.x), 1.2)


@loop('machine.echo_chamber', din('echo_chamber'))
def _(name):
    # A tone is thrown in and comes back, and back, and back
    o = Ring(4.0, name)
    notes = (392, 523.25, 466.16, 587.33)
    for k, f in enumerate(notes):
        hit = mix(crystal(o.r, 0.9, f, 0.22, 0.2, 0.002), (stone(o.r, 0.15, 260, 0.03, 0.5, 0.6), 0, 0.5))
        for j in range(6): o.put(band(hit, None, 7000 * 0.68 ** j + 500), k + j * 0.166, 1.1 * 0.62 ** j)
    o.add(o.tone(98, [1, 0.6, 0.3, 0.25, 0.1], 0.004, 1.5) * o.wave(1, 0.5), 0.42)
    o.add(o.noise(200, 900) * o.wave(1, 0.8, power=2), 0.16)
    return o


@loop('machine.hush_post', -29)
def _(name):
    # A breath drawn in, over and over, that takes the sound of the room with it
    o = Ring(6.0, name)
    for k in range(2):
        b = sweep(o.r, 2.6, 2400, 240, 1.1) * points(2.6, [(0, 0), (1.5, 0.45), (2.3, 1), (2.45, 0.9), (2.6, 0)]) ** 1.5
        o.put(b, k * 3 + 0.1, 0.5)
        o.put(thump(0.4, 90, 48, 0.1, 0.02), k * 3 + 2.6, 0.9)
    o.add(o.tone(62, [1, 0.5, 0.2, 0.1], 0.004, 1) * o.wave(1 / 3, 0.6), 0.22)
    return o


@loop('machine.echo_relay', -30)
def _(name):
    # Voices through a wall that are no voices, and the crystal that carries them
    o = Ring(5.0, name)
    for lo, hi, a in ((380, 620, 0.5), (950, 1350, 0.3), (2200, 2700, 0.14)):
        o.add(o.noise(lo, hi, 4) * np.clip(o.slow(4.5, 1.8) - 0.5, 0, 2), a)
    o.add(o.tone(174.6, [1, 0.25, 0.3, 0.06], 0.003, 1) * o.wave(0.4, 0.6), 0.25)
    for k in range(3): o.put(crystal(o.r, 0.8, (1046.5, 1396.9, 1174.7)[k], 0.2), 0.4 + k * 1.63, 0.35)
    return o


# ================================================================================================================ other loops

@loop('belt.run', -33)
def _(name):
    # Hide over wooden rollers
    o = Ring(3.0, name)
    o.add(o.noise(130, 620) * o.wave(10, 0.45) * o.slow(4, 0.4), 0.8)
    o.add(o.noise(900, 2600) * o.wave(10, 0.7, 0.6, 2), 0.14)
    o.add(o.tone(70, [1, 0.5, 0.25, 0.1], 0.01, 4), 0.3)
    o.often(5, lambda r: wood(r, 0.07, r.uniform(260, 420), 0.012), gain=(0.1, 0.45))
    return o


@loop('turret.beam', -22)
def _(name):
    # Light that burns: a glassy tone that grinds against itself, and sizzling
    o = Ring(3.0, name)
    o.add(o.tone(330, [1, 0.55, 0.5, 0.25, 0.2, 0.1, 0.08], 0.006, 9), 0.5)
    o.add(o.tone(347, [0.8, 0.5, 0.2, 0.2], 0.006, 9), 0.35)
    o.add(o.noise(2200, 7500) * o.slow(30, 1.4), 0.26)
    o.add(o.noise(90, 300), 0.3)
    o.often(12, lambda r: unit(hiss(r, 0.03, 1500, 9000) * decay(0.03, 0.003, 0.0002)), gain=(0.2, 0.9))
    return o


@loop('turret.flame', -19.5)
def _(name):
    # A jet of burning oil: it tears at the air a dozen times a second
    o = Ring(3.0, name)
    tear = o.wave(13, 0.75, power=1.6) * o.slow(5, 0.5)
    o.add(o.noise(70, 380) * tear, 0.9)
    o.add(o.noise(700, 2600) * tear * o.slow(26, 0.9), 0.6)
    o.add(o.noise(3000, 8500) * o.slow(20, 0.8), 0.16)
    return soft(unit(o.x), 1.3)


@loop('vehicle.buggy', -22)
def _(name):
    # One small cylinder, and everything on it that is loose
    o = Ring(2.4, name)
    beats = int(round(17 * 2.4))
    for k in range(beats):
        pop = mix((unit(hiss(o.r, 0.07, 140, 1500) * decay(0.07, 0.011, 0.0008)), 0, 1), (thump(0.08, 170, 75, 0.022), 0, 1.3))
        o.put(pop, k * 2.4 / beats + o.r.uniform(-0.002, 0.002), o.r.uniform(0.65, 1))
    o.add(o.noise(500, 1800) * o.slow(20, 1), 0.07)
    o.often(8, lambda r: metal(r, 0.08, r.uniform(900, 1900), 0.012, 0.5), gain=(0.05, 0.3))
    o.often(4, lambda r: wood(r, 0.08, r.uniform(280, 500), 0.015), gain=(0.1, 0.4))
    return o


@loop('vehicle.crawler', -19.5)
def _(name):
    # A big slow engine, and a chain of iron plates that is laid down and picked up
    o = Ring(3.2, name)
    beats = 32
    for k in range(beats):
        o.put(mix((thump(0.16, 110, 44, 0.045), 0, 1.5), (unit(hiss(o.r, 0.12, 90, 800) * decay(0.12, 0.022, 0.001)), 0, 0.9)), k * 3.2 / beats, 1 if k % 4 == 0 else o.r.uniform(0.55, 0.8))
    o.add(o.noise(60, 320), 0.28)
    for k in range(16): o.put(metal(o.r, 0.16, 385 * o.r.uniform(0.9, 1.1), 0.03, 0.5, hit=0.8), (k + 0.4) * 0.2 + o.r.uniform(-0.012, 0.012), o.r.uniform(0.3, 0.75))
    o.add(o.tone(228, [1, 0.4, 0.3, 0.1], 0.02, 6), 0.09)
    return soft(unit(o.x), 1.4)


@loop('vehicle.walker', -23)
def _(name):
    # A boiler on legs that stands and waits
    o = Ring(4.0, name)
    o.add(o.tone(58, [1, 0.9, 0.5, 0.5, 0.2, 0.2, 0.1], 0.012, 3), 0.6)
    o.add(o.noise(60, 280) * o.wave(2, 0.5), 0.5)
    for k in range(8): o.put(unit(hiss(o.r, 0.2, 250, 1700) * points(0.2, [(0, 0), (0.02, 1), (0.2, 0)]) ** 1.5), k / 2, 0.8 if k % 2 == 0 else 0.5)
    o.often(1, lambda r: metal(r, 0.2, r.uniform(420, 640), 0.05, 0.5), gain=(0.2, 0.5))
    return o


@loop('train.roll', -22.5)
def _(name):
    # Iron wheels on iron rails: a hollow rumble that goes round with them, flat spots that tick
    o = Ring(4.0, name)
    turn = o.wave(3.5, 0.6, power=1.5)
    o.add(o.noise(80, 300) * turn, 0.75)
    o.add(o.tone(112, [1, 0.7, 0.8, 0.3, 0.5, 0.2, 0.3], 0.03, 7) * turn, 0.5)
    o.add(o.noise(420, 1500) * o.wave(7, 0.7) * o.slow(8, 0.6), 0.14)
    for k in range(14): o.put(metal(o.r, 0.14, 520 * o.r.uniform(0.9, 1.1), 0.03, 0.5), k * 4 / 14 + 0.06, 1.1 * o.r.uniform(0.5, 1))
    return o


@loop('train.rush', -19.5)
def _(name):
    # Fast: the air it pushes, rails that sing, and wheels that have become a patter
    o = Ring(4.0, name)
    o.add(o.noise(80, 420) * o.slow(4, 0.4), 0.55)
    o.add(o.noise(600, 3200) * o.wave(12, 0.5) * o.slow(3, 0.5), 0.26)
    for f, a in ((587, 1), (787, 0.8), (1180, 0.8), (1710, 0.5), (2344, 0.3)): o.add(o.tone(f, [1, 0.3], 0.012, 8) * o.slow(3, 1.2), 0.17 * a)
    for k in range(24):
        for j in range(2): o.put(metal(o.r, 0.09, 430 * o.r.uniform(0.95, 1.05), 0.018, 0.5, hit=0.9), k / 6 + j * 0.05, 1.5 - 0.5 * j)
    return o


@loop('train.brake', -22)
def _(name):
    # Blocks on wheels: a squeal of several pitches that never quite holds, and grinding
    o = Ring(3.0, name)
    rough = o.slow(28, 1.0)
    for f, a in ((1460, 1), (1935, 0.6), (2290, 0.7), (3310, 0.3)): o.add(o.tone(f, [1, 0.25], 0.008, 20) * rough * o.slow(3, 1.0), 0.22 * a)
    o.add(o.noise(700, 3400) * rough, 0.3)
    o.add(o.noise(90, 420) * o.slow(12, 0.6), 0.7)
    return o


@loop('train.burn', -26)
def _(name):
    # Planks that burn: mostly the cracking
    o = Ring(3.6, name)
    o.add(o.noise(90, 380) * o.slow(6, 1.5), 0.28)
    o.often(15, lambda r: unit(hiss(r, 0.05, 700, 8000) * decay(0.05, r.uniform(0.002, 0.012), 0.0002)), gain=(0.2, 2.6))
    o.often(5, lambda r: wood(r, 0.1, r.uniform(300, 900), 0.018), gain=(0.3, 1.6))
    return o


@loop('drone.fly', -27)
def _(name):
    # Four wooden blades, none as fast as the next
    o = Ring(2.5, name)
    for f in (141, 148.5, 155, 163):
        o.add(o.tone(f, [0.8, 1, 0.6, 0.45, 0.35, 0.2, 0.15, 0.08], 0.014, 5), 0.28)
    o.add(o.noise(600, 3200) * o.wave(37, 0.6) * o.slow(6, 0.4), 0.28)
    return o


@loop('drone.tower', din(0.40))
def _(name):
    o = Ring(4.0, name)
    o.add(o.tone(75, [1, 0.6, 0.5, 0.35, 0.15, 0.2], 0.004, 2) * o.wave(0.5, 0.4), 0.6)
    o.add(o.noise(1500, 5000) * np.abs(np.sin(TAU * o.whole(50) * o.t)) ** 4 * o.wave(0.5, 0.6), 0.14)
    for k in range(8): o.put(mix(wood(o.r, 0.07, 520, 0.011), (metal(o.r, 0.06, 1400, 0.01, 0.4), 0, 0.4)), k / 2, 0.45 if k % 4 else 0.8)
    for k in range(2): o.put(wood(o.r, 0.25, 170, 0.05), 1.1 + k * 2, 0.9)
    return o


@loop('skarn.horde', -18)
def _(name):
    # Hundreds of feet of stone: no step of its own can be heard, only that it never stops
    o = Ring(6.0, name)
    o.add(o.noise(28, 130) * o.slow(3, 0.7), 1.3)
    o.often(34, lambda r: band(stone(r, 0.22, 70 * 2 ** r.uniform(-0.5, 1.3), 0.045, 0.6, 1.2), None, 750), gain=(0.4, 2.4))
    o.often(12, lambda r: band(stone(r, 0.12, 320 * 2 ** r.uniform(-0.6, 0.8), 0.016, 1, 0.2), None, 2400), gain=(0.1, 0.7))
    o.add(unit(gravel(o.r, 6.0, 500, 300, 2200, 0.004)) * o.slow(4, 0.9), 1.1)
    return soft(unit(o.x), 1.5)


@loop('nest.hum', -29)
def _(name):
    # Crystal in the dark: low, and not quite in tune with itself
    o = Ring(6.0, name)
    for f, a in ((92.5, 1), (138.6, 0.6), (196, 0.45), (370, 0.25), (554, 0.12), (1318, 0.05)):
        for d in (-1, 1): o.add(np.sin(TAU * o.whole(f * (1 + d * 0.0022)) * o.t + o.r.uniform(0, TAU)) * o.wave(o.r.integers(1, 4) / 6, 0.7, o.r.uniform(0, TAU)), a * 0.5)
    o.add(o.noise(60, 220) * o.slow(1.5, 0.8), 0.3)
    o.often(1.2, lambda r: crystal(r, 0.6, r.choice([1108.7, 1318.5, 1661.2]) * r.uniform(0.99, 1.01), 0.14), gain=(0.05, 0.28))
    o.often(1.5, lambda r: stone(r, 0.1, r.uniform(300, 700), 0.014), gain=(0.05, 0.25))
    return o


# ================================================================================================================ machines, moments

@sound('reactor.tune', -19, 1)
def _(r, i):
    x = mix(*[(partials(2.6, [f * (1 + d * 0.0013)], [a], [1.1 - 0.0004 * f], r, 0, 0.12), 0.09 * k, 1)
              for k, (f, a) in enumerate(((146.83, 1), (220, 0.8), (293.66, 0.8), (440, 0.45), (587.33, 0.3), (880, 0.15))) for d in (-1, 1)])
    return mix(unit(x), (thump(0.5, 80, 40, 0.15, 0.01), 0, 0.5), (unit(hiss(r, 1.2, 400, 2200) * swell(1.2, 0.3, 0.1)), 0, 0.10))


@sound('reactor.alarm', -15.5, 2)
def _(r, i):
    # A fire bell struck twice, hard
    a = metal(r, 0.5, 830, 0.16, 0.8, (1, 1.48, 2.09, 2.56, 3.4, 4.1, 5.2), 0.6)
    return soft(unit(mix(a, (metal(r, 0.45, 835, 0.14, 0.8, (1, 1.48, 2.09, 2.56, 3.4, 4.1, 5.2), 0.6), 0.13, 0.9), (thump(0.1, 300, 180, 0.02), 0, 0.6))), 1.8)


@sound('reactor.crack', -10, 1)
def _(r, i):
    snap = unit(hiss(r, 0.5, 200, 9000) * decay(0.5, 0.03, 0.0003))
    boom = mix(thump(1.8, 95, 26, 0.42), (unit(hiss(r, 1.8, 30, 500) * decay(1.8, 0.35, 0.004)), 0, 1.0))
    plates = mix(*[(metal(r, 1.0, r.uniform(180, 420), 0.22, 0.6), r.uniform(0, 0.25), r.uniform(0.3, 0.7)) for _ in range(5)])
    steam = unit(hiss(r, 2.0, 1400, 7000) * points(2.0, [(0, 0), (0.15, 1), (0.6, 0.6), (2, 0)]))
    return soft(unit(mix(snap, (boom, 0.01, 1.3), (plates, 0.01, 0.6), (chunks(r, 1.3, 26, 260), 0.15, 0.5), (steam, 0.1, 0.25))), 2.2)


@sound('reactor.mend', -23, 2)
def _(r, i):
    a = metal(r, 0.4, 520 * (1, 1.07, 0.95)[i], 0.09, 0.6)
    return mix(a, (metal(r, 0.35, 536 * (1, 1.07, 0.95)[i], 0.08, 0.6), 0.16, 0.7), (thump(0.1, 200, 110, 0.02), 0, 0.6))


@sound('bell.ring', -11, 1)
def _(r, i):
    # Sixty castings in one bell: low C, struck with a beam
    b = bell(r, 7.5, 130.81, 4.6, 0.8)
    knock = mix((thump(0.5, 130, 48, 0.11), 0, 1), (metal(r, 0.7, 411, 0.15, 0.7), 0, 0.5), (wood(r, 0.2, 160, 0.05), 0, 0.6))
    return soft(unit(mix(b, (knock, 0, 0.5))), 1.5)


@sound('bell.far', -24, 1)
def _(r, i):
    # The same bell over the hills: no knock, no high partials
    b = bell(r, 5.0, 130.81, 3.2, 0.3)
    return band(b, 90, 620) * points(5.0, [(0, 0), (0.09, 1), (5, 1)])


@sound('bell.echo', -22, 1)
def _(r, i):
    b = bell(r, 6.0, 130.81, 3.4, 0.5)[::1]
    swellin = points(6.0, [(0, 0), (0.9, 0.35), (1.3, 1), (6, 1)])
    c = crystal(r, 4.0, 523.25, 1.1, 0.05, 0.3)
    return mix(band(b, 80, 1600) * swellin, (c, 1.1, 0.28), (crystal(r, 3.0, 784, 0.8, 0.05, 0.3), 1.8, 0.16))


@sound('bell.cast', -24, 2)
def _(r, i):
    f = 233 * (1, 1.12, 0.94)[i]
    return mix(metal(r, 0.9, f, 0.22, 0.6, (1, 2.0, 2.4, 3.0, 4.2, 5.4), 0.3), (stone(r, 0.25, 140, 0.05, 0.4, 1), 0, 0.7))


@sound('echo.ring', -24, 2)
def _(r, i):
    f = (783.99, 880, 698.46)[i]
    c = mix(crystal(r, 0.7, f, 0.17, 0.25, 0.002), (stone(r, 0.1, 900, 0.012, 0.6, 0.3), 0, 0.5))
    return mix(c, (band(c, None, 3000), 0.13, 0.5), (band(c, None, 1700), 0.26, 0.28), (band(c, None, 1000), 0.39, 0.14))


@sound('echo.send', -27, 2)
def _(r, i):
    f = (659.25, 587.33, 739.99)[i]
    whisper = unit(sweep(r, 0.45, 600, 2600, 0.5) * swell(0.45, 0.3, 0.03))
    return mix((whisper, 0, 0.5), (crystal(r, 0.5, f, 0.1, 0.1), 0.34, 0.8), (crystal(r, 0.4, f * 1.5, 0.08, 0.1), 0.42, 0.45))


# ================================================================================================================ moving things

@sound('belt.put', -30, 2)
def _(r, i):
    return mix(wood(r, 0.12, 210 * r.uniform(0.9, 1.1), 0.02, 0.4), (unit(hiss(r, 0.1, 250, 1800) * decay(0.1, 0.018)), 0, 0.5))


@sound('belt.take', -30, 2)
def _(r, i):
    return mix((unit(sweep(r, 0.1, 500, 1500, 0.8) * swell(0.1, 0.05)), 0, 0.6), (wood(r, 0.1, 330 * r.uniform(0.9, 1.1), 0.014, 0.4), 0.05, 0.8))


@sound('arm.burner', -25.5, 3)
def _(r, i):
    # Dry wood and a cough of smoke
    t = axis(0.32)
    f = 46 * r.uniform(0.9, 1.15)
    creak = np.sign(np.sin(TAU * np.cumsum(f * (1 + 1.1 * np.sin(TAU * 1.4 * t + r.uniform(0, 1))) + 0 * t) / SR)) * swell(0.32, 0.1, 0.08)
    puff = unit(hiss(r, 0.25, 160, 1500) * decay(0.25, 0.05, 0.006))
    return mix((unit(band(creak, 380, 1700)), 0.03, 0.55), (puff, 0, 0.9), (wood(r, 0.16, 190, 0.035), 0.3, 1.0))


@sound('arm.swing', -30, 3)
def _(r, i):
    # A small motor, then the hand comes to rest
    k = r.uniform(0.94, 1.06)
    t = axis(0.2)
    f = 150 * k * (1 + 0.8 * np.sin(np.pi * t / 0.2))
    m = np.cumsum(f) / SR
    whirr = (np.sin(TAU * m) + 0.6 * np.sin(2 * TAU * m) + 0.5 * np.sin(3 * TAU * m) + 0.3 * np.sin(5 * TAU * m)) * swell(0.2, 0.04, 0.08)
    return mix((unit(whirr), 0, 0.45), (unit(hiss(r, 0.2, 700, 3000) * swell(0.2, 0.05, 0.06)), 0, 0.16), (metal(r, 0.12, 620 * k, 0.018, 0.5), 0.19, 0.8), (wood(r, 0.1, 260, 0.02), 0.19, 0.7))


@sound('arm.long', -28, 3)
def _(r, i):
    k = r.uniform(0.94, 1.06)
    t = axis(0.34)
    f = 98 * k * (1 + 0.6 * np.sin(np.pi * t / 0.34))
    m = np.cumsum(f) / SR
    whirr = (np.sin(TAU * m) + 0.8 * np.sin(2 * TAU * m) + 0.5 * np.sin(3 * TAU * m) + 0.35 * np.sin(5 * TAU * m)) * swell(0.34, 0.07, 0.14)
    return mix((unit(whirr), 0, 0.5), (unit(hiss(r, 0.34, 450, 2200) * swell(0.34, 0.1, 0.1)), 0, 0.18), (metal(r, 0.2, 395 * k, 0.03, 0.5), 0.32, 0.8), (wood(r, 0.1, 180, 0.03), 0.32, 0.8))


@sound('arm.quick', -31, 4)
def _(r, i):
    # Two springs let go
    k = r.uniform(0.93, 1.07)
    t = axis(0.1)
    twang = np.sin(TAU * np.cumsum(520 * k * (1 + 0.5 * np.exp(-t / 0.02))) / SR) * decay(0.1, 0.022)
    return mix((twang, 0, 0.5), (unit(sweep(r, 0.08, 1200, 3200, 0.7) * swell(0.08, 0.03)), 0, 0.35), (metal(r, 0.09, 1050 * k, 0.012, 0.5), 0.07, 0.8))


@sound('arm.bulk', -27, 3)
def _(r, i):
    # A heavy hand pushed by water under pressure
    k = r.uniform(0.95, 1.05)
    hyd = unit(hiss(r, 0.3, 300, 1500) * swell(0.3, 0.05, 0.14))
    t = axis(0.3)
    m = np.cumsum(66 * k * (1 + 0.5 * t / 0.3)) / SR
    low = (np.sin(TAU * m) + 0.7 * np.sin(2 * TAU * m) + 0.5 * np.sin(4 * TAU * m)) * swell(0.3, 0.05, 0.16)
    return mix((hyd, 0, 0.5), (unit(low), 0, 0.5), (thump(0.2, 120, 60, 0.04), 0.27, 1.0), (metal(r, 0.25, 270 * k, 0.045, 0.5), 0.27, 0.7))


@sound('pole.on', -24, 2)
def _(r, i):
    hum = partials(0.5, [100, 200, 300, 500, 700], [1, 0.8, 0.5, 0.4, 0.2], [0.16] * 5, r, 0, 0.03)
    return mix(metal(r, 0.1, 900, 0.014, 0.5), (wood(r, 0.1, 340, 0.02), 0, 0.8), (unit(hum), 0.02, 0.6), (unit(hiss(r, 0.05, 2000, 8000) * decay(0.05, 0.006)), 0.015, 0.4))


@sound('pole.off', -25, 2)
def _(r, i):
    t = axis(0.4)
    m = np.cumsum(140 * np.exp(-t / 0.16) + 30) / SR
    sag = (np.sin(TAU * m) + 0.6 * np.sin(2 * TAU * m) + 0.4 * np.sin(4 * TAU * m)) * decay(0.4, 0.12, 0.004)
    return mix(wood(r, 0.12, 240, 0.026), (metal(r, 0.1, 640, 0.014, 0.5), 0, 0.7), (unit(sag), 0.01, 0.7))


@sound('wire.join', -25, 2)
def _(r, i):
    # A taut wire is hooked in
    k = (1, 1.1, 0.93)[i]
    pluck = partials(0.35, 210 * k * np.array([1, 2.003, 3.01, 4.03, 5.06, 7.1]), [1, 0.7, 0.55, 0.4, 0.28, 0.15], [0.09, 0.07, 0.05, 0.04, 0.03, 0.02], r)
    return mix(unit(pluck) * 0.8, (metal(r, 0.1, 1250 * k, 0.014, 0.6), 0, 0.8), (metal(r, 0.1, 1500 * k, 0.014, 0.6), 0.07, 0.6))


@sound('wire.cut', -25, 2)
def _(r, i):
    k = (1, 1.08, 0.94)[i]
    snip = mix(metal(r, 0.08, 1700 * k, 0.010, 0.7), (metal(r, 0.08, 1950 * k, 0.010, 0.7), 0.035, 0.9))
    t = axis(0.25)
    slack = np.sin(TAU * np.cumsum(330 * k * np.exp(-t / 0.1) + 60) / SR) * decay(0.25, 0.05)
    return mix(snip, (slack, 0.04, 0.6), (unit(hiss(r, 0.05, 1500, 8000) * decay(0.05, 0.006)), 0.035, 0.5))


@sound('seep.bubble', -30, 3)
def _(r, i):
    b = mix(*[(bubble(0.25, r.uniform(80, 190), 1.0, 0.05), 0.11 * j * r.uniform(0.7, 1.3), r.uniform(0.5, 1)) for j in range(1 + i % 3)])
    return mix(unit(b), (unit(hiss(r, 0.05, 300, 1600) * decay(0.05, 0.008)), 0.06, 0.15))


# ================================================================================================================ tools, plans, notices

@sound('tool.place', -21.5, 2)
def _(r, i):
    return mix(stone(r, 0.35, 92 * r.uniform(0.92, 1.08), 0.06, 0.5, 1.3), (metal(r, 0.35, 250 * r.uniform(0.95, 1.05), 0.06, 0.45), 0.012, 0.55), (chunks(r, 0.25, 6, 500), 0.05, 0.25))


@sound('tool.spanner', -24, 2)
def _(r, i):
    # The nut gives with a ratchet
    k = (1, 1.06, 0.95)[i]
    return mix(*[(metal(r, 0.09, 1150 * k * r.uniform(0.98, 1.02), 0.012, 0.55), 0.045 * j, 0.45 + 0.1 * j) for j in range(4)], (metal(r, 0.25, 640 * k, 0.05, 0.6), 0.19, 1.0), (thump(0.08, 220, 130, 0.016), 0.19, 0.5))


@sound('tool.copy', -26, 2)
def _(r, i):
    # A rubber stamp is inked
    return mix(wood(r, 0.1, 430, 0.016), (unit(sweep(r, 0.14, 2600, 1100, 0.8) * swell(0.14, 0.03)), 0.05, 0.4), (wood(r, 0.1, 560, 0.014), 0.16, 0.7))


@sound('tool.paste', -24, 2)
def _(r, i):
    # and comes down
    return mix(thump(0.14, 190, 85, 0.03), (wood(r, 0.12, 300, 0.022), 0, 0.9), (unit(hiss(r, 0.1, 300, 2600) * decay(0.1, 0.014)), 0, 0.5), (metal(r, 0.1, 880, 0.014, 0.5), 0.07, 0.4))


@sound('tool.refuse', -25, 2)
def _(r, i):
    # Two flat knocks: no
    f = (150, 142)[i]
    k = mix(wood(r, 0.1, f, 0.03, 0.5), (stone(r, 0.1, 260, 0.014, 0.5, 0.4), 0, 0.5))
    return mix(k, (k * 0.9, 0.12))


@sound('tool.plate', -24, 2)
def _(r, i):
    k = (1, 1.06, 0.95)[i]
    return mix((unit(sweep(r, 0.12, 900, 2400, 0.6) * swell(0.12, 0.08)), 0, 0.25), (metal(r, 0.5, 880 * k, 0.12, 0.65, BAR, 0.3), 0.1, 0.8), (wood(r, 0.1, 300, 0.02), 0.1, 0.7))


@sound('tool.repair', -22, 2)
def _(r, i):
    # Three quick taps and a wipe
    k = (1, 1.07, 0.94)[i]
    return mix(*[(mix(metal(r, 0.2, 560 * k * (1 + 0.03 * j), 0.035, 0.5), (stone(r, 0.1, 210, 0.02, 0.5, 0.8), 0, 0.7)), 0.11 * j, 0.8 + 0.1 * j) for j in range(3)],
               (unit(hiss(r, 0.2, 800, 3600) * swell(0.2, 0.06)), 0.33, 0.14))


@sound('tool.fork', -24, 1)
def _(r, i):
    # The one pure tone here; what makes it a fork is the clang at the start and the knuckle
    x = partials(1.9, [440, 440.9, 880, 2759, 7700], [1, 0.6, 0.12, 0.35, 0.1], [0.75, 0.75, 0.3, 0.09, 0.02], r, 0, 0.002)
    return mix(unit(x), (wood(r, 0.08, 700, 0.01), 0, 0.5), (metal(r, 0.15, 1480, 0.02, 0.5), 0, 0.3))


@sound('plan.rustle', -26, 2)
def _(r, i):
    x = mix(*[(sweep(r, 0.12, 1500 * r.uniform(0.8, 1.3), 4200 * r.uniform(0.7, 1.2), 0.9) * swell(0.12, 0.04), 0.07 * j * r.uniform(0.8, 1.2), r.uniform(0.4, 1)) for j in range(4)])
    return mix(unit(x), (unit(gravel(r, 0.32, 260, 1500, 7000, 0.002)), 0, 0.5), (unit(hiss(r, 0.06, 250, 900) * decay(0.06, 0.012)), 0.24, 0.5))


@sound('tag.on', -25, 2)
def _(r, i):
    return mix(wood(r, 0.1, 360, 0.018), (wood(r, 0.1, 480, 0.014), 0.085, 0.8), (unit(hiss(r, 0.06, 900, 5000) * decay(0.06, 0.01)), 0, 0.3))


@sound('tag.off', -26, 2)
def _(r, i):
    rip = gravel(r, 0.16, 900, 900, 5200, 0.002) * points(0.16, [(0, 0.2), (0.13, 1), (0.16, 0)])
    return mix((rip, 0, 0.9), (wood(r, 0.09, 420, 0.014), 0.14, 0.6))


@sound('notice.research', -20, 1)
def _(r, i):
    # The clockwork stops, and three notes on iron bars
    bars = [(metal(r, 1.0, f, 0.24, 0.5, BAR, 0.25, 0.001), 0.10 + 0.13 * k, a) for k, (f, a) in enumerate(((392, 0.8), (523.25, 0.85), (783.99, 1.0)))]
    return mix(wood(r, 0.1, 520, 0.014), (wood(r, 0.1, 640, 0.014), 0.05, 0.8), *bars)


@sound('notice.craft', -24, 1)
def _(r, i):
    return mix((mix(metal(r, 0.4, 587.33, 0.10, 0.5, BAR, 0.4, 0.001), (wood(r, 0.1, 290, 0.02), 0, 0.8)), 0, 0.8), (mix(metal(r, 0.5, 880, 0.14, 0.5, BAR, 0.4, 0.001), (wood(r, 0.1, 340, 0.02), 0, 0.5)), 0.12, 0.9))


@sound('notice.craft_step', -30, 3)
def _(r, i):
    return mix(wood(r, 0.1, 380 * r.uniform(0.9, 1.1), 0.016), (metal(r, 0.1, 820 * r.uniform(0.93, 1.07), 0.016, 0.5), 0.002, 0.6))


@sound('notice.alert', -20, 1)
def _(r, i):
    b = lambda f: metal(r, 0.6, f, 0.14, 0.6, (1, 2.0, 2.95, 4.1, 5.4), 0.4, 0.002)
    return mix(b(523.25), (b(392), 0.16, 0.9))


@sound('notice.alarm', -16.5, 1)
def _(r, i):
    b = lambda f: metal(r, 0.4, f, 0.10, 0.75, (1, 1.52, 2.0, 2.95, 4.1, 5.4), 0.6, 0.002)
    return soft(unit(mix(b(659.25), (b(659.25), 0.12), (b(880), 0.24, 1.1), (b(659.25), 0.42), (b(659.25), 0.54), (b(880), 0.66, 1.1))), 1.5)


# ================================================================================================================ turrets and the long gun

def bow(r, k, heavy):
    """A crossbow: the string, the stock that takes it, the bolt that leaves."""
    t = axis(0.25)
    f = 165 * k * (1 + 0.7 * np.exp(-t / 0.012))
    m = np.cumsum(f) / SR
    string = (np.sin(TAU * m) + 0.7 * np.sin(2 * TAU * m) + 0.5 * np.sin(3.02 * TAU * m) + 0.35 * np.sin(4.05 * TAU * m)) * decay(0.25, 0.045, 0.0006)
    return mix((unit(string), 0, 0.7), (wood(r, 0.15, 230 * k, 0.026), 0, 0.9), (thump(0.15, 170 * k, 75 * k, 0.025), 0, heavy), (metal(r, 0.12, 920 * k, 0.016, 0.5), 0.004, 0.35),
               (unit(sweep(r, 0.16, 3600, 1300, 0.6) * decay(0.16, 0.05, 0.004)), 0.01, 0.35))


@sound('turret.shoot', -18, 4)
def _(r, i):
    # Five bolts right after each other
    k = r.uniform(0.95, 1.05)
    return mix(*[(bow(r, k * r.uniform(0.97, 1.03), 0.6), 0.05 * j, (1, 0.7, 0.75, 0.65, 0.6)[j]) for j in range(3)])


@sound('turret.load', -25, 2)
def _(r, i):
    k = (1, 1.06, 0.94)[i]
    return mix((unit(hiss(r, 0.1, 700, 3000) * swell(0.1, 0.06)), 0, 0.25), (metal(r, 0.12, 700 * k, 0.02, 0.5), 0.07, 0.8), (wood(r, 0.1, 250, 0.02), 0.07, 0.8), (metal(r, 0.12, 980 * k, 0.016, 0.5), 0.17, 0.9))


@sound('turret.beam_start', -21, 2)
def _(r, i):
    t = axis(0.5)
    m = np.cumsum(330 * (0.35 + 0.65 * np.minimum(1, t / 0.28) ** 0.7)) / SR
    tone = (np.sin(TAU * m) + 0.55 * np.sin(2 * TAU * m) + 0.5 * np.sin(3 * TAU * m) + 0.25 * np.sin(5.03 * TAU * m)) * swell(0.5, 0.2, 0.08)
    return mix((metal(r, 0.1, 800, 0.014, 0.5), 0, 0.5), (unit(tone), 0.01, 0.8), (unit(hiss(r, 0.5, 2000, 8000) * swell(0.5, 0.25, 0.05)), 0, 0.3))


@sound('turret.wagon', -16, 3)
def _(r, i):
    # Heavier than the one on the wall, and the car rocks under it
    k = r.uniform(0.80, 0.88)
    shots = [(bow(r, k * r.uniform(0.97, 1.03), 1.0), 0.045 * j, (1, 0.75, 0.8, 0.7)[j]) for j in range(4)]
    return mix(*shots, (metal(r, 0.3, 300, 0.05, 0.45), 0.02, 0.5))


@sound('long_gun.load', -19.5, 2)
def _(r, i):
    # The shell slides in, the breech falls shut
    return mix((unit(hiss(r, 0.35, 400, 2200) * swell(0.35, 0.25)), 0, 0.28), (metal(r, 0.5, 210, 0.10, 0.5), 0.34, 0.9), (thump(0.2, 130, 62, 0.04), 0.34, 1), (metal(r, 0.3, 520, 0.05, 0.5), 0.52, 0.6))


def boom(r, sec, low, tau, crack, rubble, rumble=1.0):
    """A blast: a crack, a push of air, what comes down again. Dry, no valley behind it."""
    a = unit(hiss(r, 0.2, 400, 9000) * decay(0.2, 0.012, 0.0002))
    b = unit(hiss(r, sec, 60, 1100) * decay(sec, tau * 0.7, 0.002))
    c = thump(sec, low * 2.6, low, tau)
    d = unit(hiss(r, sec, 30, 260) * decay(sec, tau * 1.5, 0.012))
    parts = [(a, 0, crack), (b, 0.002, 1.0), (c, 0.001, 1.3), (d, 0.01, rumble)]
    if rubble: parts.append((chunks(r, sec * 0.8, rubble, 330, 0.018), sec * 0.14, 0.3))
    return mix(*parts)


@sound('long_gun.fire', -10, 2)
def _(r, i):
    return soft(unit(mix(boom(r, 1.6, 30, 0.34, 1.2, 0, 1.2), (metal(r, 0.9, 150, 0.22, 0.55), 0.01, 0.6), (unit(hiss(r, 1.0, 900, 5000) * points(1.0, [(0, 0), (0.1, 1), (1, 0)]) ** 2), 0.15, 0.16))), 2.6)


@sound('long_gun.fall', -20, 2)
def _(r, i):
    # It comes down for 24 ticks: a whistle that sinks, with a rush that grows
    t = axis(1.25)
    f = (1500, 1380)[i] * (0.42 ** (t / 1.25))
    m = np.cumsum(f * (1 + 0.006 * np.sin(TAU * 23 * t))) / SR
    return mix((np.sin(TAU * m) + 0.25 * np.sin(2 * TAU * m)) * points(1.25, [(0, 0), (0.25, 0.35), (1.15, 1), (1.25, 0)]) * 0.5,
               (unit(sweep(r, 1.25, 2600, 700, 0.9) * points(1.25, [(0, 0), (0.6, 0.3), (1.18, 1), (1.25, 0)])), 0, 0.7))


@sound('long_gun.land', -14, 2)
def _(r, i):
    return soft(unit(mix((stone(r, 0.6, 58, 0.14, 0.7, 1.5), 0, 1), (chunks(r, 1.2, 30, 300, 0.022), 0.05, 0.8), (unit(hiss(r, 1.2, 200, 2000) * decay(1.2, 0.25, 0.03)), 0, 0.25))), 1.8)


@sound('post.warn', -16, 1)
def _(r, i):
    # A watchman's bell: two strokes
    b = bell(r, 1.3, 392, 0.8, 0.75)
    return mix(b, (bell(r, 1.5, 392, 0.9, 0.75), 0.34, 0.9), (metal(r, 0.2, 1400, 0.03, 0.5), 0, 0.3), (metal(r, 0.2, 1400, 0.03, 0.5), 0.34, 0.3))


# ================================================================================================================ guns, charges, armour

@sound('gun.repeater', -18.5, 4)
def _(r, i):
    k = r.uniform(1.18, 1.3)
    return soft(unit(mix(bow(r, k, 1.0), (unit(hiss(r, 0.08, 500, 6000) * decay(0.08, 0.010, 0.0003)), 0, 0.8), (metal(r, 0.1, 1350, 0.012, 0.5), 0.05, 0.35))), 1.5)


@sound('gun.scatter', -14.5, 3)
def _(r, i):
    k = r.uniform(0.94, 1.06)
    x = mix((unit(hiss(r, 0.4, 250, 5200) * decay(0.4, 0.045, 0.0003)), 0, 1.1), (thump(0.4, 190 * k, 52 * k, 0.07), 0, 1.3), (unit(hiss(r, 0.35, 80, 900) * decay(0.35, 0.08, 0.002)), 0, 0.8))
    return mix(soft(unit(x), 2.2), (metal(r, 0.14, 560, 0.02, 0.5), 0.2, 0.18), (wood(r, 0.1, 260, 0.02), 0.28, 0.2))


@sound('gun.launcher', -15.5, 2)
def _(r, i):
    k = r.uniform(0.95, 1.05)
    x = mix((thump(0.5, 150 * k, 46 * k, 0.11), 0, 1.5), (unit(hiss(r, 0.4, 130, 1300) * decay(0.4, 0.06, 0.002)), 0, 1.0), (partials(0.4, [212 * k, 427 * k, 646 * k], [1, 0.5, 0.3], [0.09, 0.06, 0.04], r), 0, 0.5))
    return soft(unit(x), 1.7)


@sound('gun.lance', -23, 3)
def _(r, i):
    # A lick of fire, made to be laid on the next one
    x = hiss(r, 0.42, 110, 900) * swell(0.42, 0.05, 0.12) * (1 + 0.5 * np.sin(TAU * r.uniform(22, 30) * axis(0.42)))
    return mix((unit(x), 0, 1), (unit(hiss(r, 0.42, 900, 4200) * swell(0.42, 0.04, 0.10)), 0, 0.42))


@sound('gun.empty', -28, 2)
def _(r, i):
    return mix(metal(r, 0.08, 1450, 0.010, 0.5), (wood(r, 0.07, 620, 0.01), 0, 0.7), (metal(r, 0.07, 1100, 0.008, 0.5), 0.05, 0.5))


@sound('gun.load', -25, 2)
def _(r, i):
    k = (1, 1.05, 0.95)[i]
    return mix(metal(r, 0.1, 820 * k, 0.014, 0.5), (unit(hiss(r, 0.09, 900, 3600) * swell(0.09, 0.05)), 0.06, 0.25), (metal(r, 0.14, 1120 * k, 0.02, 0.55), 0.17, 1.0), (wood(r, 0.1, 360, 0.018), 0.17, 0.7))


@sound('hit.mark', -31, 2)
def _(r, i):
    return mix(stone(r, 0.07, 950 * r.uniform(0.95, 1.05), 0.010, 0.4, 0.2, 5), (metal(r, 0.08, 2100, 0.010, 0.4), 0, 0.5))


@sound('hit.kill', -26, 2)
def _(r, i):
    return mix(stone(r, 0.16, 330, 0.026, 0.7, 0.8), (chunks(r, 0.2, 6, 900, 0.008), 0.03, 0.5), (metal(r, 0.14, 1050, 0.024, 0.4), 0, 0.5))


@sound('charge.throw', -28, 2)
def _(r, i):
    return mix((unit(sweep(r, 0.2, 500, 1700, 0.7) * swell(0.2, 0.09)), 0, 0.8), (wood(r, 0.06, 300, 0.01), 0, 0.3))


@sound('charge.set', -25, 2)
def _(r, i):
    return mix(stone(r, 0.16, 200, 0.024, 0.5, 0.8), (metal(r, 0.1, 1000, 0.012, 0.5), 0.13, 0.7), (metal(r, 0.1, 1250, 0.012, 0.5), 0.2, 0.8))


@sound('charge.take', -27, 2)
def _(r, i):
    return mix(metal(r, 0.1, 1200, 0.012, 0.5), (unit(hiss(r, 0.12, 400, 2200) * swell(0.12, 0.06)), 0.03, 0.4), (wood(r, 0.08, 380, 0.014), 0.12, 0.6))


@sound('goo.splash', -21, 2)
def _(r, i):
    body = mix(*[(bubble(0.18, r.uniform(130, 420), r.uniform(-0.3, 0.8), r.uniform(0.02, 0.05)), r.uniform(0, 0.16), r.uniform(0.4, 1)) for _ in range(9)])
    return mix((unit(body), 0, 1), (unit(hiss(r, 0.3, 300, 2400) * decay(0.3, 0.05, 0.004)), 0, 0.7), (thump(0.12, 170, 80, 0.025), 0, 0.8))


@sound('blast.small', -13.5, 3)
def _(r, i):
    return soft(unit(boom(r, 0.75, 46 * r.uniform(0.92, 1.1), 0.12, 1.1, 10)), 2.0)


@sound('blast.big', -11, 2)
def _(r, i):
    return soft(unit(boom(r, 1.3, 33 * r.uniform(0.93, 1.08), 0.24, 1.1, 22)), 2.6)


@sound('blast.ember', -10.3, 1)
def _(r, i):
    a = boom(r, 2.8, 24, 0.6, 1.3, 40, 1.6)
    fire = unit(hiss(r, 2.6, 90, 1400) * points(2.6, [(0, 0), (0.25, 1), (1.2, 0.5), (2.6, 0)]) * (1 + 0.4 * np.sin(TAU * 13 * axis(2.6))))
    return soft(unit(mix(a, (fire, 0.1, 0.55), (boom(r, 1.2, 36, 0.2, 0.6, 0), 0.13, 0.6))), 2.4)


@sound('suit.zap', -23, 2)
def _(r, i):
    t = axis(0.22)
    saw = 2 * ((r.uniform(110, 150) * t) % 1) - 1
    gate = np.repeat(r.random(n(0.22) // 500 + 1), 500)[:len(t)] ** 1.5
    return mix((unit(hiss(r, 0.22, 1400, 9000) * gate * decay(0.22, 0.08, 0.0005)), 0, 0.9), (unit(band(np.sign(saw) * np.abs(saw) ** 4, 300, 5000) * decay(0.22, 0.07)), 0, 0.7), (thump(0.06, 260, 120, 0.012), 0, 0.4))


@sound('suit.pulse', -18, 2)
def _(r, i):
    return mix(thump(0.6, 130, 42, 0.14), (unit(sweep(r, 0.45, 1200, 180, 0.9) * decay(0.45, 0.13, 0.006)), 0, 0.5), (metal(r, 0.5, 196, 0.12, 0.4), 0, 0.35))


@sound('suit.shield', -23, 2)
def _(r, i):
    return mix(crystal(r, 0.3, 620 * r.uniform(0.94, 1.06), 0.045, 0.5, 0.001), (stone(r, 0.12, 380, 0.018, 0.9, 0.7), 0, 1.2))


@sound('suit.shield_break', -18, 2)
def _(r, i):
    shards = mix(*[(crystal(r, 0.35, r.uniform(900, 2600), 0.05, 0.2, 0.0008), r.uniform(0, 0.28), r.uniform(0.3, 0.9)) for _ in range(12)])
    t = axis(0.5)
    fall = np.sin(TAU * np.cumsum(520 * np.exp(-t / 0.2) + 60) / SR) * decay(0.5, 0.16)
    return mix(stone(r, 0.15, 420, 0.02, 0.9, 0.6), (unit(shards), 0, 0.9), (fall, 0, 0.5))


@sound('suit.plug_in', -25, 2)
def _(r, i):
    return mix((unit(hiss(r, 0.07, 700, 2800) * swell(0.07, 0.05)), 0, 0.25), (metal(r, 0.12, 760, 0.018, 0.5), 0.06, 0.9), (wood(r, 0.08, 320, 0.016), 0.06, 0.6), (crystal(r, 0.35, 880, 0.07, 0.1), 0.11, 0.4))


@sound('suit.plug_out', -26, 2)
def _(r, i):
    return mix(metal(r, 0.1, 980, 0.012, 0.5), (unit(sweep(r, 0.14, 2200, 700, 0.7) * swell(0.14, 0.03)), 0.02, 0.35), (wood(r, 0.08, 260, 0.018), 0.13, 0.7))


@sound('hopper.butt', -26, 2)
def _(r, i):
    # A tin can with a temper
    return mix(metal(r, 0.14, 1180 * r.uniform(0.94, 1.06), 0.024, 0.6, (1, 1.34, 1.81, 2.6, 3.3), 0.5), (stone(r, 0.07, 420, 0.01, 0.5, 0.4), 0, 0.5))


@sound('hopper.done', -26, 1)
def _(r, i):
    return mix(*[(metal(r, 0.1, 1500 * 0.88 ** j, 0.012, 0.5), 0.07 * j * (1 + 0.13 * j), 0.9 - 0.1 * j) for j in range(6)])


# ================================================================================================================ vehicles

@sound('vehicle.get_in', -24, 2)
def _(r, i):
    return mix((unit(hiss(r, 0.1, 500, 2000) * swell(0.1, 0.06)), 0, 0.15), (metal(r, 0.3, 330, 0.05, 0.45), 0.08, 0.9), (wood(r, 0.15, 170, 0.035), 0.08, 1), (metal(r, 0.1, 900, 0.014, 0.5), 0.2, 0.5))


@sound('vehicle.stow', -24, 1)
def _(r, i):
    return mix(*[(mix(metal(r, 0.16, 480 * 1.13 ** j, 0.026, 0.5), (wood(r, 0.1, 230 * 1.1 ** j, 0.02), 0, 0.8)), 0.085 * j, 0.9) for j in range(4)])


@sound('vehicle.start', -19, 2)
def _(r, i):
    # Two turns of the crank, then it catches
    parts = [(unit(hiss(r, 0.14, 160, 1300) * swell(0.14, 0.06)), 0.17 * j, 0.5) for j in range(2)]
    at = 0.38
    for j in range(8):
        parts.append((mix(thump(0.12, 150, 62, 0.03), (unit(hiss(r, 0.1, 140, 1400) * decay(0.1, 0.018)), 0, 0.8)), at, 1 - 0.07 * j))
        at += 0.10 * 0.9 ** j
    return mix(*parts)


@sound('vehicle.stall', -20, 2)
def _(r, i):
    parts, at = [], 0
    for j in range(5):
        parts.append((mix(thump(0.14, 130 * 0.93 ** j, 54, 0.035), (unit(hiss(r, 0.12, 130, 1200) * decay(0.12, 0.022)), 0, 0.8)), at, 1 - 0.13 * j))
        at += 0.075 * 1.32 ** j
    return mix(*parts, (unit(hiss(r, 0.6, 900, 4200) * points(0.6, [(0, 0), (0.08, 1), (0.6, 0)]) ** 1.5), at, 0.22))


@sound('vehicle.skid', -23, 2)
def _(r, i):
    return mix((gravel(r, 0.4, 900, 500, 3600, 0.004) * swell(0.4, 0.06, 0.14), 0, 1), (unit(hiss(r, 0.4, 220, 1600) * swell(0.4, 0.05, 0.14)), 0, 0.5))


@sound('vehicle.bump', -18.5, 2)
def _(r, i):
    return mix(thump(0.25, 130, 58, 0.05), (metal(r, 0.35, 205 * r.uniform(0.93, 1.07), 0.06, 0.45, hit=0.9), 0, 0.8), *[(metal(r, 0.1, r.uniform(700, 1700), 0.014, 0.5), 0.03 + 0.05 * j, 0.25) for j in range(3)])


@sound('vehicle.hit', -19.5, 2)
def _(r, i):
    return mix(metal(r, 0.35, 285 * r.uniform(0.9, 1.1), 0.055, 0.5, hit=1.0), (stone(r, 0.12, 250, 0.022, 0.8, 0.9), 0, 0.9))


@sound('vehicle.break', -15, 1)
def _(r, i):
    return soft(unit(mix(boom(r, 0.6, 50, 0.1, 0.7, 0), (metal(r, 0.9, 165, 0.16, 0.55, hit=0.9), 0, 0.9), *[(metal(r, 0.2, r.uniform(400, 1500), 0.03, 0.5), 0.12 + 0.11 * j * r.uniform(0.8, 1.2), 0.5 - 0.06 * j) for j in range(6)],
                         (unit(hiss(r, 1.1, 900, 5200) * points(1.1, [(0, 0), (0.1, 1), (1.1, 0)]) ** 1.5), 0.2, 0.28))), 1.6)


@sound('vehicle.crush', -19, 3)
def _(r, i):
    return mix(stone(r, 0.25, 120 * r.uniform(0.9, 1.15), 0.04, 0.8, 1.1), (chunks(r, 0.4, 16, 420, 0.013), 0.01, 0.9), (gravel(r, 0.35, 700, 600, 3600, 0.003) * decay(0.35, 0.12), 0, 0.5))


@sound('vehicle.cannon', -12, 2)
def _(r, i):
    return soft(unit(mix(boom(r, 0.9, 38, 0.17, 1.2, 0, 1.0), (metal(r, 0.5, 190, 0.09, 0.5), 0.01, 0.5), (metal(r, 0.2, 480, 0.03, 0.5), 0.34, 0.25))), 2.4)


@sound('vehicle.step', -20, 3)
def _(r, i):
    # A foot like a table, and the knee that lets off steam
    k = r.uniform(0.93, 1.07)
    return mix(stone(r, 0.3, 112 * k, 0.06, 0.6, 1.3), (metal(r, 0.25, 240 * k, 0.05, 0.5), 0.008, 0.9), (unit(hiss(r, 0.24, 500, 2600) * swell(0.24, 0.03, 0.05)), 0.09, 0.10))


# ================================================================================================================ trains

@sound('train.chuff', -22, 4)
def _(r, i):
    # One beat of steam up the chimney
    k = r.uniform(0.95, 1.05)
    x = hiss(r, 0.26, 170 * k, 1900 * k) * points(0.26, [(0, 0), (0.012, 1), (0.07, 0.6), (0.26, 0)]) ** 1.3
    return mix((unit(x), 0, 1), (thump(0.16, 115 * k, 58 * k, 0.035), 0, 0.9), (unit(hiss(r, 0.16, 2400, 6500) * decay(0.16, 0.035, 0.004)), 0, 0.14))


@sound('train.clack', -26, 4)
def _(r, i):
    # Two axles over one joint
    k = r.uniform(0.94, 1.06)
    one = lambda f: mix(metal(r, 0.12, f, 0.018, 0.45, hit=0.9), (thump(0.1, 190, 95, 0.018), 0, 0.9))
    return mix(one(430 * k), (one(455 * k), 0.07, 0.8))


@sound('train.steam', -21, 2)
def _(r, i):
    return mix((unit(hiss(r, 1.3, 900, 6000) * points(1.3, [(0, 0), (0.05, 1), (0.5, 0.55), (1.3, 0)]) ** 1.4), 0, 0.9), (unit(hiss(r, 1.0, 140, 800) * decay(1.0, 0.25, 0.02)), 0, 0.6), (metal(r, 0.2, 380, 0.03, 0.45), 0, 0.5))


@sound('train.whistle', -13, 2)
def _(r, i):
    # Three pipes in one whistle, blown with steam: long, or short and long
    notes = (370, 466.2, 622.3)
    def blow(sec):
        t = axis(sec)
        env = swell(sec, 0.07, sec - 0.2, 0.12)
        rise = 1 - 0.06 * np.exp(-t / 0.05) + 0.004 * np.sin(TAU * 5.5 * t)
        x = np.zeros(len(t))
        for f in notes:
            m = np.cumsum(f * rise) / SR
            x += np.sin(TAU * m) + 0.45 * np.sin(2 * TAU * m + 0.4) + 0.3 * np.sin(3 * TAU * m + 1) + 0.12 * np.sin(4 * TAU * m)
        air = unit(hiss(r, sec, 500, 5200))
        return (unit(x) + 0.42 * air) * env
    return soft(unit(blow(1.15) if i == 0 else mix(blow(0.3), (blow(0.95), 0.42))), 1.3)


@sound('train.couple', -21.5, 2)
def _(r, i):
    k = (1, 0.94)[i]
    return mix(metal(r, 0.35, 300 * k, 0.055, 0.5, hit=0.9), (thump(0.15, 150, 75, 0.03), 0, 0.9), *[(metal(r, 0.12, 980 * k * r.uniform(0.9, 1.1), 0.016, 0.5), 0.1 + 0.055 * j, 0.45) for j in range(4)])


@sound('train.uncouple', -22.5, 2)
def _(r, i):
    k = (1, 0.94)[i]
    return mix(*[(metal(r, 0.12, 900 * k * r.uniform(0.9, 1.1), 0.016, 0.5), 0.05 * j, 0.5) for j in range(3)], (metal(r, 0.25, 400 * k, 0.04, 0.5), 0.17, 0.9), (unit(hiss(r, 0.3, 900, 4500) * decay(0.3, 0.07, 0.01)), 0.18, 0.3))


@sound('train.hit', -18.5, 3)
def _(r, i):
    return mix(metal(r, 0.4, 232 * r.uniform(0.9, 1.1), 0.07, 0.5, hit=1.0), (stone(r, 0.12, 210, 0.022, 0.8, 1.0), 0, 0.9), (wood(r, 0.15, 150, 0.035), 0, 0.5))


@sound('train.break', -12.5, 2)
def _(r, i):
    junk = [(metal(r, 0.5, r.uniform(200, 900), 0.07, 0.5, hit=0.8), 0.08 * j * r.uniform(0.8, 1.3), 0.8 - 0.05 * j) for j in range(9)]
    planks = [(wood(r, 0.2, r.uniform(130, 340), 0.03), 0.06 + 0.09 * j * r.uniform(0.8, 1.3), 0.6) for j in range(7)]
    return soft(unit(mix(boom(r, 0.9, 42, 0.14, 0.9, 0), *junk, *planks, (chunks(r, 0.8, 10, 300), 0.3, 0.3))), 1.7)


@sound('train.portal', -18.5, 2)
def _(r, i):
    # It is sucked in and is somewhere else
    a = unit(sweep(r, 0.75, 220, 1900, 0.8) * points(0.75, [(0, 0), (0.6, 1), (0.66, 0.8), (0.75, 0)]) ** 1.4)
    t = axis(0.75)
    m = np.cumsum(90 * (1 + 1.6 * (t / 0.75) ** 2) * (1 + 0.05 * np.sin(TAU * 9 * t))) / SR
    tone = (np.sin(TAU * m) + 0.6 * np.sin(2.01 * TAU * m) + 0.4 * np.sin(3.03 * TAU * m)) * points(0.75, [(0, 0), (0.6, 1), (0.75, 0)])
    return mix((a, 0, 0.8), (unit(tone), 0, 0.6), (thump(0.5, 110, 40, 0.11), 0.66, 1.1), (crystal(r, 0.6, 311, 0.13, 0.3, 0.003), 0.67, 0.45))


@sound('rail.signal', -25, 2)
def _(r, i):
    return mix(metal(r, 0.25, 540, 0.04, 0.5), (wood(r, 0.12, 210, 0.03), 0, 0.9), (metal(r, 0.12, 620, 0.02, 0.5), 0.1, 0.35))


@sound('rail.switch', -24.5, 2)
def _(r, i):
    return mix((unit(hiss(r, 0.16, 500, 2600) * swell(0.16, 0.1)), 0, 0.3), (metal(r, 0.3, 350 * r.uniform(0.95, 1.05), 0.045, 0.5, hit=0.9), 0.14, 1), (thump(0.1, 180, 95, 0.02), 0.14, 0.8))


# ================================================================================================================ drones

@sound('drone.claw', -28, 2)
def _(r, i):
    return mix(wood(r, 0.09, 520 * r.uniform(0.94, 1.06), 0.014), (metal(r, 0.1, 1300 * r.uniform(0.94, 1.06), 0.014, 0.5), 0.03, 0.8), (metal(r, 0.1, 1420, 0.012, 0.5), 0.065, 0.6))


@sound('drone.give', -25, 2)
def _(r, i):
    return mix(wood(r, 0.12, 300, 0.025), (wood(r, 0.1, 400, 0.02), 0.07, 0.7), (metal(r, 0.25, 1046.5, 0.05, 0.4, BAR, 0.2, 0.002), 0.07, 0.35))


@sound('drone.tower_put', -24, 2)
def _(r, i):
    return mix(wood(r, 0.16, 200, 0.035), (wood(r, 0.12, 270, 0.025), 0.1, 0.9), (metal(r, 0.1, 840, 0.014, 0.5), 0.1, 0.4))


# ================================================================================================================ the Skarn

KINDS = {  # pitch of its stone, how long that rings, how heavy
    'chipper': (420, 0.014, 0.25), 'ram': (128, 0.034, 1.0), 'lobber': (185, 0.03, 0.8), 'monolith': (58, 0.085, 1.5), 'spire': (150, 0.05, 0.8)}


def growl(r, sec, f, rough, air, env, formants=((1, 1.0), (2.6, 0.6), (5.5, 0.25))):
    """Stone that drags over stone in a hollow: a voice, but nobody's throat."""
    t = axis(sec)
    jitter = np.repeat(r.standard_normal(n(sec) // 900 + 2), 900)[:len(t)]
    jitter = np.convolve(jitter, np.hanning(1800) / 900, 'same')
    m = np.cumsum(f * (1 + rough * jitter)) / SR
    stick = (m % 1) ** 3
    x = np.zeros(len(t))
    for ratio, a in formants: x += a * unit(band(stick - stick.mean(), f * ratio * 2.2, f * ratio * 4.4))
    g = gravel(r, sec, 420, f * 4, f * 26, 0.005)
    return (unit(x) + air * g) * env


@sound('skarn.chipper.step', -33, 4)
def _(r, i):
    return mix(stone(r, 0.07, 620 * r.uniform(0.85, 1.2), 0.009, 0.8, 0.3, 6), (stone(r, 0.06, 760 * r.uniform(0.85, 1.2), 0.007, 0.8, 0.2, 6), 0.05 * r.uniform(0.8, 1.2), 0.7))


@sound('skarn.chipper.idle', -28, 3)
def _(r, i):
    # Two pebbles rattled in a fist
    return mix(*[(stone(r, 0.06, r.uniform(700, 1300), 0.008, 0.5, 0.1, 5), at, r.uniform(0.5, 1)) for at in np.cumsum(r.uniform(0.028, 0.06, 7))])


@sound('skarn.chipper.strike', -25.5, 3)
def _(r, i):
    # The saw disc on its back spins up
    t = axis(0.34)
    f = (420 + 900 * np.minimum(1, t / 0.26) ** 1.3) * r.uniform(0.94, 1.06)
    m = np.cumsum(f) / SR
    zing = (np.sin(TAU * m) + 0.6 * np.sin(2.41 * TAU * m) + 0.35 * np.sin(3.9 * TAU * m)) * (0.6 + 0.4 * np.sign(np.sin(TAU * np.cumsum(f / 9) / SR)))
    env = swell(0.34, 0.2, 0.03)
    return mix((unit(zing * env), 0, 0.45), (gravel(r, 0.34, 900, 1200, 6000, 0.002) * env, 0, 0.8))


@sound('skarn.chipper.land', -25.5, 3)
def _(r, i):
    return mix(stone(r, 0.1, 520 * r.uniform(0.9, 1.1), 0.013, 0.9, 0.5), (gravel(r, 0.14, 1400, 1500, 7000, 0.002) * decay(0.14, 0.05), 0, 0.7), (metal(r, 0.08, 1700, 0.010, 0.5), 0, 0.3))


@sound('skarn.chipper.hurt', -25, 3)
def _(r, i):
    return mix(stone(r, 0.1, 540 * r.uniform(0.9, 1.15), 0.014, 0.9, 0.4), (chunks(r, 0.12, 5, 1300, 0.006), 0.01, 0.6))


@sound('skarn.chipper.death', -22.5, 3)
def _(r, i):
    return mix(stone(r, 0.16, 360 * r.uniform(0.9, 1.1), 0.022, 1.0, 0.7), (chunks(r, 0.36, 14, 850, 0.010), 0.02, 1.0))


def tread(r, f, damp, low, grit):
    return mix(stone(r, damp * 7 + 0.05, f, damp, 0.5, low), (gravel(r, damp * 6, 700, f * 5, f * 30, 0.003) * decay(damp * 6, damp * 1.5), 0, grit))


@sound('skarn.ram.step', -25, 4)
def _(r, i): return tread(r, 118 * r.uniform(0.9, 1.12), 0.032, 1.2, 0.35)


@sound('skarn.lobber.step', -27, 4)
def _(r, i): return tread(r, 170 * r.uniform(0.9, 1.12), 0.028, 0.9, 0.45)


@sound('skarn.monolith.step', -17.5, 4)
def _(r, i): return mix(tread(r, 52 * r.uniform(0.92, 1.1), 0.085, 1.6, 0.5), (chunks(r, 0.45, 9, 420, 0.014), 0.06, 0.3))


@sound('skarn.ram.idle', -23.5, 3)
def _(r, i): return growl(r, 0.7, 47 * r.uniform(0.9, 1.1), 0.25, 0.45, swell(0.7, 0.2, 0.15))


@sound('skarn.lobber.idle', -25, 2)
def _(r, i):
    # Stones that circle round its bowl
    return mix((growl(r, 0.6, 72 * r.uniform(0.9, 1.1), 0.3, 0.3, swell(0.6, 0.2, 0.1)), 0, 0.7), *[(stone(r, 0.1, r.uniform(420, 640), 0.014, 0.5, 0.3), 0.06 + 0.13 * j * r.uniform(0.9, 1.1), 0.55) for j in range(4)])


@sound('skarn.monolith.idle', -19.5, 2)
def _(r, i): return mix(growl(r, 1.5, 27 * r.uniform(0.92, 1.08), 0.3, 0.4, swell(1.5, 0.5, 0.3), ((1, 1.2), (2.2, 0.8), (4.6, 0.5), (9, 0.2))), (chunks(r, 1.0, 7, 380), 0.3, 0.2))


@sound('skarn.spire.idle', -25, 2)
def _(r, i):
    f = (277.2, 311.1, 246.9)[i]
    return mix(crystal(r, 1.4, f, 0.35, 0.05, 0.25), (crystal(r, 1.2, f * 1.06, 0.3, 0.05, 0.25), 0.12, 0.6), (growl(r, 1.0, 40, 0.2, 0.3, swell(1.0, 0.4, 0.1)), 0.1, 0.4))


@sound('skarn.ram.strike', -19, 2)
def _(r, i):
    # It digs in, and goes
    g = growl(r, 0.55, 58 * r.uniform(0.94, 1.06), 0.2, 0.6, points(0.55, [(0, 0), (0.3, 0.6), (0.48, 1), (0.55, 0)]))
    return mix((g, 0, 1), (gravel(r, 0.5, 900, 350, 2600, 0.004) * swell(0.5, 0.35, 0.05), 0, 0.7), (stone(r, 0.2, 100, 0.03, 0.6, 1.2), 0.05, 0.6), (stone(r, 0.2, 108, 0.03, 0.6, 1.2), 0.42, 0.9))


@sound('skarn.lobber.strike', -23, 2)
def _(r, i):
    # A bowl of stone is pulled back, notch by notch
    return mix(*[(stone(r, 0.1, 230 * 1.07 ** j * r.uniform(0.97, 1.03), 0.016, 0.7, 0.5), 0.085 * j, 0.45 + 0.08 * j) for j in range(7)], (growl(r, 0.65, 66, 0.15, 0.3, swell(0.65, 0.5, 0.05)), 0, 0.5))


@sound('skarn.monolith.strike', -17, 2)
def _(r, i):
    return mix(growl(r, 1.15, 31 * (1, 0.93)[i], 0.25, 0.6, points(1.15, [(0, 0), (0.5, 0.6), (1.0, 1), (1.15, 0)]), ((1, 1.1), (2.3, 0.9), (5, 0.5), (10, 0.25))),
               (gravel(r, 1.1, 800, 200, 1900, 0.005) * swell(1.1, 0.7, 0.1), 0, 0.7), (chunks(r, 0.9, 12, 330), 0.1, 0.35))


@sound('skarn.spire.strike', -19, 2)
def _(r, i):
    t = axis(0.95)
    m = np.cumsum(140 * (1 + 1.5 * (t / 0.95) ** 2) * (1, 0.94)[i]) / SR
    tone = (np.sin(TAU * m) + 0.7 * np.sin(2.32 * TAU * m) + 0.45 * np.sin(4.25 * TAU * m) + 0.2 * np.sin(6.63 * TAU * m)) * points(0.95, [(0, 0), (0.85, 1), (0.95, 0)]) ** 1.3
    return mix((unit(tone), 0, 0.6), (gravel(r, 0.95, 700, 500, 4200, 0.003) * swell(0.95, 0.75, 0.05), 0, 0.8))


@sound('skarn.ram.land', -15.5, 3)
def _(r, i):
    return soft(unit(mix(stone(r, 0.35, 92 * r.uniform(0.93, 1.08), 0.05, 0.9, 1.5), (chunks(r, 0.4, 14, 360, 0.016), 0.01, 0.7))), 1.6)


@sound('skarn.lobber.land', -19.5, 2)
def _(r, i):
    # The bowl snaps forward, the stone is gone
    return mix(stone(r, 0.25, 150 * r.uniform(0.94, 1.06), 0.035, 0.7, 1.2), (unit(sweep(r, 0.4, 500, 1500, 0.7) * swell(0.4, 0.08, 0.05)), 0.02, 0.45))


@sound('skarn.monolith.land', -11.5, 2)
def _(r, i):
    return soft(unit(mix(stone(r, 1.0, 42 * r.uniform(0.94, 1.06), 0.16, 0.9, 1.8), (chunks(r, 1.1, 26, 240, 0.022), 0.02, 0.7), (gravel(r, 1.0, 900, 200, 2200, 0.005) * decay(1.0, 0.3), 0.01, 0.6))), 2.0)


@sound('skarn.spire.land', -16.5, 2)
def _(r, i):
    k = r.uniform(0.95, 1.05)
    return mix(stone(r, 0.3, 140 * k, 0.04, 0.9, 1.1), (crystal(r, 0.6, 466 * k, 0.11, 0.2, 0.001), 0, 0.7), (unit(sweep(r, 0.5, 2800, 900, 0.5) * decay(0.5, 0.14, 0.006)), 0.01, 0.5))


def cracked(r, f, damp, low, bits):
    return mix(stone(r, damp * 6 + 0.06, f, damp, 1.0, low), (unit(hiss(r, 0.04, f * 6, 9000) * decay(0.04, 0.004, 0.0002)), 0, 0.5), (chunks(r, damp * 7, bits, f * 3, damp * 0.5), 0.01, 0.6))


@sound('skarn.ram.hurt', -21, 3)
def _(r, i): return cracked(r, 190 * r.uniform(0.9, 1.12), 0.028, 0.8, 6)


@sound('skarn.lobber.hurt', -22, 3)
def _(r, i): return cracked(r, 260 * r.uniform(0.9, 1.12), 0.024, 0.7, 6)


@sound('skarn.monolith.hurt', -18, 3)
def _(r, i): return cracked(r, 98 * r.uniform(0.9, 1.12), 0.055, 1.1, 8)


@sound('skarn.spire.hurt', -20.5, 2)
def _(r, i): return mix(cracked(r, 210 * r.uniform(0.9, 1.12), 0.03, 0.7, 6), (crystal(r, 0.35, 700 * r.uniform(0.9, 1.1), 0.06, 0.2, 0.001), 0, 0.5))


@sound('skarn.ram.death', -18, 2)
def _(r, i):
    return mix(stone(r, 0.4, 88, 0.06, 0.9, 1.3), (chunks(r, 0.8, 24, 330, 0.019), 0.03, 1.0), (growl(r, 0.6, 50, 0.3, 0.3, decay(0.6, 0.2, 0.02)), 0, 0.4))


@sound('skarn.lobber.death', -19.5, 2)
def _(r, i):
    return mix(stone(r, 0.3, 140, 0.045, 0.9, 1.0), (chunks(r, 0.75, 22, 460, 0.016), 0.03, 1.0))


@sound('skarn.monolith.death', -12.5, 2)
def _(r, i):
    fall = [(stone(r, 0.6, 60 * r.uniform(0.85, 1.25), 0.09, 0.8, 1.5), at, g) for at, g in ((0, 0.6), (0.45, 0.7), (0.8, 0.8), (1.15, 1.2))]
    return soft(unit(mix(*fall, (chunks(r, 1.6, 50, 280, 0.022, when=lambda q: q.random() ** 0.8), 0.1, 0.9), (gravel(r, 1.8, 800, 180, 2000, 0.005) * swell(1.8, 1.1, 0.1), 0, 0.6))), 1.8)


@sound('skarn.spire.death', -14, 2)
def _(r, i):
    return soft(unit(mix(stone(r, 0.5, 80, 0.08, 1.0, 1.3), *[(crystal(r, 0.5, r.uniform(400, 1500), 0.09, 0.2, 0.001), 0.08 * j * r.uniform(0.7, 1.3), 0.5) for j in range(8)], (chunks(r, 1.2, 36, 360, 0.02), 0.05, 1.0))), 1.5)


@sound('skarn.cinder.idle', -26, 2)
def _(r, i):
    # Embers that tick, a breath of heat
    x = mix(*[(unit(hiss(r, 0.05, 700, 7000) * decay(0.05, r.uniform(0.002, 0.008), 0.0002)), r.uniform(0, 0.6), r.uniform(0.3, 1)) for _ in range(9)])
    return mix((x, 0, 0.8), (unit(hiss(r, 0.7, 90, 600) * swell(0.7, 0.25, 0.1) * (1 + 0.4 * np.sin(TAU * 11 * axis(0.7)))), 0, 0.7))


@sound('skarn.cinder.strike', -20, 2)
def _(r, i):
    return mix((unit(sweep(r, 0.5, 260, 1100, 1.1) * points(0.5, [(0, 0), (0.06, 1), (0.2, 0.6), (0.5, 0)])), 0, 1), (unit(hiss(r, 0.45, 70, 380) * decay(0.45, 0.12, 0.01)), 0, 0.8), (gravel(r, 0.4, 120, 1500, 7000, 0.002), 0.05, 0.3))


@sound('skarn.cinder.death', -21.5, 2)
def _(r, i):
    return mix((unit(hiss(r, 0.9, 1300, 7000) * points(0.9, [(0, 0), (0.03, 1), (0.25, 0.4), (0.9, 0)])), 0, 0.7), (unit(hiss(r, 0.6, 110, 700) * decay(0.6, 0.12, 0.01)), 0, 0.7), (chunks(r, 0.5, 9, 900, 0.008), 0.05, 0.5))


@sound('skarn.crumble', -23.5, 3)
def _(r, i): return mix(chunks(r, 0.6, 18, 420, 0.014), (gravel(r, 0.55, 700, 500, 3200, 0.003) * decay(0.55, 0.2, 0.02), 0, 0.5))


@sound('skarn.shard', -17.5, 3)
def _(r, i):
    return mix(stone(r, 0.25, 160 * r.uniform(0.9, 1.1), 0.035, 1.0, 1.1), (chunks(r, 0.45, 18, 560, 0.012), 0.008, 0.9), (unit(hiss(r, 0.1, 900, 8000) * decay(0.1, 0.009, 0.0003)), 0, 0.5))


@sound('skarn.grow', -19, 2)
def _(r, i):
    return mix(growl(r, 0.9, 38, 0.3, 0.9, swell(0.9, 0.3, 0.2)), (chunks(r, 0.8, 14, 300, when=lambda q: q.random()), 0, 0.6), (crystal(r, 0.9, 330 * (1, 1.12, 0.94)[i], 0.2, 0.05, 0.2), 0.2, 0.3))


@sound('skarn.quake', -16.5, 2)
def _(r, i):
    # Two seconds long, so that one runs into the next
    low = hiss(r, 2.3, 26, 110) * swell(2.3, 0.5, 0.8) * (1 + 0.5 * np.sin(TAU * r.uniform(7, 10) * axis(2.3)))
    return soft(unit(mix((unit(low), 0, 1.4), (unit(hiss(r, 2.3, 130, 700) * swell(2.3, 0.6, 0.6)), 0, 0.5), (chunks(r, 1.9, 22, 300, 0.016, when=lambda q: q.random()), 0.2, 0.6),
                             (gravel(r, 2.1, 400, 250, 2200, 0.004) * swell(2.1, 0.7, 0.5), 0.1, 0.5))), 1.5)


@sound('skarn.rise', -12, 2)
def _(r, i):
    return soft(unit(mix(boom(r, 1.6, 30, 0.3, 0.3, 0, 1.4), (stone(r, 0.8, 52, 0.13, 0.9, 1.5), 0, 1), (chunks(r, 1.5, 50, 290, 0.022), 0.03, 1.0), (gravel(r, 1.5, 900, 250, 2600, 0.004) * decay(1.5, 0.45, 0.02), 0, 0.5))), 1.9)


@sound('skarn.horn', -14.5, 2)
def _(r, i):
    # Somebody blows into a hill: a hollow low note with the rasp of stone, that climbs a step and holds
    sec = 3.1
    t = axis(sec)
    base = (69.3, 65.4)[i]
    f = base * np.interp(t, [0, 0.25, 1.1, 1.3, sec], [0.9, 1, 1, 1.335, 1.325]) * (1 + 0.007 * np.sin(TAU * 4.6 * t))
    m = np.cumsum(f) / SR
    env = points(sec, [(0, 0), (0.3, 0.8), (1.1, 0.7), (1.35, 1), (2.6, 0.9), (sec, 0)])
    x = sum(a * np.sin(k * TAU * m + k * 0.7) for k, a in enumerate((1, 0.95, 0.9, 0.65, 0.5, 0.34, 0.26, 0.17, 0.12, 0.08), 1))
    rasp = (m % 1) ** 4
    return soft(unit(mix((unit(x) * env, 0, 1), (unit(band(rasp - rasp.mean(), 300, 1800)) * env ** 2, 0, 0.28), (unit(hiss(r, sec, 120, 900)) * env, 0, 0.16), (gravel(r, sec, 260, 250, 1800, 0.005) * env, 0, 0.3))), 1.6)


@sound('skarn.heard', -19, 1)
def _(r, i):
    # A hum out of the ground that turns towards you
    t = axis(2.8)
    m = np.cumsum(np.interp(t, [0, 1.6, 2.8], [55, 58, 82])) / SR
    env = points(2.8, [(0, 0), (1.3, 0.6), (2.2, 1), (2.8, 0)])
    x = np.sin(TAU * m) + 0.8 * np.sin(2.01 * TAU * m) + 0.5 * np.sin(3.03 * TAU * m) + 0.3 * np.sin(5.05 * TAU * m) + 0.12 * np.sin(9.1 * TAU * m)
    return mix((unit(x) * env, 0, 1), (crystal(r, 1.6, 277.2, 0.45, 0.04, 0.4), 0.9, 0.35), (stone(r, 0.4, 70, 0.08, 0.5, 1.4), 2.15, 0.8), (chunks(r, 0.5, 8, 380), 2.2, 0.3))


@sound('nest.stir', -21, 2)
def _(r, i):
    return mix(growl(r, 1.0, 52 * r.uniform(0.9, 1.1), 0.35, 0.5, swell(1.0, 0.35, 0.15)), *[(crystal(r, 0.6, r.choice([554.4, 659.3, 830.6]), 0.1, 0.1, 0.003), 0.1 + 0.2 * j * r.uniform(0.8, 1.2), 0.3) for j in range(4)], (chunks(r, 0.8, 9, 520, when=lambda q: q.random()), 0.05, 0.5))


@sound('nest.hit', -21, 3)
def _(r, i): return mix(cracked(r, 230 * r.uniform(0.9, 1.1), 0.026, 0.8, 5), (crystal(r, 0.5, 740 * r.uniform(0.9, 1.12), 0.09, 0.1, 0.001), 0, 0.55))


@sound('nest.break', -14, 2)
def _(r, i):
    glass = [(crystal(r, 0.6, r.uniform(500, 2200), 0.09, 0.2, 0.0008), r.uniform(0, 0.7), r.uniform(0.2, 0.7)) for _ in range(16)]
    return soft(unit(mix(stone(r, 0.5, 74, 0.09, 1.0, 1.5), (chunks(r, 1.1, 34, 340, 0.02), 0.02, 1.0), *glass)), 1.5)


@sound('nest.grow', -20.5, 2)
def _(r, i):
    return mix(growl(r, 1.3, 42, 0.25, 0.7, swell(1.3, 0.8, 0.1)), *[(crystal(r, 0.9, f * (1, 0.94)[i], 0.2, 0.05, 0.05), 0.3 + 0.24 * k, 0.35) for k, f in enumerate((277.2, 370, 440, 554.4))], (stone(r, 0.3, 90, 0.05, 0.8, 1.2), 1.15, 0.9))


@sound('nest.beaten', -17, 1)
def _(r, i):
    # The hum of the nest, letting go: down and out
    t = axis(3.2)
    parts = [(stone(r, 0.5, 70, 0.09, 0.9, 1.4), 0, 0.8), (chunks(r, 1.4, 20, 360), 0.05, 0.5)]
    for k, f in enumerate((277.2, 220, 184.997, 138.6)): parts.append((crystal(r, 2.2, f, 0.6, 0.04, 0.03), 0.3 + 0.42 * k, 0.75))
    return mix(*parts)


# ================================================================================================================ the Nether's own

@loop('belt.rush', -30)
def _(name):
    # Twice as fast as the fastest: the rollers run together into a tone, the hide hisses
    o = Ring(3.0, name)
    o.add(o.noise(160, 800) * o.wave(21, 0.35) * o.slow(4, 0.4), 0.7)
    o.add(o.noise(1200, 4200) * o.wave(21, 0.5, 0.4, 2), 0.22)
    o.add(o.tone(147, [1, 0.6, 0.35, 0.25, 0.1], 0.008, 5), 0.42)
    o.often(6, lambda r: metal(r, 0.06, r.uniform(700, 1000), 0.010, 0.4), gain=(0.1, 0.4))
    return o


@loop('machine.netherite_fabricator', din('netherite_fabricator'))
def _(name):
    # The blackest hammer: four blows to what the others do in one, and a deep ring under each
    o = hammer(name, 0.9, 4, True, 318, 0.16, 0.6, 62, (72, 2100, 0.15), 6)
    for k in range(4): o.put(crystal(o.r, 0.4, 622.3, 0.06, 0.1, 0.002), k * 0.9 + 0.40, 0.25)
    return soft(unit(o.x), 1.3)


@loop('machine.din_dynamo', -23)
def _(name):
    # A skin stretched over a horn that shivers with what it hears, and a coil that takes it from there
    o = Ring(4.0, name)
    skin = o.tone(82.4, [1, 0.8, 0.7, 0.35, 0.4, 0.2, 0.15, 0.1], 0.01, 3) * np.clip(o.slow(5, 1.3), 0.1, 2)
    o.add(skin, 0.75)
    o.add(o.noise(140, 900) * np.clip(o.slow(9, 1.5) - 0.3, 0, 2), 0.35)
    o.add(o.tone(247, [0.6, 0.3, 0.2, 0.1], 0.004, 2) * o.wave(1, 0.5), 0.3)
    for k in range(8): o.put(thump(0.16, 130, 70, 0.035), k / 2, 0.9 if k % 2 == 0 else 0.55)
    return o


@loop('machine.deep_drill', din('deep_drill'))
def _(name):
    # The floor of the world is scraped off: a bass that shakes, iron that screams a little, a blow from far down every second
    o = Ring(6.0, name)
    bite = o.wave(1 / 3, 0.75, power=1.3)
    shake = o.wave(6, 0.55, power=1.5)
    o.add(o.noise(40, 150) * shake, 0.8)
    o.add(o.tone(41, [0.8, 1, 1, 0.8, 0.8, 0.5, 0.5, 0.3, 0.3, 0.2, 0.15], 0.006, 3) * (0.6 + 0.4 * shake), 1.1)
    o.add(o.noise(200, 1100) * bite * o.slow(13, 1.3), 0.25)
    o.add(unit(gravel(o.r, 6.0, 190, 240, 2600, 0.007)) * bite, 3.0)
    o.add(o.tone(523, [0.5, 1, 0.3, 0.6, 0.2], 0.02, 9) * np.clip(o.slow(5, 1.8) - 0.9, 0, 2), 0.35)
    for k in range(6):
        v = 1.5 if k % 3 == 0 else 1
        o.put(stone(o.r, 0.7, 62 * o.r.uniform(0.95, 1.05), 0.14, 0.7, 1.6), k + 0.3, 5.0 * v)
        o.put(metal(o.r, 0.6, 155, 0.14, 0.6), k + 0.31, 2.2 * v)
        o.put(chunks(o.r, 0.5, 8, 300, 0.016), k + 0.34, 0.9 * v)
    return soft(unit(o.x), 1.3)


@loop('machine.tuner', din('tuner'))
def _(name):
    # A fork held against stone: it takes the note, loses it, takes it again
    o = Ring(6.0, name)
    for f, a in ((196, 1), (196.67, 0.8), (392, 0.5), (588, 0.25), (1229, 0.07)): o.add(np.sin(TAU * o.whole(f) * o.t + o.r.uniform(0, TAU)) * o.wave(1 / 3, 0.75, o.r.uniform(0, 1)), a * 0.6)
    for k in range(4):
        o.put(metal(o.r, 0.8, 784, 0.2, 0.5, (1, 6.27), 0.2), k * 1.5, 0.3)
        o.put(stone(o.r, 0.2, 180, 0.03, 0.6, 0.8), k * 1.5 + 0.02, 0.6)
    o.add(unit(gravel(o.r, 6.0, 120, 500, 2600, 0.003)) * o.wave(1 / 1.5, 0.9), 0.5)
    return o


@loop('gate.veil', -28)
def _(name):
    # Still water standing upright, if it were glass
    o = Ring(6.0, name)
    for f, a in ((155.6, 0.9), (233.1, 0.7), (311.1, 0.6), (466.2, 0.35), (622.3, 0.25), (932.3, 0.12), (1396.9, 0.06)):
        for d in (-1, 1): o.add(np.sin(TAU * o.whole(f * (1 + d * 0.002)) * o.t + o.r.uniform(0, TAU)) * o.wave(o.r.integers(1, 5) / 6, 0.8, o.r.uniform(0, TAU)), a * 0.5)
    o.add(o.noise(900, 4200) * o.slow(3, 1.2) * o.wave(1 / 3, 0.6), 0.16)
    o.often(2.5, lambda r: crystal(r, 0.5, r.choice([932.3, 1244.5, 1396.9, 1864.7]), 0.10, 0.1, 0.01), gain=(0.05, 0.3))
    return o


@sound('gate.open', -17, 1)
def _(r, i):
    t = axis(1.0)
    m = np.cumsum(58 * (1 + 3.4 * (t / 1.0) ** 2.2)) / SR
    wind = sum(a * np.sin(k * TAU * m) for k, a in ((1, 1), (2, 0.8), (3, 0.5), (5, 0.3), (7, 0.15))) * points(1.0, [(0, 0), (0.15, 0.4), (0.9, 1), (1.0, 0)])
    ticks = [(metal(r, 0.1, 620 * 1.07 ** j, 0.014, 0.5), 0.9 * (1 - 0.8 ** j) / (1 - 0.8 ** 9), 0.3 + 0.05 * j) for j in range(9)]
    veil = mix(*[(crystal(r, 1.0, f, 0.24, 0.08, 0.004), 0.92 + 0.02 * k, a) for k, (f, a) in enumerate(((311.1, 1), (466.2, 0.8), (622.3, 0.6), (932.3, 0.4)))])
    return mix((unit(wind), 0, 0.8), *ticks, (unit(hiss(r, 1.0, 300, 3000) * swell(1.0, 0.85, 0.03)), 0, 0.25), (unit(veil), 0, 1.0), (thump(0.5, 120, 44, 0.12), 0.92, 1.0))


@sound('gate.close', -22, 1)
def _(r, i):
    t = axis(0.8)
    m = np.cumsum(233 * np.exp(-t / 0.35) + 35) / SR
    fall = (np.sin(TAU * m) + 0.7 * np.sin(2 * TAU * m) + 0.4 * np.sin(3 * TAU * m)) * decay(0.8, 0.25, 0.02)
    return mix((unit(fall), 0, 0.8), (unit(sweep(r, 0.6, 3000, 300, 0.8) * decay(0.6, 0.18, 0.01)), 0, 0.4), (metal(r, 0.3, 300, 0.05, 0.5), 0.45, 0.6))


@sound('gate.pass', -16, 2)
def _(r, i):
    # Through a skin of glass and out of the other side of it
    k = (1, 0.94)[i]
    return mix((unit(sweep(r, 0.28, 350, 3200, 0.8) * swell(0.28, 0.2, 0.02)), 0, 0.6), (thump(0.5, 140, 46, 0.1), 0.24, 1.1), *[(crystal(r, 0.7, f * k, 0.14, 0.15, 0.001), 0.24 + 0.015 * j, 0.5) for j, f in enumerate((466.2, 622.3, 932.3, 1244.5))],
               (unit(sweep(r, 0.5, 3000, 420, 0.8) * decay(0.5, 0.13, 0.004)), 0.26, 0.5))


@sound('suit.lava_step', -25, 3)
def _(r, i):
    # It hisses and is stone for a moment
    return mix((unit(hiss(r, 0.3, 1400, 7000) * decay(0.3, 0.06, 0.003)), 0, 0.6), (band(bubble(0.25, r.uniform(80, 130), 0.9, 0.05), None, 600), 0.01, 0.9), (chunks(r, 0.15, 6, 900, 0.007), 0.03, 0.7))


@sound('suit.echo_sight', -20, 1)
def _(r, i):
    # The fork, and then the land that gives it back three times, each time from farther away
    ping = mix(unit(partials(1.2, [659.3, 660.4, 1318.5, 1978, 4133], [0.8, 0.6, 0.6, 0.5, 0.5], [0.26, 0.26, 0.2, 0.15, 0.08], r, 0, 0.002)), (metal(r, 0.3, 1250, 0.05, 0.7), 0, 0.8), (unit(hiss(r, 0.25, 900, 6000) * decay(0.25, 0.05)), 0, 0.5))
    return mix(ping, (band(ping, None, 2600), 0.34, 0.5), (band(ping, None, 1500), 0.72, 0.28), (band(ping, None, 900), 1.14, 0.15), (thump(0.4, 110, 50, 0.09, 0.01), 0, 0.5))


# ---------------------------------------------------------------------------------------------------------------- the Howler

@loop('howl.drink', -27)
def _(name):
    # A horn that sounds inwards: wind over its rim, and the hum of far machines that goes down its throat
    o = Ring(4.0, name)
    o.add(o.noise(170, 420, 4) * o.slow(3, 0.7), 0.7)
    o.add(o.noise(480, 760, 5) * np.clip(o.slow(4, 1.4), 0, 2), 0.35)
    for k in range(4):
        b = sweep(o.r, 0.85, 1900, 260, 0.7) * points(0.85, [(0, 0), (0.6, 0.7), (0.78, 1), (0.85, 0)]) ** 1.5
        o.put(b, k, 0.3 * o.r.uniform(0.7, 1))
    o.add(o.tone(98, [1, 0.5, 0.4, 0.2, 0.15], 0.01, 3) * o.wave(1, 0.6), 0.35)
    return o


HOWL = (98, 146.8, 207.7)  # The Howler's three pipes: a fifth, and one that grates against it


@sound('howl.full', -23, 1)
def _(r, i):
    # Held: the three pipes hum with the lid shut
    x = sum(partials(0.9, [f, f * 2, f * 3], [1, 0.5, 0.25], [0.35] * 3, r, 0, 0.06) for f in HOWL)
    return mix((unit(sweep(r, 0.35, 1400, 300, 0.6) * swell(0.35, 0.28, 0.02)), 0, 0.5), (metal(r, 0.3, 260, 0.05, 0.5), 0.32, 0.8), (unit(x), 0.34, 0.6))


@sound('howl.shout', -9.7, 2)
def _(r, i):
    # Every machine of the works at once, backwards out of a horn: starts like a blow, holds, drops
    sec, k = 1.2, (1, 0.95)[i]
    t = axis(sec)
    bend = np.interp(t, [0, 0.06, 0.7, sec], [0.72, 1, 1, 0.6]) * (1 + 0.02 * np.sin(TAU * 27 * t)) * k
    env = points(sec, [(0, 0), (0.012, 1), (0.75, 0.85), (sec, 0)])
    x = np.zeros(len(t))
    for f in HOWL:
        m = np.cumsum(f * bend) / SR
        x += sum(a * np.sin(h * TAU * m + h) for h, a in enumerate((1, 0.95, 0.9, 0.8, 0.65, 0.5, 0.42, 0.34, 0.26, 0.2, 0.15, 0.1), 1))
    rough = 1 + 0.45 * np.sin(TAU * 54 * k * t)
    grind = gravel(r, sec, 1500, 400, 4200, 0.004)
    return soft(unit(mix((unit(x) * rough * env, 0, 1), (unit(hiss(r, sec, 350, 3600)) * env, 0, 0.42), (grind * env, 0, 0.5), (thump(0.7, 140, 40, 0.16), 0, 1.2))), 2.6)


# ---------------------------------------------------------------------------------------------------------------- the Mother Seam and the Colossus

@sound('seam.beat', -18, 2)
def _(r, i):
    # A heart of stone: two strokes, and glass that shivers after them
    one = lambda f: mix((thump(0.5, f * 1.9, f, 0.13, 0.006), 0, 1.2), (stone(r, 0.3, f * 1.6, 0.05, 0.4, 0.8), 0, 0.4))
    return mix(one(44), (one(38), 0.27, 0.75), (crystal(r, 1.0, (233.1, 220)[i], 0.25, 0.05, 0.05), 0.05, 0.16))


@sound('seam.hit', -19, 2)
def _(r, i): return mix(cracked(r, 150 * r.uniform(0.9, 1.1), 0.045, 1.0, 9), (crystal(r, 0.8, 415.3 * r.uniform(0.92, 1.1), 0.16, 0.1, 0.001), 0, 0.5), (crystal(r, 0.6, 622 * r.uniform(0.92, 1.1), 0.1, 0.1, 0.001), 0.02, 0.3))


@sound('seam.shut', -15, 1)
def _(r, i):
    return soft(unit(mix((growl(r, 1.5, 30, 0.3, 0.9, points(1.5, [(0, 0), (0.2, 0.7), (1.3, 1), (1.5, 0)]), ((1, 1.1), (2.3, 0.9), (5, 0.6), (11, 0.3))), 0, 1), (gravel(r, 1.4, 900, 200, 2400, 0.005) * swell(1.4, 0.3, 0.8), 0, 0.7),
                         (stone(r, 0.7, 50, 0.13, 0.8, 1.7), 1.38, 1.6))), 1.5)


@sound('seam.break', -10.5, 1)
def _(r, i):
    glass = [(crystal(r, 1.0, r.uniform(220, 1900), 0.16, 0.2, 0.0008), r.random() ** 1.4 * 1.6, r.uniform(0.2, 0.7)) for _ in range(28)]
    return soft(unit(mix(boom(r, 2.2, 28, 0.45, 0.9, 0, 1.3), (stone(r, 1.0, 46, 0.16, 1.0, 1.6), 0, 1), (chunks(r, 2.4, 70, 260, 0.024), 0.05, 1.0), *glass)), 2.0)


def organ(r, sec, f, env, air=0.2):
    """A pipe of basalt that is blown: odd harmonics most, breath, a slow start."""
    t = axis(sec)
    m = np.cumsum(f * (1 - 0.03 * np.exp(-t / 0.05)) * (1 + 0.004 * np.sin(TAU * 5 * t + r.uniform(0, TAU)))) / SR
    x = sum(a * np.sin(k * TAU * m + k * 0.5) for k, a in ((1, 1), (2, 0.45), (3, 0.6), (4, 0.25), (5, 0.35), (6, 0.15), (7, 0.2), (9, 0.1)))
    return (unit(x) + air * unit(hiss(r, sec, f * 2, f * 14))) * env


PIPES = (73.4, 87.3, 98, 110, 130.8, 146.8, 174.6)  # Seven basalt pipes on its back, in D minor


@sound('colossus.rise', -12, 1)
def _(r, i):
    # Six seconds: the floor hums, cracks, something enormous gets one leg under it, then the other, and stands
    sec = 6.0
    low = unit(hiss(r, sec, 24, 120) * points(sec, [(0, 0), (1.5, 0.6), (4.6, 1), (5.2, 0.5), (sec, 0)]))
    steps = [(mix(stone(r, 1.0, 40, 0.16, 0.9, 1.8), (chunks(r, 1.0, 24, 240, 0.022), 0.02, 0.6)), at, g) for at, g in ((1.2, 0.8), (2.7, 1.1), (4.3, 1.5))]
    groans = [(growl(r, 1.5, f, 0.25, 0.6, swell(1.5, 0.8, 0.2), ((1, 1.1), (2.3, 0.9), (5, 0.5), (10, 0.25))), at, 0.8) for at, f in ((0.3, 24), (1.7, 27), (3.1, 31))]
    notes = [(organ(r, 1.6, f, swell(1.6, 0.3, 0.6)), 4.35, 0.32) for f in (73.4, 110, 146.8)]
    return soft(unit(mix((low, 0, 0.9), *steps, *groans, *notes, (chunks(r, 4.8, 80, 320, 0.018, when=lambda q: q.random()), 0.6, 0.5), (gravel(r, 5.4, 500, 200, 2300, 0.005) * swell(5.4, 2.0, 2.2), 0.2, 0.6))), 1.9)


@sound('colossus.step', -14, 3)
def _(r, i):
    return soft(unit(mix(stone(r, 0.9, 38 * r.uniform(0.93, 1.08), 0.14, 0.7, 2.0), (chunks(r, 0.8, 14, 300, 0.016), 0.03, 0.4), (gravel(r, 0.7, 700, 180, 1700, 0.005) * decay(0.7, 0.18), 0.01, 0.5))), 1.7)


@sound('colossus.stomp_up', -18, 1)
def _(r, i):
    # Rock that is lifted and creaks: always higher, so that one knows it ends
    sec = 1.1
    t = axis(sec)
    f = 34 * (1 + 0.9 * (t / sec) ** 1.5)
    m = np.cumsum(f) / SR
    stick = (m % 1) ** 3
    creak = unit(band(stick - stick.mean(), 180, 1500)) * points(sec, [(0, 0), (0.15, 0.6), (1.02, 1), (sec, 0)])
    return mix((creak, 0, 1), (unit(hiss(r, sec, 60, 260) * swell(sec, 0.8, 0.1)), 0, 0.6), (gravel(r, sec, 500, 300, 2400, 0.004) * swell(sec, 0.9, 0.05), 0, 0.5), (chunks(r, 0.9, 12, 480, 0.012, when=lambda q: q.random()), 0.1, 0.35))


@sound('colossus.stomp', -11, 2)
def _(r, i):
    return soft(unit(mix(boom(r, 1.8, 27, 0.4, 0.7, 0, 1.5), (stone(r, 1.2, 36, 0.2, 1.0, 2.0), 0, 1.2), (chunks(r, 1.6, 44, 240, 0.024), 0.02, 0.9), (gravel(r, 1.6, 1000, 180, 2400, 0.005) * decay(1.6, 0.45), 0.01, 0.6))), 2.4)


@sound('colossus.sweep_up', -19, 1)
def _(r, i):
    return mix((growl(r, 0.9, 36, 0.2, 0.7, points(0.9, [(0, 0), (0.7, 1), (0.9, 0)])), 0, 1), (unit(sweep(r, 0.9, 500, 160, 0.6) * swell(0.9, 0.6, 0.1)), 0, 0.5), (stone(r, 0.3, 90, 0.05, 0.6, 1), 0.78, 0.7))


@sound('colossus.sweep', -12.5, 2)
def _(r, i):
    # A column through the air, and the end of it over the ground
    k = (1, 0.92)[i]
    a = sweep(r, 0.8, 120 * k, 620 * k, 0.7) * points(0.8, [(0, 0), (0.35, 1), (0.5, 0.8), (0.8, 0)])
    return soft(unit(mix((unit(a), 0, 1.1), (unit(hiss(r, 0.8, 30, 130) * swell(0.8, 0.35, 0.05)), 0, 0.9), (gravel(r, 0.7, 1100, 250, 3000, 0.005) * swell(0.7, 0.25, 0.1), 0.15, 0.7), (chunks(r, 0.7, 18, 320, 0.018), 0.32, 0.7))), 1.5)


@sound('colossus.rain_up', -17, 1)
def _(r, i):
    # Seven pipes struck like bells, 0.2 seconds apart
    return mix(*[(mix(partials(0.9, [f * 2, f * 4.02, f * 5.4, f * 8.1], [1, 0.5, 0.4, 0.2], [0.3, 0.16, 0.1, 0.05], r, 0, 0.001), (stone(r, 0.2, f * 3, 0.03, 0.6, 0.5), 0, 0.6)), 0.2 * k, 0.7 + 0.05 * k) for k, f in enumerate(PIPES)])


@sound('colossus.rain', -16.5, 3)
def _(r, i):
    return mix(stone(r, 0.3, 120 * r.uniform(0.88, 1.12), 0.045, 1.0, 1.3), (chunks(r, 0.5, 20, 480, 0.014), 0.006, 0.9), (partials(0.4, [r.choice(PIPES) * 4, 1340], [1, 0.4], [0.09, 0.04], r), 0, 0.3))


@sound('colossus.roar_up', -15, 1)
def _(r, i):
    # A countdown: each pipe joins the ones before it
    sec = 1.9
    notes = [(organ(r, sec - 0.26 * k, f, points(sec - 0.26 * k, [(0, 0), (0.06, 0.7), (sec - 0.26 * k - 0.05, 1), (sec - 0.26 * k, 0)])), 0.26 * k, 0.5) for k, f in enumerate(PIPES)]
    return soft(unit(mix(*notes, (unit(hiss(r, sec, 50, 300) * swell(sec, 1.7, 0.05)), 0, 0.5))), 1.3)


@sound('colossus.roar', -10, 1)
def _(r, i):
    sec = 1.4
    t = axis(sec)
    env = points(sec, [(0, 0), (0.015, 1), (0.9, 0.85), (sec, 0)])
    pipes = sum(organ(r, sec, f * 0.94, env, 0.3) for f in PIPES) * (1 + 0.35 * np.sin(TAU * 31 * t))
    return soft(unit(mix((unit(pipes), 0, 1.0), (growl(r, sec, 29, 0.3, 0.8, env, ((1, 1.2), (2.3, 1), (5, 0.7), (11, 0.4))), 0, 0.9), (unit(hiss(r, sec, 250, 3000)) * env, 0, 0.3), (chunks(r, 1.3, 40, 280, 0.022, when=lambda q: q.random()), 0.03, 0.6), (thump(0.8, 90, 30, 0.2), 0, 1.0))), 2.8)


@sound('colossus.stagger', -14, 1)
def _(r, i):
    falls = [(mix(stone(r, 0.7, f, 0.12, 0.9, 1.7), (chunks(r, 0.6, 14, 320, 0.018), 0.01, 0.7)), at, g) for at, f, g in ((0, 48, 0.9), (0.42, 42, 0.8), (0.95, 37, 1.2))]
    return soft(unit(mix(*falls, (organ(r, 1.2, 65.4, points(1.2, [(0, 0), (0.08, 1), (1.2, 0)])), 0.05, 0.35), (gravel(r, 1.5, 600, 200, 2400, 0.005) * swell(1.5, 0.7, 0.2), 0, 0.5))), 1.5)


@sound('colossus.sink', -16, 1)
def _(r, i):
    # Into lava: hiss, gulps, and the growl goes under
    sec = 2.4
    gulps = [(band(bubble(0.5, r.uniform(45, 90), 1.2, 0.12), None, 500), 0.3 + 0.24 * j * r.uniform(0.85, 1.15), r.uniform(0.7, 1.2)) for j in range(8)]
    return mix((growl(r, sec, 27, 0.2, 0.4, points(sec, [(0, 0), (0.3, 1), (1.4, 0.5), (sec, 0)])), 0, 0.8), *gulps, (unit(hiss(r, sec, 900, 5200) * points(sec, [(0, 0), (0.2, 1), (1.0, 0.5), (sec, 0)])), 0, 0.3), (unit(hiss(r, sec, 40, 240) * swell(sec, 0.5, 0.8)), 0, 0.7))


@sound('colossus.gather', -17, 1)
def _(r, i):
    # Stones that roll up to it, more and more of them, and lock
    late = lambda q: 0.15 + 0.8 * (1 - q.random() ** 1.8)
    return mix((chunks(r, 1.8, 46, 300, 0.018, when=late), 0, 1), (gravel(r, 1.9, 700, 220, 2400, 0.005) * swell(1.9, 1.5, 0.1), 0, 0.8), (unit(hiss(r, 1.9, 35, 170) * swell(1.9, 1.5, 0.1)), 0, 0.8), (stone(r, 0.6, 52, 0.11, 0.8, 1.6), 1.8, 1.5))


@sound('colossus.hurt', -17, 2)
def _(r, i): return mix(cracked(r, 76 * r.uniform(0.9, 1.12), 0.075, 1.3, 11), (partials(0.5, [r.choice(PIPES) * 2, r.choice(PIPES) * 4], [1, 0.5], [0.14, 0.08], r), 0, 0.3))


@sound('colossus.death', -10.5, 1)
def _(r, i):
    # Seven seconds: the pipes go out one after the other, downwards, knees, and then all of it at once
    parts = [(organ(r, 1.3, f * 0.97, points(1.3, [(0, 0), (0.05, 1), (1.3, 0)])), 0.05 + 0.36 * k, 0.4) for k, f in enumerate(reversed(PIPES))]
    parts += [(mix(stone(r, 1.0, 40, 0.16, 0.9, 1.9), (chunks(r, 0.9, 20, 280, 0.02), 0.02, 0.7)), at, g) for at, g in ((1.1, 0.8), (2.4, 1.0))]
    parts += [(boom(r, 2.4, 25, 0.5, 0.7, 0, 1.5), 3.6, 1.6), (stone(r, 1.4, 33, 0.22, 1.0, 2.0), 3.6, 1.4), (chunks(r, 3.2, 110, 240, 0.024), 3.62, 1.1), (gravel(r, 3.2, 900, 180, 2200, 0.005) * decay(3.2, 0.9), 3.62, 0.9)]
    return soft(unit(mix((unit(hiss(r, 3.8, 26, 120) * swell(3.8, 2.8, 0.3)), 0, 0.8), *parts)), 2.0)


# ---------------------------------------------------------------------------------------------------------------- the Stone Guard: the same stone, in tune

def fork(r, sec, f, ring):
    return mix(unit(partials(sec, [f, f * 1.002, f * 2, f * 6.27], [1, 0.6, 0.22, 0.25], [ring, ring, ring * 0.5, ring * 0.12], r, 0, 0.002)), (stone(r, 0.1, 420, 0.012, 0.4, 0.4), 0, 0.4))


@sound('guard.wake', -21, 1)
def _(r, i):
    return mix((fork(r, 1.5, 293.7, 0.45), 0, 0.8), (fork(r, 1.3, 440, 0.4), 0.28, 0.7), (growl(r, 0.9, 73.4, 0.06, 0.3, swell(0.9, 0.35, 0.1)), 0.35, 0.5), (stone(r, 0.4, 92, 0.06, 0.5, 1.3), 1.0, 0.9), (chunks(r, 0.4, 7, 420, 0.014), 0.5, 0.3))


@sound('guard.order', -24, 1)
def _(r, i): return fork(r, 0.5, 440, 0.11)


@sound('guard.idle', -27, 2)
def _(r, i):
    f = (73.4, 82.4, 65.4)[i]
    return mix((growl(r, 0.9, f, 0.04, 0.15, swell(0.9, 0.35, 0.15)), 0, 0.5), (unit(partials(1.1, [f * 4, f * 4.01, f * 6], [1, 0.8, 0.4], [0.4, 0.4, 0.3], r, 0, 0.12)), 0.05, 0.6))


@sound('guard.strike', -21, 2)
def _(r, i): return mix(fork(r, 0.7, (293.7, 329.6, 261.6)[i], 0.10) * 0.35, (stone(r, 0.25, 130, 0.035, 0.9, 1.1), 0, 1.6), (metal(r, 0.25, 587, 0.05, 0.7, BAR), 0, 0.7))


# ---------------------------------------------------------------------------------------------------------------- the Skyship

@loop('ship.burner', -19)
def _(name):
    # A tongue of fire the height of a man into a bag the size of a barn, which gives it a deep hollow note
    o = Ring(4.0, name)
    surge = o.wave(1.5, 0.6, power=1.5) * o.slow(3, 0.5)
    o.add(o.noise(95, 150, 6) * surge, 1.1)
    o.add(o.noise(190, 290, 6) * surge, 0.7)
    o.add(o.noise(45, 420) * o.slow(9, 1.0), 0.45)
    o.add(o.noise(600, 2600) * surge * o.slow(17, 0.9), 0.16)
    for k in range(6): o.put(thump(0.3, 150, 70, 0.07, 0.01), k * 4 / 6 + 0.1, 1.4)
    return soft(unit(o.x), 1.2)


@loop('ship.props', -21)
def _(name):
    # Two big wooden screws, not quite together: each blade that passes is a soft blow
    o = Ring(4.0, name)
    for rate, a in ((11, 1.0), (11.75, 0.8)):
        beats = int(round(rate * 4))
        for k in range(beats):
            b = mix((thump(0.09, 125, 78, 0.024, 0.006), 0, 1), (unit(hiss(o.r, 0.09, 250, 1500) * swell(0.09, 0.03)), 0, 0.35))
            o.put(b, k * 4 / beats, a * o.r.uniform(0.85, 1))
    o.add(o.tone(66, [1, 0.6, 0.4, 0.2, 0.1], 0.006, 3), 0.25)
    o.add(o.noise(180, 1100) * o.slow(3, 0.5), 0.16)
    return o


@loop('ship.wind', -25)
def _(name):
    # Wind over cloth, and two ropes that hum with it
    o = Ring(6.0, name)
    gust = o.slow(0.7, 0.9)
    o.add(o.noise(150, 800) * gust * o.slow(5, 0.4), 0.8)
    o.add(o.noise(1100, 3600) * gust ** 1.6, 0.14)
    for f in (311, 415): o.add(o.tone(f, [1, 0.3], 0.02, 3) * np.clip(gust - 0.7, 0, 1.5) * o.slow(3, 0.8), 0.14)
    o.often(0.8, lambda r: unit(hiss(r, 0.1, 200, 1200) * decay(0.1, 0.018)), gain=(0.2, 0.7))
    return o


@sound('ship.creak', -25, 2)
def _(r, i):
    # A rope takes the load over a wooden cleat
    sec = r.uniform(0.5, 0.8)
    t = axis(sec)
    f = r.uniform(26, 38) * (1 + 0.7 * np.sin(np.pi * t / sec) + 0.1 * np.sin(TAU * 3 * t))
    m = np.cumsum(f) / SR
    stick = (m % 1) ** 6
    x = band(stick - stick.mean(), 320, 1500) * swell(sec, sec * 0.4, 0, sec * 0.5)
    return mix((unit(x), 0, 0.9), (unit(hiss(r, sec, 600, 2200) * swell(sec, sec * 0.5)), 0, 0.07), (wood(r, 0.12, 210, 0.025), sec * 0.9, 0.4))


@sound('ship.moor', -19, 1)
def _(r, i):
    chain = [(metal(r, 0.12, 760 * r.uniform(0.9, 1.1), 0.018, 0.5), 0.055 * j, 0.5) for j in range(6)]
    return mix(*chain, (metal(r, 0.6, 205, 0.11, 0.5, hit=0.9), 0.36, 1.0), (thump(0.25, 120, 56, 0.05), 0.36, 1.0), (wood(r, 0.2, 130, 0.045), 0.37, 0.7), (metal(r, 0.2, 520, 0.03, 0.5), 0.52, 0.5))


@sound('ship.drop', -22, 2)
def _(r, i):
    return mix(metal(r, 0.16, (480, 510)[i], 0.024, 0.5, hit=0.8), (wood(r, 0.1, 220, 0.022), 0, 0.7), (unit(sweep(r, 0.5, 1500, 500, 0.6) * swell(0.5, 0.1, 0.05)), 0.06, 0.45))


# ================================================================================================================ writing

SOUNDS = os.path.join(ASSETS, 'sounds')


def files(id):
    """The names of the files of a sound, as sounds.json has them."""
    path = id.replace('.', '/')
    return [path] if FILES[id] == 1 else [f'{path}{i + 1}' for i in range(FILES[id])]


def made(id, i, top=TOP):
    """One file's sound, as loud as it should be, and with quiet ends."""
    if id in LOOPS:
        x = MAKE[id](id)
        x = x.x if isinstance(x, Ring) else x
        # Nothing the ear can't hear, and no fizz: the top is taken off as on a game's old tapes
        return level(around(unit(x), 24, 11500), LOUD[id], True, top)
    x = MAKE[id](rng(f'{id}#{i}'), i)
    x = band(np.concatenate([unit(x), np.zeros(n(0.02))]), 24, 12000)
    return fade(level(cut(x), LOUD[id], False, top), 0.0006, 0.02)


def cut(x):
    """Takes off the end that nobody hears any more: 55 dB under the loudest."""
    a = np.abs(x)
    last = np.nonzero(a > a.max() * 10 ** (-55 / 20))[0][-1]
    return x[:min(len(x), last + n(0.02))]


def sounds_json():
    return {id: {'subtitle': f'subtitles.clamorworks.{id}', 'sounds': [{'name': f'clamorworks:{f}', 'attenuation_distance': RANGE[id]} for f in files(id)]} for id in SUBTITLE if id in MAKE}


def write(path, obj):
    with open(path, 'w', encoding='utf-8') as f:
        json.dump(obj, f, indent=1)
        f.write('\n')


def doc():
    """The list at the end of docs/art/sound.md."""
    path, rows = os.path.join(HERE, '../../docs/art/sound.md'), []
    for line in TABLE.strip().split('\n'):
        if line.startswith('## '): rows += ['', '##' + line[1:], '', '| Sound | Heard | Subtitle | When |', '| --- | --- | --- | --- |']
        elif line.strip():
            id, _, far, words, when = [c.strip() for c in line.split('|')]
            kind = id.split('.')
            name = f'machine("{kind[1]}")' if kind[0] == 'machine' else f'{kind[1].upper()}.{kind[2]}()' if len(kind) == 3 and kind[1] != 'cinder' else id.upper().replace('.', '_')
            rows.append(f'| `{name}` | {far} | {words} | {when} |')
    with open(path, encoding='utf-8') as f: text = f.read()
    mark = '<!-- written by tools/gen/sounds.py from here on -->'
    with open(path, 'w', encoding='utf-8') as f: f.write(text[:text.index(mark)] + mark + '\n' + '\n'.join(rows) + '\n')


def build(*only):
    for id in SUBTITLE:
        if id not in MAKE: print(f'  no recipe for {id}', file=sys.stderr)
    for id in MAKE:
        if only and not any(o in id for o in only): continue
        for i, f in enumerate(files(id)):
            path = os.path.join(SOUNDS, f + '.ogg')
            os.makedirs(os.path.dirname(path), exist_ok=True)
            if id in LOOPS:
                encode_loop(made(id, i), path)
                continue
            # What the codec adds on top of loud peaks must not clip
            for top in (TOP, 0.7, 0.6):
                encode(made(id, i, top), path)
                if LOUD[id] < -18 or np.abs(decode(path)).max() < 0.95: break
    wanted = {os.path.join(SOUNDS, f + '.ogg') for id in MAKE for f in files(id)}
    for folder, _, names in os.walk(SOUNDS):
        for name in names:
            if os.path.join(folder, name) not in wanted: os.remove(os.path.join(folder, name))
    write(os.path.join(ASSETS, 'sounds.json'), sounds_json())
    doc()
    write(os.path.join(HERE, 'names/sound.json'), {'extra': {f'subtitles.clamorworks.{id}': SUBTITLE[id] for id in SUBTITLE}})


if __name__ == '__main__':
    build(*sys.argv[1:])

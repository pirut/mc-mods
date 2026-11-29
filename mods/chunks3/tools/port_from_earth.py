#!/usr/bin/env python3
"""Ports Earth Platform's engine changes into Chunks3.

Until Earth Platform depends on Chunks3, its cubic engine keeps changing in its own tree. This turns
the engine part of an Earth commit range into a patch on this library (package, mod id, mixin names and
-D flags renamed, Earth-only files left out) and applies it. Hunks that no longer fit, because the
library changed those lines (its loader wiring, for one), are left in .rej files to port by hand.

    python3 mods/chunks3/tools/port_from_earth.py ../earth-platform 59fdd45..main

Run it from the root of mc-mods with a clean work tree. Chunks3 0.1.0-alpha.1 was made from Earth
Platform at 59fdd45 (build 69). Ports since: 59fdd45..4e639cc5 (build 74), then 4e639cc5..9960621f
(build 87 and #335). The last Earth commit ported is 9960621f, so the next port starts there:

    python3 mods/chunks3/tools/port_from_earth.py ../earth-platform 9960621f..origin/main

Write the range in the commit message. What the tool leaves to do by hand:
- .rej files: a three-way merge (Earth's file at both ends of the range, renamed, against Chunks3's) is
  easier to resolve than the hunks; then delete the .rej and .orig files.
- Files it does not map are listed as left out. Check each: Earth's lang file (en_us.json) and
  docs/FLAGS.md carry engine keys and flags among Earth's own (copy the engine ones to Chunks3's
  en_us.json and FLAGS.md), and the loaders' mods.toml and fabric.mod.json name any new mixin config.
- Where Earth and Chunks3 do the same thing two ways, Chunks3's API stays and Earth's change is
  adapted to it (Earth's pending structure ticks became CubeExtras, its MissingTerrainException is
  CubeGenerator.missingData or CubePending, its climate comes through CubeGenerator's climate hooks).
"""
import re
import subprocess
import sys

# Earth Platform path prefix -> Chunks3 path prefix. Anything not listed is Earth's own and is left out.
PATHS = [
    ('minecraft/src/main/java/io/earthplatform/minecraft/cubic/', 'mods/chunks3/common/src/main/java/io/github/pirut/chunks3/'),
    ('minecraft/src/test/java/io/earthplatform/minecraft/cubic/', 'mods/chunks3/common/src/test/java/io/github/pirut/chunks3/'),
    ('minecraft/src/main/java/io/earthplatform/minecraft/diagnostics/', 'mods/chunks3/common/src/main/java/io/github/pirut/chunks3/diagnostics/'),
    ('minecraft/src/test/java/io/earthplatform/minecraft/diagnostics/', 'mods/chunks3/common/src/test/java/io/github/pirut/chunks3/diagnostics/'),
    ('minecraft/src/main/java/io/earthplatform/minecraft/platform/', 'mods/chunks3/common/src/main/java/io/github/pirut/chunks3/platform/'),
    ('minecraft/src/neoforge/java/io/earthplatform/minecraft/neoforge/', 'mods/chunks3/neoforge/src/main/java/io/github/pirut/chunks3/neoforge/'),
    ('fabric/src/main/java/io/earthplatform/minecraft/fabric/', 'mods/chunks3/fabric/src/main/java/io/github/pirut/chunks3/fabric/'),
    ('minecraft/src/main/resources/earthplatform.cubic.mixins.json', 'mods/chunks3/common/src/main/resources/chunks3.mixins.json'),
    ('geography/src/main/java/io/earthplatform/geography/globe/NamedThreads.java', 'mods/chunks3/common/src/main/java/io/github/pirut/chunks3/util/NamedThreads.java'),
    ('geography/src/main/java/io/earthplatform/geography/globe/TickShare.java', 'mods/chunks3/common/src/main/java/io/github/pirut/chunks3/util/TickShare.java'),
    ('geography/src/main/java/io/earthplatform/geography/globe/DataWaits.java', 'mods/chunks3/common/src/main/java/io/github/pirut/chunks3/util/DataWaits.java'),
    ('minecraft/src/main/resources/assets/earthplatform/shaders/core/earthplatform_water.', 'mods/chunks3/common/src/main/resources/assets/chunks3/shaders/core/chunks3_water.'),
    ('geography/src/main/java/io/earthplatform/geography/globe/MemoryPressure.java', 'mods/chunks3/common/src/main/java/io/github/pirut/chunks3/util/MemoryPressure.java'),
    ('minecraft/src/test/java/io/earthplatform/geography/globe/MemoryPressureTest.java', 'mods/chunks3/common/src/test/java/io/github/pirut/chunks3/util/MemoryPressureTest.java'),
    ('minecraft/src/test/java/io/earthplatform/geography/globe/MemoryPressureTestBridge.java', 'mods/chunks3/common/src/test/java/io/github/pirut/chunks3/util/MemoryPressureTestBridge.java'),
    ('minecraft/src/main/resources/earthplatform.axiom.mixins.json', 'mods/chunks3/common/src/main/resources/chunks3.axiom.mixins.json'),
    ('minecraft/src/main/resources/earthplatform.create.mixins.json', 'mods/chunks3/common/src/main/resources/chunks3.create.mixins.json'),
    ('fabric/src/main/resources/earthplatform.axiom.mixins.json', 'mods/chunks3/fabric/src/main/resources/chunks3.axiom.mixins.json'),
    ('minecraft/src/neoforge/resources/earthplatform.neoforge.mixins.json', 'mods/chunks3/neoforge/src/main/resources/chunks3.neoforge.mixins.json'),
]
# Files under Earth's own packages that the engine uses: mapped first, ahead of EARTH_ONLY.
ENGINE_FILES = [
    ('minecraft/src/main/java/io/earthplatform/minecraft/cubic/earth/ModdedBiomes.java', 'mods/chunks3/common/src/main/java/io/github/pirut/chunks3/gen/ModdedBiomes.java'),
    ('minecraft/src/main/java/io/earthplatform/minecraft/cubic/compat/EarthTemperature.java', 'mods/chunks3/common/src/main/java/io/github/pirut/chunks3/compat/CubicTemperature.java'),
    ('minecraft/src/main/java/io/earthplatform/minecraft/cubic/compat/EarthWeatherProfile.java', 'mods/chunks3/common/src/main/java/io/github/pirut/chunks3/compat/WeatherProfile.java'),
]
# Earth's own parts of the engine package, and loader glue that only wires Earth's features.
EARTH_ONLY = re.compile(r'/cubic/(earth|play|jet)/|/mixin/(CubicJet\w*|Earth\w*|CubicBoat|CubicCurrentMove|GliderTurn|CubicWaterTint)Mixin\.java$'
                        r'|/compat/(SableWind|CreateSkyCompat)\.java$|/mixin/compat/CreateSky\w*Mixin\.java$|/cubic/CubicSettings\.java$|EarthPlatform(NeoForge|Fabric|FabricClient)\.java$'
                        r'|NeoForgeBuildCheck\.java$|/neoforge/mixin/(ElytraFlight|GliderChunkLoad)Mixin\.java$'
                        r'|/fabric/mixin/(ElytraWear|PresetEditor)Mixin\.java$|(FirstVisit|Cubic)Bench\.java$'
                        # Sun and seasons by longitude and latitude, the Earth's own advancements, Earth bug reports,
                        # and tests of Earth's world settings.
                        r'|/mixin/(CubicClientSkyTick|CubicDaylightDetector|CubicLocalTime|CubicSunBurn)Mixin\.java$'
                        r'|/neoforge/(BugReport|PlaceTrigger)GameTests\.java$|/CubicSettings\w*Test\.java$')
# Names saved in worlds and player data: kept as Earth Platform wrote them, so its worlds load unchanged.
SAVED = ['"earthplatform.cubic_home"', '"earthplatform_cubic_portals"', '"earthplatform:twilight_return"', '"earthplatform:aether_return"',
         '"earthplatform_forced_heights"']


def rename(text):
    kept = {}
    for i, name in enumerate(SAVED):
        token = '\0SAVED%d\0' % i
        kept[token] = name
        text = text.replace(name, token)
    for old, new in [('io.earthplatform.minecraft.cubic.earth.ModdedBiomes', 'io.github.pirut.chunks3.gen.ModdedBiomes'),
                     ('io.earthplatform.minecraft.cubic', 'io.github.pirut.chunks3'),
                     ('io.earthplatform.minecraft.diagnostics', 'io.github.pirut.chunks3.diagnostics'),
                     ('io.earthplatform.minecraft.platform', 'io.github.pirut.chunks3.platform'),
                     ('io.earthplatform.minecraft.neoforge', 'io.github.pirut.chunks3.neoforge'),
                     ('io.earthplatform.minecraft.fabric', 'io.github.pirut.chunks3.fabric'),
                     ('io.earthplatform.geography.globe.NamedThreads', 'io.github.pirut.chunks3.util.NamedThreads'),
                     ('io.earthplatform.geography.globe.TickShare', 'io.github.pirut.chunks3.util.TickShare'),
                     ('io.earthplatform.geography.globe.DataWaits', 'io.github.pirut.chunks3.util.DataWaits'),
                     ('io.earthplatform.geography.globe.MemoryPressure', 'io.github.pirut.chunks3.util.MemoryPressure'),
                     ('package io.earthplatform.geography.globe;', 'package io.github.pirut.chunks3.util;'),
                     ('io.earthplatform.minecraft.EarthPlatformMod.LOGGER', 'io.github.pirut.chunks3.Cubic.LOGGER'),
                     ('io.earthplatform.minecraft.EarthPlatformMod.MOD_ID', 'io.github.pirut.chunks3.Cubic.MOD_ID'),
                     ('import io.earthplatform.minecraft.EarthPlatformMod;', 'import io.github.pirut.chunks3.Cubic;'), ('EarthPlatformMod.LOGGER', 'Cubic.LOGGER'), ('EarthPlatformMod.MOD_ID', 'Cubic.MOD_ID'),
                     ('io/earthplatform/minecraft/cubic/', 'io/github/pirut/chunks3/'),
                     ('earthplatform$', 'chunks3$'), ('earthplatform.cubic.mixins.json', 'chunks3.mixins.json'),
                     ('"earthplatform.', '"chunks3.'), ('earthplatform_water', 'chunks3_water'), ('assets/earthplatform/', 'assets/chunks3/'), ('-Dearthplatform.', '-Dchunks3.')]:
        text = text.replace(old, new)
    text = re.sub(r'earthplatform\.(\w+)\.mixins\.json', r'chunks3.\1.mixins.json', text)
    text = re.sub(r'\bEarthTemperature\b', 'CubicTemperature', text)
    text = re.sub(r'\bEarthWeatherProfile\b', 'WeatherProfile', text)
    # Earth's settings class: the engine's part of it is Chunks3's own config.
    text = text.replace('io.github.pirut.chunks3.play.EarthConfig', 'io.github.pirut.chunks3.config.Chunks3Config').replace('EarthConfig', 'Chunks3Config')
    for token, name in kept.items():
        text = text.replace(token, name)
    return text


def map_path(path):
    if path == '/dev/null':
        return path
    for old, new in ENGINE_FILES:
        if path == old:
            return new
    for old, new in PATHS:
        if path.startswith(old) and not EARTH_ONLY.search(path):
            return new + path[len(old):]
    return None


def main():
    if len(sys.argv) != 3:
        sys.exit(__doc__)
    earth, commits = sys.argv[1], sys.argv[2]
    diff = subprocess.run(['git', '-C', earth, 'diff', '--no-renames', '--binary', commits],
                          check=True, capture_output=True, text=True).stdout
    out, keep, skipped = [], False, []
    for chunk in re.split(r'(?m)^(?=diff --git )', diff):
        if not chunk.startswith('diff --git '):
            continue
        a, b = re.match(r'diff --git a/(\S+) b/(\S+)', chunk).groups()
        target = map_path(b) or map_path(a)
        if target is None:
            skipped.append(b)
            continue
        chunk = chunk.replace('a/' + a, 'a/' + target).replace('b/' + b, 'b/' + target)
        chunk = rename(chunk)
        # A file moved to another package (ENGINE_FILES) declares the package it lands in.
        package = 'package ' + '.'.join(target.split('/java/', 1)[1].split('/')[:-1]) + ';'
        chunk = re.sub(r'(?m)^([ +-])package io\.github\.pirut\.chunks3[\w.]*;$', lambda m: m.group(1) + package, chunk)
        out.append(chunk)
    if not out:
        print('No engine changes in', commits)
        return
    patch = ''.join(out)
    print('Porting %d engine files (%d Earth-only files left out)' % (len(out), len(skipped)))
    result = subprocess.run(['git', 'apply', '--reject', '--whitespace=nowarn'], input=patch, text=True)
    if result.returncode != 0:
        print('Some hunks did not apply: each is in a .rej file next to its file. Port those by hand, delete the .rej\n'
              'files, then build and test (./gradlew :chunks3:build).')
        sys.exit(result.returncode)


if __name__ == '__main__':
    main()

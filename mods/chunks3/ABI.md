# What other mods are built against

Chunks3 is a library, and three mods are built against more of it than its documented API. This file lists what, which
tests pin it on each loader, and what to do when a change has to move one. The tables themselves are code:
`common/src/abiTest/java/io/github/pirut/chunks3/abi/Abi.java`.

| Group | Pinned for | What is pinned | Pinned by |
|---|---|---|---|
| `Abi.CONSUMER` | Earth Platform's companions, once Earth's engine is Chunks3: Pirut Compat (`EarthCompat`), Blood Feud (`Earth`) | Public classes, methods and fields they look up by reflection, with exact descriptors and static/instance shape; the build range (`CubeWorld.MIN_Y` -16384, `MAX_Y` 16383) | `ConsumerAbiTest`, and `PublicConsumerFixture` compiled against the jar |
| `Abi.AXIS` | Axis Mundi's mixins, accessors, tests and playtest harness | Private and package-private members: `CubicEvents.ARRIVALS` and `arrive`, the arrival record's `player()`/`source()`/`waiting`, the synchronous-load and landing methods of `ServerCubeWorld`, its saves-queue (`UntouchedStoreQueue`) and the fields tests reach, the fog and weather hooks | `AxisPrivateTargetsTest` |
| `Abi.AXIS_CALLS` | The same mixins | Calls those mixins inject at (`ServerTasks.await` in `loadAllNow`, `standOn`, `landHeld` and `List.get` in `arrive`, `CompletableFuture.get` in `drainEntryOnce`, the 5-argument `arriveWhenReady` into the 6-argument one), still made by the method that makes them | `AxisPrivateTargetsTest` |
| `Abi.EARTH_WORLDS` | Blood Feud's `Earth.Api.find` | The shape of Earth's own `io.earthplatform.minecraft.cubic.play.EarthWorlds`: a static `session` whose declared type has instance fields `server` (`MinecraftServer`) and `landing` (`int[]`) | `EarthWorldsSessionAbiTest` |

The Axis mixin sources in `mods/axismundi` are read by the tests, so a new `@Shadow`, `@Accessor`, injector method or
injection point in Axis that names a Chunks3 member fails `everyAxisMixinTargetIsPinned` until it is added to the table.

## Running it

```
./gradlew :chunks3:neoforge:test --tests 'io.github.pirut.chunks3.abi.*'
./gradlew :chunks3:fabric:test --tests 'io.github.pirut.chunks3.abi.*'
```

Both build the jar the loader ships first (`jar` on NeoForge, `remapJar` on Fabric) and read class files from it and
from the classes the tests run on. Nothing is loaded, so no game starts. Both loaders' `test` tasks also compile
`common/src/abiFixture` against the loader's jar (task `compileAbiFixture`).

- NeoForge's jar is compared exactly.
- Fabric's shipped jar uses intermediary names. The test translates each pinned Minecraft type to its exact intermediary name and compares the full descriptor. The named development classes are also checked.
- `compileAbiFixture` compiles against `jar`, not `remapJar`, on Fabric: the remapped jar has no Mojang names to compile
  against, and `jar` is exactly what `remapJar` remaps.

## When a change has to move a pinned member

1. Do not rename or re-sign it quietly. Add the new member beside the old one and keep the old one delegating, if that
   works. For a private Axis member, release Axis against the new shape first or in the same release, and update the
   Axis entry in `Abi.AXIS` in the same pull request as the Axis change.
2. For `Abi.CONSUMER`, the companions look the class up by name, so a moved or renamed one needs a companion release
   that knows both names (Pirut Compat and Blood Feud keep their old-Earth fallback for this) before the engine is
   switched in a pack.
3. Update the table in the same pull request, with the new `pinnedBy`. A table edit is a compatibility decision: review
   it as one.

## What this does not prove

- That Blood Feud and Pirut Compat work: only that what they look up is there. Their lookups read the old Earth
  namespace today (`io.earthplatform.minecraft.cubic.`); preferring the relocated names, with that fallback, is a
  separate companion change. This pins the target they will be given.
- Earth's real `EarthWorlds`. It is Earth's class, in Earth's repository. `Abi.EARTH_WORLDS` and the copy in
  `common/src/abiTest/java/io/earthplatform/...` are the specification; Earth runs the same table against its own
  class (and Blood Feud against a running session) before the engine is switched.
- That the packaged mixins apply in game, or that a refactor kept a mixin's behaviour: the Axis retail matrix does that.
- CubicFlight 0.2.0-local. It binds the removed old engine owners and is not supported with this migration.

# Chunks3 for Minecraft 1.20.1 (Forge)

The Chunks3 cubic engine for Minecraft 1.20.1 on Forge 47 (Java 17). Same mod id (`chunks3`), same engine
and API as [Chunks3](../chunks3) on 1.21.1, built for the older game.

## How it is made

`mods/chunks3` (1.21.1) is the source of the engine. This folder was made by a 3-way merge of each engine
file: Earth Platform's engine at the point its 1.20.1 branch forked (base), Earth's `mc/1.20.1` branch
(the 1.20.1 backports), and current Chunks3. Where 1.21 APIs don't exist, the 1.20.1 stand-ins are used:

- `platform/Payloads`: payload types and codecs of the mod's own (no `CustomPacketPayload`/`StreamCodec`),
  one Forge `SimpleChannel` per payload.
- `client/MeshBuffer`: pooled `BufferBuilder`s instead of `ByteBufferBuilder`/`MeshData`.
- `util/Java17`: `Math.clamp`, `ceilDiv` and thread helpers that Java 21 has.
- Portals: 1.20.1's `PortalInfo` path, with Chunks3's portal index and frame-link API.

Engine changes still land in `mods/chunks3` first, then come here.

## Differences from the 1.21.1 build

- Forge only (no Fabric 1.20.1 build yet).
- Embeddium (Sodium options page) and Oculus (shader packs) instead of Sodium and Iris, both optional.
- Compat for mods that only exist on 1.21 (Sable, PMWeather, Create Simulated, Flashback) is left out.
- Opening a Cubic world shows vanilla 1.20.1's "experimental settings" warning once per world, as for any
  world with a custom dimension type.

## Build and test

```
./gradlew :chunks3-1.20.1:forge:build
```

Tests run on plain JUnit with Minecraft and Forge on the classpath but no game loaded (ModDevGradle's legacy
plugin has no unit-test mode), so the few tests that need the engine's mixins applied are skipped here.

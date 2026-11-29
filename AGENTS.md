# mc-mods — Agent Instructions

## Chunks3 is the home of the cubic engine

Chunks3 (`mods/chunks3`) is the home of the cubic engine. Any change to the cubic engine that Earth Platform needs (cube storage, generation pipeline, far terrain/LOD renderer, lighting, networking, engine mixins, engine flags and settings) is made in Chunks3 first, in a Chunks3 PR. Earth Platform then takes the same change in its own copy of the engine (until it depends on Chunks3), and its PR links the Chunks3 PR.

Earth Platform must never have an engine feature that Chunks3 lacks. Earth-only work (Earth data and terrain look, jet stream, Earth travel, Earth's own compat) stays in Earth. If an engine change somehow lands in Earth first, port it to Chunks3 in the same session with `mods/chunks3/tools/port_from_earth.py` (the port tool is only the catch-up path).

## Repo layout and build

- Each mod lives under `mods/<mod>/` with its own version, changelog, and release tag (`<folder>-v<version>`). See `README.md`.
- Build one mod with `./gradlew :<mod>:build` (for example `./gradlew :chunks3:build`). Java 21.

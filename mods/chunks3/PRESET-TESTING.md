# Standalone preset visibility (row 3 PRESET)

The shared client mixin filters both `WorldCreationUiState` picker lists when they are initialized and
whenever datapacks rebuild them. Earth calls `PresetVisibility.hideStandaloneByDefault()` during client initialization. Only the exact `chunks3:cubic`
preset is hidden; normal/extended tags and the preset/dimension registry entries are retained.

Run the same policy tests in each loader, then compile/package both client mixin targets:

```sh
./gradlew :chunks3:neoforge:test :chunks3:fabric:test --tests '*PresetVisibilityTest'
./gradlew :chunks3:neoforge:test --tests '*MixinConfigTest'
./gradlew :chunks3:neoforge:build :chunks3:fabric:build
```

The loader-neutral suite covers normal/alternate list filtering and refresh, exact identity, null/custom
entries, ordering, standalone/Axis defaults, both pack overrides and source-list preservation. These are
policy tests; they do not certify an actual game picker or save/reopen.

For **each retail loader**, retain logs and screenshots from the packaged consumer fixture:

| Installed mods / JVM override | Normal and alternate picker expectation |
| --- | --- |
| Chunks3 alone; no override | Existing choices, including Cubic |
| Chunks3 + Axis Mundi; no override | Existing choices, including Cubic and Axis's choices |
| Chunks3 + Earth; no override | Only Cubic removed; Earth and other choices retained |
| Chunks3 + Earth + Axis; no override | Only Cubic removed; Earth and Axis choices retained |
| Chunks3 + Earth; `-Dchunks3.showStandalonePreset=true` | Cubic available again |
| Chunks3 alone; `-Dchunks3.showStandalonePreset=false` | Only Cubic removed |

Open Create World, inspect both lists, reload a datapack, and inspect both again. Include a pack that adds
Cubic to the extended tag. With hiding active, verify registry lookup and explicit datapack references to
`chunks3:cubic` still resolve. Reopen a Cubic world created without Earth and an existing Earth world;
confirm each keeps its dimension type, generator pin and terrain. Repeat Earth `earth-v1`, pinned Highlands
and no-pin Highlands. In the Earth golden comparison, retain the ordered attach/spawn trace and actual spawn
XYZ and assert that standalone smooth-ground behavior is absent on `earthplatform:cubic`. This patch changes
no generator, dimension registration, attachment or spawn code. Those runtime WORLD gates still require
the Earth adapter and baseline comparison; policy unit tests are not substitutes for them.

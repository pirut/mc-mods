# mc-mods

JR Bussard's small Minecraft mods, in one repo. Each mod lives in its own folder under [`mods/`](mods), has its
own version and changelog, and is released on its own.

## Mods

| Mod | What it does | Loaders | Get it |
| --- | --- | --- | --- |
| [CC: Agent](mods/cc-agent) | Lets Claude Code, Codex or any MCP client write programs for and drive CC: Tweaked computers and turtles. | NeoForge, Fabric | [Releases](https://github.com/pirut/mc-mods/releases?q=cc-agent) |
| [Bug Courier](mods/bug-courier) | A clear in-game way for players to report bugs to the mods they play. | NeoForge, Fabric | [Releases](https://github.com/pirut/mc-mods/releases?q=bug-courier) |
| [Create: Seaworthy](mods/seaworthy) | Watertight hulls for Create Aeronautics and Sable ships: dry hulls below the waterline, displacement buoyancy, and compartments that flood through holes. | NeoForge, Fabric | [Releases](https://github.com/pirut/mc-mods/releases?q=seaworthy) |
| [Blood Feud](mods/bloodfeud) | Mobs that remember you: the ones that watch you kill their kind rise as named Brutes, band into packs with a home and a Boss, feud with rival packs and crown Kings. | NeoForge, Fabric | [Releases](https://github.com/pirut/mc-mods/releases?q=bloodfeud) |
| [Chunks3](mods/chunks3) | Cubic chunks as a library: other mods register dimensions up to 32,768 blocks tall, with a distant terrain renderer. The engine of Earth Platform. | NeoForge, Fabric | [Releases](https://github.com/pirut/mc-mods/releases?q=chunks3) |
| [Chunks3 for 1.20.1](mods/chunks3-1.20.1) | The same engine for Minecraft 1.20.1 on Forge 47 (Java 17), ported from Chunks3 with Earth Platform's 1.20.1 backports. Embeddium and Oculus in place of Sodium and Iris. | Forge 1.20.1 | [Releases](https://github.com/pirut/mc-mods/releases?q=chunks3-1.20.1) |
| [Axis Mundi](mods/axismundi) | The Nether below. The End above. One world. The real vanilla Nether, Overworld and End, stacked at full scale in one cubic world, with blended seams between them. Needs Chunks3. | NeoForge, Fabric | [Releases](https://github.com/pirut/mc-mods/releases?q=axismundi) |
| [Pirut Compat](mods/pirutcompat) | Compatibility fixes for the Pirut Pack's mods: Earth Platform's cubic heights and cube loading, the WorldEdit startup freeze, the Neruina stop hang and a few dedicated-server crashes. | NeoForge | [Releases](https://github.com/pirut/mc-mods/releases?q=pirutcompat) |
| [Pirut Lib](mods/pirutlib) | The shared library behind these mods: the same server hooks on NeoForge and Fabric, title cards, save data and spawn spots. Mods nest it, so players never install it by hand. | NeoForge, Fabric | [Releases](https://github.com/pirut/mc-mods/releases?q=pirutlib) |
| [Bible Study](mods/biblestudy) | Craft a Holy Bible and read it in game: 98 downloadable public-domain translations in 41 languages, bookmarks, highlights, notes, verse of the day, reading plans and Bible studies. | NeoForge, Fabric | [Releases](https://github.com/pirut/mc-mods/releases?q=biblestudy) |
| [Chicken Burger](mods/chickenburger) | Stack bread, cooked chicken and bread in a crafting table for a Chicken Burger that fills your hunger all the way. | NeoForge, Fabric | [Releases](https://github.com/pirut/mc-mods/releases?q=chickenburger) |
| [Clamorworks](mods/clamorworks) | Build a factory out of belts, arms and machines, and research with punch cards. Machines are loud, and loud places wake the Skarn: living rock that comes to take the factory apart. | NeoForge, Fabric | [Releases](https://github.com/pirut/mc-mods/releases?q=clamorworks) |
| [Survey](mods/survey) | Places datapack-defined points at real places in Earth Platform worlds and records who finds them. Ships only inside the Pirut Pack; never released on its own. | NeoForge | Pirut Pack only |
| [Earth Platform](https://github.com/pirut/earth-platform) | The real Earth in Minecraft at true scale, with real terrain and climate and a far view to the horizon. Lives in its own repo. | NeoForge, Fabric | [Modrinth](https://modrinth.com/mod/earth-platform) |

All mods are for Minecraft 1.21.1. Issues for any mod in this repo go to
[this repo's issues](https://github.com/pirut/mc-mods/issues); say which mod in the title.

## Layout

```
mods/<mod>/           one folder per mod
  gradle.properties   id, name, version, metadata, Modrinth project id
  CHANGELOG.md        one "## <version>" section per release
  common/             code for both loaders (compiled into each jar)
  neoforge/ fabric/   entry points and loader-only code
  example/            optional: a never-released example mod that uses it (see mods/chunks3)
build-logic/          shared Gradle plugins: mcmods.neoforge, mcmods.fabric, mcmods.library
common-lib/           plain-Java internal library, shipped inside Pirut Lib's jars
mods/pirutlib/        Pirut Lib: shared loader hooks and game helpers a mod can build on (uses_pirut_lib=true)
template/             a buildable example mod to copy for a new one
```

### Libraries are dependencies, never bundled

No mod nests another mod in its jars. Pirut Lib (`mods/pirutlib`, which also carries common-lib) and Chunks3
(`mods/chunks3`) are released as mods of their own, and the mods that need them say so:

- `uses_pirut_lib=true` + `pirutlib_min=<oldest version it works with>`, or `uses_chunks3=true` + `chunks3_min=...`,
  in the mod's `gradle.properties`.
- A required dependency in `neoforge.mods.toml` (`versionRange = "${pirutlib_version_range}"`) and `fabric.mod.json`
  (`"pirutlib": "${pirutlib_fabric_range}"`); the build fills the ranges in from the `_min` value.
- The release script adds the library to the version's required dependencies on Modrinth (from the library's
  `modrinth_project_id`) and CurseForge (its `curseforge_slug`), so launchers install it with the mod. If the library
  isn't on CurseForge yet, the CurseForge upload fails rather than publishing a version that can't start. Modrinth is
  optional: a mod whose library isn't on Modrinth just skips Modrinth.
- `./gradlew build` fails (`checkNoNestedMods`) if a jar nests another mod. Plain libraries (common-lib inside Pirut
  Lib, pty4j inside CC: Agent) are fine.

The repo's `gradle.properties` holds the versions every mod shares (Minecraft, NeoForge, Fabric Loader and
API, Parchment). A mod can override any of them in its own `gradle.properties`, and every value there fills
`${...}` in its `neoforge.mods.toml` and `fabric.mod.json`.

## Building

Java 21.

```sh
./gradlew build                          # every mod
./gradlew :cc-agent:build                # one mod
./gradlew :cc-agent:neoforge:runClient   # a dev game (also :fabric:runClient, runServer)
./gradlew build -Pmods=cc-agent,survey   # only these mods
```

A command that names a mod's tasks (`:cc-agent:...`), or runs from inside a mod's folder, configures only that mod
and the mods it builds on (Pirut Lib, Chunks3), so one mod's build doesn't set up every other mod first. A plain task
name at the top (`./gradlew build`), an IDE sync, or `-Pmods=all` configures every mod.

CI (`.github/workflows/build.yml`) builds only the mods a change touches, plus the mods that build on them
(`tools/ci/changed_mods.py`). A change to a shared build file (`build-logic/`, `settings.gradle`, `gradle/`, ...)
builds every mod; a change to docs or other workflows builds nothing.

Jars land in `mods/<mod>/<loader>/build/libs`, named `<mod_id>-<loader>-<minecraft>-<version>.jar`.

## A new mod

Copy [`template/`](template) to `mods/<name>` and follow its README. Gradle picks the folder up by itself.

## Releasing

Each mod is tagged on its own as `<folder>-v<version>`, for example `cc-agent-v0.5.2`, and only the tagged
mod(s) are built and released. Merging a PR without a `release*` label does not publish a release.

1. **Mod labels (`mod:<folder>`):** automatically applied when a PR touches files under `mods/<folder>/` (and
   freely editable if you want to add or remove a mod).
2. **Release label:** add one label to ship on merge to `main`:
   - `release` — keeps `mod_version` if already bumped and unreleased; otherwise bumps the next prerelease or patch.
   - `release:patch` — bumps `X.Y.Z` to `X.Y.(Z+1)`, or graduates a prerelease (`0.1.0-alpha.3` → `0.1.0`).
   - `release:minor` / `release:major` — bumps to `X.(Y+1).0` / `(X+1).0.0`.
   - `release:alpha` / `release:beta` — bumps to the next `-alpha.N` / `-beta.N` prerelease.
3. **Preview & notes:** a sticky comment on the PR previews the computed target version, changelog source, and
   publish targets. Release notes come from an existing `## <version>` section in `mods/<mod>/CHANGELOG.md`,
   falling back to an optional `## Release Notes` (or `### Release Notes`) section in the PR description, or
   `- <PR title> (#<number>)`.
4. **Merge to `main`:** the Release workflow updates `gradle.properties` and `CHANGELOG.md`, builds only the
   tagged mod(s) first, commits and pushes the bump to `main`, creates the tag and GitHub Release, uploads to
   any configured stores, and posts a release summary on the PR.

You can also push a `<folder>-v<version>` tag by hand, or run the Release workflow from the Actions tab with
a mod folder and optional bump mode (which also retries a failed store upload). To sync the repository labels
after adding a new mod, run `.github/scripts/sync-labels.sh`.

Every release goes to GitHub with the jars and their SHA-256 sums. A mod with a `modrinth_project_id` in its
`gradle.properties` is also uploaded to Modrinth (the NeoForge jar as `<version>`, the Fabric jar as
`<version>+fabric`). That needs the `MODRINTH_TOKEN` repository secret: a Modrinth personal access token with
the "Create versions" scope. `modrinth_required` lists extra Modrinth project ids the mod needs.

A mod with a `curseforge_project_id` is also uploaded to CurseForge (one file per loader; the Fabric one needs
Fabric API). `curseforge_required` lists CurseForge project slugs the mod needs on both loaders, sent as required
dependencies. That needs the `CURSEFORGE_TOKEN` repository secret: an API token from CurseForge's account
settings. CurseForge can't say whether it already has a version, so a release is uploaded there once, when it is
first made; to upload a version that is already on GitHub (a first upload, or after a failure), run the Release
workflow by hand with "Upload to CurseForge too" ticked.

## License

LGPL-3.0-only unless a mod says otherwise: see [`COPYING`](COPYING) and [`COPYING.LESSER`](COPYING.LESSER). A
mod with its own license sets `mod_license` and puts its license files in its folder.

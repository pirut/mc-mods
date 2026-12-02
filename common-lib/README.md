# common-lib

Internal code shared by the mods in this repo. It is not a mod and is never released on its own: it is nested
only inside [Pirut Lib](../mods/pirutlib)'s jars (`jarJar` on NeoForge, `include` on Fabric). A mod that sets
`uses_pirut_lib=true` compiles against it and gets it at run time from Pirut Lib, which players install next to
the mod (launchers fetch it as a required dependency).

What's in it:

- `PropertiesFile`: read and write small `.properties` config and state files (UTF-8, defaults when missing,
  written whole). Used by CC: Agent (`config/ccagent.properties`) and Bug Courier (its crash-prompt state).
- `CommonLib`: the bundled version, and `ellipsize` for cutting long text.

Rules:

- Plain Java only. No Minecraft, NeoForge or Fabric classes, so one jar works on both loaders.
- When several installed mods carry it, the loader keeps the newest copy. So add things, and don't rename or
  remove them; bump `common_lib_version` in the root `gradle.properties` with every change.
- Move code here once two mods need it, not before.

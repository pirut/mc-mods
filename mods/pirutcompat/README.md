# Pirut Compat

Compatibility fixes for the mods in the Pirut Pack: mostly making them
work on [Earth Platform](https://github.com/pirut/earth-platform)'s cubic world, plus a few dedicated-server crash
and hang fixes. NeoForge 1.21.1 only.

Each fix is a mixin that only applies when its mod is installed. A mixin that relies on a mod's exact internals is
pinned to the one version it was checked on and skipped, with a single WARN in the log, on any other version. The
jar lists those pins in `pirutcompat-pins.json` (mod id to exact version), so a pack can check its jars against
them. The list of fixes is in [CHANGELOG.md](CHANGELOG.md).

## Layout

NeoForge only, so everything is in `neoforge/`. The pins live in `PirutCompatPins`;
`PinsResourceTest` fails the build when `pirutcompat-pins.json` no longer matches them.

## License

MIT: see [LICENSE](LICENSE).

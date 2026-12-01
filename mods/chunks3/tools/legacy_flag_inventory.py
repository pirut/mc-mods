#!/usr/bin/env python3
"""Rebuild or check common/src/main/resources/io/github/pirut/chunks3/config/legacy-flags.csv.

The inventory lists every engine flag Earth Platform read as -Dearthplatform.*, with what Chunks3 does with it.
Run it from an Earth Platform checkout of the version being migrated; Earth's own CI is where the old read
sites live:

    python3 mods/chunks3/tools/legacy_flag_inventory.py --earth ~/repos/earth-platform --check
    python3 mods/chunks3/tools/legacy_flag_inventory.py --earth ~/repos/earth-platform --write

Every literal read of an earthplatform.* system property under minecraft/src/main whose chunks3.* twin the engine
reads (or FLAGS.md documents) must be an alias row; a flag Earth keeps for itself is listed with disposition
retained. --check fails on a flag Earth reads that the table lacks, and on a row whose Earth read site is gone.
"""
import argparse, csv, os, re, sys

HERE = os.path.dirname(os.path.abspath(__file__))
ROOT = os.path.dirname(HERE)
CSV = os.path.join(ROOT, "common/src/main/resources/io/github/pirut/chunks3/config/legacy-flags.csv")
READ = re.compile(r'(?:System\s*\.\s*getProperty|Boolean\s*\.\s*getBoolean|Integer\s*\.\s*getInteger|Long\s*\.\s*getLong|property\w*|flag\w*|intProp\w*|bool\w*)\s*\(\s*"(%s\.[^"]+)"')


def reads(root, prefix):
    found = {}
    pattern = re.compile(READ.pattern % prefix)
    for base, _, names in os.walk(root):
        for name in names:
            if name.endswith(".java"):
                with open(os.path.join(base, name), errors="ignore") as source:
                    for match in pattern.finditer(source.read()):
                        found.setdefault(match.group(1), set()).add(name[:-5])
    return found


def toggles(path):
    """Earth's EngineToggles lists the switches as on(SIDE, GROUP, "far.fade", ...): property names without the prefix."""
    with open(path, errors="ignore") as source:
        return {"earthplatform." + name for name in re.findall(r'\b(?:on|off)\(\s*\w+\s*,\s*[\w.]+\s*,\s*"([^"]+)"', source.read())}


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument("--earth", required=True)
    parser.add_argument("--write", action="store_true")
    parser.add_argument("--check", action="store_true")
    args = parser.parse_args()
    earth = reads(os.path.join(args.earth, "minecraft/src/main"), "earthplatform")
    for key in toggles(os.path.join(args.earth, "minecraft/src/main/java/io/earthplatform/minecraft/cubic/play/EngineToggles.java")):
        earth.setdefault(key, {"EngineToggles"})
    with open(CSV, newline="") as handle:
        rows = [row for row in csv.DictReader(line for line in handle if not line.startswith("#"))]
    table = {row["old"]: row for row in rows}
    problems = []
    for old in sorted(earth):
        if old not in table:
            problems.append("Earth reads %s (%s) but the inventory has no row for it" % (old, ", ".join(sorted(earth[old]))))
    for old, row in sorted(table.items()):
        if old not in earth:
            problems.append("inventory row %s names an Earth read site that no longer exists (%s)" % (old, row["earthReadSite"]))
        elif row["earthReadSite"] and not set(row["earthReadSite"].split(",")) <= earth[old] | {"EngineToggles"}:
            problems.append("inventory row %s lists read site %s; Earth reads it in %s" % (old, row["earthReadSite"], ",".join(sorted(earth[old]))))
    for problem in problems:
        print(problem, file=sys.stderr)
    if args.write:
        print("--write only checks here; edit the CSV by hand so its notes and impact column stay reviewed", file=sys.stderr)
    return 1 if problems and args.check else 0


if __name__ == "__main__":
    sys.exit(main())

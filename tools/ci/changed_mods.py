#!/usr/bin/env python3
"""Prints the Gradle tasks CI must run for a set of changed files, so CI builds only the mods a change touches.

Usage: git diff --name-only BASE HEAD | python3 tools/ci/changed_mods.py

Output, one line:
  build                      a shared build file changed: build every mod
  :a:build :b:build ...      only these mods (and the mods that build on them) changed
  (empty)                    nothing Gradle builds changed (docs, other workflows, tools)

A change under mods/<mod>/ builds <mod> and every mod that builds on it (uses_pirut_lib, uses_chunks3).
A change to common-lib builds it and Pirut Lib, which ships it, and so the mods on Pirut Lib too.
Settings then configure only those mods and what they build on (see settings.gradle).
"""
import os
import sys

ROOT = os.path.dirname(os.path.dirname(os.path.dirname(os.path.abspath(__file__))))

# Files outside mods/ and template/ that change how every mod builds.
SHARED_PREFIXES = (
    'build-logic/', 'gradle/', 'settings.gradle', 'build.gradle', 'gradle.properties', 'gradlew',
    '.github/workflows/build.yml', 'tools/ci/',
)


def read_props(path):
    props = {}
    try:
        with open(path, encoding='utf-8') as f:
            for line in f:
                line = line.strip()
                if line and not line.startswith('#') and '=' in line:
                    k, v = line.split('=', 1)
                    props[k.strip()] = v.strip()
    except FileNotFoundError:
        pass
    return props


def mod_dirs():
    """Every buildable folder: mods/<mod> with a gradle.properties, and the template."""
    dirs = {}
    mods = os.path.join(ROOT, 'mods')
    for name in sorted(os.listdir(mods)):
        if os.path.isfile(os.path.join(mods, name, 'gradle.properties')):
            dirs[name] = os.path.join(mods, name)
    dirs['template'] = os.path.join(ROOT, 'template')
    return dirs


def main():
    files = [l.strip() for l in sys.stdin if l.strip()]
    if any(f.startswith(SHARED_PREFIXES) for f in files):
        print('build')
        return
    dirs = mod_dirs()
    # Which mods build on which: lib -> mods that use it.
    users = {}
    for name, d in dirs.items():
        p = read_props(os.path.join(d, 'gradle.properties'))
        if p.get('uses_pirut_lib') == 'true':
            users.setdefault('pirutlib', set()).add(name)
        if p.get('uses_chunks3') == 'true':
            users.setdefault('chunks3', set()).add(name)

    changed = set()
    common_lib = False
    for f in files:
        parts = f.split('/')
        if parts[0] == 'mods' and len(parts) > 2 and parts[1] in dirs:
            changed.add(parts[1])
        elif parts[0] == 'template' and len(parts) > 1:
            changed.add('template')
        elif parts[0] == 'common-lib' and len(parts) > 1:
            common_lib = True
            changed.add('pirutlib')

    queue = list(changed)
    while queue:
        lib = queue.pop()
        for user in sorted(users.get(lib, ())):
            if user not in changed:
                changed.add(user)
                queue.append(user)

    tasks = [':common-lib:build'] if common_lib else []
    tasks += [f':{m}:build' for m in sorted(changed)]
    print(' '.join(tasks))


if __name__ == '__main__':
    main()

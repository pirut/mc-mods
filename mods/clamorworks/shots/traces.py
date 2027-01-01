#!/usr/bin/env python3
"""CI only: finds the errors in a game's log that name the mod, and prints each with its stack trace.

Usage: python3 traces.py LOG_FILE
"""
import re
import sys

# The game says this about every modded entity type; it means nothing.
NOISE = re.compile(r'No data fixer registered')
ERROR = re.compile(r'[/\[]ERROR\]|^\s*(?:Caused by: |Exception in thread "[^"]+" )?[\w.$]+(?:Exception|Error)(?:[: ]|$)')
OURS = re.compile(r'clamorworks|pirut', re.IGNORECASE)
# Data packs report broken recipes, loot tables and tags at these loggers without always naming a class of ours.
DATA = re.compile(r"Parsing error loading|Couldn't parse|Couldn't load|Failed to parse|Unbound values|Missing data pack", re.IGNORECASE)
# Each message starts with its time in brackets; what follows without one belongs to it
MESSAGE = re.compile(r'^\[')
LONGEST, MOST = 25, 40


def first_lines(lines):
    """One line for each error, without repeats."""
    out = []
    for i, line in enumerate(lines):
        if NOISE.search(line) or not (ERROR.search(line) or DATA.search(line)):
            continue
        if OURS.search('\n'.join(lines[i:i + 15])):
            out.append(line.strip()[:400])
    return list(dict.fromkeys(out))


def traces(lines):
    """The errors with what stands under them, the first LONGEST lines of each. The same trace twice counts once."""
    out, i = [], 0
    while i < len(lines):
        line = lines[i]
        i += 1
        if NOISE.search(line) or not (ERROR.search(line) or DATA.search(line)):
            continue
        end = i
        while end < len(lines) and not MESSAGE.match(lines[end]):
            end += 1
        block = lines[i - 1:end]
        if OURS.search('\n'.join(block)):
            out.append([l.rstrip()[:300] for l in block[:LONGEST]] + ([f'    ... {len(block) - LONGEST} more lines'] if len(block) > LONGEST else []))
        i = end
    seen, kept = set(), []
    for block in out:
        # Without the times
        key = '\n'.join(re.sub(r'^\[[^\]]*\]', '', l) for l in block)
        if key not in seen:
            seen.add(key)
            kept.append(block)
    return kept


def show(lines):
    found = traces(lines)
    for block in found[:MOST]:
        print('\n'.join(block) + '\n')
    if len(found) > MOST: print(f'... and {len(found) - MOST} more')
    if not found: print('none with a trace')


if __name__ == '__main__':
    with open(sys.argv[1], encoding='utf-8', errors='replace') as f:
        show(f.read().split('\n'))

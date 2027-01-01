#!/usr/bin/env python3
"""Writes every generated asset. Run from anywhere: python3 mods/clamorworks/tools/gen/build_all.py [module ...]"""
import importlib, os, sys
sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
# Without 'sounds' on purpose: see the top of sounds.py. Its files are only made anew when a sound changes: build_all.py sounds
ALL = ['machines', 'belts', 'items', 'works2', 'skarn', 'gear', 'data']
for name in sys.argv[1:] or ALL:
    importlib.import_module(name).build()
    print('built', name)

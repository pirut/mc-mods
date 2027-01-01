"""Data files: the language file, loot tables, block tags, crafting-table recipes and their unlock advancements.

build() writes assets/clamorworks/lang/en_us.json and data/**. Recipes come from the plain-Java core
(core/Recipes.hand()): it is compiled into a temporary folder and DumpRecipes.java prints them, so the recipe list exists
once. Translation keys that other code uses with their English beside them (Txt.of) are collected from the Java sources.

check() lists translation keys the Java code uses that have no entry: python3 data.py
"""
import glob, json, os, re, shutil, subprocess, sys, tempfile

from PIL import Image

import steps
from cwlib import ASSETS, HERE, write_json

COMMON = os.path.normpath(os.path.join(HERE, '../../common/src/main'))
JAVA = os.path.join(COMMON, 'java/io/github/pirut/clamorworks')
DATA = os.path.join(COMMON, 'resources/data')
NS = 'clamorworks'

# ---------------------------------------------------------------------------------------------------------- names
# id -> (name, tip). The tip is one short line shown under the name.
BLOCKS = {
    'stone_belt': ('Stone Belt', 'Two lanes, 10 items a second.'),
    'iron_belt': ('Iron Belt', 'Two lanes, 20 items a second.'),
    'diamond_belt': ('Diamond Belt', 'Two lanes, 40 items a second.'),
    'stone_dive': ('Stone Belt Tunnel', 'Takes a belt underground, up to 4 blocks.'),
    'iron_dive': ('Iron Belt Tunnel', 'Takes a belt underground, up to 6 blocks.'),
    'diamond_dive': ('Diamond Belt Tunnel', 'Takes a belt underground, up to 8 blocks.'),
    'stone_divider': ('Stone Belt Divider', 'Splits a belt three ways. Use an item on it to send that item straight on.'),
    'iron_divider': ('Iron Belt Divider', 'Splits a belt three ways. Use an item on it to send that item straight on.'),
    'diamond_divider': ('Diamond Belt Divider', 'Splits a belt three ways. Use an item on it to send that item straight on.'),
    'burner_arm': ('Burner Arm', 'Moves items from back to front. Burns fuel.'),
    'swing_arm': ('Swing Arm', 'Moves items from back to front. Redstone stops it.'),
    'long_arm': ('Long Arm', 'Moves items from back to front, two blocks each way.'),
    'quick_arm': ('Quick Arm', 'Twice as fast. Use an item on it to move only that.'),
    'bulk_arm': ('Bulk Arm', 'Moves 12 of one kind at a swing. Use an item on it to move only that.'),
    'line_post': ('Power Pole', 'Powers 3 blocks around. Wires reach 8. Redstone switches it off.'),
    'pylon': ('Tall Power Pole', 'Powers 5 blocks around. Wires reach 20. Redstone switches it off.'),
    'pipe': ('Pipe', 'Carries one fluid. Its window shows which.'),
    'tank': ('Tank', 'Holds as much as 25 pipes.'),
    'burner_drill': ('Burner Drill', 'Mines lodes and ore below it, 3 by 3 and 4 deep. Burns fuel.'),
    'bore': ('Ore Drill', 'Mines lodes and ore below it, 5 by 5 and 8 deep. Loud.'),
    'arc_kiln': ('Arc Kiln', 'Smelts on power, five times as fast as a furnace.'),
    'stone_fabricator': ('Stone Fabricator', 'Makes one recipe over and over. Half speed.'),
    'iron_fabricator': ('Iron Fabricator', 'Makes one recipe over and over.'),
    'diamond_fabricator': ('Diamond Fabricator', 'Makes one recipe over and over. Double speed.'),
    'mixer': ('Chemical Mixer', 'Works with fluids.'),
    'still': ('Oil Still', 'You pick what it makes of oil: heavy oil, light oil or vapor. Every time tar is left over. What there is no room for it burns off, loudly.'),
    'intake_pump': ('Water Pump', 'Place it on or beside water.'),
    'seep_jack': ('Oil Pump', 'Place it on an oil seep, a black spring in the ground. The map marks the ones you came near.'),
    'boiler': ('Boiler', 'Turns water into steam. Burns fuel.'),
    'steam_engine': ('Steam Engine', 'Turns steam into 60 power.'),
    'sunplate': ('Solar Panel', 'Makes 6 power by day. Silent.'),
    'flywheel': ('Battery', 'Stores 2000 power.'),
    'reckoner': ('Research Desk', 'Eats punch cards, does research.'),
    'great_bell': ('Great Bell', 'Takes 60 castings. Then ring it.'),
    'bolt_turret': ('Crossbow Turret', 'Shoots Skarn. Needs clips: better ones hit harder and reach farther.'),
    'lens_turret': ('Beam Turret', 'Burns Skarn. Uses 20 power while it fires.'),
    'geode': ('Skarn Nest', 'Skarn sleep here. Noise wakes them.'),
    'lode_iron': ('Iron Lode', None), 'lode_copper': ('Copper Lode', None),
    'lode_coal': ('Coal Lode', None), 'lode_stone': ('Stone Lode', None),
    'seep': ('Oil Seep', 'Oil comes up here. It never runs dry.'), 'filler': ('Machine', None),
}
ITEMS = {
    'cog': ('Cog', 'The first part to make. Nearly everything has some.'), 'wire_coil': ('Wire Coil', 'Copper wire, for relays, poles and motors.'), 'relay': ('Relay', 'The simple electric part, for arms and machines.'), 'logic_core': ('Logic Core', 'The clever electric part, for late machines.'),
    'steel_blend': ('Steel Blend', 'Smelt it in any furnace to get steel.'),
    'steel_ingot': ('Steel Ingot', 'Hard metal, for everything past the first evening.'), 'motor': ('Motor', 'Turns what has to turn, for fast and big machines.'), 'tar': ('Tar', 'What is left when oil is boiled. Resin and sulfur are made of it.'), 'resin': ('Resin', 'Made of tar. Keeps electric parts apart.'),
    'sulfur': ('Sulfur', 'Made of tar. For acid and gunpowder.'), 'cell': ('Cell', 'Holds a charge. For late machines and armour.'), 'frame': ('Frame', 'The strong body of big machines.'),
    'bolt_clip': ('Stone Clip', 'In a Crossbow Turret: 3 damage a bolt, 24 blocks far. Also for rifles and scatter guns.'),
    'hard_clip': ('Iron Clip', 'In a Crossbow Turret: 6 damage a bolt, 26 blocks far: farther than a spire throws. Also for rifles and scatter guns.'),
    'diamond_clip': ('Diamond Clip', 'In a Crossbow Turret: 10 damage a bolt, 28 blocks far. Also for rifles and scatter guns.'),
    'skarn_shard': ('Skarn Shard', 'A living stone, gone quiet. Star cards need it.'),
    'brass_card': ('Brass Card', 'For the research desk.'), 'verdigris_card': ('Verdigris Card', 'For the research desk.'),
    'iron_card': ('Iron Card', 'For the research desk.'), 'tar_card': ('Tar Card', 'For the research desk.'),
    'volt_card': ('Volt Card', 'For the research desk.'), 'star_card': ('Star Card', 'For the research desk.'),
    'bell_cast': ('Bell Casting', 'The great bell takes 60.'),
    'spanner': ('Spanner', 'Turns a block. Sneak to pick it up, contents and all.'),
    'tuning_fork': ('Tuning Fork', 'Tells how loud it is here. In your hand it points to lodes and oil. Sneak for the map.'),
    'skarn_chipper_egg': ('Skarn Chipper Spawn Egg', None), 'skarn_ram_egg': ('Skarn Ram Spawn Egg', None),
    'skarn_lobber_egg': ('Skarn Lobber Spawn Egg', None), 'skarn_monolith_egg': ('Skarn Monolith Spawn Egg', None),
    'spire_egg': ('Skarn Spire Spawn Egg', None),
}
ENTITIES = {
    'skarn_chipper': 'Skarn Chipper', 'skarn_ram': 'Skarn Ram', 'skarn_lobber': 'Skarn Lobber',
    'skarn_monolith': 'Skarn Monolith', 'spire': 'Skarn Spire', 'skarn_shot': 'Lobbed Shard', 'spire_shard': 'Spire Shard', 'bolt': 'Bolt',
}
# Each system of part 2 brings its own names: tools/gen/names/<pkg>.json =
# {"blocks": {id: [name, tip]}, "items": {...}, "entities": {id: name}, "no_loot": [ids], "axe": [ids]}. Items may have tip null.
MORE = [json.load(open(p, encoding='utf-8')) for p in sorted(glob.glob(os.path.join(HERE, 'names/*.json')))]
for _m in MORE:
    BLOCKS.update({k: tuple(v) for k, v in _m.get('blocks', {}).items()})
    ITEMS.update({k: tuple(v) for k, v in _m.get('items', {}).items()})
    ENTITIES.update(_m.get('entities', {}))
# Keys used by code that carries no English of its own. Everything here is checked against the Java sources by check().
EXTRA = {
    'itemGroup.clamorworks': 'Clamorworks',
    'key.categories.clamorworks': 'Clamorworks',
    'key.clamorworks.plan_turn': 'Plan: turn', 'key.clamorworks.plan_flip': 'Plan: mirror', 'key.clamorworks.plan_undo': 'Plan: take back the last paste',
    'key.clamorworks.page': "How it's made", 'key.clamorworks.ledger': 'Works Ledger', 'key.clamorworks.map': 'Works Map',
}

# ---------------------------------------------------------------------------------------------------------- blocks
# Blocks that drop nothing by themselves: their code decides, or they can't be picked up.
NO_LOOT = {'lode_iron', 'lode_copper', 'lode_coal', 'lode_stone', 'seep', 'filler', 'geode'}
AXE = set()
SHOVEL = {'seep'}
NEEDS_STONE = {'lode_iron', 'lode_copper', 'geode'}

for _m in MORE:
    NO_LOOT |= set(_m.get('no_loot', []))
    AXE |= set(_m.get('axe', []))
    EXTRA.update(_m.get('extra', {}))  # any other translation: {full key: text}


def write_data(rel, obj):
    path = os.path.join(DATA, rel)
    os.makedirs(os.path.dirname(path), exist_ok=True)
    with open(path, 'w') as f:
        json.dump(obj, f, indent=2)
        f.write('\n')


def sources():
    for path in sorted(glob.glob(os.path.join(JAVA, '**/*.java'), recursive=True)):
        with open(path, encoding='utf-8') as f:
            yield path, f.read()


STRING = r'"((?:[^"\\]|\\.)*)"'


def unescape(s):
    return json.loads('"' + s.replace("\\'", "'") + '"')


def fallbacks():
    """{key: english} from Txt.of("key", "english") and translatableWithFallback("key", "english") with plain strings."""
    out = {}
    for path, src in sources():
        for prefix, pattern in (('clamorworks.', r'\bTxt\s*\.\s*of\(\s*'), ('', r'\btranslatableWithFallback\(\s*')):
            for m in re.finditer(pattern + STRING + r'\s*,\s*' + STRING + r'((?:\s*\+\s*' + STRING + ')*)', src):
                key, english = prefix + unescape(m.group(1)), unescape(m.group(2))
                english += ''.join(unescape(s) for s in re.findall(STRING, m.group(3) or ''))
                if out.get(key, english) != english:
                    print(f'  note: {key} has two English texts; keeping "{out[key]}"', file=sys.stderr)
                out.setdefault(key, english)
    return out


def language():
    lang = {}
    for kind, entries in (('block', BLOCKS), ('item', ITEMS)):
        for id, (name, tip) in entries.items():
            lang[f'{kind}.{NS}.{id}'] = name
            if tip: lang[f'{kind}.{NS}.{id}.tip'] = tip
    for id, name in ENTITIES.items(): lang[f'entity.{NS}.{id}'] = name
    lang.update(EXTRA)
    lang.update(steps.lang())
    for key, english in fallbacks().items(): lang.setdefault(key, english)
    return dict(sorted(lang.items()))


def loot_tables():
    shutil.rmtree(os.path.join(DATA, f'{NS}/loot_table/blocks'), ignore_errors=True)  # so a renamed block leaves nothing behind
    for id in BLOCKS:
        path = f'{NS}/loot_table/blocks/{id}.json'
        if id in NO_LOOT:
            write_data(path, {'type': 'minecraft:block'})
        else:
            write_data(path, {'type': 'minecraft:block', 'pools': [{
                'rolls': 1, 'entries': [{'type': 'minecraft:item', 'name': f'{NS}:{id}'}],
                'conditions': [{'condition': 'minecraft:survives_explosion'}]}]})


def tags():
    other = AXE | SHOVEL
    for name, ids in (('mineable/pickaxe', [i for i in BLOCKS if i not in other]), ('mineable/axe', [i for i in BLOCKS if i in AXE]),
                      ('mineable/shovel', [i for i in BLOCKS if i in SHOVEL]), ('needs_stone_tool', [i for i in BLOCKS if i in NEEDS_STONE])):
        write_data(f'minecraft/tags/block/{name}.json', {'replace': False, 'values': [f'{NS}:{i}' for i in ids]})
    # Rails, as the game knows them: minecarts run on them, other rails join on to them
    for kind in ('block', 'item'): write_data(f'minecraft/tags/{kind}/rails.json', {'replace': False, 'values': [f'{NS}:high_speed_rail']})


def hand_recipes():
    """core Recipes.hand() as a list of dicts, by running it."""
    tmp = tempfile.mkdtemp(prefix='clamorworks-recipes-')
    env = {k: v for k, v in os.environ.items() if k not in ('JAVA_TOOL_OPTIONS', '_JAVA_OPTIONS')}
    try:
        files = sorted(glob.glob(os.path.join(JAVA, 'core/**/*.java'), recursive=True))
        subprocess.run(['javac', '-encoding', 'UTF-8', '-d', tmp, *files, os.path.join(HERE, 'DumpRecipes.java')], check=True, env=env)
        out = subprocess.run(['java', '-cp', tmp, 'DumpRecipes'], check=True, env=env, stdout=subprocess.PIPE, text=True).stdout
    finally:
        shutil.rmtree(tmp, ignore_errors=True)
    return json.loads(out)


def recipes():
    hand = hand_recipes()  # first: if core doesn't compile, the old ones stay
    for folder in (f'{NS}/recipe', f'{NS}/advancement/recipes'):
        shutil.rmtree(os.path.join(DATA, folder), ignore_errors=True)  # so a renamed recipe leaves nothing behind
    for r in hand:
        name = r['id'].split(':')[-1].split('/')[-1]
        full = f'{NS}:{name}'
        total = sum(i['count'] for i in r['in'])
        assert 1 <= total <= 9, f'{name} needs {total} items: a crafting table holds 9'
        assert len(r['out']) == 1, f'{name} makes {len(r["out"])} things: a crafting recipe makes one'
        ing = lambda i: {'tag': i[1:]} if i.startswith('#') else {'item': i}
        write_data(f'{NS}/recipe/{name}.json', {
            'type': 'minecraft:crafting_shapeless', 'category': 'misc',
            'ingredients': [ing(i['item']) for i in r['in'] for _ in range(i['count'])],
            'result': {'id': r['out'][0]['item'], 'count': r['out'][0]['count']}})
        # In the recipe book as soon as a player holds any part of it
        parts = {f"has_{i['item'].split(':')[-1]}": {'trigger': 'minecraft:inventory_changed', 'conditions': {'items': [{'items': i['item']}]}}
                 for i in r['in']}
        write_data(f'{NS}/advancement/recipes/{name}.json', {
            'parent': 'minecraft:recipes/root',
            'criteria': {**parts, 'has_the_recipe': {'trigger': 'minecraft:recipe_unlocked', 'conditions': {'recipe': full}}},
            'requirements': [[*parts, 'has_the_recipe']],
            'rewards': {'recipes': [full]}})


# What the game's own furnaces make of our items: id -> (ingredient, result, ticks in a furnace). A blast furnace takes half.
FURNACE = {'steel_ingot': ('steel_blend', 'steel_ingot', 200)}


def furnace_recipes():
    for name, (ingredient, result, ticks) in FURNACE.items():
        for kind, time in (('smelting', ticks), ('blasting', ticks // 2)):
            write_data(f'{NS}/recipe/{name}_from_{kind}.json', {
                'type': f'minecraft:{kind}', 'category': 'misc', 'ingredient': {'item': f'{NS}:{ingredient}'},
                'result': {'id': f'{NS}:{result}'}, 'experience': 0.5, 'cookingtime': time})


def check_solid():
    """Textures with see-through pixels in block models. The chunk draws our blocks as solid: a glassy one needs a cutout layer,
    as "render_type" in its model for NeoForge and BlockRenderLayerMap in ClamorworksFabricClient for Fabric."""
    used = set()
    for path in glob.glob(os.path.join(ASSETS, 'models/block/*.json')):
        with open(path) as f: used |= {t.split('/')[-1] for t in json.load(f).get('textures', {}).values() if not t.startswith('#')}
    out = []
    for name in sorted(used):
        path = os.path.join(ASSETS, 'textures/block', name + '.png')
        if not os.path.exists(path): continue
        with Image.open(path) as img:
            if img.convert('RGBA').getchannel('A').getextrema()[0] < 255: out.append(name)
    return out


def check():
    """Keys the code asks for that the language file lacks, as a list of (key, file)."""
    lang, missing = language(), []
    for path, src in sources():
        for m in re.finditer(r'\btranslatable\(\s*' + STRING + r'\s*([,)+])', src):
            key, dynamic = unescape(m.group(1)), m.group(2) == '+'
            known = any(k.startswith(key) for k in lang) if dynamic else key in lang
            if not known and not key.startswith(('container.inventory', 'gui.', 'options.', 'commands.', 'color.minecraft.')):
                missing.append((key + ('*' if dynamic else ''), os.path.relpath(path, JAVA)))
        for m in re.finditer(r'\bKeyMapping\(\s*' + STRING, src):
            if unescape(m.group(1)) not in lang: missing.append((unescape(m.group(1)), os.path.relpath(path, JAVA)))
    return missing


def build():
    write_json('lang/en_us.json', language())
    loot_tables()
    tags()
    recipes()
    furnace_recipes()
    shutil.rmtree(os.path.join(DATA, f'{NS}/advancement/works'), ignore_errors=True)
    steps.build(write_data)
    for problem in steps.check({*BLOCKS, *ITEMS, *ENTITIES}): print(f'  advancements: {problem}', file=sys.stderr)
    for key, where in check(): print(f'  missing translation: {key} ({where})', file=sys.stderr)
    for name in check_solid(): print(f'  see-through block texture: {name}', file=sys.stderr)


if __name__ == '__main__':
    for key, where in check(): print(key, where)

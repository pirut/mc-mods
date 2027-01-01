"""Data files: the language file, loot tables, block tags, crafting-table recipes and their unlock advancements.

build() writes assets/clamorworks/lang/en_us.json and data/**. Recipes come from the plain-Java core
(core/Recipes.hand()): it is compiled into a temporary folder and DumpRecipes.java prints them, so the recipe list exists
once. Translation keys that other code uses with their English beside them (Txt.of) are collected from the Java sources.

check() lists translation keys the Java code uses that have no entry: python3 data.py
"""
import glob, json, os, re, shutil, subprocess, sys, tempfile

from cwlib import ASSETS, HERE, write_json

COMMON = os.path.normpath(os.path.join(HERE, '../../common/src/main'))
JAVA = os.path.join(COMMON, 'java/io/github/pirut/clamorworks')
DATA = os.path.join(COMMON, 'resources/data')
NS = 'clamorworks'

# ---------------------------------------------------------------------------------------------------------- names
# id -> (name, tip). The tip is one short line shown under the name.
BLOCKS = {
    'canvas_belt': ('Canvas Belt', 'Carries 10 items a second in two lanes. Climbs and drops one block at a time.'),
    'link_belt': ('Link Belt', 'Carries 20 items a second in two lanes.'),
    'glide_belt': ('Glide Belt', 'Carries 40 items a second in two lanes, and hums while it does.'),
    'canvas_dive': ('Canvas Dive', 'Takes a belt underground for up to 4 blocks. Place two facing the same way.'),
    'link_dive': ('Link Dive', 'Takes a belt underground for up to 6 blocks.'),
    'glide_dive': ('Glide Dive', 'Takes a belt underground for up to 8 blocks.'),
    'canvas_divider': ('Canvas Divider', 'Deals items out to the front, left and right in turn. An item set on it always goes to the front.'),
    'link_divider': ('Link Divider', 'Deals items out three ways in turn, at Link Belt speed.'),
    'glide_divider': ('Glide Divider', 'Deals items out three ways in turn, at Glide Belt speed.'),
    'burner_arm': ('Burner Arm', 'Moves items from behind it to in front of it. Burns fuel, and feeds itself from what it carries.'),
    'swing_arm': ('Swing Arm', 'Moves items from behind it to in front of it. A redstone signal stops it.'),
    'long_arm': ('Long Arm', 'Reaches two blocks back and two blocks forward.'),
    'quick_arm': ('Quick Arm', 'Twice as quick, and can be told which item to pick.'),
    'line_post': ('Line Post', 'Strings a wire up to 8 blocks and powers everything within 3.'),
    'pylon': ('Pylon', 'Strings a wire up to 20 blocks and powers everything within 5.'),
    'pipe': ('Pipe', 'Joins machines that hold fluids. One kind of fluid per run of pipe.'),
    'tank': ('Tank', 'Holds as much as 25 pipes.'),
    'burner_drill': ('Burner Drill', 'Mines the lode under it in a 3 by 3. Burns fuel.'),
    'bore': ('Bore', 'Mines the lode under it in a 5 by 5. Loud.'),
    'stone_kiln': ('Stone Kiln', 'Smelts ore into ingots. Burns fuel.'),
    'arc_kiln': ('Arc Kiln', 'Smelts two and a half times as fast, on power.'),
    'bench_fabricator': ('Bench Fabricator', 'Makes one chosen recipe over and over, at half speed.'),
    'line_fabricator': ('Line Fabricator', 'Makes one chosen recipe over and over.'),
    'prime_fabricator': ('Prime Fabricator', 'Makes one chosen recipe over and over, at double speed.'),
    'mixer': ('Mixer', 'Stirs fluids and powders into resin, sulfur and worse.'),
    'still': ('Still', 'Boils crude down into vapor and tar.'),
    'intake_pump': ('Intake Pump', 'Place it beside water. Needs no power.'),
    'seep_jack': ('Seep Jack', 'Stand it on a crude seep to pump the seep dry. Seeps never run dry.'),
    'boiler': ('Boiler', 'Burns fuel to turn water into steam.'),
    'steam_engine': ('Steam Engine', 'Turns steam into 60 power.'),
    'sunplate': ('Sunplate', 'Makes 6 power while the sun is up, without a sound.'),
    'flywheel': ('Flywheel', 'Stores up to 2000 power. The fuller it is, the faster it spins.'),
    'reckoner': ('Reckoner', 'Reads punch cards and works out new machines.'),
    'great_bell': ('The Great Bell', 'Sixty castings, a great deal of power, and one note the whole land will hear.'),
    'bulwark': ('Bulwark', 'A wall the Skarn take a long time to get through.'),
    'felt_panel': ('Felt Panel', 'Soaks up the Din of nearby machines.'),
    'bolt_turret': ('Bolt Turret', 'Shoots at Skarn. Feed it clips by hand or with an arm.'),
    'lens_turret': ('Lens Turret', 'Burns Skarn with focused light. Needs power, and a lot of it while firing.'),
    'geode': ('Skarn Geode', 'Skarn sleep inside. Loud works wake them.'),
    'lode_iron': ('Iron Lode', None), 'lode_copper': ('Copper Lode', None),
    'lode_coal': ('Coal Lode', None), 'lode_stone': ('Stone Lode', None),
    'seep': ('Crude Seep', None), 'filler': ('Machine Casing', None),
}
ITEMS = {
    'cog': ('Cog', None), 'wire_coil': ('Wire Coil', None), 'relay': ('Relay', None), 'logic_core': ('Logic Core', None),
    'steel_ingot': ('Steel Ingot', None), 'motor': ('Motor', None), 'tar': ('Tar', None), 'resin': ('Resin', None),
    'sulfur': ('Sulfur', None), 'cell': ('Cell', None), 'frame': ('Frame', None),
    'bolt_clip': ('Bolt Clip', 'Ammunition for bolt turrets.'),
    'hard_clip': ('Hard Clip', 'Steel-tipped ammunition for bolt turrets.'),
    'skarn_shard': ('Skarn Shard', 'Still faintly warm. It rings when you tap it.'),
    'brass_card': ('Brass Punch Card', 'Feed it to a reckoner.'),
    'verdigris_card': ('Verdigris Punch Card', 'Feed it to a reckoner.'),
    'iron_card': ('Iron Punch Card', 'Feed it to a reckoner.'),
    'tar_card': ('Tar Punch Card', 'Feed it to a reckoner.'),
    'volt_card': ('Volt Punch Card', 'Feed it to a reckoner.'),
    'star_card': ('Star Punch Card', 'Feed it to a reckoner.'),
    'bell_cast': ('Bell Casting', 'One sixtieth of a very large bell.'),
    'spanner': ('Spanner', 'Use it on a machine to turn it. Sneak and use to pick it up.'),
    'tuning_fork': ('Tuning Fork', 'Hold it to hear how loud this place is.'),
    'skarn_chipper_egg': ('Skarn Chipper Spawn Egg', None), 'skarn_ram_egg': ('Skarn Ram Spawn Egg', None),
    'skarn_lobber_egg': ('Skarn Lobber Spawn Egg', None), 'skarn_monolith_egg': ('Skarn Monolith Spawn Egg', None),
}
ENTITIES = {
    'skarn_chipper': 'Skarn Chipper', 'skarn_ram': 'Skarn Ram', 'skarn_lobber': 'Skarn Lobber',
    'skarn_monolith': 'Skarn Monolith', 'skarn_shot': 'Lobbed Shard', 'bolt': 'Bolt',
}
# Keys used by code that carries no English of its own. Everything here is checked against the Java sources by check().
EXTRA = {
    'itemGroup.clamorworks': 'Clamorworks',
}

# ---------------------------------------------------------------------------------------------------------- blocks
# Blocks that drop nothing by themselves: their code decides, or they can't be picked up.
NO_LOOT = {'lode_iron', 'lode_copper', 'lode_coal', 'lode_stone', 'seep', 'filler', 'geode'}
AXE = {'canvas_belt', 'canvas_dive', 'canvas_divider', 'line_post', 'felt_panel'}
NOT_MINEABLE = {'seep'}
NEEDS_STONE = {'bore', 'arc_kiln', 'line_fabricator', 'prime_fabricator', 'mixer', 'still', 'seep_jack', 'steam_engine', 'flywheel',
               'reckoner', 'bulwark', 'lens_turret', 'lode_iron', 'lode_copper', 'geode'}
NEEDS_IRON = {'great_bell'}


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
    for key, english in fallbacks().items(): lang.setdefault(key, english)
    return dict(sorted(lang.items()))


def loot_tables():
    for id in BLOCKS:
        path = f'{NS}/loot_table/blocks/{id}.json'
        if id in NO_LOOT:
            write_data(path, {'type': 'minecraft:block'})
        else:
            write_data(path, {'type': 'minecraft:block', 'pools': [{
                'rolls': 1, 'entries': [{'type': 'minecraft:item', 'name': f'{NS}:{id}'}],
                'conditions': [{'condition': 'minecraft:survives_explosion'}]}]})


def tags():
    pick = [id for id in BLOCKS if id not in AXE and id not in NOT_MINEABLE]
    for name, ids in (('mineable/pickaxe', pick), ('mineable/axe', [id for id in BLOCKS if id in AXE]),
                      ('needs_stone_tool', [id for id in BLOCKS if id in NEEDS_STONE]),
                      ('needs_iron_tool', [id for id in BLOCKS if id in NEEDS_IRON])):
        write_data(f'minecraft/tags/block/{name}.json', {'replace': False, 'values': [f'{NS}:{i}' for i in ids]})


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
    for folder in (f'{NS}/recipe', f'{NS}/advancement/recipes'):
        shutil.rmtree(os.path.join(DATA, folder), ignore_errors=True)  # so a renamed recipe leaves nothing behind
    for r in hand_recipes():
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
        first = r['in'][0]['item']
        write_data(f'{NS}/advancement/recipes/{name}.json', {
            'parent': 'minecraft:recipes/root',
            'criteria': {
                'has_part': {'trigger': 'minecraft:inventory_changed', 'conditions': {'items': [{'items': first}]}},
                'has_the_recipe': {'trigger': 'minecraft:recipe_unlocked', 'conditions': {'recipe': full}}},
            'requirements': [['has_part', 'has_the_recipe']],
            'rewards': {'recipes': [full]}})


def check():
    """Keys the code asks for that the language file lacks, as a list of (key, file)."""
    lang, missing = language(), []
    for path, src in sources():
        for m in re.finditer(r'\btranslatable\(\s*' + STRING + r'\s*([,)+])', src):
            key, dynamic = unescape(m.group(1)), m.group(2) == '+'
            known = any(k.startswith(key) for k in lang) if dynamic else key in lang
            if not known and not key.startswith(('container.inventory', 'gui.', 'options.', 'commands.')):
                missing.append((key + ('*' if dynamic else ''), os.path.relpath(path, JAVA)))
    return missing


def build():
    write_json('lang/en_us.json', language())
    loot_tables()
    tags()
    recipes()
    for key, where in check(): print(f'  missing translation: {key} ({where})', file=sys.stderr)


if __name__ == '__main__':
    for key, where in check(): print(key, where)

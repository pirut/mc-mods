"""The Clamorworks tab of the game's own advancement screen: one table, from the first drill to the Great Bell.

build(write_data) writes data/clamorworks/advancement/works/*.json, lang() gives the texts; data.py calls both. check() finds mistakes in
the table; python3 steps.py prints it as a tree.

Each row: id, the step it follows, icon, title, text, how it is earned, and the frame (task, goal or challenge). The text says what to do
next and why, in one or two plain sentences. Earned by:
  has('cog')                having an item
  placed('bore')            placing a block
  riding('buggy')           getting in
  CODE                      a call in the code: the id in capitals is a constant of world/Step.java
Keep the words in step with the names in data.py and names/*.json.
"""
import os, re, sys

from cwlib import HERE

NS = 'clamorworks'
STEP_JAVA = os.path.normpath(os.path.join(HERE, '../../common/src/main/java/io/github/pirut/clamorworks/world/Step.java'))


def full(id):
    return id if ':' in id else f'{NS}:{id}'


def has(*ids):
    return {'has': {'trigger': 'minecraft:inventory_changed', 'conditions': {'items': [{'items': [full(i) for i in ids] if len(ids) > 1 else full(ids[0])}]}}}


def placed(id, *more):
    return {'placed': {'trigger': 'minecraft:placed_block', 'conditions': {
        'location': [{'condition': 'minecraft:block_state_property', 'block': full(id)}, *more]}}}


def riding(id):
    return {'riding': {'trigger': 'minecraft:started_riding', 'conditions': {'player': [{
        'condition': 'minecraft:entity_properties', 'entity': 'this', 'predicate': {'vehicle': {'type': full(id)}}}]}}}


def block_at(blocks, x=0, z=0):
    """True if one of these blocks is at a distance from the one that was placed."""
    out = {'condition': 'minecraft:location_check', 'predicate': {'block': {'blocks': blocks}}}
    if x: out['offsetX'] = x
    if z: out['offsetZ'] = z
    return out


def beside(blocks):
    return {'condition': 'minecraft:any_of', 'terms': [block_at(blocks, x, z) for x, z in ((1, 0), (-1, 0), (0, 1), (0, -1))]}


def one_of(**ways):
    """Several ways to earn a step, any of which will do."""
    return {'criteria': {name: next(iter(w.values())) for name, w in ways.items()}, 'requirements': [list(ways)]}


CODE = {'code': {'trigger': 'minecraft:impossible'}}
AT_ONCE = {'start': {'trigger': 'minecraft:tick'}}

FURNACES = ['minecraft:furnace', 'minecraft:blast_furnace', 'minecraft:smoker']
ARMS = [full(i) for i in ('burner_arm', 'swing_arm', 'long_arm', 'quick_arm', 'bulk_arm')]
# An arm put next to a furnace, or the furnace next to the arm
ARM_AT_FURNACE = one_of(
    arm={'': {'trigger': 'minecraft:placed_block', 'conditions': {'location': [block_at(ARMS), beside(FURNACES)]}}},
    furnace={'': {'trigger': 'minecraft:placed_block', 'conditions': {'location': [block_at(FURNACES), beside(ARMS)]}}})
# Wool, but only once one knows what it is for
WOOL = {**has('tuning_fork'), 'wool': {'trigger': 'minecraft:placed_block', 'conditions': {'location': [block_at('#minecraft:wool')]}}}

STEPS = [
    # The way to the bell
    ('root', None, 'burner_drill', 'Clamorworks',
     'Ore lies at the surface here. Build machines that dig it, carry it and turn it into more machines.', AT_ONCE, 'task'),
    ('dig', 'root', 'burner_drill', 'Let It Dig',
     'Set a Burner Drill on an ore lode and give it coal, so it digs while you do something else.', placed('burner_drill'), 'task'),
    ('belt', 'dig', 'stone_belt', 'On the Move',
     'Lay belts from the front of the drill, so the ore comes to you.', placed('stone_belt'), 'task'),
    ('arm', 'belt', 'swing_arm', 'Hands Free',
     'Put an arm between a furnace and a belt, so you never carry ingots again.', ARM_AT_FURNACE, 'task'),
    ('steam', 'arm', 'steam_engine', 'Steam Up',
     'Pump water into a Boiler and pipe its steam into a Steam Engine. Every bigger machine runs on power.', placed('steam_engine'), 'task'),
    ('research', 'steam', 'reckoner', 'Good Question',
     'Give a Research Desk power and Brass Cards, and pick a subject. Every better machine starts there.', CODE, 'task'),
    ('fabricator', 'research', 'stone_fabricator', 'Made Without You',
     'Choose a recipe in a Stone Fabricator and let arms feed it. Start with cogs: everything needs them.', placed('stone_fabricator'), 'task'),
    ('bore', 'research', 'bore', 'Deeper and Louder',
     'Put an Ore Drill on a lode. It digs three times as fast as a Burner Drill, and the Skarn can hear it.', placed('bore'), 'task'),
    ('steel', 'bore', 'steel_ingot', 'Made of Sterner Stuff',
     'Craft Steel Blend and smelt it in any furnace. Motors, trains and strong clips all take steel.', has('steel_ingot'), 'task'),
    ('motor', 'steel', 'motor', 'It Turns',
     'Make a Motor. Quick arms, oil pumps, drones and faster fabricators are all built round one.', has('motor'), 'task'),
    ('oil', 'motor', 'seep_jack', 'Something in the Ground',
     'Find an oil seep, put an Oil Pump on it and pipe the oil into an Oil Still. Chemistry begins with tar and vapor.', placed('seep_jack'), 'task'),
    ('tar', 'oil', 'tar_card', 'Smells of Roads',
     'Turn tar into resin and sulfur in a mixer, and press Tar Cards from them. They pay for logic cores and frames.', has('tar_card'), 'task'),
    ('volt', 'tar', 'volt_card', 'Charged Reading',
     'Make Volt Cards out of cells, motors, a logic core and a frame. They open up diamond machines and the big guns.', has('volt_card'), 'goal'),
    ('star', 'volt', 'star_card', 'It Still Hums',
     'Press Star Cards from the shards that broken nests leave behind. The last subjects ask for them.', has('star_card'), 'goal'),
    ('casting', 'star', 'great_bell', 'A Place for the Bell',
     'Build the Great Bell and start casting for it. It takes sixty Bell Castings.', placed('great_bell'), 'goal'),
    ('bell', 'casting', 'minecraft:bell', 'One Clear Note',
     'Fill the bell, give it power until it is in tune, and ring it. The Skarn lie down, and your machines work faster for good.', CODE, 'challenge'),

    # Noise, and who hears it
    ('turret', 'research', 'bolt_turret', 'Who Goes There?',
     'Put up a Crossbow Turret and load it with clips, before your noise wakes the Skarn.', placed('bolt_turret'), 'task'),
    ('fork', 'turret', 'tuning_fork', 'How Loud Are We?',
     'Make a Tuning Fork. It tells how loud it is where you stand, and sneaking shows the nests around you.', has('tuning_fork'), 'task'),
    ('wool', 'fork', 'minecraft:white_wool', 'Keep It Down',
     'Build wool round your loudest machines. It soaks up noise, and quiet works are attacked less.', WOOL, 'task'),
    ('wave', 'turret', 'minecraft:shield', 'Still Standing',
     'Hold out against an attack until the last Skarn falls. Turrets on every side help: they do not all come the same way.', CODE, 'goal'),
    ('nest', 'wave', 'skarn_shard', 'Spring Cleaning',
     'Break a Skarn Nest. A field without nests sends nobody, and you will want the shards.', CODE, 'task'),
    ('long_gun', 'nest', 'long_gun', 'From a Safe Distance',
     'Build a Long Gun and let it shell nests that you cannot even see from here.', placed('long_gun'), 'goal'),

    # The Nether
    ('lava', 'oil', 'lava_engine', 'Hot Ground',
     'Take a Water Pump and a Lava Engine to a lake of lava in the Nether. There is no water down there, and no need for any.', placed('lava_engine'), 'task'),
    ('crystal', 'lava', 'echo_crystal', 'Louder, Please',
     'Build an Echo Chamber in the Nether, right among your loudest machines. The louder it is, the faster the crystals grow.', has('echo_crystal'), 'task'),
    ('echo', 'crystal', 'echo_card', 'It Answers Back',
     'Press Echo Cards from crystals, with logic cores and frames from home. They open the best things there are.', has('echo_card'), 'goal'),
    ('gate', 'echo', 'echo_gate', 'Mind the Step',
     'Put up an Echo Gate in each world and walk from one to the other.', placed('echo_gate'), 'goal'),
    ('floor', 'echo', 'deep_drill', 'Down to the Floor',
     'Stand a Deep Drill on bedrock and keep it in grease and power. It brings up the ore you pick, and never runs dry.', placed('deep_drill'), 'goal'),
    ('howler', 'wave', 'howler', 'Shout Back',
     'Build a Howler among your loudest machines. It fills itself with their noise and throws a whole pack off its feet.', placed('howler'), 'goal'),
    ('colossus', 'howler', 'seam_heart', 'Bring Friends',
     'Find a Mother Seam deep in the Nether, hurt it, and bring down what gets up. Everybody who took part gets a Seam Heart.', has('seam_heart'), 'challenge'),
    ('guard', 'colossus', 'tuned_ram', 'Your Own Stone',
     'Put a Seam Heart into a Tuning Stand and wake a Stone Guard. Use it with an empty hand to tell it what to do.', has('tuned_ram', 'tuned_monolith'), 'goal'),

    # Trains
    ('engine', 'steel', 'engine', 'All Aboard',
     'Put an Engine on rails, hitch a Cargo Car behind it and get in. Trains carry a lot, a long way, for a little coal.', riding('engine'), 'task'),
    ('train', 'engine', 'station_post', 'On Time',
     'Name two stations with Station Posts and give the train a route, so it drives by itself.', CODE, 'task'),
    ('signals', 'train', 'rail_signal', 'After You',
     'Put Rail Signals beside the track, so that two trains can share a line and never meet.', placed('rail_signal'), 'task'),

    # Drones and plans
    ('plan', 'fabricator', 'plan', 'Same Again',
     'Copy something you built onto a Plan and paste it somewhere else, so you only work it out once.', has('plan'), 'task'),
    ('drone', 'motor', 'carrier_drone', 'Special Delivery',
     'Put Carrier Drones into a Drone Tower and give it power. Tag one chest Supply and another Request, and they fly.', CODE, 'task'),
    ('builder', 'drone', 'builder_drone', 'Built While You Watch',
     'Put a Builder Drone into the tower and paste a plan nearby. It builds from what your chests hold.', CODE, 'task'),

    # Knowing things
    ('ledger', 'fabricator', 'ledger_board', 'By the Book',
     'Hang up a Ledger Board. It shows what you make and use every minute, and what is running short.', placed('ledger_board'), 'task'),
    ('cable', 'ledger', 'blue_cable', 'Word Gets Round',
     'Tie a Signal Cable from a chest to an arm and set when the arm may work, so that nothing is made too much.', CODE, 'task'),

    # Getting about
    ('buggy', 'motor', 'buggy', 'Out for a Drive',
     'Build a Buggy and get in. Lodes and seeps far from home are suddenly near.', riding('buggy'), 'task'),

    # Ember
    ('ember', 'volt', 'raw_ember', 'Warm to the Touch',
     'Find an ember lode far from home and put an Ore Drill with acid on it. Ember gives more power than any boiler.', has('raw_ember'), 'task'),
    ('reactor', 'ember', 'ember_reactor', 'In Tune',
     'Keep an Ember Reactor between 560 and 760 degrees until a cell comes out glowing. Then it lasts longer, and the ash is worth washing.', CODE, 'challenge'),
]


def lang():
    out = {}
    for id, _, _, title, text, _, _ in STEPS:
        out[f'advancements.{NS}.{id}.title'] = title
        out[f'advancements.{NS}.{id}.description'] = text
    return out


def build(write_data):
    for id, after, icon, _, _, earned, frame in STEPS:
        ways = earned if 'criteria' in earned else {'criteria': earned}
        display = {'icon': {'id': full(icon)}, 'title': {'translate': f'advancements.{NS}.{id}.title'},
                   'description': {'translate': f'advancements.{NS}.{id}.description'}, 'frame': frame}
        if after is None: display.update(background='minecraft:textures/block/deepslate_tiles.png', show_toast=False, announce_to_chat=False)
        write_data(f'{NS}/advancement/works/{id}.json', {**({'parent': f'{NS}:works/{after}'} if after else {}), 'display': display, **ways})


def check(known=None):
    """What is wrong with the table. known: the ids of our blocks and items, and of entities."""
    out, seen = [], set()
    for id, after, icon, title, text, earned, frame in STEPS:
        if id in seen: out.append(f'{id} is there twice')
        if after is not None and after not in seen: out.append(f'{id} follows {after}, which does not come before it')
        seen.add(id)
        if frame not in ('task', 'goal', 'challenge'): out.append(f'{id}: no such frame as {frame}')
        if len(title) > 26 or len(text) > 140 or not text.endswith('.'): out.append(f'{id}: the title or the text is too long ({len(title)}, {len(text)})')
        if known is not None:
            for m in re.findall(NS + r':(\w+)', repr((full(icon), earned))):
                if m not in known: out.append(f'{id} asks for {m}, which is neither a block nor an item nor an entity of ours')
    with open(STEP_JAVA, encoding='utf-8') as f: body = f.read().split('public enum Step {')[1].split(';')[0]
    java = {w.lower() for w in re.findall(r'^ {4}([A-Z_]+)[,;]?$', body, re.M)} | {w.lower() for w in re.findall(r'^ {4}([A-Z_]+)$', body, re.M)}
    here = {s[0] for s in STEPS if s[5] is CODE}
    if java != here: out.append(f'world/Step.java and this table differ: only there {sorted(java - here)}, only here {sorted(here - java)}')
    return out


if __name__ == '__main__':
    def tree(at, depth):
        for s in STEPS:
            if s[1] != at: continue
            print('  ' * depth + f'{s[3]}  [{s[0]}{"" if s[6] == "task" else ", " + s[6]}]\n' + '  ' * depth + f'    {s[4]}')
            tree(s[0], depth + 1)
    tree(None, 0)
    print(len(STEPS), 'steps;', check() or 'all well')

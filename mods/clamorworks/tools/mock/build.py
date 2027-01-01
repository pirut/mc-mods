"""Builds tools/mock/dist/clamorworks-mocks.html: one file with the page, the fonts, every cw_models JSON and every texture they use.

    python3 tools/mock/build.py

Models and textures come straight from common/src/main/resources/assets/clamorworks, the same files the game loads. Run it again
after tools/gen/build_all.py. three.js is the only thing the page fetches (jsDelivr)."""
import base64, glob, gzip, io, json, os, re, shutil, subprocess, sys, tempfile, time
from PIL import Image

HERE = os.path.dirname(os.path.abspath(__file__))
sys.path.insert(0, HERE)
import icons, stand_ins
from cwlib import ASSETS

SRC, OUT = os.path.join(HERE, 'src'), os.path.join(HERE, 'dist', 'clamorworks-mocks.html')
THREE = 'https://cdn.jsdelivr.net/npm/three@0.185.0/build/three.module.min.js'
PARTS = ['data.js', 'about.js', 'font.js', 'screens.js', 'engine.js', 'belts.js', 'scenes.js', 'horde.js', 'trains.js', 'drones.js', 'viewer.js', 'main.js']


def read(name, mode='r'):
    with open(os.path.join(SRC, name), mode) as f: return f.read()


def patient(load, path, tries=10):
    """Reads a file that the art generator may be writing this very moment: a broken one gets another look a second later."""
    for i in range(tries):
        try: return load(path)
        except (OSError, ValueError, SyntaxError):
            if i == tries - 1: raise
            time.sleep(1)


def load_json(path):
    with open(path) as f: return json.load(f)


def load_tile(path): return tile(Image.open(path))


def b64(data): return base64.b64encode(data).decode()


def tile(im):
    """First 16x16 frame of a texture (animated and tiled ones included)."""
    im = im.convert('RGBA')
    if im.width != 16 and im.width == im.height and im.width != 32: im = im.resize((16, 16), Image.NEAREST)
    return im.crop((0, 0, 16, 16))


def atlas(tiles):
    """All tiles in one picture, 64 to a row, so a phone decodes one image instead of a thousand."""
    im = Image.new('RGBA', (1024, 16 * -(-len(tiles) // 64)), (0, 0, 0, 0))
    for i, t in enumerate(tiles): im.paste(t, (i % 64 * 16, i // 64 * 16))
    buf = io.BytesIO(); im.save(buf, 'PNG', optimize=True)
    return b64(buf.getvalue())


def from_elements(path, name):
    """A vanilla-style item model made of straight boxes, as one bone. Gives the model and the texture names it uses."""
    src = patient(load_json, path); tex = {k: v.split('/')[-1] for k, v in src['textures'].items()}; quads = []
    for e in src['elements']:
        (x0, y0, z0), (x1, y1, z1) = e['from'], e['to']
        corners = {'north': ((x1, y0, z0), (x0, y0, z0), (x0, y1, z0), (x1, y1, z0)), 'south': ((x0, y0, z1), (x1, y0, z1), (x1, y1, z1), (x0, y1, z1)), 'west': ((x0, y0, z0), (x0, y0, z1), (x0, y1, z1), (x0, y1, z0)),
                   'east': ((x1, y0, z1), (x1, y0, z0), (x1, y1, z0), (x1, y1, z1)), 'up': ((x0, y1, z1), (x1, y1, z1), (x1, y1, z0), (x0, y1, z0)), 'down': ((x0, y0, z0), (x1, y0, z0), (x1, y0, z1), (x0, y0, z1))}
        normal = {'north': (0, 0, -1), 'south': (0, 0, 1), 'west': (-1, 0, 0), 'east': (1, 0, 0), 'up': (0, 1, 0), 'down': (0, -1, 0)}
        for f, d in e['faces'].items():
            u0, v0, u1, v1 = d['uv']; uv = [(u0, v1), (u1, v1), (u1, v0), (u0, v0)]; k = d.get('rotation', 0) // 90; uv = uv[k:] + uv[:k]
            quads.append({'t': tex[d['texture'].lstrip('#')], 'g': int(bool(e.get('light_emission'))), 'n': list(normal[f]), 'v': [c for p, q in zip(corners[f], uv) for c in (*p, *q)]})
    return {'id': name, 'size': [1, 1, 2], 'anims': {}, 'bones': [{'name': 'root', 'parent': None, 'pivot': [8, 0, 8], 'rot': [0, 0, 0], 'baked': True, 'quads': quads}]}


GUNS = ('repeater_rifle', 'scatter_gun', 'blast_launcher', 'flame_lance')


def core():
    """Recipes and techs out of the plain-Java core. Kept in core.json, so the page can also be built where there is no JDK."""
    cache = os.path.join(HERE, 'core.json')
    if shutil.which('javac'):
        with tempfile.TemporaryDirectory() as d:
            src = glob.glob(os.path.join(ASSETS, '../../../java/io/github/pirut/clamorworks/core/**/*.java'), recursive=True)
            c = subprocess.run(['javac', '-d', d, *src, os.path.join(HERE, 'DumpCore.java')], capture_output=True, text=True)
            r = subprocess.run(['java', '-cp', d, 'DumpCore'], capture_output=True, text=True) if c.returncode == 0 else c
            if r.returncode == 0:
                with open(cache, 'w') as f: f.write(r.stdout)
            else: print('  warning: core not read, using core.json:', r.stderr.strip().splitlines()[-1][:160] if r.stderr.strip() else '')
    with open(cache) as f: return json.load(f)


def main():
    models, warn = {}, []
    for path in sorted(glob.glob(os.path.join(ASSETS, 'cw_models', '*.json'))):
        try:
            m = patient(load_json, path)
        except ValueError as e:
            warn.append(f'{os.path.basename(path)}: unreadable ({e})'); continue
        models[m['id']] = m
    for g in GUNS:
        p = os.path.join(ASSETS, 'models', 'item', g + '.json')
        if os.path.exists(p): models[g] = from_elements(p, g)
    used = {q['t'] for m in models.values() for b in m['bones'] for q in b['quads']}
    used |= {t[:-3] + g for t in used if t.endswith('_g0') for g in ('_g1', '_g2', '_g3')}
    used |= {f'{t}_surface' for t in ('stone', 'iron', 'diamond')}
    used |= {t for t in ('high_speed_rail', 'high_speed_rail_corner', 'muzzle_flash_0', 'muzzle_flash_1') if os.path.exists(os.path.join(ASSETS, 'textures', 'block', t + '.png'))}
    blocks, items = {}, {}
    for t in sorted(used):
        p = os.path.join(ASSETS, 'textures', 'block', t + '.png')
        if os.path.exists(p): blocks[t] = patient(load_tile, p)
        else: warn.append(f'texture missing: block/{t}')
    for p in sorted(glob.glob(os.path.join(ASSETS, 'textures', 'item', '*.png'))):
        items[os.path.basename(p)[:-4]] = patient(load_tile, p)
    for k, im in stand_ins.blocks().items(): blocks[k] = tile(im)
    for more in (stand_ins.more_items(), stand_ins.items()):
        for k, im in more.items(): items.setdefault(k, tile(im))
    block_img = blocks.get
    for i, m in models.items():    # slot pictures for the things that are blocks
        name = re.sub(r'_(straight|0)$', '', i)
        name = re.sub(r'_(entry|in|core|green)$', '', name)
        if name in items or re.search(r'_(left|right|up|down|exit|out|far|red|amber|[1-3])$', i): continue
        pic = icons.icon(m, block_img, flat=i in GUNS)
        if pic: items[name] = tile(pic)
    big = io.BytesIO(); icons.icon(models['iron_fabricator'], block_img, size=64, over=4).save(big, 'PNG')    # one larger picture, for the settings screen
    known = core()
    craft = [{'out': (r['out'] or [[r['id'], 1]])[0][0], 'n': (r['out'] or [['', 1]])[0][1], 'need': dict(r['in']), 'ticks': r['ticks'], 'tech': r['tech']} for r in known['recipes'] if r['cat'] == 'CRAFT']
    with open(os.path.join(ASSETS, '../../../java/io/github/pirut/clamorworks/logistics/ArmKind.java')) as f:   # cycle, reach, power, noise, load
        arms = {m[1]: [float(v) for v in m[2].split(',')[:5]] for m in re.finditer(r'\("(\w+_arm)", ([\d., ]+)\)', f.read())}
    lang, names, look, titles, tips = os.path.join(ASSETS, 'lang', 'en_us.json'), {}, {}, {}, {}
    if os.path.exists(lang):
        with open(lang) as f: words = json.load(f)
        look = {k[len('clamorworks.look.'):]: v for k, v in words.items() if re.match(r'clamorworks\.look\.[a-z_]+$', k)}   # what the game says when you look at a block
        titles = {k: words[f'clamorworks.screen.{k}'] for k in ('loom', 'din', 'search') if f'clamorworks.screen.{k}' in words} | {k[len('clamorworks.'):]: v for k, v in words.items() if k.startswith('clamorworks.system.')}
        if 'clamorworks.page.title' in words: titles['page'] = words['clamorworks.page.title']
        tips = {k.split('.')[-2]: v for k, v in words.items() if re.match(r'(item|block)\.clamorworks\.[a-z_]+\.tip$', k)}
        names |= {'fluid:' + k.split('.')[2]: v for k, v in words.items() if re.match(r'clamorworks\.fluid\.[a-z_]+\.title$', k)}
        said = lambda k: words.get(f'item.clamorworks.{k}.tip') or words.get(f'block.clamorworks.{k}.tip')
        for i in [*models, 'supply_tag', 'request_tag', 'store_tag', 'buffer_tag']:    # things you don't look at as a block say it in their tooltip
            if i not in look and said(i): look[i] = said(i).rstrip('.')
        names = {k.split('.')[-1]: v for k, v in words.items() if re.match(r'(item|block|entity)\.clamorworks\.[a-z_]+$', k)}
    with open(os.path.join(ASSETS, '../../../java/io/github/pirut/clamorworks/logistics/PostKind.java')) as f:   # where wires hang: {px either side, height}
        posts = {m[1]: [[float(a), float(b)] for a, b in re.findall(r'\{([\d.]+)f?, ([\d.]+)f?\}', m[2])] for m in re.finditer(r'\("(\w+)".*?new float\[\]\[\] \{(.*?)\}\)', f.read())}
    missing = {i for r in craft for i in [r['out'], *r['need']]} | {i for i in known.get('things', {}) if not i.startswith('fluid:')} | {i for t in known['techs'] for i in [t['icon'], *t['cards']]}
    missing = sorted(i for i in missing if i not in items)
    if missing: warn.append('no picture yet for: ' + ', '.join(missing))
    for m in models.values():      # smaller: textures by number, quads as flat rows
        used_here = sorted({q['t'] for b in m['bones'] for q in b['quads']})
        m['tex'] = used_here
        for b in m['bones']:
            b['quads'] = [[used_here.index(q['t']), q['g'], *q['n'], *q['v']] for q in b['quads']]
    data = json.dumps({'models': models, 'atlas': atlas([*blocks.values(), *items.values()]), 'block': list(blocks), 'item': list(items), 'recipes': craft, 'techs': known['techs'], 'names': names, 'look': look, 'titles': titles, 'posts': posts, 'tips': tips, 'big': b64(big.getvalue()), 'arms': arms, **{k: known.get(k, {}) for k in ('ways', 'things', 'fluids', 'specs')}}, separators=(',', ':')).encode()
    packed = b64(gzip.compress(data, 9, mtime=0))

    js = '\n'.join(f'// ---- {p}\n{read(p)}' for p in PARTS).replace('__THREE_URL__', THREE)
    assert '</script' not in js
    if shutil.which('node'):    # a slip in a script would leave the page empty
        r = subprocess.run(['node', '--check', '--input-type=module', '-'], input=js, capture_output=True, text=True)
        if r.returncode: sys.exit('the page\'s script does not parse:\n' + '\n'.join(r.stderr.splitlines()[:4])[:600])
    css = re.sub(r'url\(fonts/([\w.-]+)\)', lambda m: f"url(data:font/woff2;base64,{b64(read('fonts/' + m[1], 'rb'))})", read('style.css'))
    html = read('index.html').replace('__THREE_URL__', THREE)
    for k, v in (('/*CSS*/', css), ('/*DATA*/', packed), ('/*JS*/', js)): html = html.replace(k, v, 1)
    os.makedirs(os.path.dirname(OUT), exist_ok=True)
    with open(OUT + '.part', 'w') as f: f.write(html)
    os.replace(OUT + '.part', OUT)
    print(f'{OUT}: {len(html) / 1e6:.2f} MB, {len(models)} models, {len(blocks)} block and {len(items)} item textures')
    for w in warn: print('  warning:', w)


if __name__ == '__main__': main()

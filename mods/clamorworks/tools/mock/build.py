"""Builds tools/mock/dist/clamorworks-mocks.html: one file with the page, the fonts, every cw_models JSON and every texture they use.

    python3 tools/mock/build.py

Models and textures come straight from common/src/main/resources/assets/clamorworks, the same files the game loads. Run it again
after tools/gen/build_all.py. three.js is the only thing the page fetches (jsDelivr)."""
import base64, glob, gzip, io, json, math, os, re, shutil, subprocess, sys, tempfile, time
from PIL import Image

HERE = os.path.dirname(os.path.abspath(__file__))
sys.path.insert(0, HERE)
import icons, stand_ins
from cwlib import ASSETS

SRC, OUT = os.path.join(HERE, 'src'), os.path.join(HERE, 'dist', 'clamorworks-mocks.html')
THREE = 'https://cdn.jsdelivr.net/npm/three@0.185.0/build/three.module.min.js'
PARTS = ['data.js', 'about.js', 'font.js', 'screens.js', 'screens2.js', 'engine.js', 'belts.js', 'scenes.js', 'horde.js', 'pack.js', 'walk.js', 'trains.js', 'nether.js', 'drones.js', 'viewer.js', 'tree.js', 'main.js']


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


def cut_sheets(models):
    """Big square textures hold many 16x16 cells (the Skarn's sheets). Each cell a quad uses becomes a texture of its own, `<sheet>~<cell>`
    with the grade still at the end, and the quad's uv is measured inside that cell. Gives {texture name: (sheet, x, y)}."""
    size, cells = {}, {}

    def cells_of(t):
        """How many 16 px cells a texture has along a side; 0 for an ordinary one."""
        if t not in size:
            p = os.path.join(ASSETS, 'textures', 'block', t + '.png'); w, h = patient(lambda p: Image.open(p).size, p) if os.path.exists(p) else (16, 16)
            size[t] = w // 16 if w == h and w > 32 and w % 16 == 0 else 0
        return size[t]

    def divided(q):
        """A face that spans several cells, cut along them (flat faces whose uv runs straight)."""
        k = cells_of(q['t']); v = q['v']; P, U = [v[i:i + 3] for i in range(0, 20, 5)], [(v[i + 3] * k, v[i + 4] * k) for i in range(0, 20, 5)]
        cuts = [[lo, *[c for c in range(int(lo // 16 + 1) * 16, math.ceil(hi), 16) if lo + .05 < c < hi - .05], hi] for lo, hi in ((min(u[a] for u in U), max(u[a] for u in U)) for a in (0, 1))] if k else []
        if not k or max(map(len, cuts)) == 2: return [q]
        a, b = [U[i][0] - U[0][0] for i in (1, 3)], [U[i][1] - U[0][1] for i in (1, 3)]; det = a[0] * b[1] - a[1] * b[0]; out = []
        def at(u, w): du, dw = u - U[0][0], w - U[0][1]; s, r = (du * b[1] - dw * a[1]) / det, (dw * a[0] - du * b[0]) / det; return [P[0][i] + s * (P[1][i] - P[0][i]) + r * (P[3][i] - P[0][i]) for i in range(3)]
        for u0, u1 in zip(cuts[0], cuts[0][1:]):
            for w0, w1 in zip(cuts[1], cuts[1][1:]):
                corners = [(u1 if u[0] > (cuts[0][0] + cuts[0][-1]) / 2 else u0, w1 if u[1] > (cuts[1][0] + cuts[1][-1]) / 2 else w0) for u in U]; c = ((u0 + u1) / 2, (w0 + w1) / 2)
                out.append({**q, 'v': [round(n, 4) for u, w in corners for n in (*at(u, w), (u + (.01 if u < c[0] else -.01)) / k, (w + (.01 if w < c[1] else -.01)) / k)]})
        return out

    for m in models.values():
        for b in m['bones']:
            b['quads'] = [part for q in b['quads'] for part in divided(q)]
            for q in b['quads']:
                t, k = q['t'], cells_of(q['t'])
                if not k: continue
                v = [c * k for c in q['v']]; us, vs = v[3::5], v[4::5]; x, y = int(min(us) // 16), int(min(vs) // 16)
                base, g = re.fullmatch(r'(.*?)(_g\d)?', t).groups(''); n = f'{base}~{y * k + x}'; q['t'] = n + g
                for c in ([g] if g != '_g0' else ['_g0', '_g1', '_g2', '_g3']): cells[n + c] = (base + c, x, y)
                q['v'] = [round(c - 16 * (x if i % 5 == 3 else y), 4) if i % 5 > 2 else q['v'][i] for i, c in enumerate(v)]
    return cells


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


WORDS = 'page|planner|hands|team|settings|setting|preset|mapplan|plan|library|map|grade|noise|way|screen|thing|tower|alert|ledger|group|bonus|howler|gate|recipe|train|tuned|guard|skyship|status|loom|echo|dynamo|lode|ore|color'


def said_by_the_game(words):
    """The words the screens say, by the keys of the language file without the mod's name."""
    return {k[12:]: v for k, v in words.items() if re.match(rf'clamorworks\.({WORDS})\.', k)}


GUNS = ('repeater_rifle', 'scatter_gun', 'blast_launcher', 'flame_lance')


def plan_tree(p, item, amount, path):
    """What goes into what, out of a plan's steps; the page does the same sum (screens2.js)."""
    makers = [(i, s, o) for i, s in enumerate(p['steps']) for o in s[7] if o[0] == item]
    raw = next((n for q, n in p['raw'] if q == item), 0); every, out = sum(m[2][1] for m in makers) + raw, []
    for i, s, o in makers:
        mine, part = amount * o[1] / every, o[2]
        if not part or i in path: out.append([item, mine, i, 0, 2 if part else 3, []]); continue
        out.append([item, mine, i, s[2] * mine / o[1] * part, 0, [n for q, m in s[6] for n in plan_tree(p, q, m * mine / o[1] * part, path + [i])]])
    if raw: out.append([item, amount * raw / every, -1, 0, 1, []])
    return out


def slim(plans):
    """A plan's tree is four fifths of it and follows from its steps, once it is known which share of a step each product pays for. Trees that don't are kept."""
    near = lambda a, b: abs(a - b) <= 2e-3 * max(1, abs(a))
    key = lambda n: (n[0], n[2], n[4])
    def same(a, b, deep=0): return deep > 9 or key(a) == key(b) and near(a[1], b[1]) and near(a[3], b[3]) and len(a[5]) == len(b[5]) and all(same(x, y, deep + 1) for x, y in zip(sorted(a[5], key=key), sorted(b[5], key=key)))
    for p in (p for pair in plans.values() for p in pair if p and 'tree' in p):
        for s in p['steps']:
            for o in s[7]: o.append(int(o[0] == s[0]))
        def walk(n):
            if n[4] in (0, 3):
                s = p['steps'][n[2]]; o = next(o for o in s[7] if o[0] == n[0])
                if n[4] == 3 or s[2]: o[2] = 0 if n[4] == 3 else round(n[3] / (s[2] * n[1] / o[1]), 5)
            for i in n[5]: walk(i)
        walk(p['tree'])
        if same(p['tree'], plan_tree(p, p['tree'][0], p['tree'][1], [])[0]): del p['tree']
    return plans


def core():
    """Recipes and techs out of the plain-Java core. Kept in core.json, so the page can also be built where there is no JDK."""
    cache = os.path.join(HERE, 'core.json')
    if shutil.which('javac'):
        with tempfile.TemporaryDirectory() as d:
            src = glob.glob(os.path.join(ASSETS, '../../../java/io/github/pirut/clamorworks/core/**/*.java'), recursive=True)
            c = subprocess.run(['javac', '-d', d, '-sourcepath', os.path.join(ASSETS, '../../../java'), *src, os.path.join(HERE, 'DumpCore.java')], capture_output=True, text=True)
            r = subprocess.run(['java', '-cp', d, 'DumpCore'], capture_output=True, text=True) if c.returncode == 0 else c
            if r.returncode == 0:
                known = json.loads(r.stdout); known['plans'] = slim(known['plans'])
                with open(cache, 'w') as f: f.write('{' + ',\n'.join(json.dumps(k) + ':' + ('[\n' + ',\n'.join(json.dumps(i, separators=(',', ':')) for i in v) + ']' if isinstance(v, list) else '{\n' + ',\n'.join(json.dumps(i) + ':' + json.dumps(w, separators=(',', ':')) for i, w in v.items()) + '}') for k, v in known.items()) + '}\n')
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
    cells, sheets = cut_sheets(models), {}
    used = {q['t'] for m in models.values() for b in m['bones'] for q in b['quads']}
    used |= {t[:-3] + g for t in used if t.endswith('_g0') for g in ('_g1', '_g2', '_g3')}
    used |= {f'{t}_surface' for t in ('stone', 'iron', 'diamond', 'netherite')}
    used |= {t for t in ('high_speed_rail', 'high_speed_rail_corner', 'muzzle_flash_0', 'muzzle_flash_1', 'echo_veil', 'flow_lava') if os.path.exists(os.path.join(ASSETS, 'textures', 'block', t + '.png'))}
    blocks, items = {}, {}
    for t in sorted(used):
        sheet, x, y = cells.get(t, (t, 0, 0)); p = os.path.join(ASSETS, 'textures', 'block', sheet + '.png')
        if t in cells and os.path.exists(p):
            if sheet not in sheets: sheets[sheet] = patient(lambda p: Image.open(p).convert('RGBA'), p)
            blocks[t] = sheets[sheet].crop((16 * x, 16 * y, 16 * x + 16, 16 * y + 16))
        elif os.path.exists(p): blocks[t] = patient(load_tile, p)
        else: warn.append(f'texture missing: block/{t}')
    for p in sorted(glob.glob(os.path.join(ASSETS, 'textures', 'item', '*.png'))):
        items[os.path.basename(p)[:-4]] = patient(load_tile, p)
    for k, im in stand_ins.blocks().items(): blocks[k] = tile(im)
    for more in (stand_ins.more_items(), stand_ins.items()):
        for k, im in more.items(): items.setdefault(k, tile(im))
    block_img = blocks.get
    for i, m in models.items():    # slot pictures for the things that are blocks
        name = re.sub(r'_(straight|0)$', '', i)
        name = re.sub(r'_(entry|in|core|green|on)$', '', name)
        if name in items or re.search(r'_(left|right|up|down|exit|out|far|red|amber|[1-3])$', i): continue
        pic = icons.icon(m, block_img, flat=i in GUNS)
        if pic: items[name] = tile(pic)
    big = io.BytesIO(); icons.icon(models['iron_fabricator'], block_img, size=64, over=4).save(big, 'PNG')    # one larger picture, for the settings screen
    known = core()
    craft = [{'out': (r['out'] or [[r['id'], 1]])[0][0], 'n': (r['out'] or [['', 1]])[0][1], 'need': dict(r['in']), 'ticks': r['ticks'], 'tech': r['tech']} for r in known['recipes'] if r['cat'] == 'CRAFT']
    with open(os.path.join(ASSETS, '../../../java/io/github/pirut/clamorworks/logistics/ArmKind.java')) as f:   # cycle, reach, power, noise, load
        arms = {m[1]: [float(v) for v in m[2].split(',')[:5]] for m in re.finditer(r'\("(\w+_arm)", ([\d., ]+)\)', f.read())}
    words = {}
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
    data = json.dumps({'models': models, 'atlas': atlas([*blocks.values(), *items.values()]), 'block': list(blocks), 'item': list(items), 'recipes': craft, 'techs': known['techs'], 'names': names, 'look': look, 'titles': titles, 'posts': posts, 'tips': tips, 'big': b64(big.getvalue()), 'arms': arms, **{k: known.get(k, {}) for k in ('ways', 'things', 'fluids', 'specs', 'deeds', 'settings', 'presets', 'belts', 'echo', 'plans')}, 'words': said_by_the_game(words)}, separators=(',', ':')).encode()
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

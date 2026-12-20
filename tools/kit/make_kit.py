"""Собирает игровой ассет-пак лисёнка из кадров рига и слоёв.

Вход:  кадры анимаций (папки с f_0000.png … от tools/rig-preview в режиме clean),
       слои рига tools/rig/work/layers.
Выход: <out>/  — спрайт-листы + JSON-атласы, скелет из частей, превью-GIF;
       <zip>   — то же самое плюс все отдельные кадры.
Запуск: python3 tools/kit/make_kit.py <папка_с_кадрами> <out> <zip> [fps]
"""
import os, sys, io, json, glob, shutil, zipfile, math
from PIL import Image

ROOT = os.path.abspath(os.path.join(os.path.dirname(__file__), '..', '..'))
FR, OUT, ZIP = sys.argv[1], sys.argv[2], sys.argv[3]
FPS = int(sys.argv[4]) if len(sys.argv) > 4 else 15
SCALE = 0.75   # кадры рендерятся в масштабе 0.75 от пространства рига 400×400

# имя анимации -> (зациклена ли, описание)
ANIMS = {
    '01_idle': ('idle', True, 'живёт: дыхание, взгляд, моргание, уши, хвост'),
    '02_expressions': ('expressions', False, 'смена эмоций: happy, curious, content, sad, yawn, surprised, excited, shake, sleepy, annoyed'),
    '03_paws_wave_groom_knead': ('paw_actions', False, 'машет, умывается, тянет лапку, переступает, прислушивается, месит'),
    '04_hop_run_jump': ('hop_run_jump', False, 'шаги-прыжки, бег, подскок, большой прыжок (камера следует за лисёнком)'),
    '05_turn_360': ('turn_360', False, 'разворот на 360° (лицом → зеркально → лицом), голова ведёт'),
    '06_sleep': ('sleep', True, 'спит клубочком: дыхание, уши, лапки'),
}

def png8(im, path):
    # 256 цветов с прозрачностью: в 6–8 раз меньше, на глаз почти без потерь; понимают все движки
    im.quantize(256, method=Image.Quantize.FASTOCTREE, dither=Image.Dither.FLOYDSTEINBERG).save(path, 'PNG', optimize=True)

if os.path.exists(OUT): shutil.rmtree(OUT)
for d in ('atlas', 'parts', 'preview'): os.makedirs(os.path.join(OUT, d))

anim_index = {}
for folder, (name, loop, desc) in ANIMS.items():
    files = sorted(glob.glob(os.path.join(FR, folder, 'f_*.png')))
    if not files: continue
    ims = [Image.open(f).convert('RGBA') for f in files]
    fw, fh = ims[0].size
    cols = min(len(ims), max(1, int(4096 // fw)))
    rows = math.ceil(len(ims) / cols)
    # один лист не больше 4096×4096 (ограничение многих движков); если не влезает — несколько листов
    per_sheet = cols * max(1, int(4096 // fh))
    sheets = []
    for si in range(0, len(ims), per_sheet):
        chunk = ims[si:si + per_sheet]
        r = math.ceil(len(chunk) / cols)
        sheet = Image.new('RGBA', (cols * fw, r * fh), (0, 0, 0, 0))
        frames = {}
        for i, im in enumerate(chunk):
            x, y = (i % cols) * fw, (i // cols) * fh
            sheet.paste(im, (x, y))
            frames[f'{name}_{si + i:03d}'] = {
                'frame': {'x': x, 'y': y, 'w': fw, 'h': fh}, 'rotated': False, 'trimmed': False,
                'spriteSourceSize': {'x': 0, 'y': 0, 'w': fw, 'h': fh}, 'sourceSize': {'w': fw, 'h': fh}}
        sname = f'{name}' + (f'_{len(sheets)}' if len(ims) > per_sheet else '')
        png8(sheet, os.path.join(OUT, 'atlas', sname + '.png'))
        # формат TexturePacker «JSON (Hash)»: читают Phaser, PixiJS, Cocos, Unity-плагины
        json.dump({'frames': frames, 'meta': {
            'app': 'pomogayka fox rig', 'image': sname + '.png', 'format': 'RGBA8888 (PNG-8 palette)',
            'size': {'w': sheet.width, 'h': sheet.height}, 'scale': '1',
            'grid': {'columns': cols, 'rows': r, 'frameWidth': fw, 'frameHeight': fh}}},
            open(os.path.join(OUT, 'atlas', sname + '.json'), 'w'), ensure_ascii=False, indent=1)
        sheets.append(sname)
    ground = (392 + (130 if name == 'hop_run_jump' else 0)) * SCALE
    anim_index[name] = {'sheets': sheets, 'frames': len(ims), 'fps': FPS, 'loop': loop,
                        'frameSize': [fw, fh], 'pivot': [fw / 2, round(ground, 1)],
                        'pivotNote': 'точка между лапами на земле: ставь её на пол', 'description': desc}
    # превью-GIF (уменьшенный, на светлом фоне)
    g = []
    for im in ims[::2]:
        bg = Image.new('RGBA', im.size, (238, 243, 250, 255)); bg.alpha_composite(im)
        bg = bg.convert('RGB').resize((fw // 2, fh // 2), Image.LANCZOS)
        g.append(bg.quantize(colors=64, method=Image.Quantize.MEDIANCUT))
    g[0].save(os.path.join(OUT, 'preview', name + '.gif'), save_all=True, append_images=g[1:],
              duration=int(2000 / FPS), loop=0, optimize=True)

json.dump({'character': 'fox', 'fps': FPS, 'animations': anim_index}, open(os.path.join(OUT, 'animations.json'), 'w'),
          ensure_ascii=False, indent=1)

# ---------- части (скелет) ----------
L = os.path.join(ROOT, 'tools', 'rig', 'work', 'layers')
rig = json.load(open(os.path.join(L, 'rig.json')))
order = ['tail', 'body', 'ear_l', 'ear_r', 'head', 'eye_l', 'eye_r', 'lid_l', 'lid_r', 'paw_b', 'paw']
bones = {
    'root':  {'parent': None, 'pivot': [180, 392], 'note': 'точка на земле между лапами'},
    'body':  {'parent': 'root', 'pivot': [178, 340], 'note': 'корпус: дыхание, присед, вытягивание'},
    'head':  {'parent': 'body', 'pivot': [172, 250], 'note': 'шея: наклон, поворот, кивок'},
    'ear_l': {'parent': 'head', 'pivot': list(rig['earLPiv'])},
    'ear_r': {'parent': 'head', 'pivot': list(rig['earRPiv'])},
    'eye_l': {'parent': 'head', 'pivot': [round(rig['eyeL'][0], 1), round(rig['eyeL'][1], 1)]},
    'eye_r': {'parent': 'head', 'pivot': [round(rig['eyeR'][0], 1), round(rig['eyeR'][1], 1)]},
    'tail':  {'parent': 'body', 'pivot': list(rig['tailRoot']), 'note': 'корень хвоста; хвост гнётся волной к кончику'},
    'paw_upper':   {'parent': 'body', 'pivot': [148, 300], 'note': 'левая передняя лапа: плечо'},
    'paw_lower':   {'parent': 'paw_upper', 'pivot': [147, 334], 'note': 'локоть'},
    'paw_hand':    {'parent': 'paw_lower', 'pivot': [150, 358], 'note': 'запястье'},
    'paw_b_upper': {'parent': 'body', 'pivot': [189, 300], 'note': 'правая передняя лапа: плечо'},
    'paw_b_lower': {'parent': 'paw_b_upper', 'pivot': [190, 334]},
    'paw_b_hand':  {'parent': 'paw_b_lower', 'pivot': [189, 358]},
}
slot_bone = {'tail': 'tail', 'body': 'body', 'ear_l': 'ear_l', 'ear_r': 'ear_r', 'head': 'head', 'eye_l': 'eye_l',
             'eye_r': 'eye_r', 'lid_l': 'eye_l', 'lid_r': 'eye_r', 'paw': 'paw_upper', 'paw_b': 'paw_b_upper'}
parts = []
for i, n in enumerate(order):
    x, y, w, h = rig['layers'][n]
    shutil.copy(os.path.join(L, f'rig_{n}.png'), os.path.join(OUT, 'parts', n + '.png'))
    parts.append({'name': n, 'image': f'parts/{n}.png', 'x': x, 'y': y, 'w': w, 'h': h, 'drawOrder': i, 'bone': slot_bone[n]})
shutil.copy(os.path.join(L, 'rig_sleep.png'), os.path.join(OUT, 'parts', 'pose_sleep.png'))
json.dump({'space': {'w': 400, 'h': 400, 'note': 'все координаты — в пикселях исходного пространства 400×400, y вниз'},
           'bones': bones, 'parts': parts,
           'extraPoses': [{'name': 'sleep', 'image': 'parts/pose_sleep.png', 'x': rig['layers']['sleep'][0], 'y': rig['layers']['sleep'][1]}],
           'eyeHighlights': {'note': 'блики глаз рисуются поверх глаз отдельно (белые кружки)', 'left': [138.6, 167.5, 3.4], 'right': [217.4, 177.9, 3.8]}},
          open(os.path.join(OUT, 'skeleton.json'), 'w'), ensure_ascii=False, indent=1)

# сборка частей обратно (проверка) и «разобранный» вид
canvas = Image.new('RGBA', (400, 400), (0, 0, 0, 0))
for p in parts:
    canvas.alpha_composite(Image.open(os.path.join(OUT, p['image'])), (p['x'], p['y']))
canvas.save(os.path.join(OUT, 'preview', 'parts_assembled.png'))
from PIL import ImageDraw
cell = 230
exp = Image.new('RGBA', (cell * 6, cell * 2 + 20), (238, 243, 250, 255))
dr = ImageDraw.Draw(exp)
for i, n in enumerate([p['name'] for p in parts] + ['pose_sleep']):
    im = Image.open(os.path.join(OUT, 'parts', n + '.png'))
    k = min(1.0, (cell - 40) / max(im.size))
    im = im.resize((max(1, int(im.width * k)), max(1, int(im.height * k))), Image.LANCZOS)
    cx, cy = (i % 6) * cell, (i // 6) * (cell + 10)
    dr.rectangle((cx + 4, cy + 4, cx + cell - 4, cy + cell - 4), outline=(200, 208, 220))
    exp.alpha_composite(im, (cx + (cell - im.width) // 2, cy + 10 + (cell - 40 - im.height) // 2))
    dr.text((cx + 12, cy + cell - 24), n, fill=(40, 50, 70))
exp.convert('RGB').save(os.path.join(OUT, 'preview', 'parts_exploded.png'))

# ---------- документы ----------
for f in glob.glob(os.path.join(os.path.dirname(__file__), '*.md')):
    shutil.copy(f, OUT)

# ---------- zip: всё + отдельные кадры ----------
with zipfile.ZipFile(ZIP, 'w', zipfile.ZIP_DEFLATED) as z:
    for base, _, files in os.walk(OUT):
        for f in files:
            p = os.path.join(base, f); z.write(p, os.path.join('fox-kit', os.path.relpath(p, OUT)))
    for folder, (name, _, _) in ANIMS.items():
        for f in sorted(glob.glob(os.path.join(FR, folder, 'f_*.png'))):
            i = int(os.path.basename(f)[2:6])
            b = io.BytesIO(); png8(Image.open(f).convert('RGBA'), b)
            z.writestr(f'fox-kit/frames/{name}/{name}_{i:03d}.png', b.getvalue(), compress_type=zipfile.ZIP_STORED)
print('ok', OUT, ZIP)

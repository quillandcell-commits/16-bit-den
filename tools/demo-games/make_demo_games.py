#!/usr/bin/env python3
"""
Builds 16-Bit Den's four demo games (for store screenshots and testing) plus one IPS patch.

License: CC0 / public domain. All code, art, and text were written for 16-Bit Den by Quill and
Cell LLC; no third-party assets, no Nintendo code or data. Free to redistribute.

    python3 make_demo_games.py OUTDIR

Writes: Bramble Run.sfc, Comet Courier.sfc, Lantern Hollow.sfc, Gem Garden.sfc,
        Bramble Run Plus.ips (a "dusk" palette + new title for Bramble Run)
"""
import os, sys, random
from PIL import Image, ImageDraw
from snes_engine import (bgr15, quantize, TileSet, bg_map, snes_screen_layout, words_bytes, ObjSheet,
                         build_rom)

# ------------------------------------------------------------------ 5x7 pixel font ----
FONT = {
    'A': "01110 10001 10001 11111 10001 10001 10001", 'B': "11110 10001 10001 11110 10001 10001 11110",
    'C': "01110 10001 10000 10000 10000 10001 01110", 'D': "11110 10001 10001 10001 10001 10001 11110",
    'E': "11111 10000 10000 11110 10000 10000 11111", 'F': "11111 10000 10000 11110 10000 10000 10000",
    'G': "01110 10001 10000 10111 10001 10001 01111", 'H': "10001 10001 10001 11111 10001 10001 10001",
    'I': "01110 00100 00100 00100 00100 00100 01110", 'J': "00111 00010 00010 00010 00010 10010 01100",
    'K': "10001 10010 10100 11000 10100 10010 10001", 'L': "10000 10000 10000 10000 10000 10000 11111",
    'M': "10001 11011 10101 10101 10001 10001 10001", 'N': "10001 10001 11001 10101 10011 10001 10001",
    'O': "01110 10001 10001 10001 10001 10001 01110", 'P': "11110 10001 10001 11110 10000 10000 10000",
    'Q': "01110 10001 10001 10001 10101 10010 01101", 'R': "11110 10001 10001 11110 10100 10010 10001",
    'S': "01111 10000 10000 01110 00001 00001 11110", 'T': "11111 00100 00100 00100 00100 00100 00100",
    'U': "10001 10001 10001 10001 10001 10001 01110", 'V': "10001 10001 10001 10001 10001 01010 00100",
    'W': "10001 10001 10001 10101 10101 10101 01010", 'X': "10001 10001 01010 00100 01010 10001 10001",
    'Y': "10001 10001 01010 00100 00100 00100 00100", 'Z': "11111 00001 00010 00100 01000 10000 11111",
    '0': "01110 10011 10101 10101 11001 10001 01110", '1': "00100 01100 00100 00100 00100 00100 01110",
    '2': "01110 10001 00001 00010 00100 01000 11111", '3': "11110 00001 00001 01110 00001 00001 11110",
    '4': "00010 00110 01010 10010 11111 00010 00010", '5': "11111 10000 11110 00001 00001 10001 01110",
    '6': "00110 01000 10000 11110 10001 10001 01110", '7': "11111 00001 00010 00100 01000 01000 01000",
    '8': "01110 10001 10001 01110 10001 10001 01110", '9': "01110 10001 10001 01111 00001 00010 01100",
    ' ': "00000 00000 00000 00000 00000 00000 00000", '.': "00000 00000 00000 00000 00000 01100 01100",
    ',': "00000 00000 00000 00000 01100 00100 01000", '!': "00100 00100 00100 00100 00100 00000 00100",
    '?': "01110 10001 00001 00010 00100 00000 00100", ':': "00000 01100 01100 00000 01100 01100 00000",
    "'": "00100 00100 01000 00000 00000 00000 00000", '-': "00000 00000 00000 11111 00000 00000 00000",
    'x': "00000 00000 10001 01010 00100 01010 10001",
}


def text(img, x, y, s, color, shadow=None, scale=1):
    d = ImageDraw.Draw(img)
    for ch in s:
        g = FONT.get(ch, FONT[' ']).split()
        for r, row in enumerate(g):
            for col, bit in enumerate(row):
                if bit == '1':
                    if shadow:
                        d.rectangle((x + col * scale + scale, y + r * scale + scale,
                                     x + col * scale + 2 * scale - 1, y + r * scale + 2 * scale - 1), fill=shadow)
                    d.rectangle((x + col * scale, y + r * scale, x + col * scale + scale - 1, y + r * scale + scale - 1),
                                fill=color)
        x += 6 * scale
    return x


def text_w(s, scale=1): return len(s) * 6 * scale


# --------------------------------------------------------------------- assembling ----
def make_game(title, bg, hud, objs, player, sprites, cfg, pal_hook=None):
    """bg: RGB image Wx224 (W = 256 or 512). hud: RGBA 256x224. objs: list of (name, [RGBA images], size)
    per OBJ palette group; returns ROM bytes and a dict name -> [tile numbers]."""
    W = bg.width
    full = Image.new('RGB', (W, 256), bg.getpixel((0, 223)))
    full.paste(bg, (0, 0))
    idx, pal_bg = quantize(full, 16)
    ts = TileSet()
    w1 = bg_map(idx, W, 256, ts, 0)
    map1 = words_bytes(snes_screen_layout(w1, W // 8))
    hidx, pal_hud = quantize(hud, 16, keep_transparent=True)
    w2 = bg_map(hidx, 256, 224, ts, 1, priority=True)
    map2 = bytearray(2048)
    map2[:len(w2) * 2] = words_bytes(w2)
    sheet = ObjSheet()
    tiles = {}
    obj_pals = []
    for name, imgs, size in objs:
        strip = Image.new('RGBA', (size * len(imgs), size), (0, 0, 0, 0))
        for i, im in enumerate(imgs): strip.paste(im, (i * size, 0))
        sidx, spal = quantize(strip, 16, keep_transparent=True)
        p = len(obj_pals); obj_pals.append(spal)
        tiles[name] = (p, [])
        for i in range(len(imgs)):
            sub = [sidx[y * strip.width + i * size + x] for y in range(size) for x in range(size)]
            tiles[name][1].append(sheet.place(sub, size))
    cg = [0] * 256
    for i, c in enumerate(pal_bg): cg[i] = bgr15(c)
    for i, c in enumerate(pal_hud): cg[16 + i] = bgr15(c)
    for p, spal in enumerate(obj_pals):
        for i, c in enumerate(spal): cg[128 + 16 * p + i] = bgr15(c)
    if pal_hook: cg = pal_hook(cg, pal_bg)
    pal_bytes = words_bytes(cg)

    def ref(name, frame=0, prio=2, flip=False):
        p, ts_ = tiles[name]
        return ts_[frame], (prio << 4) | (p << 1) | (0x40 if flip else 0)
    pl = player(ref)
    sp = sprites(ref)
    rom, layout = build_rom(title, cfg, ts.data(), map1, bytes(map2), pal_bytes, sheet.data(), pl, sp)
    return rom, layout, len(ts.tiles)


# ------------------------------------------------------------------- drawing kit ----
def blob(d, box, fill):
    d.ellipse(box, fill=fill)


def dither_band(img, y0, y1, c1, c2):
    """Checkerboard blend between two colours (classic 16-bit sky gradient step)."""
    px = img.load()
    for y in range(y0, y1):
        for x in range(img.width):
            px[x, y] = c1 if (x + y) & 1 else c2


# ========================================================== 1. BRAMBLE RUN (platformer)
def fox_frames():
    frames = []
    for leg in (0, 1):
        im = Image.new('RGBA', (32, 32), (0, 0, 0, 0)); d = ImageDraw.Draw(im)
        OR, OR2, CR, DK, WH = (235, 120, 40), (190, 80, 30), (255, 236, 200), (50, 30, 30), (255, 255, 255)
        # tail
        d.polygon([(3, 16), (10, 12), (12, 20), (6, 24)], fill=OR2); d.polygon([(2, 15), (5, 14), (4, 19)], fill=CR)
        # body
        d.rounded_rectangle((9, 14, 24, 25), 4, fill=OR); d.rectangle((14, 19, 22, 25), fill=CR)
        # head
        d.ellipse((16, 5, 29, 17), fill=OR); d.polygon([(26, 11), (31, 13), (26, 15)], fill=OR)
        d.polygon([(17, 7), (18, 0), (22, 5)], fill=OR2); d.polygon([(23, 5), (26, 0), (27, 8)], fill=OR2)
        d.ellipse((20, 11, 28, 17), fill=CR); d.rectangle((24, 8, 25, 10), fill=DK); d.point((31, 13), fill=DK)
        # legs
        if leg == 0:
            d.rectangle((11, 25, 13, 30), fill=DK); d.rectangle((20, 25, 22, 30), fill=DK)
        else:
            d.rectangle((9, 25, 11, 29), fill=DK); d.rectangle((22, 25, 24, 29), fill=DK)
            d.rectangle((14, 25, 16, 30), fill=DK)
        d.point((24, 9), fill=WH)
        frames.append(im)
    return frames


def coin():
    im = Image.new('RGBA', (16, 16), (0, 0, 0, 0)); d = ImageDraw.Draw(im)
    d.ellipse((2, 1, 13, 14), fill=(170, 110, 20)); d.ellipse((3, 1, 12, 13), fill=(250, 200, 50))
    d.rectangle((7, 4, 8, 10), fill=(255, 240, 150)); return im


def beetle():
    im = Image.new('RGBA', (16, 16), (0, 0, 0, 0)); d = ImageDraw.Draw(im)
    d.ellipse((1, 4, 14, 14), fill=(110, 40, 140)); d.ellipse((3, 5, 9, 9), fill=(190, 120, 220))
    d.rectangle((2, 13, 4, 15), fill=(40, 20, 40)); d.rectangle((11, 13, 13, 15), fill=(40, 20, 40))
    d.rectangle((10, 6, 11, 7), fill=(255, 255, 255)); return im


def berry_bush_sprite():
    im = Image.new('RGBA', (32, 32), (0, 0, 0, 0)); d = ImageDraw.Draw(im)
    d.rectangle((14, 20, 17, 31), fill=(120, 80, 40))
    d.polygon([(16, 2), (29, 22), (3, 22)], fill=(250, 250, 250))
    d.rectangle((15, 4, 16, 6), fill=(230, 60, 60)); return im


def flag():
    im = Image.new('RGBA', (32, 32), (0, 0, 0, 0)); d = ImageDraw.Draw(im)
    d.rectangle((6, 2, 8, 31), fill=(230, 230, 240)); d.polygon([(9, 3), (28, 9), (9, 15)], fill=(230, 60, 80))
    d.ellipse((4, 0, 10, 5), fill=(250, 200, 50)); return im


def bramble_bg(dusk=False):
    W, H = 512, 224
    sky = [(120, 190, 250), (150, 210, 250), (190, 230, 250)] if not dusk else [(80, 60, 140), (200, 100, 120), (250, 170, 110)]
    img = Image.new('RGB', (W, H), sky[0]); d = ImageDraw.Draw(img)
    d.rectangle((0, 40, W, 90), fill=sky[1]); dither_band(img, 36, 44, sky[0], sky[1])
    d.rectangle((0, 90, W, H), fill=sky[2]); dither_band(img, 86, 94, sky[1], sky[2])
    CL, CLS = (255, 255, 255), (215, 230, 245)
    for cx, cy, s in ((40, 30, 1.0), (170, 50, 0.7), (300, 24, 1.2), (430, 56, 0.8)):
        for ox, oy, r in ((0, 6, 14), (14, 0, 16), (30, 6, 13), (16, 10, 14)):
            blob(d, (cx + ox * s - r * s, cy + oy * s - r * s * 0.7, cx + ox * s + r * s, cy + oy * s + r * s * 0.7), CLS)
        for ox, oy, r in ((0, 4, 12), (14, -2, 14), (30, 4, 11)):
            blob(d, (cx + ox * s - r * s, cy + oy * s - r * s * 0.7, cx + ox * s + r * s, cy + oy * s + r * s * 0.6), CL)
    FH1, FH2 = (110, 170, 120), (90, 150, 110)
    for x, r in ((-20, 90), (150, 110), (330, 95), (480, 100)):
        blob(d, (x - r, 120, x + r, 120 + 2 * r), FH1)
    for x, r in ((70, 60), (250, 70), (410, 65)):
        blob(d, (x - r, 140, x + r, 140 + 2 * r), FH2)
    G1, G2, D1, D2, ST = (100, 190, 70), (60, 140, 50), (150, 95, 55), (110, 65, 40), (90, 60, 40)
    GY = 184

    def ground(x0, x1, y):
        d.rectangle((x0, y, x1, H), fill=D1)
        for xx in range(x0, x1, 16):
            for yy in range(y + 12, H, 16):
                d.rectangle((xx + 3, yy + 2, xx + 7, yy + 5), fill=D2)
                d.rectangle((xx + 10, yy + 9, xx + 13, yy + 11), fill=D2)
        d.rectangle((x0, y, x1, y + 7), fill=G1)
        for xx in range(x0, x1, 8):
            d.polygon([(xx, y + 7), (xx + 4, y + 11), (xx + 8, y + 7)], fill=G2)
            d.rectangle((xx + 2, y - 2, xx + 3, y), fill=G1)
    ground(0, W, GY)
    # floating platforms
    for x0, x1, y in ((96, 160, 136), (300, 380, 120), (420, 480, 148)):
        d.rectangle((x0, y, x1, y + 15), fill=D1)
        d.rectangle((x0 + 4, y + 9, x0 + 8, y + 11), fill=D2); d.rectangle((x1 - 12, y + 10, x1 - 8, y + 12), fill=D2)
        d.rectangle((x0, y, x1, y + 5), fill=G1)
        for xx in range(x0, x1, 8): d.polygon([(xx, y + 5), (xx + 4, y + 8), (xx + 8, y + 5)], fill=G2)
    # trees and bushes
    TR = (110, 70, 40)
    for x in (24, 200, 372):
        d.rectangle((x + 10, GY - 40, x + 17, GY), fill=TR)
        blob(d, (x - 6, GY - 76, x + 34, GY - 36), G2); blob(d, (x, GY - 80, x + 28, GY - 48), G1)
    FL = (250, 140, 170) if not dusk else (255, 200, 120)
    for x in (70, 140, 300, 340, 460, 500):
        blob(d, (x, GY - 14, x + 24, GY + 2), G2); blob(d, (x + 3, GY - 16, x + 20, GY - 2), G1)
        d.rectangle((x + 6, GY - 10, x + 7, GY - 9), fill=FL); d.rectangle((x + 15, GY - 13, x + 16, GY - 12), fill=FL)
    return img


def hud_bramble(title='BRAMBLE RUN'):
    hud = Image.new('RGBA', (256, 224), (0, 0, 0, 0)); d = ImageDraw.Draw(hud)
    d.rounded_rectangle((6, 6, 249, 23), 4, fill=(30, 25, 60))
    text(hud, 12, 11, title, (255, 255, 255))
    for i in range(3):
        x = 122 + i * 11
        d.polygon([(x, 12), (x + 2, 10), (x + 4, 12), (x + 6, 10), (x + 8, 12), (x + 4, 17)], fill=(240, 70, 90))
    d.ellipse((160, 10, 167, 17), fill=(250, 200, 50)); text(hud, 170, 11, 'x 24', (255, 255, 255))
    text(hud, 204, 11, '04250', (250, 210, 90))
    return hud


def bramble(dusk=False, title='BRAMBLE RUN'):
    objs = [('fox', fox_frames(), 32), ('coin', [coin()], 16), ('bug', [beetle()], 16), ('flag', [flag()], 32)]

    def player(ref):
        t0, at = ref('fox', 0); t1, _ = ref('fox', 1); return (t0, t1, at)

    def sprites(ref):
        s = []
        for x, y in ((112, 112), (128, 112), (144, 112), (316, 96), (332, 96), (348, 96), (200, 160), (216, 150), (232, 144),
                     (248, 150), (264, 160), (436, 124), (452, 124)):
            t, a = ref('coin'); s.append((x, y, t, a, False))
        for x, y in ((180, 168), (400, 168), (330, 104)):
            t, a = ref('bug'); s.append((x, y, t, a, False))
        t, a = ref('flag'); s.append((488, 152, t, a, True))
        return s
    cfg = dict(follow=True, autoscroll=0, move_y=False, jump=True, x0=64, y0=152, minx=8, maxx=480,
               cammax=256, camy=0xFF, speed=2, ground=152, jumpv=7)
    return make_game(title, bramble_bg(dusk), hud_bramble(title), objs, player, sprites, cfg)


# ========================================================= 2. COMET COURIER (shooter)
def ship():
    im = Image.new('RGBA', (32, 32), (0, 0, 0, 0)); d = ImageDraw.Draw(im)
    d.polygon([(4, 10), (14, 14), (14, 18), (4, 22)], fill=(80, 90, 160))
    d.polygon([(6, 12), (28, 15), (28, 17), (6, 20)], fill=(220, 225, 240))
    d.polygon([(10, 4), (18, 14), (12, 14)], fill=(90, 110, 200)); d.polygon([(10, 28), (18, 18), (12, 18)], fill=(90, 110, 200))
    d.ellipse((16, 13, 23, 18), fill=(120, 220, 250)); d.rectangle((1, 14, 5, 18), fill=(255, 160, 40))
    d.rectangle((0, 15, 2, 17), fill=(255, 240, 120)); return im


def saucer(c):
    im = Image.new('RGBA', (16, 16), (0, 0, 0, 0)); d = ImageDraw.Draw(im)
    d.ellipse((1, 6, 14, 12), fill=c); d.ellipse((4, 3, 11, 9), fill=(180, 240, 220))
    d.rectangle((3, 9, 4, 10), fill=(255, 240, 120)); d.rectangle((7, 10, 8, 11), fill=(255, 240, 120))
    d.rectangle((11, 9, 12, 10), fill=(255, 240, 120)); return im


def bolt():
    im = Image.new('RGBA', (16, 16), (0, 0, 0, 0)); d = ImageDraw.Draw(im)
    d.rectangle((1, 7, 14, 8), fill=(255, 120, 200)); d.rectangle((5, 7, 14, 8), fill=(255, 230, 250)); return im


def rock():
    im = Image.new('RGBA', (32, 32), (0, 0, 0, 0)); d = ImageDraw.Draw(im)
    d.polygon([(6, 8), (16, 2), (27, 7), (30, 19), (22, 29), (9, 28), (2, 18)], fill=(120, 100, 90))
    d.polygon([(8, 9), (16, 4), (24, 8), (20, 14), (10, 15)], fill=(160, 140, 125))
    d.ellipse((17, 17, 23, 23), fill=(85, 70, 65)); d.ellipse((8, 19, 12, 23), fill=(85, 70, 65)); return im


def comet_bg():
    W, H = 512, 224
    img = Image.new('RGB', (W, H), (10, 10, 35)); d = ImageDraw.Draw(img)
    rnd = random.Random(7)
    NB = (40, 20, 70)
    for x0 in (40, 300):
        for i in range(260):
            x = x0 + rnd.gauss(80, 50); y = 110 + rnd.gauss(0, 30)
            d.rectangle((x, y, x + 2, y + 1), fill=NB)
    for _ in range(140):
        x, y = rnd.randrange(W), rnd.randrange(H); d.point((x, y), fill=rnd.choice([(200, 200, 255), (150, 150, 200), (255, 240, 200)]))
    for _ in range(22):
        x, y = rnd.randrange(W), rnd.randrange(H)
        d.line((x - 2, y, x + 2, y), fill=(255, 255, 255)); d.line((x, y - 2, x, y + 2), fill=(255, 255, 255))
    # ringed planet
    P1, P2, P3, RG = (230, 140, 90), (200, 100, 70), (250, 190, 140), (200, 180, 230)
    d.arc((292, 66, 448, 100), 180, 360, fill=RG, width=3)  # back half of the ring
    d.ellipse((320, 30, 420, 130), fill=P2); d.ellipse((322, 32, 410, 118), fill=P1)
    for y in (60, 78, 96): d.rectangle((326, y, 416, y + 5), fill=P2)
    d.ellipse((336, 40, 360, 60), fill=P3)
    d.arc((292, 66, 448, 100), 0, 180, fill=RG, width=3)
    # small moon
    d.ellipse((120, 40, 144, 64), fill=(170, 170, 190)); d.ellipse((126, 46, 132, 52), fill=(130, 130, 150))
    return img


def hud_comet():
    hud = Image.new('RGBA', (256, 224), (0, 0, 0, 0)); d = ImageDraw.Draw(hud)
    text(hud, 10, 10, 'SCORE 012450', (255, 255, 255), shadow=(30, 30, 80))
    text(hud, 178, 10, 'SHIPS', (255, 210, 120), shadow=(30, 30, 80))
    for i in range(3): d.polygon([(214 + i * 10, 10), (222 + i * 10, 13), (214 + i * 10, 16)], fill=(120, 220, 250))
    d.rectangle((10, 212, 90, 216), fill=(40, 40, 90)); d.rectangle((10, 212, 66, 216), fill=(120, 220, 250))
    text(hud, 96, 210, 'SHIELD', (190, 200, 240))
    return hud


def comet():
    objs = [('ship', [ship()], 32), ('ufo', [saucer((200, 70, 90)), saucer((90, 180, 110)), bolt()], 16), ('rock', [rock()], 32)]

    def player(ref):
        t, a = ref('ship'); return (t, t, a)

    def sprites(ref):
        s = []
        for x, y, f in ((200, 60, 0), (230, 90, 1), (214, 120, 0), (380, 70, 1), (420, 150, 0), (460, 100, 1)):
            t, a = ref('ufo', f); s.append((x, y, t, a, False))
        for x, y in ((120, 100), (150, 100), (180, 100)):
            t, a = ref('ufo', 2); s.append((x, y, t, a, False))
        t, a = ref('rock'); s.append((300, 160, t, a, True)); s.append((470, 40, t, a, True))
        return s
    cfg = dict(follow=False, autoscroll=1, move_y=True, jump=False, x0=56, y0=96, minx=8, maxx=200, miny=24,
               maxy=176, cammax=0, camy=0xFF, speed=2)
    return make_game('COMET COURIER', comet_bg(), hud_comet(), objs, player, sprites, cfg)


# ======================================================= 3. LANTERN HOLLOW (adventure)
def kid(color):
    im = Image.new('RGBA', (32, 32), (0, 0, 0, 0)); d = ImageDraw.Draw(im)
    SK, HR, DK = (250, 205, 160), (110, 60, 40), (40, 30, 40)
    d.ellipse((10, 3, 22, 15), fill=SK); d.chord((9, 1, 23, 13), 180, 360, fill=HR)
    d.rectangle((13, 9, 14, 10), fill=DK); d.rectangle((18, 9, 19, 10), fill=DK)
    d.rounded_rectangle((10, 15, 22, 26), 3, fill=color); d.rectangle((9, 16, 10, 23), fill=SK); d.rectangle((22, 16, 23, 23), fill=SK)
    d.rectangle((12, 26, 14, 30), fill=DK); d.rectangle((18, 26, 20, 30), fill=DK)
    return im


def chicken():
    im = Image.new('RGBA', (16, 16), (0, 0, 0, 0)); d = ImageDraw.Draw(im)
    d.ellipse((2, 5, 12, 13), fill=(250, 250, 245)); d.ellipse((8, 2, 14, 8), fill=(250, 250, 245))
    d.polygon([(14, 4), (16, 5), (14, 6)], fill=(250, 170, 40)); d.rectangle((10, 1, 11, 2), fill=(230, 50, 50))
    d.point((12, 4), fill=(30, 30, 30)); d.rectangle((6, 13, 6, 15), fill=(250, 170, 40)); d.rectangle((9, 13, 9, 15), fill=(250, 170, 40))
    return im


def hollow_bg():
    W, H = 256, 224
    GR, GR2, PATH, PATH2 = (110, 180, 80), (90, 160, 70), (220, 190, 130), (195, 165, 110)
    img = Image.new('RGB', (W, H), GR); d = ImageDraw.Draw(img)
    rnd = random.Random(3)
    for _ in range(160):
        x, y = rnd.randrange(W), rnd.randrange(H); d.line((x, y, x + 1, y - 2), fill=GR2)
    d.rectangle((112, 0, 143, H), fill=PATH); d.rectangle((0, 120, W, 151), fill=PATH)
    for _ in range(70):
        x, y = rnd.randrange(112, 143), rnd.randrange(H); d.rectangle((x, y, x + 1, y), fill=PATH2)
        x, y = rnd.randrange(W), rnd.randrange(120, 151); d.rectangle((x, y, x + 1, y), fill=PATH2)
    WALL, WALL2, ROOF, ROOF2, DOOR, WIN = (235, 220, 190), (200, 180, 150), (190, 80, 70), (150, 55, 55), (120, 75, 45), (250, 220, 110)

    def house(x, y, roof=ROOF, roof2=ROOF2):
        d.rectangle((x, y + 26, x + 63, y + 63), fill=WALL)
        for yy in range(y + 30, y + 63, 8): d.line((x, yy, x + 63, yy), fill=WALL2)
        d.polygon([(x - 6, y + 28), (x + 32, y), (x + 69, y + 28)], fill=roof)
        for i in range(0, 28, 6): d.line((x - 6 + i * 1.35, y + 28 - i, x + 69 - i * 1.35, y + 28 - i), fill=roof2)
        d.rectangle((x + 26, y + 42, x + 37, y + 63), fill=DOOR); d.point((x + 35, y + 53), fill=WIN)
        for wx in (x + 8, x + 46):
            d.rectangle((wx, y + 38, wx + 10, y + 48), fill=DOOR); d.rectangle((wx + 1, y + 39, wx + 9, y + 47), fill=WIN)
            d.line((wx + 5, y + 39, wx + 5, y + 47), fill=DOOR)
    house(22, 30); house(170, 26, (80, 110, 190), (60, 85, 150))
    # pond
    W1, W2 = (80, 150, 220), (140, 200, 240)
    d.ellipse((168, 160, 236, 210), fill=(70, 120, 60)); d.ellipse((171, 163, 233, 207), fill=W1)
    d.line((185, 180, 200, 180), fill=W2); d.line((205, 192, 220, 192), fill=W2)
    # trees
    TR, LF, LF2 = (110, 70, 40), (60, 130, 60), (80, 160, 70)
    for x, y in ((6, 150), (40, 178), (232, 120)):
        d.rectangle((x + 9, y + 18, x + 14, y + 28), fill=TR); d.ellipse((x, y, x + 24, y + 22), fill=LF); d.ellipse((x + 3, y + 1, x + 19, y + 14), fill=LF2)
    # fence
    for x in range(10, 100, 10):
        d.rectangle((x, 104, x + 2, 116), fill=(170, 120, 70))
    d.rectangle((10, 107, 100, 108), fill=(170, 120, 70)); d.rectangle((10, 112, 100, 113), fill=(170, 120, 70))
    # flowers
    for _ in range(26):
        x, y = rnd.randrange(150, 250), rnd.randrange(96, 118)
        d.point((x, y), fill=(250, 120, 160)); d.point((x + 1, y), fill=(250, 240, 120))
    # lanterns on posts
    for x, y in ((100, 112), (150, 112), (100, 156), (150, 156)):
        d.rectangle((x, y - 14, x + 1, y), fill=(80, 60, 50)); d.rectangle((x - 2, y - 20, x + 3, y - 14), fill=WIN)
    return img


def hud_hollow():
    hud = Image.new('RGBA', (256, 224), (0, 0, 0, 0)); d = ImageDraw.Draw(hud)
    d.rounded_rectangle((8, 168, 247, 215), 5, fill=(30, 25, 60)); d.rounded_rectangle((10, 170, 245, 213), 4, outline=(220, 210, 255))
    text(hud, 18, 176, 'ELDER MAPLE:', (250, 210, 90))
    text(hud, 18, 188, 'THE LANTERNS LIGHT THE', (255, 255, 255))
    text(hud, 18, 198, 'WAY HOME. GOOD LUCK!', (255, 255, 255))
    d.polygon([(232, 204), (240, 204), (236, 209)], fill=(250, 210, 90))
    text(hud, 10, 8, 'LANTERN HOLLOW', (255, 255, 255), shadow=(30, 25, 60))
    return hud


def hollow():
    objs = [('hero', [kid((60, 110, 200))], 32), ('npc', [kid((200, 90, 120)), kid((90, 150, 90))], 32),
            ('hen', [chicken()], 16)]

    def player(ref):
        t, a = ref('hero'); return (t, t, a)

    def sprites(ref):
        s = []
        t, a = ref('npc', 0); s.append((136, 118, t, a, True))
        t, a = ref('npc', 1); s.append((60, 128, t, a, True))
        for x, y in ((40, 90), (70, 92), (210, 150)):
            t, a = ref('hen'); s.append((x, y, t, a, False))
        return s
    cfg = dict(follow=False, autoscroll=0, move_y=True, jump=False, x0=112, y0=118, minx=4, maxx=220, miny=20,
               maxy=134, cammax=0, camy=0xFF, speed=1)
    return make_game('LANTERN HOLLOW', hollow_bg(), hud_hollow(), objs, player, sprites, cfg)


# ========================================================== 4. GEM GARDEN (puzzle)
GEMS = [((230, 60, 70), (255, 160, 160), (150, 30, 40)), ((60, 120, 230), (150, 200, 255), (30, 60, 150)),
        ((60, 190, 90), (170, 240, 170), (30, 110, 50)), ((240, 200, 50), (255, 245, 170), (170, 120, 20)),
        ((170, 80, 220), (220, 170, 255), (100, 40, 140))]


def gem(i):
    base, hi, lo = GEMS[i]
    im = Image.new('RGBA', (16, 16), (0, 0, 0, 0)); d = ImageDraw.Draw(im)
    shapes = [[(8, 1), (15, 8), (8, 15), (1, 8)], [(4, 1), (12, 1), (15, 6), (8, 15), (1, 6)],
              [(2, 2), (14, 2), (14, 14), (2, 14)], [(8, 1), (14, 5), (14, 11), (8, 15), (2, 11), (2, 5)],
              [(8, 1), (15, 14), (1, 14)]][i]
    d.polygon(shapes, fill=lo); inner = [(x + (8 - x) * 0.25, y + (8 - y) * 0.25) for x, y in shapes]
    d.polygon(inner, fill=base); d.rectangle((5, 4, 6, 5), fill=hi); return im


def cursor():
    im = Image.new('RGBA', (32, 32), (0, 0, 0, 0)); d = ImageDraw.Draw(im)
    for c, w in (((40, 30, 60), 4), ((255, 255, 255), 2)):
        for (x0, y0, dx, dy) in ((0, 0, 1, 1), (31, 0, -1, 1), (0, 31, 1, -1), (31, 31, -1, -1)):
            d.line((x0, y0, x0 + dx * 9, y0), fill=c, width=w); d.line((x0, y0, x0, y0 + dy * 9), fill=c, width=w)
    return im


def garden_bg():
    img = Image.new('RGB', (256, 224), (40, 90, 70)); d = ImageDraw.Draw(img)
    for y in range(0, 224, 16):
        for x in range(0, 256, 16):
            if (x // 16 + y // 16) % 2: d.rectangle((x, y, x + 15, y + 15), fill=(45, 100, 78))
    for x, y in ((180, 160), (230, 200), (200, 20), (12, 200)):
        d.ellipse((x, y, x + 10, y + 10), fill=(250, 140, 170)); d.ellipse((x + 3, y + 3, x + 7, y + 7), fill=(250, 230, 120))
    d.rounded_rectangle((12, 28, 149, 165), 6, fill=(120, 80, 50))
    d.rounded_rectangle((16, 32, 145, 161), 4, fill=(60, 45, 40))
    for r in range(8):
        for c in range(8):
            x, y = 17 + c * 16, 33 + r * 16
            d.rectangle((x, y, x + 15, y + 15), fill=(80, 60, 52) if (r + c) % 2 else (70, 52, 46))
    d.rounded_rectangle((160, 28, 244, 165), 6, fill=(30, 25, 60))
    return img


def hud_garden():
    hud = Image.new('RGBA', (256, 224), (0, 0, 0, 0))
    text(hud, 12, 10, 'GEM GARDEN', (255, 255, 255), shadow=(20, 40, 30), scale=2)
    text(hud, 168, 38, 'SCORE', (250, 210, 90)); text(hud, 168, 50, '18 340', (255, 255, 255))
    text(hud, 168, 70, 'LEVEL', (250, 210, 90)); text(hud, 168, 82, '7', (255, 255, 255))
    text(hud, 168, 102, 'MOVES', (250, 210, 90)); text(hud, 168, 114, '23', (255, 255, 255))
    text(hud, 168, 134, 'COMBO', (250, 210, 90)); text(hud, 168, 146, 'x3!', (255, 120, 160))
    text(hud, 16, 176, 'MATCH 3 TO BLOOM!', (255, 255, 255), shadow=(20, 40, 30))
    return hud


def garden():
    objs = [('cursor', [cursor()], 32), ('gems', [gem(i) for i in range(5)], 16)]
    rnd = random.Random(11)
    board = [[rnd.randrange(5) for _ in range(8)] for _ in range(8)]

    def player(ref):
        t, a = ref('cursor', prio=3); return (t, t, a)

    def sprites(ref):
        s = []
        for r in range(8):
            for c in range(8):
                t, a = ref('gems', board[r][c]); s.append((17 + c * 16, 33 + r * 16 - 1, t, a, False))
        return s
    cfg = dict(follow=False, autoscroll=0, move_y=True, jump=False, x0=56, y0=64, minx=16, maxx=128, miny=32,
               maxy=144, cammax=0, camy=0xFF, speed=1)
    return make_game('GEM GARDEN', garden_bg(), hud_garden(), objs, player, sprites, cfg)


# ------------------------------------------------------------------------- IPS ----
def ips(orig, new):
    out = bytearray(b'PATCH'); i = 0
    while i < len(orig):
        if orig[i] != new[i]:
            j = i
            while j < len(orig) and orig[j] != new[j] and j - i < 0xFFFF: j += 1
            assert i != 0x454F46
            out += i.to_bytes(3, 'big') + (j - i).to_bytes(2, 'big') + new[i:j]; i = j
        else:
            i += 1
    return bytes(out + b'EOF')


def main(outdir):
    os.makedirs(outdir, exist_ok=True)
    games = {'Bramble Run': bramble, 'Comet Courier': comet, 'Lantern Hollow': hollow, 'Gem Garden': garden}
    roms = {}
    for name, fn in games.items():
        rom, layout, nt = fn()
        roms[name] = rom
        open(os.path.join(outdir, name + '.sfc'), 'wb').write(rom)
        print(f'{name}: {nt} BG tiles')
    plus, _, _ = bramble(dusk=True, title='BRAMBLE RUN PLUS')
    open(os.path.join(outdir, 'Bramble Run Plus.ips'), 'wb').write(ips(roms['Bramble Run'], plus))
    print('patch bytes', os.path.getsize(os.path.join(outdir, 'Bramble Run Plus.ips')))


if __name__ == '__main__':
    main(sys.argv[1] if len(sys.argv) > 1 else 'out')

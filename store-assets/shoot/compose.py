# 16-Bit Den store screenshots (adapted from Cartridge Den's compose.py / compose_landscape.py).
# Portrait 1080x1920 (two-line caption) and landscape 1920x1080 (one-line two-tone caption).
# Usage: python compose.py <raw folder> <out folder>
import os, sys
from PIL import Image, ImageDraw, ImageFont, ImageFilter

RAW = sys.argv[1].rstrip('/') + '/'
OUT = sys.argv[2].rstrip('/') + '/'
os.makedirs(OUT, exist_ok=True)
FD = '/usr/share/fonts/opentype/inter/'
def font(w, s): return ImageFont.truetype(FD + f'Inter-{w}.otf', s)

# 16-Bit Den brand: DeepPlum #1A1030, Plum #2B1B4A, Lavender #B9A7F5, Cream #FFF4E0, Resume gold
TOP = (26, 16, 48)
BOT = (52, 33, 88)
GLOW = (92, 62, 150)
LAV = (185, 167, 245)
CREAM = (255, 244, 224)
GOLD = (232, 178, 74)
WHITE = (250, 246, 255)
DIM = (190, 178, 220)
BEZEL = (14, 9, 26)
EDGE = (78, 60, 120)

def background(W, H, glow_box):
    bg = Image.new('RGB', (1, H))
    for y in range(H):
        t = y / (H - 1)
        bg.putpixel((0, y), tuple(int(TOP[i] + (BOT[i] - TOP[i]) * t) for i in range(3)))
    bg = bg.resize((W, H))
    glow = Image.new('L', (W // 4, H // 4), 0)
    x0, y0, x1, y1 = glow_box
    ImageDraw.Draw(glow).ellipse((W / 4 * x0, H / 4 * y0, W / 4 * x1, H / 4 * y1), fill=80)
    glow = glow.filter(ImageFilter.GaussianBlur(40)).resize((W, H))
    return Image.composite(Image.new('RGB', (W, H), GLOW), bg, glow)

def rmask(size, r, ss=3):
    w, h = size
    m = Image.new('L', (w * ss, h * ss), 0)
    ImageDraw.Draw(m).rounded_rectangle((0, 0, w * ss - 1, h * ss - 1), r * ss, fill=255)
    return m.resize(size, Image.LANCZOS)

def cmask(size, ss=3):
    m = Image.new('L', (size * ss, size * ss), 0)
    ImageDraw.Draw(m).ellipse((0, 0, size * ss - 1, size * ss - 1), fill=255)
    return m.resize((size, size), Image.LANCZOS)

def fit(text, maxw, start, weight='ExtraBold'):
    s = start
    while s > 40 and font(weight, s).getlength(text) > maxw: s -= 2
    return s

def caption2(img, l1, l2, y=78, maxw=990):
    W = img.width; d = ImageDraw.Draw(img)
    s = min(fit(l1, maxw, 96), fit(l2, maxw, 96)); f = font('ExtraBold', s)
    for i, (t, c) in enumerate(((l1, WHITE), (l2, LAV))):
        d.text(((W - f.getlength(t)) / 2, y + i * s * 1.18), t, font=f, fill=c)
    return y + 2 * s * 1.18

def caption1(img, a, b, y=58):
    W = img.width; d = ImageDraw.Draw(img)
    s = 84
    while True:
        f = font('ExtraBold', s); w = f.getlength(a + ' ') + f.getlength(b)
        if w <= 1760 or s < 50: break
        s -= 2
    x = (W - w) / 2
    d.text((x, y), a + ' ', font=f, fill=WHITE)
    d.text((x + f.getlength(a + ' '), y), b, font=f, fill=LAV)
    return y + s * 1.2

def crop(name, box):
    im = Image.open(RAW + name).convert('RGB')
    l, t, r, b = box
    return im.crop((l, t, im.width - r, im.height - b))

def shadow(img, x0, y0, fw, fh, radius):
    W, H = img.size
    m = Image.new('L', (W // 4, H // 4), 0)
    ImageDraw.Draw(m).rounded_rectangle(((x0 + 6) / 4, (y0 + 30) / 4, (x0 + fw - 6) / 4, (y0 + fh + 24) / 4), radius / 4, fill=150)
    m = m.filter(ImageFilter.GaussianBlur(9)).resize((W, H))
    img.paste(Image.new('RGB', (W, H), (8, 4, 16)), (0, 0), m)

def phone(img, shot, cx, top, maxh, maxw=None, bezel=18, radius=58):
    sw, sh = shot.size
    h = int(maxh - 2 * bezel); w = round(sw * h / sh)
    if maxw and w + 2 * bezel > maxw:
        w = maxw - 2 * bezel; h = round(sh * w / sw)
    fw, fh = w + 2 * bezel, h + 2 * bezel
    x0 = int(cx - fw / 2); y0 = int(top)
    shadow(img, x0, y0, fw, fh, radius)
    img.paste(Image.new('RGB', (fw, fh), BEZEL), (x0, y0), rmask((fw, fh), radius))
    img.paste(Image.new('RGB', (fw - 4, fh - 4), EDGE), (x0 + 2, y0 + 2), rmask((fw - 4, fh - 4), radius - 2))
    img.paste(Image.new('RGB', (fw - 8, fh - 8), BEZEL), (x0 + 4, y0 + 4), rmask((fw - 8, fh - 8), radius - 4))
    img.paste(shot.resize((w, h), Image.LANCZOS), (x0 + bezel, y0 + bezel), rmask((w, h), radius - bezel + 4))
    return x0 + bezel, y0 + bezel, w / sw, fh

def ring(img, cx, cy, r, color=LAV, width=7):
    ss = 3; r = int(r); pad = r + width + 4
    m = Image.new('L', (pad * 2 * ss, pad * 2 * ss), 0)
    ImageDraw.Draw(m).ellipse(((pad - r) * ss, (pad - r) * ss, (pad + r) * ss, (pad + r) * ss), outline=255, width=width * ss)
    m = m.resize((pad * 2, pad * 2), Image.LANCZOS)
    img.paste(Image.new('RGB', m.size, color), (int(cx - pad), int(cy - pad)), m)

def pill(img, x, y, text, f, fill, fg, padx=28, h=72):
    w = int(f.getlength(text) + 2 * padx)
    img.paste(Image.new('RGB', (w, h), fill), (int(x), int(y)), rmask((w, h), h // 2))
    ImageDraw.Draw(img).text((x + padx, y + h / 2), text, font=f, fill=fg, anchor='lm')
    return w

# ------------------------------------------------------------------ portrait
PW, PH = 1080, 1920

def portrait(name, l1, l2, raw, box, marks=()):
    img = background(PW, PH, (0.1, 0.3, 0.9, 0.95))
    cy = caption2(img, l1, l2)
    shot = crop(raw, box)
    ox, oy, sc, _ = phone(img, shot, PW / 2, cy + 40, PH - cy - 40 - 60)
    for (x, y, r) in marks:
        ring(img, ox + (x - box[0]) * sc, oy + (y - box[1]) * sc, r * sc)
    img.save(OUT + name, 'PNG')

def icon(raw, b, size=80, circle=False, h=None):
    im = Image.open(RAW + raw).convert('RGB').crop(b)
    if h:
        im = im.resize((size, h), Image.LANCZOS); return im, rmask((size, h), 12)
    im = im.resize((size, size), Image.LANCZOS)
    return im, (cmask(size) if circle else rmask((size, size), size // 4))

def hero():
    img = background(PW, PH, (0.1, 0.3, 0.9, 0.95))
    cy = caption2(img, 'Your 16-bit classics', 'all in one den', y=124)
    shot = crop('s017_home.png', (0, 66, 0, 450))
    ptop = cy + 70; ph = 1130
    phone(img, shot, 40 + 300, ptop, ph, maxw=600)
    feats = [
        (('s028_rw.png', (80, 290, 208, 418)), 'c', 'Rewind', 'Undo any mistake'),
        (('s018_states.png', (54, 922, 526, 1336)), 'r', 'Save states', 'Unlimited, with pictures'),
        (('s042_after.png', (90, 1667, 206, 1783)), 's', 'ROM hacks', '.ips .bps .ups'),
        (('s025_cheats.png', (888, 1500, 1028, 1580)), 'w', 'Cheat codes', 'Type or import .cht'),
        (('s042_after.png', (593, 1667, 709, 1783)), 's', 'Save sync', 'Keep saves in a folder'),
        (('s028_rw.png', (2192, 290, 2320, 418)), 'c', 'Fast-forward', 'Skip the slow parts'),
        (('s033_crt.png', (900, 420, 1100, 620)), 's', 'Picture styles', 'CRT, LCD, pixel-perfect'),
        (('s037_gem.png', (66, 494, 458, 886)), 'c', 'Your controls', 'Themes & layouts'),
    ]
    x_icon, x_text = 668, 768
    rowh = ph / len(feats); d = ImageDraw.Draw(img)
    ft, fs = font('Bold', 36), font('Medium', 27)
    for i, ((raw, b), kind, t, s) in enumerate(feats):
        yc = ptop + rowh * (i + 0.5)
        if kind == 'r':
            ic, m = icon(raw, b, 80, h=70); img.paste(ic, (x_icon, int(yc - 35)), m)
        elif kind == 'w':
            ic, m = icon(raw, b, 80, h=46); img.paste(ic, (x_icon, int(yc - 23)), m)
        else:
            ic, m = icon(raw, b, 80, circle=(kind == 'c')); img.paste(ic, (x_icon, int(yc - 40)), m)
        d.text((x_text, yc - 4), t, font=ft, fill=WHITE, anchor='ls')
        d.text((x_text, yc + 6), s, font=fs, fill=DIM, anchor='lt')
    fc = font('Bold', 31)
    chips = [('No ads', LAV, TOP), ('One-time purchase', CREAM, TOP), ('Your games, your files', (72, 50, 120), WHITE)]
    widths = [fc.getlength(c[0]) + 56 for c in chips]; gap = 18
    x = (PW - sum(widths) - gap * 2) / 2; y = ptop + ph + 70
    for (t, bgc, fg), w in zip(chips, widths):
        pill(img, x, y, t, fc, bgc, fg); x += w + gap
    d.text((PW / 2, y + 72 + 90), 'Plays your .sfc, .smc, .fig & .swc files  ·  .zip .7z',
           font=font('SemiBold', 34), fill=DIM, anchor='mm')
    img.save(OUT + '01_hero.png', 'PNG')

def rom_hacks():
    img = background(PW, PH, (0.1, 0.3, 0.9, 0.95))
    cy = caption2(img, 'ROM hacks & translations', 'your original file stays untouched')
    box = (0, 0, 0, 40)
    shot = crop('s044_patched.png', box)
    ox, oy, sc, fh = phone(img, shot, PW / 2, cy + 40, PH - cy - 40 - 60)
    # the app's own "Patch" panel from the game's details sheet, floated over the empty middle
    card = Image.open(RAW + 's043_details.png').convert('RGB').crop((30, 1880, 1050, 2230))
    cw = int(PW - 2 * 70); chh = round(card.height * cw / card.width)
    cx0 = 70; cy0 = int(oy + 960 * sc)
    shadow(img, cx0, cy0 - 20, cw, chh, 36)
    img.paste(Image.new('RGB', (cw + 6, chh + 6), LAV), (cx0 - 3, cy0 - 3), rmask((cw + 6, chh + 6), 38))
    img.paste(card.resize((cw, chh), Image.LANCZOS), (cx0, cy0), rmask((cw, chh), 34))
    img.save(OUT + '06_rom_hacks.png', 'PNG')

# ------------------------------------------------------------------ landscape
LW, LH = 1920, 1080

def landscape(name, a, b, raw, box=(40, 0, 40, 0), marks=(), loupe=None):
    img = background(LW, LH, (0.15, 0.35, 0.85, 1.05))
    cy = caption1(img, a, b)
    s = crop(raw, box)
    bez, rad = 16, 32
    top = int(cy + 34); maxh = LH - top - 46
    h = maxh - 2 * bez; w = round(s.width * h / s.height)
    if w + 2 * bez > LW - 80:
        w = LW - 80 - 2 * bez; h = round(s.height * w / s.width)
    fw, fh = w + 2 * bez, h + 2 * bez
    x0 = (LW - fw) // 2; y0 = top
    shadow(img, x0, y0, fw, fh, rad)
    img.paste(Image.new('RGB', (fw, fh), BEZEL), (x0, y0), rmask((fw, fh), rad))
    img.paste(Image.new('RGB', (fw - 4, fh - 4), EDGE), (x0 + 2, y0 + 2), rmask((fw - 4, fh - 4), rad - 2))
    img.paste(Image.new('RGB', (fw - 8, fh - 8), BEZEL), (x0 + 4, y0 + 4), rmask((fw - 8, fh - 8), rad - 4))
    sc = w / s.width; ox, oy = x0 + bez, y0 + bez
    img.paste(s.resize((w, h), Image.LANCZOS), (ox, oy), rmask((w, h), rad - bez + 4))
    for (x, y, r) in marks:
        ring(img, ox + (x - box[0]) * sc, oy + (y - box[1]) * sc, r * sc)
    if loupe:   # magnifier: (src box in raw px), (centre in raw px), radius on canvas
        (bx0, by0, bx1, by1), (lx, ly), R = loupe
        src = Image.open(RAW + raw).convert('RGB').crop((bx0, by0, bx1, by1)).resize((2 * R, 2 * R), Image.NEAREST)
        cx, cy2 = ox + (lx - box[0]) * sc, oy + (ly - box[1]) * sc
        shadow(img, int(cx - R), int(cy2 - R), 2 * R, 2 * R, R)
        img.paste(src, (int(cx - R), int(cy2 - R)), cmask(2 * R))
        ring(img, cx, cy2, R + 4, width=9)
        # a thin leader ring around the source area
        ring(img, ox + ((bx0 + bx1) / 2 - box[0]) * sc, oy + ((by0 + by1) / 2 - box[1]) * sc,
             (bx1 - bx0) / 2 * sc * 1.15, width=4)
    img.save(OUT + name, 'PNG')

hero()
landscape('02_rewind_landscape.png', 'Made a mistake?', 'Just rewind.', 's028_rw.png', marks=[(144, 354, 84)])
portrait('03_play_your_way.png', 'Play your way', 'portrait or landscape', 's039_lantern.png', (0, 0, 0, 40))
portrait('04_save_states.png', 'Save anywhere', 'unlimited save slots', 's018_states.png', (0, 100, 0, 40))
landscape('05_picture_styles_landscape.png', 'Look your way:', 'CRT, LCD or pixel-perfect', 's033_crt.png',
          loupe=((900, 470, 1040, 610), (1560, 600), 175))
rom_hacks()
portrait('07_cheats.png', 'Cheat codes built in', 'type or import .cht', 's025_cheats.png', (0, 100, 0, 40))
landscape('08_controls_landscape.png', 'Controls your way:', 'themes, sizes, layouts', 's037_gem.png')

files = sorted(f for f in os.listdir(OUT) if f[:2].isdigit())
print(files)

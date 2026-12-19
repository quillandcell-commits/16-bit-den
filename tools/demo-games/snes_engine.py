"""
Tiny SNES "scene engine" for 16-Bit Den's demo games (store screenshots and testing).

License: CC0 / public domain. Written from scratch for 16-Bit Den by Quill and Cell LLC;
contains no Nintendo code or data.

A game here is one scrolling picture (BG1, mode 1, 4bpp), a fixed overlay (BG2: HUD or a
text box), one 32x32 player sprite that the D-pad moves (optional jump on B, optional
camera follow or auto-scroll) and up to 100 static 16x16 / 32x32 sprites placed in the
world. Graphics are drawn with Pillow in make_demo_games.py and converted here.
"""
from PIL import Image

ROM_SIZE = 0x40000  # 256 KB LoROM: bank 0 code, banks 1..7 data


# ---------------------------------------------------------------- 65816 assembler ----
class Asm:
    def __init__(self, origin=0x8000):
        self.org, self.code, self.labels, self.fix = origin, bytearray(), {}, []

    @property
    def pc(self): return self.org + len(self.code)
    def label(self, n): self.labels[n] = self.pc
    def b(self, *bs): self.code += bytes(bs)
    def w(self, v): self.code += bytes((v & 0xFF, (v >> 8) & 0xFF))

    def ref16(self, op, label, add=0):           # opcode + 16-bit address of a label
        self.b(op); self.fix.append((len(self.code), label, 'abs', add)); self.w(0)

    def br(self, op, label):                      # 8-bit relative branch
        self.b(op); self.fix.append((len(self.code), label, 'rel', 0)); self.b(0)

    def resolve(self):
        for off, lab, kind, add in self.fix:
            t = self.labels[lab] + add
            if kind == 'abs':
                self.code[off], self.code[off + 1] = t & 0xFF, (t >> 8) & 0xFF
            else:
                d = t - (self.org + off + 1)
                assert -128 <= d <= 127, f'branch to {lab} out of range ({d})'
                self.code[off] = d & 0xFF
        return bytes(self.code)

    # A=8 helpers ("8") and A=16 helpers ("16"); X/Y always 16-bit.
    def sep(self, v): self.b(0xE2, v)
    def rep(self, v): self.b(0xC2, v)
    def lda8(self, v): self.b(0xA9, v & 0xFF)
    def lda16(self, v): self.b(0xA9); self.w(v)
    def and16(self, v): self.b(0x29); self.w(v)
    def and8(self, v): self.b(0x29, v & 0xFF)
    def ora16(self, v): self.b(0x09); self.w(v)
    def cmp16(self, v): self.b(0xC9); self.w(v)
    def adc16(self, v): self.b(0x69); self.w(v)
    def sbc16(self, v): self.b(0xE9); self.w(v)
    def ldx(self, v): self.b(0xA2); self.w(v)
    def ldy(self, v): self.b(0xA0); self.w(v)
    def sta(self, a): self.b(0x8D); self.w(a)       # abs
    def stz(self, a): self.b(0x9C); self.w(a)
    def lda(self, a): self.b(0xAD); self.w(a)
    def ldad(self, d): self.b(0xA5, d)              # direct page
    def stad(self, d): self.b(0x85, d)
    def stzd(self, d): self.b(0x64, d)
    def adcd(self, d): self.b(0x65, d)
    def sbcd(self, d): self.b(0xE5, d)
    def cmpd(self, d): self.b(0xC5, d)
    def incd(self, d): self.b(0xE6, d)
    def sta_y(self, a): self.b(0x99); self.w(a)     # abs,Y
    def sta_x(self, a): self.b(0x9D); self.w(a)     # abs,X
    def lda_xl(self, label, add=0): self.ref16(0xBD, label, add)  # label,X
    def clc(self): self.b(0x18)
    def sec(self): self.b(0x38)
    def inx(self): self.b(0xE8)
    def iny(self): self.b(0xC8)
    def tax(self): self.b(0xAA)
    def txa(self): self.b(0x8A)
    def beq(self, l): self.br(0xF0, l)
    def bne(self, l): self.br(0xD0, l)
    def bcc(self, l): self.br(0x90, l)
    def bcs(self, l): self.br(0xB0, l)
    def bpl(self, l): self.br(0x10, l)
    def bmi(self, l): self.br(0x30, l)
    def bra(self, l): self.br(0x80, l)
    def jmp(self, l): self.ref16(0x4C, l)


# ------------------------------------------------------------ graphics conversion ----
def bgr15(rgb):
    r, g, b = rgb[:3]
    return (b >> 3) << 10 | (g >> 3) << 5 | (r >> 3)


def tile4(pixels8x8):
    """64 palette indices (0..15) -> 32 bytes of SNES 4bpp planar tile."""
    out = bytearray(32)
    for y in range(8):
        for x in range(8):
            v = pixels8x8[y * 8 + x]
            bit = 7 - x
            for p in range(4):
                if v >> p & 1:
                    out[(16 if p >= 2 else 0) + y * 2 + (p & 1)] |= 1 << bit
    return bytes(out)


def quantize(img, colors, keep_transparent=False):
    """RGBA/RGB image -> (index image list, palette RGB list). Index 0 reserved when transparent."""
    img = img.convert('RGBA')
    rgb = Image.new('RGB', img.size, (0, 0, 0))
    rgb.paste(img, mask=img.split()[3])
    n = colors - (1 if keep_transparent else 0)
    q = rgb.quantize(colors=n, method=Image.Quantize.MEDIANCUT, dither=Image.Dither.NONE)
    pal = q.getpalette()[:n * 3]
    pal = [tuple(pal[i:i + 3]) for i in range(0, len(pal), 3)]
    idx = list(q.getdata())
    alpha = list(img.split()[3].getdata())
    if keep_transparent:
        idx = [0 if a < 128 else i + 1 for i, a in zip(idx, alpha)]
        pal = [(0, 0, 0)] + pal
    while len(pal) < 16: pal.append((0, 0, 0))
    return idx, pal


class TileSet:
    """Deduplicated BG tiles (with horizontal/vertical flip matching)."""
    def __init__(self):
        self.tiles, self.lookup = [], {}
        self.add([0] * 64)  # tile 0 = blank/transparent

    def add(self, px):
        key = tuple(px)
        if key in self.lookup: return self.lookup[key]
        for flip, f in ((0x4000, lambda p: [p[y * 8 + 7 - x] for y in range(8) for x in range(8)]),
                        (0x8000, lambda p: [p[(7 - y) * 8 + x] for y in range(8) for x in range(8)])):
            k2 = tuple(f(px))
            if k2 in self.lookup and not self.lookup[k2] & 0xC000:
                return self.lookup[k2] | flip
        n = len(self.tiles); self.tiles.append(tile4(px)); self.lookup[key] = n
        return n

    def data(self): return b''.join(self.tiles)


def bg_map(idx, w, h, ts, palette_no, priority=False):
    """Index image (w x h, multiples of 8) -> list of tilemap words (row-major, w/8 x h/8)."""
    words = []
    for ty in range(h // 8):
        for tx in range(w // 8):
            px = [idx[(ty * 8 + y) * w + tx * 8 + x] for y in range(8) for x in range(8)]
            t = ts.add(px)
            words.append((t & 0x3FF) | (t & 0xC000) | palette_no << 10 | (0x2000 if priority else 0))
    assert len(ts.tiles) <= 1024, f'too many BG tiles: {len(ts.tiles)}'
    return words


def snes_screen_layout(words, w_tiles, h_tiles=32):
    """Row-major (w_tiles x h) words -> SNES 32x32-screen order for a 64x32 map."""
    out = [0] * (64 * 32)
    for ty in range(min(h_tiles, 32)):
        for tx in range(64):
            src = words[ty * w_tiles + (tx % w_tiles)] if ty * w_tiles < len(words) else 0
            scr, x = divmod(tx, 32)
            out[scr * 1024 + ty * 32 + x] = src
    return out


def words_bytes(ws): return b''.join(bytes((v & 0xFF, v >> 8)) for v in ws)


class ObjSheet:
    """Sprite tiles in a 16-tile-wide OBJ name table (256 tiles)."""
    def __init__(self):
        self.grid = [[None] * 16 for _ in range(16)]
        self.pal = []  # up to 8 palettes of 16 colors

    def palette(self, colors):
        self.pal.append(colors); return len(self.pal) - 1

    def place(self, idx, size):
        """idx: size*size palette indices. Returns the top-left tile number."""
        cells = size // 8
        for row in range(0, 16, cells):
            for col in range(0, 16, cells):
                if all(self.grid[row + r][col + c] is None for r in range(cells) for c in range(cells)):
                    for r in range(cells):
                        for c in range(cells):
                            self.grid[row + r][col + c] = tile4(
                                [idx[(r * 8 + y) * size + c * 8 + x] for y in range(8) for x in range(8)])
                    return row * 16 + col
        raise RuntimeError('OBJ sheet full')

    def data(self):
        return b''.join(t or bytes(32) for row in self.grid for t in row)


# --------------------------------------------------------------------- the engine ----
DP_FLAG, DP_JOY, DP_PX, DP_PY, DP_CAMX, DP_FRAME, DP_VY, DP_FACE, DP_MOV = 0, 2, 4, 6, 8, 10, 12, 14, 16
OAM = 0x0200


def build_rom(title, cfg, bg_tiles, bg1_map, bg2_map, palettes, obj_tiles, player, sprites, ips_hook=None):
    """
    cfg: dict(follow=bool, autoscroll=int, move_y=bool, jump=bool, world=bool, x0, y0,
              minx, maxx, miny, maxy, cammax, camy, speed, ground, jumpv)
    palettes: 256 BGR555 words (CGRAM). player: (tileA, tileB, attr). sprites: [(wx, wy, tile, attr, large)]
    """
    a = Asm()
    c = cfg
    a.label('reset')
    a.b(0x78, 0x18, 0xFB)               # sei ; clc ; xce
    a.rep(0x38)                         # A/X/Y 16-bit, binary mode
    a.ldx(0x1FFF); a.b(0x9A)            # txs
    a.lda16(0); a.b(0x5B)               # tcd
    a.b(0x4B, 0xAB)                     # phk ; plb  (DB = 0)
    a.sep(0x20)
    a.lda8(0x8F); a.sta(0x2100)         # force blank
    a.stz(0x4200)
    for reg, val in ((0x2105, 0x01), (0x2107, 0x61), (0x2108, 0x68), (0x210B, 0x00), (0x2101, 0x62),
                     (0x212C, 0x13), (0x212D, 0x00), (0x2130, 0x00), (0x2131, 0x00), (0x2133, 0x00)):
        a.lda8(val); a.sta(reg)
    for reg in (0x210D, 0x210E, 0x210F, 0x2110):
        a.stz(reg); a.stz(reg)

    def dma(bbus, mode, bank, src, size):
        a.lda8(mode); a.sta(0x4300); a.lda8(bbus); a.sta(0x4301)
        a.rep(0x20); a.lda16(src); a.sta(0x4302); a.lda16(size); a.sta(0x4305); a.sep(0x20)
        a.lda8(bank); a.sta(0x4304); a.lda8(1); a.sta(0x420B)

    def vram(word_addr, bank, src, size):
        a.lda8(0x80); a.sta(0x2115); a.rep(0x20); a.lda16(word_addr); a.sta(0x2116); a.sep(0x20)
        dma(0x18, 0x01, bank, src, size)

    # data banks (LoROM: bank n at $n:8000)
    blobs, bank_of = [], {}
    def put(name, data):
        blobs.append((name, data))
    tiles_a, tiles_b = bg_tiles[:0x8000], bg_tiles[0x8000:]
    put('bgt_a', tiles_a)
    if tiles_b: put('bgt_b', tiles_b)
    put('obj', obj_tiles); put('map1', bg1_map); put('map2', bg2_map); put('pal', palettes)
    # place blobs: each in its own 32 KB bank slot when big, small ones packed
    layout, bank, off = {}, 1, 0
    for name, data in blobs:
        if off + len(data) > 0x8000: bank, off = bank + 1, 0
        layout[name] = (bank, 0x8000 + off, len(data)); off += len(data)
    assert bank <= 7, 'ROM full'

    vram(0x0000, *layout['bgt_a'][:2], len(tiles_a))
    if tiles_b: vram(0x4000 * 0 + len(tiles_a) // 2, *layout['bgt_b'][:2], len(tiles_b))
    vram(0x4000, *layout['obj'][:2], len(obj_tiles))
    vram(0x6000, *layout['map1'][:2], len(bg1_map))
    vram(0x6800, *layout['map2'][:2], len(bg2_map))
    a.stz(0x2121); dma(0x22, 0x00, *layout['pal'][:2], len(palettes))

    # OAM buffer: every sprite hidden (y = 240), then the high table from ROM
    a.ldx(0)
    a.label('clr')
    a.lda8(0xF0); a.sta_x(OAM); a.inx(); a.inx(); a.inx(); a.inx()   # x byte, then y, tile, attr
    a.b(0xE0); a.w(512); a.bne('clr')                                # cpx #512
    # Note: the store above writes y=240 into the x byte too, harmless; set y properly:
    a.ldx(1)
    a.label('clr2')
    a.lda8(0xF0); a.sta_x(OAM); a.inx(); a.inx(); a.inx(); a.inx(); a.b(0xE0); a.w(513); a.bne('clr2')
    a.ldx(0)
    a.label('hi')
    a.lda_xl('hitab'); a.sta_x(OAM + 512); a.inx(); a.b(0xE0); a.w(32); a.bne('hi')

    a.rep(0x20)
    for dp, v in ((DP_PX, c['x0']), (DP_PY, c['y0']), (DP_CAMX, 0), (DP_FRAME, 0), (DP_VY, 0),
                  (DP_FACE, player[2]), (DP_MOV, 0)):
        a.lda16(v); a.stad(dp)
    a.sep(0x20)
    a.lda8(0x0F); a.sta(0x2100)
    a.lda8(0x81); a.sta(0x4200)

    # ------------------------------------------------------------------ main loop ----
    a.label('main')
    a.sep(0x20); a.stzd(DP_FLAG)
    a.label('wait'); a.ldad(DP_FLAG); a.beq('wait')
    a.rep(0x20); a.stz(0x2102); a.sep(0x20)
    dma(0x04, 0x00, 0x00, OAM, 544)
    a.ldad(DP_CAMX); a.sta(0x210D); a.ldad(DP_CAMX + 1); a.sta(0x210D)
    a.lda8(c['camy'] & 0xFF); a.sta(0x210E); a.lda8(c['camy'] >> 8 & 0xFF); a.sta(0x210E)
    a.label('joyw'); a.lda(0x4212); a.and8(1); a.bne('joyw')
    a.rep(0x20)
    a.lda(0x4218); a.stad(DP_JOY)
    a.stzd(DP_MOV)
    sp = c.get('speed', 2)

    def move(bit, dp, delta, lo, hi, face=None):
        skip = f'm{bit:x}{dp}'
        a.ldad(DP_JOY); a.and16(bit); a.beq(skip)
        a.ldad(dp); a.clc(); a.adc16(delta & 0xFFFF); a.stad(dp)
        a.lda16(1); a.stad(DP_MOV)
        if face is not None: a.lda16(face); a.stad(DP_FACE)
        a.label(skip)
    move(0x0100, DP_PX, sp, 0, 0, player[2])
    move(0x0200, DP_PX, -sp, 0, 0, player[2] | 0x40)
    if c.get('move_y'):
        move(0x0400, DP_PY, sp, 0, 0)
        move(0x0800, DP_PY, -sp, 0, 0)

    def clamp(dp, lo, hi, tag):
        a.ldad(dp); a.bmi(f'lo{tag}'); a.cmp16(lo); a.bcs(f'hi{tag}')
        a.label(f'lo{tag}'); a.lda16(lo); a.stad(dp); a.bra(f'ok{tag}')
        a.label(f'hi{tag}'); a.cmp16(hi + 1); a.bcc(f'ok{tag}'); a.lda16(hi); a.stad(dp)
        a.label(f'ok{tag}')
    clamp(DP_PX, c['minx'], c['maxx'], 'x')
    if c.get('move_y'): clamp(DP_PY, c['miny'], c['maxy'], 'y')

    if c.get('jump'):
        g = c['ground']
        a.ldad(DP_JOY); a.and16(0x8000); a.beq('nojump')
        a.ldad(DP_PY); a.cmp16(g); a.bne('nojump')
        a.lda16((-c.get('jumpv', 6)) & 0xFFFF); a.stad(DP_VY)
        a.label('nojump')
        a.ldad(DP_PY); a.clc(); a.adcd(DP_VY); a.stad(DP_PY)
        a.ldad(DP_FRAME); a.and16(1); a.bne('nograv'); a.ldad(DP_VY); a.clc(); a.adc16(1); a.stad(DP_VY)
        a.label('nograv')
        a.ldad(DP_PY); a.cmp16(g); a.bcc('air')
        a.lda16(g); a.stad(DP_PY); a.stzd(DP_VY)
        a.label('air')

    if c.get('follow'):
        a.ldad(DP_PX); a.sec(); a.sbc16(112); a.bcs('c1'); a.lda16(0)
        a.label('c1'); a.cmp16(c['cammax'] + 1); a.bcc('c2'); a.lda16(c['cammax'])
        a.label('c2'); a.stad(DP_CAMX)
    if c.get('autoscroll'):
        a.ldad(DP_CAMX); a.clc(); a.adc16(c['autoscroll']); a.and16(0x01FF); a.stad(DP_CAMX)

    # player sprite (OAM 0)
    a.ldad(DP_PX)
    if c.get('follow'): a.sec(); a.sbcd(DP_CAMX)
    a.sep(0x20); a.sta(OAM); a.ldad(DP_PY); a.sta(OAM + 1)
    a.lda8(player[0])
    if player[1] != player[0]:
        a.b(0xA6, DP_MOV); a.beq('pt')                     # ldx mov ; idle -> first frame
        a.ldad(DP_FRAME); a.and8(8); a.beq('pt0'); a.lda8(player[1]); a.bra('pt')
        a.label('pt0'); a.lda8(player[0])
        a.label('pt')
    a.sta(OAM + 2); a.ldad(DP_FACE); a.sta(OAM + 3)
    a.rep(0x20)

    # world sprites (OAM 1..)
    a.ldx(0); a.ldy(4)
    a.label('ws')
    a.lda_xl('wspr'); a.cmp16(0xFFFF); a.beq('wsdone')
    if c.get('world', True) and (c.get('follow') or c.get('autoscroll')):
        a.sec(); a.sbcd(DP_CAMX)
        if c.get('autoscroll'): a.and16(0x01FF)
    a.cmp16(256); a.bcs('wshide')
    a.sep(0x20); a.sta_y(OAM)
    a.lda_xl('wspr', 2); a.sta_y(OAM + 1); a.lda_xl('wspr', 3); a.sta_y(OAM + 2); a.lda_xl('wspr', 4); a.sta_y(OAM + 3)
    a.rep(0x20); a.bra('wsnext')
    a.label('wshide'); a.sep(0x20); a.lda8(0xF0); a.sta_y(OAM + 1); a.rep(0x20)
    a.label('wsnext'); a.txa(); a.clc(); a.adc16(6); a.tax(); a.iny(); a.iny(); a.iny(); a.iny()
    a.jmp('ws_loop')
    a.label('ws_loop'); a.bra('ws')
    a.label('wsdone')
    a.incd(DP_FRAME)
    a.jmp('main')

    # NMI: set the flag
    a.label('nmi')
    a.rep(0x20); a.b(0x48); a.sep(0x20); a.lda(0x4210); a.lda8(1); a.stad(DP_FLAG); a.rep(0x20); a.b(0x68); a.b(0x40)
    a.label('irq'); a.b(0x40)

    # tables
    a.label('wspr')
    hi = [0] * 128
    hi[0] = 2  # player: large
    for i, (wx, wy, tile, attr, large) in enumerate(sprites):
        a.w(wx); a.b(wy, tile, attr, 0)
        if large: hi[i + 1] = 2
    a.w(0xFFFF)
    a.label('hitab')
    for i in range(32):
        a.b(hi[4 * i] | hi[4 * i + 1] << 2 | hi[4 * i + 2] << 4 | hi[4 * i + 3] << 6)
    code = a.resolve()
    assert len(code) < 0x7FB0, 'code too big'

    rom = bytearray(b'\xFF' * ROM_SIZE)
    rom[0:len(code)] = code
    for name, data in blobs:
        bank, addr, n = layout[name]
        o = bank * 0x8000 + (addr - 0x8000)
        rom[o:o + n] = data
    h = 0x7FC0
    rom[h:h + 21] = title.upper().encode('ascii')[:21].ljust(21)
    rom[h + 0x15] = 0x20; rom[h + 0x16] = 0x00; rom[h + 0x17] = 0x08; rom[h + 0x18] = 0x00
    rom[h + 0x19] = 0x01; rom[h + 0x1A] = 0x00; rom[h + 0x1B] = 0x00
    rom[h + 0x1C:h + 0x20] = bytes((0xFF, 0xFF, 0x00, 0x00))
    L = a.labels
    for off, lab in ((0x7FEA, 'nmi'), (0x7FEE, 'irq'), (0x7FFC, 'reset'), (0x7FFA, 'irq'), (0x7FFE, 'irq'),
                     (0x7FE4, 'irq'), (0x7FE6, 'irq'), (0x7FE8, 'irq'), (0x7FF4, 'irq'), (0x7FF8, 'irq')):
        rom[off], rom[off + 1] = L[lab] & 0xFF, L[lab] >> 8
    s = sum(rom) & 0xFFFF
    rom[h + 0x1C] = (s ^ 0xFFFF) & 0xFF; rom[h + 0x1D] = (s ^ 0xFFFF) >> 8
    rom[h + 0x1E] = s & 0xFF; rom[h + 0x1F] = s >> 8
    return bytes(rom), layout

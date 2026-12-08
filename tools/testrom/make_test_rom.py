#!/usr/bin/env python3
"""
Builds "Den Test Pattern", a tiny homebrew SNES ROM written for this project.

License: CC0 / public domain (written from scratch for 16-Bit Den; contains no Nintendo code
or data). It is safe to ship inside the app and inside test assets.

What it does, so the tests can check the whole emulation pipeline:
  * VIDEO  - draws a checkerboard on BG1 over a backdrop color that cycles every frame,
             and scrolls BG1 sideways, so consecutive frames are different.
  * AUDIO  - uploads a small SPC700 program + a looping square-wave sample to the sound
             chip through the standard IPL boot protocol, and plays a steady ~1 kHz tone.
  * INPUT  - while B is held on controller 1 the backdrop turns solid red (0x001F).
  * SAVE   - writes the signature bytes "DEN!" to battery RAM ($70:0000) so the .srm
             auto-save path can be tested, and while A is held it writes the frame counter
             to $70:0004 (an "in-game save" the rewind save-guard tests use).

Usage:  python3 make_test_rom.py out.sfc
"""
import sys

ROM_SIZE = 0x20000  # 128 KB LoROM


class Asm:
    """Minimal 65816 assembler: just the opcodes this ROM needs. A=8-bit, X/Y=16-bit."""

    def __init__(self, origin):
        self.org = origin
        self.code = bytearray()
        self.labels = {}
        self.fixups = []  # (offset, label, kind)

    @property
    def pc(self):
        return self.org + len(self.code)

    def label(self, name):
        self.labels[name] = self.pc

    def b(self, *bs):
        self.code += bytes(bs)

    def w(self, v):
        self.code += bytes((v & 0xFF, (v >> 8) & 0xFF))

    # ---- instructions -------------------------------------------------------------------
    def sei(self): self.b(0x78)
    def clc(self): self.b(0x18)
    def xce(self): self.b(0xFB)
    def rep(self, v): self.b(0xC2, v)
    def sep(self, v): self.b(0xE2, v)
    def txs(self): self.b(0x9A)
    def txa(self): self.b(0x8A)
    def inx(self): self.b(0xE8)
    def lsr_a(self): self.b(0x4A)
    def rti(self): self.b(0x40)
    def lda_imm(self, v): self.b(0xA9, v & 0xFF)
    def and_imm(self, v): self.b(0x29, v & 0xFF)
    def cmp_imm(self, v): self.b(0xC9, v & 0xFF)
    def lda_abs(self, a): self.b(0xAD); self.w(a)
    def sta_abs(self, a): self.b(0x8D); self.w(a)
    def stz_abs(self, a): self.b(0x9C); self.w(a)
    def cmp_abs(self, a): self.b(0xCD); self.w(a)
    def lda_dp(self, d): self.b(0xA5, d)
    def sta_dp(self, d): self.b(0x85, d)
    def inc_dp(self, d): self.b(0xE6, d)
    def ldx_imm(self, v): self.b(0xA2); self.w(v)
    def cpx_imm(self, v): self.b(0xE0); self.w(v)
    def stx_abs(self, a): self.b(0x8E); self.w(a)

    def lda_absx(self, label):
        self.b(0xBD)
        self.fixups.append((len(self.code), label, "abs"))
        self.w(0)

    def ldx_label(self, label):
        self.b(0xA2)
        self.fixups.append((len(self.code), label, "abs"))
        self.w(0)

    def sta_long(self, addr):
        self.b(0x8F, addr & 0xFF, (addr >> 8) & 0xFF, (addr >> 16) & 0xFF)

    def _branch(self, op, label):
        self.b(op)
        self.fixups.append((len(self.code), label, "rel"))
        self.b(0)

    def bne(self, l): self._branch(0xD0, l)
    def beq(self, l): self._branch(0xF0, l)
    def bpl(self, l): self._branch(0x10, l)
    def bmi(self, l): self._branch(0x30, l)
    def bra(self, l): self._branch(0x80, l)

    def data(self, name, bs):
        self.label(name)
        self.code += bytes(bs)

    def resolve(self):
        for off, label, kind in self.fixups:
            target = self.labels[label]
            if kind == "rel":
                rel = target - (self.org + off + 1)
                assert -128 <= rel <= 127, f"branch to {label} out of range"
                self.code[off] = rel & 0xFF
            else:
                self.code[off] = target & 0xFF
                self.code[off + 1] = (target >> 8) & 0xFF
        return bytes(self.code)


def spc_program():
    """SPC700 code + data, uploaded to APU RAM $0200. Plays a looping square wave on voice 0."""
    base = 0x0200
    ram = bytearray(0x0212)  # $0200..$0411

    code = bytearray()

    def dsp(reg, val):  # MOV $F2,#reg ; MOV $F3,#val
        code.extend((0x8F, reg, 0xF2, 0x8F, val, 0xF3))

    dsp(0x6C, 0x20)  # FLG: un-mute, disable echo writes
    dsp(0x5C, 0x00)  # KOF: nothing keyed off
    dsp(0x0C, 0x7F)  # MVOL L
    dsp(0x1C, 0x7F)  # MVOL R
    dsp(0x2C, 0x00)  # EVOL L
    dsp(0x3C, 0x00)  # EVOL R
    dsp(0x4D, 0x00)  # EON
    dsp(0x3D, 0x00)  # NON (no noise)
    dsp(0x2D, 0x00)  # PMON
    dsp(0x7D, 0x00)  # EDL
    dsp(0x5D, 0x03)  # DIR: sample directory at $0300
    dsp(0x00, 0x50)  # V0 VOL L
    dsp(0x01, 0x50)  # V0 VOL R
    dsp(0x02, 0x00)  # V0 PITCH low
    dsp(0x03, 0x08)  # V0 PITCH high -> $0800 = 16 kHz playback, 16-sample period ~= 1 kHz
    dsp(0x04, 0x00)  # V0 SRCN = sample 0
    dsp(0x05, 0x8F)  # V0 ADSR1: ADSR on, fastest attack
    dsp(0x06, 0xE0)  # V0 ADSR2: sustain level 7, no sustain decay
    dsp(0x4C, 0x01)  # KON voice 0
    code.extend((0x2F, 0xFE))  # BRA * (loop forever)

    ram[0:len(code)] = code
    # Sample directory at $0300: start=$0400, loop=$0400
    ram[0x100:0x104] = bytes((0x00, 0x04, 0x00, 0x04))
    # One BRR block at $0400: range 11, filter 0, loop+end flags, 8 high nibbles then 8 low.
    ram[0x200:0x209] = bytes((0xB3, 0x77, 0x77, 0x77, 0x77, 0x99, 0x99, 0x99, 0x99))
    return base, bytes(ram)


def build():
    a = Asm(0x8000)
    spc_base, spc_data = spc_program()

    # ---------------- reset -----------------------------------------------------------------
    a.label("reset")
    a.sei(); a.clc(); a.xce()          # native mode
    a.rep(0x10); a.sep(0x20)           # X/Y 16-bit, A 8-bit
    a.ldx_imm(0x1FFF); a.txs()
    a.lda_imm(0x80); a.sta_abs(0x2100)  # forced blank
    a.stz_abs(0x4200)                   # no NMI / no auto-joypad yet
    a.stz_abs(0x420C)                   # no HDMA

    # Video registers we rely on (don't trust power-on values: bsnes randomizes memory).
    for reg in (0x2101, 0x2102, 0x2103, 0x2105, 0x2106, 0x2108, 0x2109, 0x210A,
                0x212D, 0x212E, 0x212F, 0x2130, 0x2131, 0x2133):
        a.stz_abs(reg)
    a.lda_imm(0x04); a.sta_abs(0x2107)  # BG1 tilemap at VRAM word $0400, 32x32
    a.stz_abs(0x210B)                   # BG1 tiles at VRAM word $0000
    for reg in (0x210D, 0x210E):        # BG1 H/V scroll = 0 (write-twice registers)
        a.stz_abs(reg); a.stz_abs(reg)
    a.lda_imm(0x80); a.sta_abs(0x2115)  # VRAM: increment after high byte

    # DMA ch0: 16 bytes of tile data -> VRAM $0000
    a.ldx_imm(0x0000); a.stx_abs(0x2116)
    a.lda_imm(0x01); a.sta_abs(0x4300)  # mode 1 ($2118/$2119), incrementing source
    a.lda_imm(0x18); a.sta_abs(0x4301)
    a.ldx_label("tile"); a.stx_abs(0x4302)
    a.stz_abs(0x4304)                   # source bank 0
    a.ldx_imm(16); a.stx_abs(0x4305)
    a.lda_imm(0x01); a.sta_abs(0x420B)

    # DMA ch0: zero-fill the 32x32 tilemap (2 KB) -> every entry uses tile 0, palette 0
    a.ldx_imm(0x0400); a.stx_abs(0x2116)
    a.lda_imm(0x09); a.sta_abs(0x4300)  # mode 1, FIXED source
    a.ldx_label("zero"); a.stx_abs(0x4302)
    a.ldx_imm(0x0800); a.stx_abs(0x4305)
    a.lda_imm(0x01); a.sta_abs(0x420B)

    # DMA ch0: palette (4 colors) -> CGRAM 0
    a.stz_abs(0x2121)
    a.lda_imm(0x00); a.sta_abs(0x4300)  # mode 0, one register
    a.lda_imm(0x22); a.sta_abs(0x4301)
    a.ldx_label("palette"); a.stx_abs(0x4302)
    a.ldx_imm(8); a.stx_abs(0x4305)
    a.lda_imm(0x01); a.sta_abs(0x420B)

    a.lda_imm(0x01); a.sta_abs(0x212C)  # main screen: BG1

    # Battery RAM signature "DEN!" at $70:0000
    for i, ch in enumerate(b"DEN!"):
        a.lda_imm(ch); a.sta_long(0x700000 + i)

    # ---------------- APU upload (IPL protocol) ---------------------------------------------
    a.label("apu_wait_ready")
    a.lda_abs(0x2140); a.cmp_imm(0xAA); a.bne("apu_wait_ready")
    a.label("apu_wait_ready2")
    a.lda_abs(0x2141); a.cmp_imm(0xBB); a.bne("apu_wait_ready2")
    a.lda_imm(spc_base & 0xFF); a.sta_abs(0x2142)
    a.lda_imm(spc_base >> 8); a.sta_abs(0x2143)
    a.lda_imm(0x01); a.sta_abs(0x2141)  # non-zero = "transfer a block"
    a.lda_imm(0xCC); a.sta_abs(0x2140)
    a.label("apu_wait_cc")
    a.cmp_abs(0x2140); a.bne("apu_wait_cc")
    a.ldx_imm(0)
    a.label("apu_loop")
    a.lda_absx("spc"); a.sta_abs(0x2141)
    a.txa(); a.sta_abs(0x2140)
    a.label("apu_ack")
    a.cmp_abs(0x2140); a.bne("apu_ack")
    a.inx(); a.cpx_imm(len(spc_data)); a.bne("apu_loop")
    # Jump to the uploaded program.
    a.lda_imm(spc_base & 0xFF); a.sta_abs(0x2142)
    a.lda_imm(spc_base >> 8); a.sta_abs(0x2143)
    a.stz_abs(0x2141)                   # zero = "execute"
    kick = (len(spc_data) + 1) & 0xFF   # last index sent was len-1; skip one value
    if kick == 0:
        kick = 1
    a.lda_imm(kick); a.sta_abs(0x2140)
    a.label("apu_kick")
    a.cmp_abs(0x2140); a.bne("apu_kick")

    # ---------------- display on, main loop ------------------------------------------------
    a.lda_imm(0x01); a.sta_abs(0x4200)  # auto-joypad read on
    a.lda_imm(0x0F); a.sta_abs(0x2100)  # screen on, full brightness
    a.lda_imm(0x00); a.sta_dp(0x10)     # frame counter

    a.label("main")
    a.label("wait_not_vblank")
    a.lda_abs(0x4212); a.bmi("wait_not_vblank")
    a.label("wait_vblank")
    a.lda_abs(0x4212); a.bpl("wait_vblank")
    # Auto-joypad read starts a little after vblank begins and takes ~3 scanlines; wait for
    # it to start and then finish, or $4218/$4219 would be read half-shifted.
    a.label("wait_joy_start")
    a.lda_abs(0x4212); a.and_imm(0x01); a.beq("wait_joy_start")
    a.label("wait_joy")
    a.lda_abs(0x4212); a.and_imm(0x01); a.bne("wait_joy")

    a.inc_dp(0x10)
    # "Save the game": while A is held, store the frame counter in battery RAM.
    a.lda_abs(0x4218); a.and_imm(0x80); a.beq("no_save")
    a.lda_dp(0x10); a.sta_long(0x700004)
    a.label("no_save")
    a.stz_abs(0x2121)                   # CGRAM address 0 = backdrop
    a.lda_abs(0x4219); a.and_imm(0x80); a.bne("pressed_b")
    a.lda_dp(0x10); a.sta_abs(0x2122)   # low byte  = frame
    a.lda_dp(0x10); a.lsr_a(); a.and_imm(0x7F); a.sta_abs(0x2122)
    a.bra("scroll")
    a.label("pressed_b")
    a.lda_imm(0x1F); a.sta_abs(0x2122)  # pure red
    a.stz_abs(0x2122)
    a.label("scroll")
    a.lda_dp(0x10); a.sta_abs(0x210D); a.stz_abs(0x210D)
    a.bra("main")

    a.label("irq")
    a.rti()

    # ---------------- data ------------------------------------------------------------------
    a.data("zero", [0, 0])
    # 2bpp 8x8 checker using colors 1..3 (color 0 is transparent -> shows backdrop)
    tile = []
    for row in range(8):
        tile += [0xAA if row % 2 == 0 else 0x55, 0xF0 if row < 4 else 0x0F]
    a.data("tile", tile)
    # palette: 0 backdrop (overwritten each frame), 1 white, 2 lavender, 3 dark purple
    def bgr15(r, g, b):
        v = (b << 10) | (g << 5) | r
        return [v & 0xFF, v >> 8]
    a.data("palette", bgr15(0, 0, 0) + bgr15(31, 31, 31) + bgr15(22, 18, 31) + bgr15(8, 4, 14))
    a.data("spc", spc_data)

    code = a.resolve()
    reset_addr = a.labels["reset"]
    irq_addr = a.labels["irq"]

    rom = bytearray(b"\xFF" * ROM_SIZE)
    rom[0:len(code)] = code
    assert len(code) < 0x7FC0

    # ---------------- LoROM header at $00:FFC0 (file 0x7FC0) -----------------------------
    h = 0x7FC0
    title = b"DEN TEST PATTERN".ljust(21, b" ")
    rom[h:h + 21] = title
    rom[h + 0x15] = 0x20  # LoROM, SlowROM
    rom[h + 0x16] = 0x02  # ROM + RAM + battery
    rom[h + 0x17] = 0x07  # ROM size: 2^7 KB = 128 KB
    rom[h + 0x18] = 0x01  # SRAM: 2 KB
    rom[h + 0x19] = 0x01  # North America (NTSC)
    rom[h + 0x1A] = 0x00  # developer id
    rom[h + 0x1B] = 0x00  # version
    rom[h + 0x1C:h + 0x20] = bytes((0xFF, 0xFF, 0x00, 0x00))  # checksum placeholders

    # vectors (native: COP BRK ABORT NMI - IRQ ; emulation: COP - ABORT NMI RESET IRQ)
    def vec(off, addr):
        rom[off] = addr & 0xFF
        rom[off + 1] = addr >> 8
    for off in (0x7FE4, 0x7FE6, 0x7FE8, 0x7FEA, 0x7FEE, 0x7FF4, 0x7FF8, 0x7FFA, 0x7FFE):
        vec(off, irq_addr)
    vec(0x7FFC, reset_addr)

    checksum = sum(rom) & 0xFFFF
    rom[h + 0x1C] = (checksum ^ 0xFFFF) & 0xFF
    rom[h + 0x1D] = (checksum ^ 0xFFFF) >> 8
    rom[h + 0x1E] = checksum & 0xFF
    rom[h + 0x1F] = checksum >> 8
    assert sum(rom) & 0xFFFF == checksum
    return bytes(rom)


if __name__ == "__main__":
    out = sys.argv[1] if len(sys.argv) > 1 else "den_test_pattern.sfc"
    data = build()
    with open(out, "wb") as f:
        f.write(data)
    print(f"wrote {out} ({len(data)} bytes)")

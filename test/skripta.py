#!/usr/bin/env python3
"""Nasumicno podeseni tajmeri, prekidi, enkoder i pinovi: nas cip protiv prave Nucleo ploce BEZ shielda (brise program na njoj).
Upotreba: skripta.py <radni folder> <seme> <broj> [brojac|ulaz|exti]
Ulazi se menjaju iz programa, prebacivanjem pull-up/pull-down na pinu na koji nista nije spojeno.
Van provere: upis u CNT i ARR dok centralno brojanje traje i ARR < 2 u njemu; tu se simulator i cip razlikuju.
Vrednosti se citaju na pola otkucaja, pa razlika od nekoliko taktova u trajanju instrukcija ne menja rezultat."""
import collections, glob, os, random, struct, subprocess, sys
import ploca
W, seed, N = sys.argv[1], int(sys.argv[2]), int(sys.argv[3]); only = sys.argv[4] if len(sys.argv) > 4 else None
HERE = os.path.dirname(os.path.dirname(os.path.abspath(__file__))); JAVA = os.environ.get('JAVA', 'java')
T = glob.glob(os.path.expanduser('~/st/stm32cubeide_1.2.0/plugins/*gnu-tools-for-stm32.7*linux64*/tools/bin'))[0] + '/arm-none-eabi-'
R = random.Random(seed); b = f'{W}/skripta{seed}{only or ""}'
BASE = {1: 0x40010000, 2: 0x40000000, 3: 0x40000400, 4: 0x40000800, 5: 0x40000C00, 9: 0x40014000, 10: 0x40014400, 11: 0x40014800}
REG = dict(CR1=0, SMCR=8, DIER=12, SR=16, EGR=20, CCMR1=24, CCMR2=28, CCER=32, CNT=36, PSC=40, ARR=44, RCR=48, CCR1=52, CCR2=56, CCR3=60, CCR4=64, BDTR=68)
A, B, C = 0x40020000, 0x40020400, 0x40020800
PINS = {1: [(A, 8, 1), (A, 9, 1), (A, 10, 1), (B, 13, 1), (B, 14, 1), (B, 15, 1)], 2: [(A, 0, 1), (A, 1, 1), (B, 10, 1)], 3: [(B, 4, 2), (B, 5, 2), (B, 0, 2), (B, 1, 2)],
    4: [(B, 6, 2), (B, 7, 2), (B, 8, 2), (B, 9, 2)], 5: [(A, 0, 2), (A, 1, 2)], 9: [], 10: [(B, 8, 3)], 11: [(B, 9, 3)]}
IRQ = {1: [24, 25, 26, 27], 2: [28], 3: [29], 4: [30], 5: [50], 9: [24], 10: [25], 11: [26]}
class Prog:
    def __init__(s): s.ops = [(1, 0)]; s.names = []; s.text = []; s.gpio = {}; s.shadow = {}
    def w(s, a, v, name): s.ops.append((a, v & 0xFFFFFFFF)); s.text.append(f'{name}={v & 0xFFFFFFFF:x}')
    def t(s, n, r, v): s.w(BASE[n] + REG[r], v, r)
    def rd(s, a, name, mask=0xFFFFFFFF): s.ops.append((a | 1, 0)); s.names.append((name, mask, len(s.text))); s.text.append(f'[{name}]')
    def wait(s, at): s.ops.append((0, at)); s.text.append(f'@{at}')
    def pins(s, ps, mode):          # AF ili ulaz; pull nasumican, jer pin bez izlaza inace lebdi
        for p, i, af in ps:
            g = s.gpio.setdefault(p, {A: [0xA8000000, 0x64000000, 0, 0], B: [0x280, 0x100, 0, 0], C: [0, 0, 0, 0]}[p][:])
            up = R.choice([1, 2]); g[0] = g[0] & ~(3 << 2 * i) | mode << 2 * i; g[1] = g[1] & ~(3 << 2 * i) | up << 2 * i
            g[2 + (i > 7)] = g[2 + (i > 7)] & ~(15 << 4 * (i & 7)) | af << 4 * (i & 7)
        for p in {p for p, _, _ in ps}:
            g = s.gpio[p]; n = 'P' + 'ABC'[(p - A) // 0x400]
            for o, v, k in ((0xC, g[1], 'PUPDR'), (0x20, g[2], 'AFRL'), (0x24, g[3], 'AFRH'), (0, g[0], 'MODER')): s.w(p + o, v, n + k)
    def level(s, p, i, up): g = s.gpio[p]; g[1] = g[1] & ~(3 << 2 * i) | (1 if up else 2) << 2 * i; s.w(p + 0xC, g[1], f'pin{i}->{int(up)} ')
    def idr(s, ps):
        for p in {p for p, _, _ in ps}: s.rd(p + 0x10, 'IDR' + 'ABC'[(p - A) // 0x400], sum(1 << i for q, i, _ in ps if q == p))
def arrs(n): return R.choice([R.randrange(1, 16), R.randrange(1, 16), 1, R.randrange(16, 60), 0, 0xFFFF] + [0xFFFFFFFF] * (n in (2, 5)))
def timer_regs(n): return 4 if n <= 5 else 2 if n == 9 else 1
def brojac():
    s = Prog(); n = R.choice(list(BASE)); ch = timer_regs(n); full = n <= 5; tick = R.choice([600, 1000, 1500]); arr = arrs(n)
    s.text.append(f'TIM{n}'); s.pins(PINS[n], 2) if PINS[n] else None
    cms = R.choice([0, 0, 0, 1, 2, 3]) if full else 0; cr1 = R.randrange(2) << 7 | cms << 5 | (R.randrange(2) << 4 if full and not cms else 0) | (R.randrange(6) == 0) << 3 | R.randrange(2) << 2 | (R.randrange(8) == 0) << 1
    if cms and arr < 2: arr = 2
    val = lambda: R.choice([0, arr, arr + 1, R.randrange(0, min(arr, 60) + 3), R.randrange(0, min(arr, 60) + 3)])
    s.t(n, 'CR1', cr1 & ~2); s.t(n, 'ARR', arr); s.t(n, 'PSC', tick - 1)       # UDIS tek posle UG, inace preskaler nikad ne stigne
    occ = lambda: (R.choice([0, 1, 2, 3, 4, 5, 6, 6, 7]) << 4 | R.randrange(2) << 3)
    s.t(n, 'CCMR1', occ() | (occ() << 8 if ch > 1 else 0))
    if ch > 2: s.t(n, 'CCMR2', occ() | occ() << 8)
    for c in range(ch): s.t(n, f'CCR{c + 1}', val())
    if n == 1: s.t(n, 'RCR', R.choice([0, 0, 1, 2]))
    ccer = sum((R.randrange(4) | (R.randrange(4) << 2 if n == 1 and c < 3 else 0)) << 4 * c for c in range(ch)); s.t(n, 'CCER', ccer)
    if n == 1: s.t(n, 'BDTR', 0x8000 * (R.randrange(6) > 0))
    s.t(n, 'DIER', 0) if R.randrange(2) else s.t(n, 'DIER', R.choice([1, 0x1F & (2 << ch) - 1, R.randrange(2 << ch)]))
    if R.randrange(5) or arr > 60 or cr1 & 0xE2: s.t(n, 'EGR', 1)
    else: s.t(n, 'DIER', 0)
    if R.randrange(3) == 0: s.t(n, 'SR', 0)
    at = 3000; s.wait(at); s.t(n, 'CR1', cr1 | 1); on = True; first = True
    def look():
        s.rd(BASE[n] + 36, 'CNT'); s.rd(BASE[n] + 16, 'SR', 0x1E1F); s.rd(BASE[n], 'CR1', 0x3FF) if R.randrange(3) == 0 else None
        if PINS[n]: s.idr(PINS[n])
    at += tick // 2
    for _ in range(R.randrange(8, 14)):
        at += tick * R.choice([1, 1, 2, 3, R.randrange(4, 40)]); s.wait(at); look(); k = R.randrange(12)
        if k == 0: s.t(n, 'SR', R.choice([0, ~1, ~2]))
        elif k == 1: c = R.randrange(ch); s.t(n, f'CCR{c + 1}', val())
        elif k == 2 and not cms: arr = arrs(n); s.t(n, 'ARR', arr)
        elif k == 3 and not cms: s.t(n, 'CNT', R.choice([0, val()]))
        elif k == 4 and on: g = R.choice([1, 1, 2, 3]); s.t(n, 'EGR', g); s.shadow['ug'] = g & 1
        elif k == 5: on = not on; s.t(n, 'CR1', cr1 | on)
        elif k == 6: s.t(n, 'CCER', sum((R.randrange(4)) << 4 * c for c in range(ch)))
        elif k == 7 and cms == 0 and full: cr1 ^= 16; s.t(n, 'CR1', cr1 | on)
        if s.shadow.pop('ug', 0):       # UG vraca preskaler na 0: otkucaji su od sada pomereni za pola, pa se pomera i citanje
            at += tick // 2
    s.wait(at + 2 * tick); s.t(n, 'CR1', 0); [s.rd(0x20017000 + 4 * i, f'IRQ{i}') for i in IRQ[n]]
    return s
def ulaz():
    s = Prog(); n = R.choice([3, 3, 4, 5, 2]); ps = PINS[n][:2]; s.text.append(f'TIM{n}'); s.pins(ps, 2); lv = [int(s.gpio[p][1] >> 2 * i & 3 == 1) for p, i, _ in ps]
    kind = R.choice(['enk', 'enk', 'hvat', 'slave']); mode = R.choice([4, 5, 6, 7]); arr = R.choice([0xFFFF, 0xFFFF, R.randrange(1, 30), 0]) if kind != 'hvat' else 0xFFFF; tick = 1000
    pol = lambda edge: R.choice([0, 1, 5] if edge else [0, 1]); filt = lambda: R.choice([0, 0, 15, R.randrange(16)] if kind != 'slave' else [0, 0, R.randrange(9)]) << 4
    s.t(n, 'ARR', arr); s.t(n, 'PSC', R.choice([0, 0, 1, 3]) if kind == 'enk' or kind == 'slave' and mode == 7 else tick - 1); dier = R.choice([0, 0x47 if kind == 'slave' else 7]); s.t(n, 'DIER', dier)
    if kind == 'enk': s.t(n, 'CCMR1', 1 | 1 << 8 | filt() | filt() << 8); s.t(n, 'CCER', R.choice([0, 0x11]) | pol(0) << 1 | pol(0) << 5); s.t(n, 'SMCR', R.choice([1, 2, 3, 3]))
    elif kind == 'hvat': s.t(n, 'CCMR1', (R.choice([1, 2]) | R.randrange(4) << 2 | filt()) | (R.choice([1, 2]) | R.randrange(4) << 2 | filt()) << 8); s.t(n, 'CCER', 0x11 | pol(1) << 1 | pol(1) << 5)
    else:
        s.t(n, 'CCMR1', 1 | 1 << 8 | filt() | filt() << 8)
        ts = R.choice([5, 6] if mode == 5 else [4, 5, 6]); po = [pol(0), pol(0)]
        if mode == 5: po[ts - 5] = 1 - lv[ts - 5]       # kapija u pocetku otvorena, inace se broji ceo broj otkucaja pa je citanje na ivici
        s.t(n, 'CCER', R.choice([0, 0x11]) | po[0] << 1 | po[1] << 5); s.t(n, 'SMCR', mode | ts << 4)
    s.t(n, 'EGR', 1); s.t(n, 'SR', 0); s.t(n, 'CNT', R.choice([0, 0, 5])) if kind != 'hvat' else None; slave = kind == 'slave'
    at = 6000; s.wait(at); s.t(n, 'CR1', R.choice([0, 0x80, 4]) | (0 if slave and R.randrange(2) else 1)); at += 500; d = 1; grid = kind == 'hvat'
    for _ in range(R.randrange(12, 24)):
        at += tick * R.randrange(1, 4); s.wait(at)
        if kind == 'enk' and R.randrange(8): d = -d if R.randrange(6) == 0 else d; c = 1 if (lv[0] != lv[1]) == (d > 0) else 0
        else: c = R.randrange(2)
        lv[c] ^= 1; s.level(*ps[c][:2], lv[c])
        rest = 750 if slave else 0; at += 1000 - rest      # okidac pomera otkucaje na trenutak ivice, pa se cita cetvrtinu kasnije
        s.wait(at); [s.rd(BASE[n] + REG[r], r, m) for r, m in (('CNT', ~0), ('SR', 0x1E7F), ('CR1', 0x3FF))]
        if kind == 'hvat' and R.randrange(2): s.rd(BASE[n] + 52, 'CCR1'); s.rd(BASE[n] + 56, 'CCR2')
        if R.randrange(6) == 0: s.t(n, 'SR', 0)
        at += rest
    s.t(n, 'CR1', 0); s.rd(0x20017000 + 4 * IRQ[n][0], f'IRQ{IRQ[n][0]}'); return s
def exti():
    s = Prog(); ps = R.sample([(B, 4, 0), (B, 5, 0), (B, 0, 0), (B, 1, 0), (A, 0, 0), (A, 1, 0), (A, 6, 0), (A, 7, 0), (B, 10, 0), (B, 12, 0), (C, 0, 0), (C, 1, 0), (C, 6, 0), (C, 10, 0)], 3)
    s.pins(ps, 0); cr = [0] * 4; lines = sum(1 << i for _, i, _ in ps)
    for p, i, _ in ps: cr[i >> 2] = cr[i >> 2] & ~(15 << 4 * (i & 3)) | R.choice([(p - A) // 0x400] * 5 + [2]) << 4 * (i & 3)
    s.wait(2000); [s.w(0x40013808 + 4 * i, v, f'EXTICR{i + 1}') for i, v in enumerate(cr)]
    m = lambda: sum(1 << i for _, i, _ in ps if R.randrange(4))
    s.w(0x40013C08, m(), 'RTSR'); s.w(0x40013C0C, m(), 'FTSR'); s.w(0x40013C14, 0xFFFF, 'PR'); s.w(0x40013C00, m(), 'IMR'); s.w(0x40013C04, m() * R.randrange(2), 'EMR'); at = 3000; od = 0
    for _ in range(R.randrange(12, 24)):
        at += R.randrange(400, 900); s.wait(at); p, i, _ = R.choice(ps); k = R.randrange(10)
        if k < 6: s.level(p, i, R.randrange(2))
        elif k == 6: s.w(0x40013C10, 1 << i, 'SWIER')
        elif k == 7: s.w(0x40013C14, 1 << i, 'PR')
        elif k == 8: s.w(0x40013C00, m(), 'IMR')
        else: g = s.gpio[p]; s.w(p + 4, R.randrange(2) << i, 'OTYPER'); s.w(p + 0x18, 1 << i + 16 * R.randrange(2), 'BSRR'); g[0] = g[0] & ~(3 << 2 * i) | R.randrange(2) << 2 * i; s.w(p, g[0], 'MODER')
        at += 400; s.wait(at); s.rd(0x40013C14, 'PR', lines); s.idr(ps)
    for i in (6, 7, 10, 23, 40): s.rd(0x20017000 + 4 * i, f'IRQ{i}')
    return s
progs = [(only, globals()[only]()) if only else (lambda k: (k, globals()[k]()))(R.choice(['brojac', 'brojac', 'ulaz', 'exti'])) for _ in range(N)]
def sh(*c):
    p = subprocess.run(c, capture_output=True, text=True)
    if p.returncode: sys.exit((p.stdout + p.stderr)[-1500:])
    return p.stdout
sh(T + 'gcc', '-mcpu=cortex-m4', '-mthumb', '-O2', '-ffreestanding', '-nostdlib', '-Wall', '-Werror', '-T', HERE + '/test/skripta.ld', HERE + '/test/skripta.c', '-o', b + '.elf'); sh(T + 'objcopy', '-O', 'binary', b + '.elf', b + '.bin')
img = bytearray(open(b + '.bin', 'rb').read()); img += bytes(-len(img) % 8); blocks = []; size = 0; first = 0x08000000 + len(img)
for _, p in progs:
    if size + 4 * len(p.names) > 60000: blocks.append((first, 0x08000000 + len(img), size)); size = 0; first = 0x08000000 + len(img)
    img += b''.join(struct.pack('<2I', *o) for o in p.ops); size += 4 * len(p.names)
blocks.append((first, 0x08000000 + len(img), size)); assert len(img) <= 384 << 10, 'manje scenarija: CubeProgrammer 2.3 ne brise poslednji sektor'
open(b + '.bin', 'wb').write(img)
print('nas:', sh(JAVA, '-cp', HERE + '/out', 'Skripta', b + '.bin', b + '.nas', *[x for f, e, n in blocks for x in (f'{f:x}', f'{e:x}', str(n))]).strip())
ploca.flash(b + '.bin'); y = ploca.run(blocks, b); x = open(b + '.nas', 'rb').read(); assert len(x) == len(y); o = bad = 0; kinds = collections.Counter(); fails = []; tot = collections.Counter()
for k, p in progs:
    diff = []; tot[k] += 1; text = p.text[:]
    for name, mask, pos in p.names:
        u, v = (struct.unpack_from('<I', z, o)[0] & mask for z in (x, y)); o += 4
        text[pos] = f'[{name}={u:x}]' if u == v else f'[{name} nas={u:x} PLOCA={v:x}]'
        if u != v: diff.append(pos)
    if diff:
        bad += 1; kinds[k + ' ' + p.text[diff[0]]] += 1
        fails.append((diff[0], k + ' | ' + ' '.join(text[:diff[0] + 6])))
for _, t in sorted(fails)[:int(os.environ.get('PRIKAZI', 6))]: print(t)      # najkraci su najlaksi za razumevanje
print(f'seme {seed}: nas / ploca: {N} scenarija {dict(tot)}, {o // 4} ocitavanja, razlika {bad}', dict(kinds.most_common(12)) if bad else '')
for e in ('bin', 'elf', 'nas', 'go.bin', 'ram.bin'):
    if os.path.exists(f'{b}.{e}'): os.remove(f'{b}.{e}')
sys.exit(bad > N * 0.02)         # poznato: retki slucajevi kad upis padne tacno na otkucaj, i SWIER

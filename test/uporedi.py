#!/usr/bin/env python3
"""Nasumicne instrukcije: nas procesor protiv Renode-a, a sa "ploca" i protiv prave Nucleo ploce (brise program na njoj).
Upotreba: uporedi.py <radni folder> <seme> <broj> [fpu] [ploca] [sve]; "sve" ukljucuje i ono sto Renode racuna pogresno"""
import glob, os, random, struct, subprocess, sys
W, seed, N = sys.argv[1], int(sys.argv[2]), int(sys.argv[3])
HERE = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
IDE = os.path.expanduser('~/st/stm32cubeide_1.2.0/plugins/')
GCC = glob.glob(IDE + '*gnu-tools-for-stm32.7*linux64*/tools/bin/arm-none-eabi-')or glob.glob(IDE + '*gnu-tools-for-stm32.7*linux64*/tools/bin/')
T = GCC[0] + '' if GCC[0].endswith('-') else GCC[0] + 'arm-none-eabi-'
R = random.Random(seed); MEM = 0x20014000; BOARD, ALL = 'ploca' in sys.argv, 'sve' in sys.argv
lo, any_ = (lambda: R.randrange(8)), (lambda: R.randrange(12))
def val(): return R.choice([R.getrandbits(32), R.randrange(256), 0, 1, 0x7FFFFFFF, 0x80000000, 0xFFFFFFFF, R.getrandbits(32), R.getrandbits(16), -R.randrange(1, 300) & 0xFFFFFFFF])
regs = []
def n16():
    k = R.randrange(15)
    if k == 0: return [R.randrange(3) << 11 | R.randrange(2048)]
    if k == 1: return [3 << 11 | R.randrange(2048)]
    if k in (2, 3): return [R.randrange(4, 8) << 11 | R.randrange(2048)]
    if k in (4, 5, 6): return [0x4000 | R.randrange(1024)]
    if k == 7: d, m = any_(), any_(); return [0x4400 | R.randrange(3) << 8 | (d & 8) << 4 | m << 3 | d & 7]
    if k == 8: return [0xB200 | R.randrange(256)]
    if k == 9: return [0xBA00 | R.choice([0, 1, 3]) << 6 | R.randrange(64)]
    if k == 10:                                       # memorija, registar i konstanta
        b = lo(); regs[b] = MEM + 4 * R.randrange(4); op = R.randrange(12, 18)
        return [op << 11 | R.randrange(8) << 6 | b << 3 | lo()]
    if k == 11:
        b = lo(); m = R.choice([x for x in range(8) if x != b]); regs[b] = MEM + 16; regs[m] = R.randrange(-16, 28) & 0xFFFFFFFF
        return [0x5000 | R.randrange(8) << 9 | m << 6 | b << 3 | lo()]
    if k == 12:
        b = lo(); regs[b] = MEM + 4 * R.randrange(8); l = R.randrange(1, 256)
        load = R.randrange(2)
        if not load and not ALL: l = l & ~(1 << b) or 1 << (b ^ 1)       # STM sa bazom u spisku: Renode tu odstupa od ARM uputstva
        return [0xC000 | load << 11 | b << 8 | l]
    if k == 13: return [0xA800 | lo() << 8 | R.randrange(256)]
    return [0xB000 | R.randrange(2) << 8 | R.randrange(1, 2) << 7 | 0] if False else [0x4200 | R.choice([0, 2, 3]) << 6 | R.randrange(64)]
def n32():
    k = R.randrange(20); d, n, m, a = any_(), any_(), any_(), any_()
    if k in (0, 1, 2):
        op = R.choice([0, 1, 2, 3, 4, 8, 10, 11, 13, 14]); s = R.randrange(2); i = R.randrange(4096)
        if i >> 8 in (1, 2, 3) and i & 255 == 0: i |= 1
        if op in (2, 3) and R.randrange(3) == 0: n = 15
        if op in (0, 4, 8, 13) and R.randrange(3) == 0: d, s = 15, 1
        return [0xF000 | (i >> 11) << 10 | op << 5 | s << 4 | n, (i >> 8 & 7) << 12 | d << 8 | i & 255]
    if k in (3, 4, 5):
        op = R.choice([0, 1, 2, 3, 4, 8, 10, 11, 13, 14]); s = R.randrange(2); i = R.choice([0, R.randrange(32)])
        if op in (2, 3) and R.randrange(3) == 0: n = 15
        if op in (0, 4, 8, 13) and R.randrange(3) == 0: d, s = 15, 1
        return [0xEA00 | op << 5 | s << 4 | n, (i >> 2) << 12 | d << 8 | (i & 3) << 6 | R.randrange(4) << 4 | m]
    if k == 6: return [0xEAC0 | n, R.randrange(8) << 12 | d << 8 | R.randrange(4) << 6 | R.randrange(2) << 5 | m]
    if k == 7: return [0xF200 | R.choice([0, 10]) << 4 | R.randrange(2) << 10 | n, R.randrange(8) << 12 | d << 8 | R.randrange(256)]
    if k == 8: return [0xF240 | R.randrange(2) << 7 | R.randrange(2) << 10 | R.randrange(16), R.randrange(8) << 12 | d << 8 | R.randrange(256)]
    if k == 9:
        l = R.randrange(32); w = R.randrange(1, 33 - l); f = R.choice([20, 28, 22])
        return [0xF200 | f << 4 | (R.choice([n, 15]) if f == 22 else n), (l >> 2) << 12 | d << 8 | (l & 3) << 6 | (l + w - 1 if f == 22 else w - 1)]
    if k == 10:
        sh = R.randrange(2); i = R.randrange(1, 32); return [0xF200 | R.choice([16, 24]) << 4 | sh << 5 | n, (i >> 2) << 12 | d << 8 | (i & 3) << 6 | R.randrange(32)]
    if k == 11: return [0xFA00 | R.randrange(8) << 4 | n, 0xF000 | d << 8 | m]
    if k == 12: return [0xFA00 | R.randrange(6) << 4 | R.choice([15, n]), 0xF080 | d << 8 | R.randrange(4) << 4 | m]
    if k == 13:
        f, g = R.choice([0, 1, 2, 4, 5, 6]), R.choice([0, 1, 2, 4, 5, 6])
        if g == 6 and f in (0, 4) and not ALL: f += 1            # UHADD8 i UHSUB8: Renode gresi (0xDC >> 1 mu je 0xEE)
        return [0xFA80 | f << 4 | n, 0xF000 | d << 8 | g << 4 | m] + ([0xFAA0 | any_(), 0xF080 | any_() << 8 | any_()] if g in (0, 4) and (ALL or f in (0, 4) or f == 1 or f == 5 and g == 0) and not it else [])     # GE posle ASX, SAX i USUB16 Renode racuna pogresno
    if k == 14:
        f = R.choice([0, 1, 2, 3, 5]); return [[0xFA90, 0xFA90, 0xFA90, 0xFA90, 0xFAA0, 0xFAB0][f] | (n if f == 4 else m), 0xF080 | d << 8 | (f if f < 4 else 0) << 4 | m]
    if k == 15: return [0xFB00 | n, R.choice([15, a]) << 12 | d << 8 | m] if R.randrange(2) else [0xFB00 | n, a << 12 | d << 8 | 16 | m]
    if k == 16: return [0xFB10 | n, R.choice([15, a]) << 12 | d << 8 | R.randrange(4) << 4 | m]
    if k == 17:
        while a == d: a = any_()
        f = R.choice([0, 2, 4, 6, 7]); return [0xFB80 | (6 if f == 7 else f) << 4 | n, a << 12 | d << 8 | (0x60 if f == 7 else 0) | m] if R.randrange(3) else [0xFB90 | R.choice([0, 2]) << 4 | n, 0xF0F0 | d << 8 | m]
    while a == n: a = any_()                         # memorija, 32-bitni oblici
    size = R.randrange(3); load = R.randrange(2); sg = R.randrange(2) if load and size < 2 else 0; regs[n] = MEM + 28
    h = 0xF800 | sg << 8 | size << 5 | load << 4 | n
    if k == 18:
        f = R.randrange(3)
        if f == 0: regs[n] = MEM; return [h | 0x80, a << 12 | R.randrange(56)]
        if f == 1: return [h, a << 12 | R.choice([0xC, 0xD, 0xF, 9, 0xB]) << 8 | R.randrange(28)]
        while m == n: m = any_()
        regs[m] = R.randrange(4); return [h, a << 12 | R.randrange(4) << 4 | m]
    if R.randrange(2):
        while d in (a, n): d = any_()
        pw = R.choice([(1, 0), (1, 1), (0, 1)]); return [0xE840 | pw[0] << 8 | R.randrange(2) << 7 | pw[1] << 5 | load << 4 | n, a << 12 | d << 8 | R.randrange(6)]
    l = (R.randrange(1, 4096) | 3 << R.randrange(8)) & ~(1 << n)
    if R.randrange(2): regs[n] = MEM; return [0xE880 | R.randrange(2) << 5 | load << 4 | n, l]
    regs[n] = MEM + 60; return [0xE900 | R.randrange(2) << 5 | load << 4 | n, l]
it = False; recs, codes = [], []
FP = 'fpu' in sys.argv
def fval():
    return R.choice([lambda: R.getrandbits(32), lambda: R.choice([0, 0x80000000, 0x7F800000, 0xFF800000, 0x7FC00000, 0xFFC12345, 0x7F812345, 0x3F800000, 0xBF800000, 0x4F000000, 0xCF000000, 0x4F800000, 0x7F7FFFFF, 1, 0x80000001, 0x007FFFFF, 0x3F000000, 0x40200000, 0x477FEFFF, 0x477FF000, 0x33000000, 0x38800000]),
        *[lambda: R.randrange(2) << 31 | R.randrange(118, 140) << 23 | R.getrandbits(R.choice([4, 23])) << (0 if R.randrange(2) else 0)] * 4,
        lambda: struct.unpack('<I', struct.pack('<f', R.randrange(-2000, 2000) / R.choice([1, 2, 4, 10])))[0]])()
HARD = [0, 0x80000000, 0x7F800000, 0xFF800000, 0x7FC00000, 0xFFC12345, 0x7F812345, 0xFF8ABCDE, 0x7FD55555, 1, 0x80000001, 0x007FFFFF, 0x00800000, 0x7F7FFFFF,
    0x3F801000, 0x3F803000, 0xBF805000, 0x3F801001, 0x33000000, 0x33000001, 0x33C00000, 0x34200000, 0x387FE000, 0x477FEFFF, 0x477FF000, 0x3F000000, 0x3FC00000, 0x40200000,
    0x4F000000, 0xCF000000, 0x4F800000, 0x4EFFFFFF, 0x3F800001, 0x3F7FFFFF, 0xBF800001, 0x33800000, 0xB3800000, 0x7E007C01, 0x7D01FC00, 0x03FF0001, 0x84003C01]
def fvals():
    k = R.randrange(3)
    return [R.choice(HARD) if k == 0 or k == 1 and R.randrange(4) == 0 else fval() for _ in range(16)]
def nfp():
    k = R.randrange(17); d, n, m = R.randrange(16), R.randrange(16), R.randrange(16); D, N, M = (d & 1) << 6, (n & 1) << 7, (m & 1) << 5; d >>= 1; n >>= 1; m >>= 1; a, b = any_(), any_()
    if k < 7:
        f = R.choice([0, 1, 2, 3, 3, 4, 5, 6]); o = 0 if f == 4 else R.randrange(2)
        return [0xEE00 | (f & 4) << 5 | D | (f & 3) << 4 | n, d << 12 | 0xA00 | N | o << 6 | M | m]
    if k == 7: return [0xEEB0 | D | R.randrange(16), d << 12 | 0xA00 | R.randrange(16)]
    if k in (8, 9): return [0xEEB0 | D | R.choice([0, 1, 1, 2, 3, 4, 8, 12, 13]), d << 12 | 0xA40 | R.randrange(2) << 7 | M | m]
    if k == 10: return [0xEEB5 | D, d << 12 | 0xA40 | R.randrange(2) << 7, 0xEEF1, 0xFA10]
    if k == 11:
        t = R.randrange(2); f = R.randrange(1, 33 if t else 17); i = (32 if t else 16) - f; return [0xEEB0 | D | R.choice([10, 11, 14, 15]), d << 12 | 0xA40 | t << 7 | (i & 1) << 5 | i >> 1]
    if k == 12: return [0xEE00 | R.randrange(2) << 4 | n, a << 12 | 0xA10 | N]
    if k == 13:
        while b == a: b = any_()
        if R.randrange(2): return [0xEC40 | R.randrange(2) << 4 | b, a << 12 | 0xB10 | m]
        return [0xEC40 | R.randrange(2) << 4 | b, a << 12 | 0xA10 | (M if m < 7 else 0) | m]
    dbl = R.randrange(2); D = 0 if dbl else D; load = R.randrange(2); sd = d << 1 if dbl else d << 1 | D >> 6
    if k == 14: regs[a] = MEM + 28; return [0xED00 | R.randrange(2) << 7 | D | load << 4 | a, d << 12 | 0xA00 | dbl << 8 | R.randrange(7)]
    c = R.randrange(1, 17 - sd); c = c + 1 & ~1 if dbl else c; c = min(c, 16 - sd)
    if R.randrange(2): regs[a] = MEM; return [0xEC80 | D | R.randrange(2) << 5 | load << 4 | a, d << 12 | 0xA00 | dbl << 8 | c]
    regs[a] = MEM + 64; return [0xED20 | D | load << 4 | a, d << 12 | 0xA00 | dbl << 8 | c]
while len(recs) < N:
    regs[:] = [val() for _ in range(12)]; ap = R.getrandbits(5) << 27
    if FP: it = False; code = nfp()
    elif R.randrange(5) == 0:                          # IT blok sa jednom do tri instrukcije koje ne diraju memoriju
        it = True; cnt = R.randrange(1, 4); c = R.randrange(14); keep = list(regs); body = []; mask = 0
        for i in range(cnt):
            while 1:
                x = R.choice([n16, n32])()
                if regs == keep and x[0] & 0xF500 != 0xB100: break
                regs[:] = keep
            body += x
        bits = [R.randrange(2) for _ in range(cnt - 1)]
        for i, b in enumerate(bits): mask |= (c & 1 ^ b) << 3 - i
        mask |= 1 << 4 - cnt; code = [0xBF00 | c << 4 | mask] + body
    else: it = False; code = R.choice([n16, n32, n32])()
    code = code + [0x4770]; code += [0xBF00] * (10 - len(code)); assert len(code) == 10
    recs.append(struct.pack('<10H29I', *code, ap, *regs, *fvals())); codes.append(code)
def sh(*c, **k): return subprocess.run(c, check=True, capture_output=True, text=True, **k).stdout
o = f'{W}/okvir{seed}'; sh(T + 'gcc', '-c', HERE + '/test/okvir.S', '-o', o + '.o'); sh(T + 'ld', '-Ttext=0x08000000', o + '.o', '-o', o + '.elf'); sh(T + 'objcopy', '-O', 'binary', o + '.elf', o + '.bin')
sym = {l.split()[2]: int(l.split()[0], 16) for l in sh(T + 'nm', o + '.elf').splitlines() if len(l.split()) == 3}
img = bytearray(open(o + '.bin', 'rb').read()); assert sym['zapisi'] == 0x08000000 + len(img)
img += b''.join(recs); K = 400      # rezultata po delu, zbog 96 KB RAM-a
blocks = [(sym['zapisi'] + 136 * i, sym['zapisi'] + 136 * min(N, i + K), 184 * min(K, N - i)) for i in range(0, N, K)]
if BOARD and len(img) > 384 << 10: sys.exit('previse proba za fles')
b, L = f'{W}/slika{seed}', 184 * N; open(b + '.bin', 'wb').write(img)
print('nas:', sh('java' if 'JAVA' not in os.environ else os.environ['JAVA'], '-cp', HERE + '/out', 'Skripta', b + '.bin', b + '.nas', *[x for f, e, n in blocks for x in (f'{f:x}', f'{e:x}', str(n))]).strip())
P = IDE + 'nucleo.simulator_1.1.0'
open(b + '.repl', 'w').write('''flash: Memory.MappedMemory @ sysbus 0x08000000 { size: 0x400000 }
ram: Memory.MappedMemory @ sysbus 0x20000000 { size: 0x400000 }
nvic: IRQControllers.NVIC @ sysbus 0xE000E000 { -> cpu@0 }
cpu: CPU.CortexM @ sysbus { cpuType: "cortex-m4"; nvic: nvic }
''')
open(b + '.py', 'w').write(f'''import System
sb = self.Machine.SystemBus if hasattr(self, "Machine") else monitor.Machine.SystemBus
f = System.IO.FileStream("{b}.ren", System.IO.FileMode.Append)
d = sb.ReadBytes(0x20000000, sb.ReadDoubleWord(0x20017F10))
f.Write(d, 0, d.Length); f.Close()
''')
if os.path.exists(b + '.ren'): os.remove(b + '.ren')
open(b + '.resc', 'w').write(f'''mach create
machine LoadPlatformDescription @{b}.repl
sysbus LoadBinary @{b}.bin 0x08000000
cpu VectorTableOffset 0x08000000
cpu SP 0x20017E00
cpu PC {sym['start']}
emulation RunFor "00:00:00.001"
''' + ''.join(f'''sysbus WriteDoubleWord 0x20017F00 {e}
sysbus WriteDoubleWord 0x20017F10 {n}
sysbus WriteDoubleWord 0x20017F04 {f}
emulation RunFor "00:00:00.01"
include @{b}.py
''' for f, e, n in blocks) + 'quit\n')
pr = subprocess.run([P + '/renode/renode', '--disable-xwt', '--console', '--plain', '-e', f'include @{b}.resc'], cwd=P, stdin=subprocess.PIPE, capture_output=True, text=True, timeout=50)
if not os.path.exists(b + '.ren'): print(pr.stdout[-1500:], pr.stderr[-800:]); sys.exit(2)
out = {'nas': open(b + '.nas', 'rb').read(), 'renode': open(b + '.ren', 'rb').read()}; from collections import Counter
if BOARD: import ploca; ploca.flash(b + '.bin'); out['ploca'] = ploca.run(blocks, b)
names = ['APSR'] + [f'r{i}' for i in range(12)] + [f'mem{i}' for i in range(16)] + [f's{i}' for i in range(16)] + ['FPSCR']; total = 0
def dis(i):
    open(b + '.t', 'wb').write(struct.pack('<10H', *codes[i])); ds = []
    for l in sh(T + 'objdump', '-D', '-b', 'binary', '-marm', '-Mforce-thumb', b + '.t').splitlines()[7:]:
        f = l.split('\t')
        if len(f) > 2:
            if f[2].startswith('bx'): break
            ds.append(' '.join(f[2:]))
    return ' | '.join(ds)
for n1, n2 in [('nas', 'renode')] + BOARD * [('nas', 'ploca'), ('renode', 'ploca')]:
    x, y = out[n1], out[n2]; assert len(x) == len(y) == L, (n1, len(x), n2, len(y)); bad = 0; kinds = Counter()
    for i in range(N):
        p, q = (struct.unpack_from('<46I', z, 184 * i) for z in (x, y))
        if n2 == 'renode' or n1 == 'renode': p, q = ((z[0] & ~0xF0000,) + z[1:45] + (z[45] & 0xF0000000,) for z in (p, q))     # GE i zastavice gresaka Renode ne daje
        else: p, q = (z[:45] + (z[45] & 0xF0000000,) for z in (p, q))       # zbirne zastavice FPU-a ne racunamo
        if p == q: continue
        bad += 1; kinds[dis(i).split()[0] if bad < 60 else 'ostalo'] += 1
        if bad <= 8 and n1 == 'nas':
            j = [k for k in range(46) if p[k] != q[k]]; v = struct.unpack('<10H29I', recs[i])[23 if FP else 10:39 if FP else 23]
            print(dis(i), '|| ulaz', ' '.join(f'{z:x}' for z in v), '||', '; '.join(f'{names[k]} {n1}={p[k]:x} {n2}={q[k]:x}' for k in j[:4]))
    print(f'seme {seed}: {n1} / {n2}: {N} proba, razlika {bad}', dict(kinds.most_common(12)) if bad else ''); total += bad if n1 == 'nas' else 0
for e in ('bin', 'nas', 'ren', 'repl', 'py', 'resc', 't', 'go.bin', 'ram.bin'):
    if os.path.exists(f'{b}.{e}'): os.remove(f'{b}.{e}')
sys.exit(total > 0)

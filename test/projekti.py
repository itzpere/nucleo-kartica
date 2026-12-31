"""projekti.py <radni folder> <projekat.elf>...: isti klikovi u nas simulator i u stari (Renode), pa poredi LED diode, enkoder i promenljive."""
import os, random, subprocess, sys
S = sys.argv[1]; HERE = os.path.dirname(os.path.abspath(__file__)); HOME = os.path.expanduser('~/st/stm32cubeide_1.2.0'); MS = 6000
OLD = HOME + '/plugins/nucleo.simulator_1.1.0'
NM = subprocess.check_output(f'ls {HOME}/plugins/*gnu-tools-for-stm32.7*linux64*/tools/bin/arm-none-eabi-nm', shell=True, text=True).split()[0]
def one(elf):
    name = os.path.basename(elf)[:-4]; base = f'{S}/sc-{name}'
    vars_ = [l.split() for l in subprocess.check_output([NM, elf], text=True).splitlines()]
    vars_ = [(v[2], v[0]) for v in vars_ if len(v) == 3 and v[1] in 'BbDd' and v[2].split('.')[0] in ('broj', 'brojN', 'brojT', 'stanje', 'uBtnPressed', 'brojac', 'ubroj', 'uBrojac') and v[2] != 'uSysTime']
    R = random.Random(3); ev = []; t = 400; phase = 0
    while t < MS - 500:
        if R.randrange(2):
            for b in range(R.randrange(4)): ev += [(t, 'A', 6, 1), (t + 1, 'A', 6, 0)]; t += 2        # odskakanje
            ev += [(t, 'A', 6, 1), (t + R.choice([8, 60, 90]), 'A', 6, 0)]; t += 100
        else:
            up = R.random() < .7
            for k in range(4 * R.randrange(1, 4)):
                phase += 1 if up else -1; a, b = [(0, 0), (1, 0), (1, 1), (0, 1)][phase & 3]; ev += [(t, 'B', 4, a), (t, 'B', 5, b)]; t += 3
        t += R.randrange(50, 400)
    open(base + '.txt', 'w').write('\n'.join(' '.join(map(str, e)) for e in ev))
    subprocess.check_call([HOME + '/jre/bin/java', '-cp', HERE + '/../out', 'Scenario', elf, base + '.txt', base + '.nas', str(MS)] + [a for _, a in vars_])
    open(base + '.py', 'w').write(f'''import System
ev = {{}}
for l in open({base + '.txt'!r}):
    f = l.split(); ev.setdefault(int(f[0]), []).append((f[1], int(f[2]), f[3] == '1'))
m = monitor.Machine; bus = m.SystemBus; out = open({base + '.ren'!r}, 'w')
port = dict((p, m['sysbus.gpioPort' + p]) for p in 'AB')
def s(x): x = int(x); return x - (1 << 32) if x >> 31 else x
for ms in range({MS}):
    for p, pin, v in ev.get(ms, []): port[p].OnGPIO(pin, v); p == 'B' and m['sysbus.timer3'].Input(pin - 4, v)
    if ms == 3:      # inace takt tajmera prenosi prozor starog simulatora, a on ovde ne radi
        for t in '123': m['sysbus.timer' + t].Frequency = System.UInt64(84000000); m['sysbus.timer' + t].Clocked = True
    monitor.Parse('emulation RunFor "0.001"')
    row = [int(bus.ReadDoubleWord(0x40020014)) >> 8 & 3, int(bus.ReadDoubleWord(0x40020414)) >> 10 & 1, int(bus.ReadDoubleWord(0x40000424))] + [s(bus.ReadDoubleWord(a)) for a in {[int(a, 16) for _, a in vars_]}]
    out.write(','.join(map(str, row)) + '\\n')
out.close()
monitor.Parse('quit')
''')
    open(base + '.resc', 'w').write(f'logLevel 3\ninclude @simulator/start.resc\nsysbus LoadELF @{elf.replace(" ", chr(92) + " ")}\ncpu VectorTableOffset 0x08000000\ninclude @{base}.py\n')
    try: os.remove(base + '.ren')
    except OSError: pass
    return name, base, vars_, subprocess.Popen(['timeout', '70', './renode/renode', '--disable-xwt', '--console', '--plain', '-e', f'include @{base}.resc'], cwd=OLD, stdin=subprocess.PIPE, stdout=open(base + '.log', 'w'), stderr=subprocess.STDOUT)
for name, base, vars_, p in [one(e) for e in sys.argv[2:]]:
    p.wait()
    if not os.path.exists(base + '.ren'): print(name, 'Renode nije radio:', open(base + '.log').read()[-600:]); continue
    a, b = ([l.strip().split(',') for l in open(base + k)] for k in ('.nas', '.ren'))
    print(f'== {name}: {len(a)} / {len(b)} ms')
    for i, n in enumerate(['LED A8,A9', 'LED B10', 'TIM3->CNT'] + [v for v, _ in vars_]):
        ch = []
        for z in (a, b): ch.append([(t, z[t][i]) for t in range(1, len(z)) if z[t][i] != z[t - 1][i]])
        same = [v for _, v in ch[0]] == [v for _, v in ch[1]]
        off = max([abs(x[0] - y[0]) for x, y in zip(*ch)] or [0])
        k = next((k for k, (x, y) in enumerate(zip(*ch)) if x[1] != y[1]), min(map(len, ch)))
        print(f'  {n:18} promena {len(ch[0])}/{len(ch[1])} ' + (f'isti redosled, najvise {off} ms razlike' if same else f'RAZLIKA od {k}: {ch[0][k-1:k+3]} / {ch[1][k-1:k+3]}'))

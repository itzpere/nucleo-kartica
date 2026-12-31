#!/usr/bin/env python3
"""Live Expressions bez prozora: drugi GDB cita dok prvi drzi program u radu. uzivo.py mh75-2023.elf"""
import glob, os, re, subprocess, sys, time
here = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
ide = os.environ.get('CUBEIDE', os.path.expanduser('~/st/stm32cubeide_1.2.0'))
sim = subprocess.Popen([ide + '/jre/bin/java', '-cp', here + '/out', 'Debager', sys.argv[1], '9', 'uzivo'], stdout=subprocess.PIPE, text=True, stdin=subprocess.DEVNULL)
port, reader = sim.stdout.readline().split()
def gdb(): return subprocess.Popen([glob.glob(ide + '/plugins/*gnu-tools-for-stm32*/tools/bin/arm-none-eabi-gdb')[0], '-q', '-nx', '--interpreter=mi2', sys.argv[1]],
                                   env=dict(os.environ, LD_LIBRARY_PATH=here + '/lib-linux'), stdin=subprocess.PIPE, stdout=subprocess.PIPE, stderr=subprocess.STDOUT, text=True)
def ask(g, s):
    g.stdin.write('7' + s + '\n'); g.stdin.flush()
    for l in g.stdout:
        if l.startswith('7^'): return l.strip()
a, b = gdb(), gdb()
ask(a, '-target-select remote 127.0.0.1:' + port); ask(a, '-exec-continue'); time.sleep(1)
print(ask(b, '-target-select remote 127.0.0.1:' + reader))
izrazi = ['uSysTime', 'ubroj', 'TIM3->CNT', 'TIM2->ARR', 'htim2', 'taster_1ms::uBrojac', 'uSysTime / 1000', 'nepostoji']
for i, e in enumerate(izrazi): print('%-22s %s' % (e, ask(b, '-var-create v%d * "%s"' % (i, e))[:150]))
def cita(i): return ask(b, '-var-update 1 v%d' % i) and int(re.search(r'value="(\d+)', ask(b, '-var-evaluate-expression v%d' % i)).group(1))
x = cita(0); time.sleep(1); y = cita(0); t = time.time(); [cita(0) for _ in range(200)]; t = (time.time() - t) / 200
print('uSysTime za 1 s: +%d, jedno citanje %.1f ms' % (y - x, t * 1000))
ask(b, '-var-assign v1 9'); ask(b, '-exec-continue')      # citac ne sme nista da promeni
a.kill(); b.kill(); kraj = sim.stdout.read(); print(kraj); ok = 950 < y - x < 1100 and 'ubroj = 1' in kraj
print('uzivo:', 'ok' if ok else 'GRESKA'); sys.exit(not ok)

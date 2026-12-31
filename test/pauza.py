#!/usr/bin/env python3
"""Pauza usred beskonacnog cekanja, izlazak iz njega i nagli prekid veze: pauza.py greska0.elf"""
import glob, os, signal, subprocess, sys, time
here = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
ide = os.environ.get('CUBEIDE', os.path.expanduser('~/st/stm32cubeide_1.2.0'))
red = 1 + next(i for i, l in enumerate(open(here + '/test/greske.c')) if '// CEKANJE' in l)
sim = subprocess.Popen([ide + '/jre/bin/java', '-cp', here + '/out', 'Debager', sys.argv[1], '9'], stdout=subprocess.PIPE, text=True, stdin=subprocess.DEVNULL)
port = sim.stdout.readline().strip()
gdb = subprocess.Popen([glob.glob(ide + '/plugins/*gnu-tools-for-stm32*/tools/bin/arm-none-eabi-gdb')[0], '-q', '-nx', sys.argv[1]],
                       env=dict(os.environ, LD_LIBRARY_PATH=here + '/lib-linux'), stdin=subprocess.PIPE, stdout=subprocess.PIPE, stderr=subprocess.STDOUT, text=True)
def kaze(s): gdb.stdin.write(s + '\n'); gdb.stdin.flush()
kaze('set confirm off\ntarget remote 127.0.0.1:%s\nbreak greske.c:%d\ncontinue\nnext\nnext\nnext' % (port, red)); time.sleep(3)
gdb.send_signal(signal.SIGINT); time.sleep(1)                       # prvi next prodje cekanje zastavice iz prekida; treci stoji u for (;;)
kaze('frame\nset var nula = 77\ncontinue'); time.sleep(1.5)
gdb.kill(); out = gdb.stdout.read(); stanje = sim.stdout.read()      # CubeIDE se srusio usred Debug-a
print(out + '--- simulator\n' + stanje)
ok = 'SIGINT' in out and 'nula = 1;' in out and 'nula = 77' in stanje and 'null | null' in stanje      # posle prekida veze radi dalje
print('pauza:', 'ok' if ok else 'GRESKA'); sys.exit(not ok)

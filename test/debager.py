#!/usr/bin/env python3
"""Pravi ARM GDB iz CubeIDE-a na nasem serveru: debager.py program.elf naredbe.gdb [sekundi]. Ispise razgovor i stanje simulatora."""
import glob, os, subprocess, sys
here = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
ide = os.environ.get('CUBEIDE', os.path.expanduser('~/st/stm32cubeide_1.2.0'))
elf, script, sec = sys.argv[1], sys.argv[2], sys.argv[3] if len(sys.argv) > 3 else '8'
sim = subprocess.Popen([ide + '/jre/bin/java', '-Dnucleo.gdb=1', '-cp', here + '/out', 'Debager', elf, sec], stdout=subprocess.PIPE, stderr=open('/dev/null' if len(sys.argv) < 5 else sys.argv[4], 'w'), text=True, stdin=subprocess.DEVNULL)
port = sim.stdout.readline().strip()
gdb = glob.glob(ide + '/plugins/*gnu-tools-for-stm32*/tools/bin/arm-none-eabi-gdb')[0]
r = subprocess.run([gdb, '-q', '-nx', '-batch', '-ex', 'set pagination off', '-ex', 'set confirm off', '-ex', 'target remote 127.0.0.1:' + port, '-x', script, elf],
                   env=dict(os.environ, LD_LIBRARY_PATH=here + '/lib-linux'), stdin=subprocess.DEVNULL, stdout=subprocess.PIPE, stderr=subprocess.STDOUT, text=True, timeout=50)
print(r.stdout + '--- simulator\n' + sim.stdout.read())

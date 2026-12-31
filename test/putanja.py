#!/usr/bin/env python3
"""Projekat u folderu sa nasim slovima: GDB posle zamene putanje (Debag.plainPath) mora da nadje fajl i breakpoint. putanja.py privremeni_folder"""
import glob, os, subprocess, sys
here = os.path.dirname(os.path.dirname(os.path.abspath(__file__))); ide = os.environ.get('CUBEIDE', os.path.expanduser('~/st/stm32cubeide_1.2.0'))
bin = glob.glob(ide + '/plugins/*gnu-tools-for-stm32*/tools/bin')[0] + '/arm-none-eabi-'
p = sys.argv[1] + '/Žuti čačkavi đak ćšž'; os.makedirs(p + '/Debug'); os.makedirs(p + '/Src')
open(p + '/Src/main.c', 'w').write('int x;\nint main(void) {\n  x = 1;\n  return x;\n}\n')
subprocess.run([bin + 'gcc', '-mcpu=cortex-m4', '-mthumb', '-g3', '-nostdlib', '-Wl,-emain', '../Src/main.c', '-o', 'a.elf'], cwd=p + '/Debug', check=True)
r = subprocess.run([bin + 'gdb', '-q', '-nx', '--interpreter=mi2', p + '/Debug/a.elf'], cwd=p + '/Debug', capture_output=True, text=True, errors='replace', timeout=20, env=dict(os.environ, LD_LIBRARY_PATH=here + '/lib-linux', LC_ALL='C.UTF-8'),
    input=f'list main\ncd /\nset substitute-path "{p}/Debug/.." "/nucleo-projekat"\nset substitute-path "{p}" "/nucleo-projekat"\n-file-list-exec-source-file\n-break-insert /nucleo-projekat/Src/main.c:3\n').stdout
ok = r.count('fullname="/nucleo-projekat/Src/main.c"') == 2
print(r if not ok else '', 'putanja:', 'ok' if ok else 'GRESKA'); sys.exit(not ok)

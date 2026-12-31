#!/usr/bin/env python3
"""Prevede greske.c za svaku gresku i proveri poruku: greske.py privremeni_folder"""
import glob, os, re, subprocess, sys
from concurrent.futures import ThreadPoolExecutor
here = os.path.dirname(os.path.abspath(__file__)); out = sys.argv[1]
ide = os.environ.get('CUBEIDE', os.path.expanduser('~/st/stm32cubeide_1.2.0'))
gcc = glob.glob(ide + '/plugins/*gnu-tools-for-stm32*/tools/bin/arm-none-eabi-gcc')[0]
src = open(here + '/greske.c').read().split('\n')
row = lambda t: next(i for i, l in enumerate(src, 1) if '// ' + t in l)
want = {0: ['null | null | [Takt je 16 MHz umesto 84, pa su sva vremena drugačija.]', 'stanje = KRAJ (7)', 'mali = -5', 'veliki = 65535', 'broj = 1.5', 'pritisnut = true', 'niz = {1, -2, 3, 4}', "slovo = 65 'A'", 'poziva  (brojac) = 42', 'dugo = -7'],
  1: ['pokazivača koji je 0', f'red {row("RED1")}'], 2: ['nema memorije', f'red {row("RED2")}'], 3: ['pokazivača koji nije podešen', f'red {row("RED3")}'], 4: ['flash (const)', f'red {row("RED4")}'],
  5: ['deli nulom', f'red {row("RED5")}'], 6: ['prekid TIM2', 'TIM2_IRQHandler'], 7: ['zaglavio u prekidu', 'funkcija sat'], 8: ['Error_Handler', f'red {row("RED8")}'], 9: ['Stek je pun', 'funkcija dubina'], 10: ['nema memorije', f'red {row("RED10")}']}
def one(n):
    f = f'{out}/greska{n}.elf'
    subprocess.run([gcc, '-mcpu=cortex-m4', '-mthumb', '-mfpu=fpv4-sp-d16', '-mfloat-abi=hard', '-O0', '-g3', '-w', '-nostdlib', f'-DKOJA={n}', '-T', here + '/greske.ld', here + '/greske.c', '-o', f, '-lgcc'], check=True)
    r = subprocess.run([ide + '/jre/bin/java', '-cp', os.path.dirname(here) + '/out', 'Debager', f, '3'], capture_output=True, text=True).stdout
    bad = [w for w in want[n] if w not in r]
    return f'{n}: {"dobro" if not bad else "PAD, nema " + str(bad)}  {r.splitlines()[1] if not bad else r}'
print('\n'.join(ThreadPoolExecutor(6).map(one, want)))

"""Veza sa pravom Nucleo plocom preko CubeProgrammer-a iz CubeIDE-a. Bira plocu po serijskom broju, da ne dirne nijednu drugu."""
import glob, os, re, subprocess
def _cmd(*a):
    cli = glob.glob(os.path.expanduser('~/st/stm32cubeide_1.2.0/plugins/*cubeprogrammer.linux64*/tools/bin/STM32_Programmer_CLI'))[0]
    host = ['distrobox-host-exec'] if os.path.exists('/run/.containerenv') else []
    p = subprocess.run([*host, cli, '-c', 'port=SWD', *([f'sn={SN}'] if SN else []), *a], stdin=subprocess.DEVNULL, capture_output=True, text=True, timeout=90)
    o = re.sub(r'\x1b\[[0-9;]*m', '', p.stdout)
    if p.returncode or 'Error' in o: raise SystemExit('ploca: ' + o[-700:])
    return o
SN = os.environ.get('NUCLEO_SN', '')
def flash(path): _cmd('-w', path, '0x08000000', '-v', '-rst')
def run(blocks, tmp):
    """blocks: (pocetak, kraj, bajtova). Program sam ceka da se IDI upise; citanje ide dok radi, bez zaustavljanja."""
    out = b''
    for first, end, size in blocks:
        _cmd('mode=HOTPLUG', '-w32', '0x20017F00', hex(end), hex(first))
        for _ in range(40):
            o = _cmd('mode=HOTPLUG', '-u', '0x20017F04', '4', tmp + '.go.bin')
            if open(tmp + '.go.bin', 'rb').read() == bytes(4): break
        else: raise SystemExit('ploca: program se nije zavrsio')
        if os.path.exists(tmp + '.ram.bin'): os.remove(tmp + '.ram.bin')
        _cmd('mode=HOTPLUG', '-u', '0x20000000', str(size), tmp + '.ram.bin'); out += open(tmp + '.ram.bin', 'rb').read()
    return out

#!/bin/bash
# Prevodi sve u out/, i jos jednom prema Windows SWT-u, da se odmah vidi ako nesto postoji samo na Linuxu.
# Pokrece se iz bilo kog foldera; koristi JDK 8 iz distrobox-a mehatronika-dev i dodatke iz CubeIDE-a.
cd "$(dirname "$(readlink -f "$0")")" && mkdir -p out || exit
if ! command -v javac >/dev/null; then      # nije u distrobox-u: udji u njega, pa i iz drugog
	E=(distrobox enter mehatronika-dev -- "$PWD/build.sh"); [ -e /run/.containerenv ] && E=(distrobox-host-exec "${E[@]}")
	exec "${E[@]}" </dev/null
fi
P=${CUBEIDE:-$HOME/st/stm32cubeide_1.2.0}/plugins
CP=$(ls $P/org.eclipse.{ui.workbench,jface,core.runtime,core.jobs,core.commands,core.resources,equinox.common,equinox.preferences,equinox.registry,osgi,ui,ui.ide,debug.core,debug.ui,cdt.dsf,cdt.dsf.gdb,cdt.debug.core,cdt.core,launchbar.core}_*.jar $P/com.st.stm32cube.ide.mcu.debug.launch_*.jar | tr '\n' ':')
javac -Xlint:all,-options,-classfile,-path,-processing -source 8 -target 8 -encoding UTF-8 -cp "$CP$(ls $P/org.eclipse.swt.gtk*.jar)" -d out $(find src test -name '*.java') || exit
W=$(mktemp -d); javac -Xlint:none -nowarn -source 8 -target 8 -encoding UTF-8 -cp "$CP$(ls lib-win/*.jar)" -d "$W" $(find src -name '*.java') 2>&1 | grep -v bootstrap; rm -r "$W"

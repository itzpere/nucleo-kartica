#!/bin/bash
# Sve provere jednom komandom:  test/sve.sh          (oko pola minuta)
# I na pravoj ploci bez shielda: test/sve.sh ploca    (brise program na njoj; NUCLEO_SN=serijski broj ako ima vise ST-LINK-ova)
cd "$(dirname "$(readlink -f "$0")")/.." || exit
I=${CUBEIDE:-$HOME/st/stm32cubeide_1.2.0}; export JAVA=$I/jre/bin/java; W=$(mktemp -d); E=test/elf
./build.sh > "$W/build" 2>&1; grep -E 'error|warning: \[' "$W/build" && { echo "NE PREVODI SE"; exit 1; }
names=()
run() { local n=$1; shift; names+=("$n"); { timeout 110 "$@" > "$W/$n" 2>&1; echo $? > "$W/$n.kod"; } & }
j() { run "$1" "$JAVA" -cp out "${@:2}"; }
j periferije Periferije $RANDOM
j preskakanje Isto $E/mh75-2023.elf $E/Test1.elf $E/test2.elf $E/test3.elf
j prekidi Prekidi $E/zab.elf
j ploca Ploca $E/mh75-2023.elf $E/zab.elf
j lom Lom $E/mh75-2023.elf $RANDOM
j izmereno Provera $E/provera.elf ../provera-ploce/ploca-bez-shielda.txt
run greske sh -c "python3 test/greske.py '$W' && python3 test/pauza.py '$W/greska0.elf'"
run uzivo python3 test/uzivo.py $E/mh75-2023.elf
run putanja python3 test/putanja.py "$W"
run debager python3 test/debager.py $E/mh75-2023.elf test/debager.gdb
wait
if [ -d "$I/plugins/nucleo.simulator_1.1.0" ]; then for v in "" fpu; do run "renode$v" python3 test/uporedi.py "$W" $((RANDOM + 1000)) 2000 $v; done; cp $E/{mh75-2023,Test1,test2,test3}.elf "$W/"; run projekti python3 test/projekti.py "$W" "$W"/{mh75-2023,Test1,test2,test3}.elf; else echo "(Renode-a nema: preskacem poredjenje sa njim)"; fi
wait
if [ "$1" = ploca ]; then      # jedna ploca, pa jedno po jedno
	run ploca-instrukcije python3 test/uporedi.py "$W" $RANDOM 2000 ploca; wait
	run ploca-fpu python3 test/uporedi.py "$W" $RANDOM 2000 fpu ploca; wait
	for k in brojac ulaz exti; do run "ploca-$k" python3 test/skripta.py "$W" $RANDOM 250 $k; wait; done
fi
bad=0
for n in "${names[@]}"; do
	if [ "$(cat "$W/$n.kod")" != 0 ] || grep -qE 'PAD|LOSE|RAZLIKA|GRESKA|Exception|Traceback' "$W/$n"; then bad=1; echo "✗ $n"; tail -12 "$W/$n" | cut -c1-700; else echo "✓ $n: $(grep -v '^$' "$W/$n" | tail -1 | cut -c1-150)"; fi
done
rm -r "$W"; [ $bad = 0 ] && echo "SVE PROLAZI" || echo "IMA GRESAKA"; exit $bad

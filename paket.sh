#!/bin/bash
# Pravi paket/ (p2 repozitorijum) i nucleo-kartica.zip: isti fajl za Windows i Linux.
cd "$(dirname "$(readlink -f "$0")")" || exit
./build.sh || exit 1
I=${CUBEIDE:-$HOME/st/stm32cubeide_1.2.0}; T=$(mktemp -d); V=$(sed -n 's/^Bundle-Version: //p' dodatak/META-INF/MANIFEST.MF | tr -d '\r')
mkdir -p "$T/src/plugins/b" "$T/src/features/f" && cp -r dodatak/* out/cip out/ploca out/prozor out/dodatak "$T/src/plugins/b/" && cp -r lib-linux "$T/src/plugins/b/linux"
( cd "$T/src/plugins" && python3 - "$V" <<'P'
import os, sys, zipfile
v = sys.argv[1]
def jar(out, root):
    with zipfile.ZipFile(out, 'w', zipfile.ZIP_DEFLATED) as z:
        files = sorted(os.path.relpath(os.path.join(d, f), root) for d, _, n in os.walk(root) for f in n)
        for f in sorted(files, key=lambda f: f != 'META-INF/MANIFEST.MF'): z.write(os.path.join(root, f), f)
jar(f'nucleo.kartica_{v}.jar', 'b')
open('../features/f/feature.xml', 'w', encoding='utf-8').write(f'''<?xml version="1.0" encoding="UTF-8"?>
<feature id="nucleo.kartica.feature" label="Nucleo kartica" version="{v}" provider-name="Mehatronika">
   <description>Nucleo F401RE i ispitni shield u kartici pored koda.</description>
   <plugin id="nucleo.kartica" download-size="0" install-size="0" version="{v}" unpack="false"/>
</feature>
''')
jar(f'../features/nucleo.kartica.feature_{v}.jar', '../features/f')
open('../category.xml', 'w', encoding='utf-8').write(f'''<?xml version="1.0" encoding="UTF-8"?>
<site><feature url="features/nucleo.kartica.feature_{v}.jar" id="nucleo.kartica.feature" version="{v}"><category name="nucleo"/></feature><category-def name="nucleo" label="Nucleo kartica"/></site>
''')
P
) && rm -r "$T/src/plugins/b" "$T/src/features/f"
run() { "$I/jre/bin/java" -jar "$I"/plugins/org.eclipse.equinox.launcher_*.jar -nosplash -configuration "file:$T/cfg" -data "$T/ws" -application "$@" 2>&1 | grep -vi "gtk-message"; }
mkdir -p "$T/cfg" && cp -r "$I/configuration/config.ini" "$I/configuration/org.eclipse.equinox.simpleconfigurator" "$T/cfg/"
R=$(python3 -c 'import pathlib,sys; print(pathlib.Path(sys.argv[1]).as_uri())' "$T/repo")
run org.eclipse.equinox.p2.publisher.FeaturesAndBundlesPublisher -metadataRepository "$R" -artifactRepository "$R" -source "$T/src" -compress -publishArtifacts
run org.eclipse.equinox.p2.publisher.CategoryPublisher -metadataRepository "$R" -categoryDefinition "file:$T/src/category.xml" -compress
sed 's/$/\r/' dodatak-uputstvo.txt > "$T/repo/UPUTSTVO.txt"      # CRLF, zbog Notepad-a na Windowsu
rm -f nucleo-kartica.zip && (cd "$T/repo" && python3 -m zipfile -c "$OLDPWD/nucleo-kartica.zip" *) && python3 -m zipfile -l nucleo-kartica.zip
rm -r "$T"

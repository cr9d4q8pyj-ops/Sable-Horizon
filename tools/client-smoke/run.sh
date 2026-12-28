#!/bin/bash
# Isolated, offline singleplayer smoke test. Launches a visible dev client and creates a fresh flat world.
set -eu
cd "$(dirname "$0")/../.."
base=$PWD
lab=$(mktemp -d "${TMPDIR:-/tmp}/horizon-linker-XXXXXX")
echo "Client test folder $lab"
mkdir -p "$lab/tools" "$lab/runtime/client" "$lab/artifacts"
cp -R source dependencies "$lab/"
cp tools/dev.py "$lab/tools/"
cp tools/client-smoke/OrbitWorldTest.java "$lab/source/src/main/java/com/vicoleagues/sablehorizon/client/"
cd "$lab"
cat > runtime/client/options.txt <<'OPTIONS'
guiScale:2
onboardAccessibility:false
soundCategory_music:0.0
renderDistance:5
simulationDistance:5
pauseOnLostFocus:false
tutorialStep:none
lang:zh_cn
OPTIONS
python3 tools/dev.py --offline runClient -Pstandalone > client.log 2>&1
grep 'ORBIT TEST' client.log > client-box.log
grep -q 'Corner:' client-box.log
grep -Eq 'Marks:\[L;-?[0-9]+L,-?[0-9]+L\]' client-box.log
for result in '-2 false' '-1 true' '1 true' '2 false'; do
    grep -Fq "ORBIT TEST enabled $result" client-box.log
done
for tick in 111 119 148 168 180; do test -s "runtime/client/box$tick.png"; done
cp client-box.log runtime/client/box*.png "$base/artifacts/"
echo "Orbit box selection verified"

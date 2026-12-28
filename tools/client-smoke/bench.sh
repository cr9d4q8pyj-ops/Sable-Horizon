#!/bin/bash
set -eu
cd "$(dirname "$0")/../.."
base=$PWD
world=${1:?Specify a saved world copy}
label=${2:-release}
lab=$(mktemp -d "${TMPDIR:-/tmp}/horizon-bench-XXXXXX")
out="$base/artifacts/bench-$label"
mkdir -p "$lab/tools" "$lab/runtime/client/saves" "$lab/artifacts" "$out"
cp -R source dependencies "$lab/"
cp -R "$world" "$lab/runtime/client/saves/Replay"
cp tools/dev.py "$lab/tools/"
python3 tools/client-smoke/packaged.py "$base" "$lab" withFlightControl PerformanceTest
cd "$lab"
cat > runtime/client/options.txt <<OPTIONS
guiScale:3
onboardAccessibility:false
soundCategory_music:0.0
renderDistance:10
simulationDistance:8
maxFps:60
enableVsync:true
pauseOnLostFocus:false
tutorialStep:none
lang:zh_cn
OPTIONS
python3 tools/dev.py --offline runClient -PwithFlightControl > "$out/client.log" 2>&1
grep 'BENCH frames=' "$out/client.log"
cp runtime/client/jet-{580,608,611,650}.png "$out/"

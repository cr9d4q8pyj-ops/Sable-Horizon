#!/bin/bash
set -eu
cd "$(dirname "$0")/.."
base=$PWD
world=${1:?Specify a source world to copy}
log=replay
if [ "${2:-}" = resume ]; then log=replay-resume; fi
lab=$(mktemp -d "${TMPDIR:-/tmp}/horizon-replay-XXXXXX")
mkdir -p "$lab/tools" "$lab/runtime/gametest" "$lab/artifacts"
cp -R source dependencies "$lab/"
cp tools/dev.py "$lab/tools/"
cp -R "$world" "$lab/runtime/gametest/world"
cp runtime/gametest/server.properties "$lab/runtime/gametest/"
python3 tools/client-smoke/packaged.py "$base" "$lab" withFlightControl RouteReplay
if [ "$log" = replay-resume ]; then
   sed -i '' 's/RESUME_PAUSED=false/RESUME_PAUSED=true/' "$lab/source/src/probe/java/RouteReplay.java"
fi
mkdir -p "$lab/source/src/probe/resources/data"
cp -R source/src/gametest/resources/data/sablehorizon_restart "$lab/source/src/probe/resources/data/"
cd "$lab"
python3 tools/dev.py --offline runGameTestServer -PwithFlightControl -PtestNamespaces=sablehorizon_restart > "$base/artifacts/$log.log" 2>&1
grep 'REPLAY passed' "$base/artifacts/$log.log"

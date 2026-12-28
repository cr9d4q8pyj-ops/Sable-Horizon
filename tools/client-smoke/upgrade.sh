#!/bin/bash
set -eu
cd "$(dirname "$0")/../.."
base=$PWD
old="../Sable Horizon 0.7.1/runtime/gametest/world"
lab=$(mktemp -d "${TMPDIR:-/tmp}/horizon-upgrade-XXXXXX")
mkdir -p "$lab/tools" "$lab/runtime/gametest" "$lab/artifacts"
cp -R source dependencies "$lab/"
cp tools/dev.py "$lab/tools/"
cp -R "$old" "$lab/runtime/gametest/world"
cp "../Sable Horizon 0.7.1/runtime/gametest/server.properties" "$lab/runtime/gametest/"
legacy=$(mktemp -d "${TMPDIR:-/tmp}/horizon-legacy-XXXXXX")
cp -R "$lab/." "$legacy/"
python3 tools/client-smoke/packaged.py "$base" "$legacy" withFlightControl LegacyFixture
cp "../Sable Horizon 0.7.1/mods/sablehorizon-1.21.1-0.7.1.jar" "$legacy/dependencies/candidate.jar"
mkdir -p "$legacy/source/src/probe/resources/data"
cp -R source/src/gametest/resources/data/sablehorizon_restart "$legacy/source/src/probe/resources/data/"
(cd "$legacy" && python3 tools/dev.py --offline runGameTestServer -PwithFlightControl -PtestNamespaces=sablehorizon_restart > "$base/artifacts/legacy.log" 2>&1)
mv "$lab/runtime/gametest/world" "$lab/original"
cp -R "$legacy/runtime/gametest/world" "$lab/runtime/gametest/world"
cp "$lab/runtime/gametest/world/data/sablehorizon_navigation.dat" "$lab/runtime/gametest/before.dat"
python3 tools/client-smoke/packaged.py "$base" "$lab" withFlightControl UpgradeTest
mkdir -p "$lab/source/src/probe/resources/data"
cp -R source/src/gametest/resources/data/sablehorizon_restart "$lab/source/src/probe/resources/data/"
cd "$lab"
for stage in upgrade reopen; do
  python3 tools/dev.py --offline runGameTestServer -PwithFlightControl -PtestNamespaces=sablehorizon_restart > "$base/artifacts/$stage.log" 2>&1
  grep 'UPGRADE passed' "$base/artifacts/$stage.log"
done

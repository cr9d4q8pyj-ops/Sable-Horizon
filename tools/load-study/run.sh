#!/bin/bash
set -eu
cd "$(dirname "$0")/../.."
base=$PWD
lab="$base/artifacts/load-study/lab"
mkdir -p "$lab/runtime/gametest" "$lab/tools"
cp tools/dev.py "$lab/tools/"
cp -R dependencies source "$lab/"
cp tools/load-study/PilotFlightTests.java "$lab/source/src/gametest/java/com/vicoleagues/sablehorizon/gametest/"
if [ "${LIMIT_TEST:-0}" = 1 ]; then python3 tools/load-study/limit.py; fi
cd "$lab"
for trial in "$@"; do
  python3 tools/dev.py --offline runGameTestServer -PwithFlightControl -PfreshGameTests -PtestNamespaces=sablehorizon_v080 > "../$trial.log" 2>&1 || { tail -20 "../$trial.log"; exit 1; }
  for rig in base offset heavy; do cp runtime/gametest/$rig.csv "../$trial-$rig.csv"; done
done

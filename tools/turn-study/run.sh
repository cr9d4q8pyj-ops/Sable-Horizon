#!/bin/bash
set -eu
if [ "$#" -eq 0 ]; then set -- final1 final2 final3; fi
cd "$(dirname "$0")/../.."
base="$PWD"
lab="$base/artifacts/turn-study/lab"
mkdir -p "$lab"/{runtime/gametest,tools}
cp tools/dev.py "$lab/tools/"
cp -R dependencies "$lab/"
python3 tools/turn-study/prepare.py "$lab"
cd "$lab"
for trial in "$@"; do
  python3 tools/dev.py --offline runGameTestServer -PwithFlightControl -PfreshGameTests -PtestNamespaces=sablehorizon_v080 > "../$trial.log" 2>&1 || { tail -30 "../$trial.log"; exit 1; }
  cp runtime/gametest/turn.csv "../$trial.csv"
done
cd "$base"
python3 tools/turn-study/analyze.py "$@"

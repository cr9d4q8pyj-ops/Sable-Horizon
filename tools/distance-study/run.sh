#!/bin/bash
set -eu
if [ "$#" -eq 0 ]; then set -- run1 run2 run3 step1 step4 raw; fi
cd "$(dirname "$0")/../.."
base="$PWD"
lab="$base/artifacts/distance-study/lab"
mkdir -p "$lab"/{runtime/gametest,tools}
cp tools/dev.py "$lab/tools/"
cp -R dependencies "$lab/"

cd "$lab"
for trial in "$@"; do
  (cd "$base" && python3 tools/distance-study/prepare.py "$lab" "$trial")
  steps=2
  case "$trial" in step1) steps=1;; step4) steps=4;; esac
  mkdir -p runtime/gametest/config
  echo "sub_level_substeps_per_tick = $steps" > runtime/gametest/config/sable-server.toml
  python3 tools/dev.py --offline runGameTestServer -PwithFlightControl -PfreshGameTests -PtestNamespaces=sablehorizon_v080 > "../$trial.log" 2>&1 || { tail -30 "../$trial.log"; exit 1; }
  grep -q "^sub_level_substeps_per_tick = $steps$" runtime/gametest/config/sable-server.toml
  cp runtime/gametest/distance.csv "../$trial.csv"
done
cd "$base"
if [ "$*" = "run1 run2 run3 step1 step4 raw" ]; then python3 tools/distance-study/analyze.py; fi

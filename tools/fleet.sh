#!/bin/bash
set -eu
cd "$(dirname "$0")/.."
for size in 1 2 10; do
    python3 tools/dev.py --offline runGameTestServer -Pstandalone -PfreshGameTests -PtestNamespaces=sablehorizon_fleet "-Pfleet=$size" > "artifacts/fleet-$size.log" 2>&1
    grep 'FLEET docked' "artifacts/fleet-$size.log"
done

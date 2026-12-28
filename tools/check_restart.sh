#!/bin/bash
set -eu
cd "$(dirname "$0")/.."
base=$PWD
lab=$(mktemp -d "${TMPDIR:-/tmp}/horizon-restart-XXXXXX")
mkdir -p "$lab/tools" "$lab/runtime/gametest"
cp tools/dev.py "$lab/tools/"
cp -R source dependencies "$lab/"
cd "$lab"
mkdir -p excluded
for file in dependencies/mods/create_flight_control-*.jar; do if [ -f "$file" ]; then mv "$file" excluded/; fi; done
for stage in write read; do
    set --
    if [ "$stage" = write ];then set -- -PfreshGameTests;fi
    python3 tools/dev.py --offline runGameTestServer -Pstandalone "-PrestartStage=$stage" "$@" -PtestNamespaces=sablehorizon_restart > "$base/artifacts/restart-$stage.log" 2>&1 || { tail -10 "$base/artifacts/restart-$stage.log";exit 1; }
done

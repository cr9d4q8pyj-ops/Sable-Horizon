#!/bin/bash
set -eu
cd "$(dirname "$0")/.."
python3 tools/dev.py --offline dist -PwithFlightControl > artifacts/build_release.log 2>&1
cp artifacts/dist/sablehorizon-1.21.1-0.8.0.jar mods/
python3 tools/dev.py --offline dist -Pstandalone > artifacts/build_releases.log 2>&1
cp artifacts/dist/sablehorizon-standalone-1.21.1-0.8.0.jar standalone/
shasum -a 256 mods/*.jar standalone/*.jar > SHA256SUMS.txt

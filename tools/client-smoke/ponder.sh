#!/bin/bash
set -eu
cd "$(dirname "$0")/../.."
base=$PWD
lang=${1:-zh_cn}
profile=${2:-standalone}
case "$profile" in standalone|withFlightControl|nativeProbe) ;; *) exit 2 ;; esac
case "$lang" in zh_cn|en_us) ;; *) exit 2 ;; esac
lab=$(mktemp -d "${TMPDIR:-/tmp}/horizon-ponder-XXXXXX")
echo "Ponder test folder $lab"
out="$base/artifacts/jar-ponder-$lang-$profile"
mkdir -p "$lab/tools" "$lab/runtime/client" "$lab/artifacts" "$out"
cp -R source dependencies "$lab/"
cp tools/dev.py "$lab/tools/"
python3 tools/client-smoke/packaged.py "$base" "$lab" "$profile" PonderTest
cd "$lab"
cat > runtime/client/options.txt <<OPTIONS
guiScale:3
onboardAccessibility:false
soundCategory_music:0.0
renderDistance:5
simulationDistance:5
pauseOnLostFocus:false
tutorialStep:none
lang:$lang
OPTIONS
python3 tools/dev.py --offline runClient "-P$profile" > "$out/client.log" 2>&1
grep 'LESSON' "$out/client.log"
grep -q 'LESSON passed' "$out/client.log"
if grep -Eq "Ponder schematic missing|ERROR.*Ponder/" "$out/client.log";then exit 1;fi
cp runtime/client/scene-*.png "$out/"

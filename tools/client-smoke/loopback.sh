#!/bin/bash
set -eu
cd "$(dirname "$0")/../.."
base=$PWD
profile=${1:-standalone}
case "$profile" in
 standalone|nativeProbe|withFlightControl) probe=LoopbackTest ;;
 baseline) probe=SableBaseline ;;
 *) exit 2 ;;
esac
out="$base/artifacts/pair-$profile"
mkdir -p "$out"
lab=$(mktemp -d "${TMPDIR:-/tmp}/horizon-pair-XXXXXX")
echo "$lab"
port=$(python3 -c 'import socket;s=socket.socket();s.bind(("127.0.0.1",0));print(s.getsockname()[1])')
run_client(){
 local dir="$lab/$1"
 mkdir -p "$dir/tools" "$dir/runtime/client" "$dir/artifacts"
 cp -R source dependencies "$dir/"
 cp tools/dev.py "$dir/tools/"
 python3 tools/client-smoke/packaged.py "$base" "$dir" "$profile" "$probe"
 cd "$dir"
 python3 - "$1" "$2" "$lab" "$port" <<'PY'
from pathlib import Path
import sys
p=Path('source/build.gradle')
p.write_text(p.read_text().replace('            client()',f"""            client()
            programArguments.addAll('--username','{sys.argv[1]}')
            systemProperty 'orbit.host','{sys.argv[2]}'
            systemProperty 'orbit.folder','{sys.argv[3]}'
            systemProperty 'orbit.port','{sys.argv[4]}'"""))
PY
 cat > runtime/client/options.txt <<OPTIONS
guiScale:3
onboardAccessibility:false
soundCategory_music:0.0
renderDistance:4
simulationDistance:5
pauseOnLostFocus:false
tutorialStep:none
lang:zh_cn
OPTIONS
 python3 tools/dev.py --offline runClient "-P$profile" > "$out/pair-$1.log" 2>&1
}
run_client OrbitHost true &
host=$!
run_client OrbitGuest false &
guest=$!
wait "$host"
wait "$guest"
if [ "$profile" = baseline ]; then
  for player in OrbitHost OrbitGuest; do grep 'BASELINE client received body' "$out/pair-$player.log"; done
  exit 0
fi
grep 'PAIR rejoined' "$out"/pair-OrbitGuest.log
grep 'PAIR passed'  "$out"/pair-OrbitHost.log
grep 'PAIR preview marks=0' "$out"/pair-OrbitGuest.log

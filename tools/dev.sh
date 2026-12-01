#!/usr/bin/env bash
set -euo pipefail
horizon_root="$(cd -- "$(dirname -- "${BASH_SOURCE[0]}")/.." && pwd)"
horizon_shared="$(dirname -- "$horizon_root")"
horizon_jdk="$horizon_shared/.tools/jdk-21/Contents/Home"
if [[ -x "$horizon_jdk/bin/java" ]]; then
    export JAVA_HOME="$horizon_jdk"
    export PATH="$JAVA_HOME/bin:$PATH"
fi
export GRADLE_USER_HOME="${GRADLE_USER_HOME:-$horizon_shared/.gradle-user-home}"
exec python3 "$horizon_root/tools/dev.py" "$@"

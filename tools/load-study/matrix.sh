#!/bin/bash
set -eu
cd "$(dirname "$0")/../.."
export LIMIT_TEST=1
HOVER_ONLY=1 bash tools/load-study/run.sh hover1 hover2 hover3
bash tools/load-study/run.sh limit1 limit2 limit3
HOVER_ONLY=1 LADDER=1 bash tools/load-study/run.sh west1
LADDER=1 bash tools/load-study/run.sh turnwest1

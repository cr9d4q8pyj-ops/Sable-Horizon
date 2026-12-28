#!/bin/bash
set -eu
cd "$(dirname "$0")/.."
export PATH="$JAVA_HOME/bin:$PATH"
python3 tools/check_compile.py
python3 tools/check_navigation.py
cp_list=$(python3 -c 'import json; e=json.load(open("artifacts/compile-check/environment.json"));print(":".join([e["output"]]+e["classpath"]))')
javac -proc:none -cp "$cp_list" -d artifacts tools/Probe.java
for check in ConcurrentGuidanceChecks ManualControlChecks ThrustFeedbackChecks FlightTransitionChecks; do
 java -cp "$cp_list" com.vicoleagues.sablehorizon.navigation.$check
done
java -cp "artifacts:$cp_list" Probe > artifacts/results.csv

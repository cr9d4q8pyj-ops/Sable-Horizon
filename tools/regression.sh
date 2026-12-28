#!/bin/bash
set -eu
cd "$(dirname "$0")/.."
python3 tools/ponder_group.py --check
run_suite(){
    local suite="$1" spaces="$2"
    shift 2
    python3 tools/dev.py --offline dist runGameTestServer -PfreshGameTests "-PtestNamespaces=$spaces" "$@" > "artifacts/$suite.log" 2>&1 || {
        tail -12 "artifacts/$suite.log"; exit 1;
    }
    grep 'required tests passed' "artifacts/$suite.log"
}
run_suite standalone sablehorizon_native -Pstandalone
run_suite aero sablehorizon_native -Pstandalone -PwithAero
run_suite native sablehorizon_native -PnativeProbe
run_suite native-aero sablehorizon_native -PnativeProbe -PwithAero
run_suite core sablehorizon -PwithFlightControl
run_suite more sablehorizon_v060,sablehorizon_v061,sablehorizon_v070,sablehorizon_v080 -PwithFlightControl
bash tools/check_flight.sh > artifacts/flight.log 2>&1
bash tools/check_allocator.sh > artifacts/allocator.log
python3 tools/check_resources.py > artifacts/resources.log

set -e
python3 tools/dev.py --offline dist runGameTestServer -Pstandalone -PfreshGameTests -PtestNamespaces=sablehorizon_native > artifacts/trial.log 2>&1

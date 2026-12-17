"""Run the server suite against one dependency change at a time, after check_matrix.py."""
from pathlib import Path
import os
import subprocess
import sys

matrix = Path(sys.argv[1]).resolve()
os.chdir(Path(__file__).resolve().parents[1])
report = Path('artifacts/server-matrix.md')
rows = ['| Sable | Flight Control | GeckoLib | GameTest | 日志 |','|---|---|---|---|---|']
for version in ('0.6.2','0.7.2','0.7.3','0.7.5','0.7.7','0.8.5','2.0.4','2.0.5'):
    sable = version if version.startswith('2.') else '2.0.6'
    flight = version if version.startswith('0.') else '0.6.2'
    gecko = '4.9.6' if flight == '0.8.5' else '—'
    args = ['bash','tools/dev.sh','runGameTestServer','-PwithFlightControl','-PfreshGameTests',
            '-PtestNamespaces=sablehorizon_v060,sablehorizon_v061,sablehorizon_v070']
    if sable != '2.0.6':
        args.append(f'-PsableJar={matrix}/sable-neoforge-1.21.1-{sable}.jar')
    if flight != '0.6.2':
        args.append(f'-PflightJar={matrix}/create_flight_control-neoforge-{flight}.jar')
    if gecko != '—':
        args.append(f'-PgeckoJar={matrix}/geckolib-neoforge-1.21.1-{gecko}.jar')
    log = Path(f'artifacts/test-{version}.log')
    if '--report-only' not in sys.argv[2:]:
        with log.open('w') as out:
            subprocess.run(args,stdout=out,stderr=subprocess.STDOUT,check=True)
    output = log.read_text()
    for marker in ('All 18 required tests passed','BUILD SUCCESSFUL',f'Sable {sable} (sable)',
                   f'Flight Control {flight} (create_flight_control)',f'Cockpit matched Flight Control {flight} API',
                   'Sable Horizon 0.7.1 (sablehorizon)'):
        if marker not in output:
            raise SystemExit(f'{log}: missing {marker}')
    if gecko != '—' and f'{gecko} (geckolib)' not in output:
        raise SystemExit(f'{log}: GeckoLib mismatch')
    rows.append(f'| {sable} | {flight} | {gecko} | 18/18 | [查看]({log.name}) |')
report.write_text('\n'.join(rows)+'\n')

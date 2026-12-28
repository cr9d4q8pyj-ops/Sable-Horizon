"""Offline validation and metadata preparation only. No network or credentials."""
from pathlib import Path
import hashlib
import json
import re
import subprocess
import sys

root=Path(__file__).resolve().parents[1]
out=root/'artifacts'
def require(ok, message):
    if not ok:
        raise SystemExit(message)
def read(path):
    return (out/path).read_text(encoding='utf-8')
def check_log(path, expected):
    log=read(path)
    require('BUILD SUCCESSFUL' in log and all(item in log for item in expected), str(path))
    return log

subprocess.run([sys.executable, 'tools/verify_release.py'],cwd=root,check=True)
for line in (root/'SHA256SUMS.txt').read_text().splitlines():
    digest,name=line.split('  ')
    require(hashlib.sha256((root/name).read_bytes()).hexdigest()==digest,name)
jar,=(root/'mods').glob('*.jar')
for profile in ('zh_cn-nativeProbe','zh_cn-standalone','en_us-withFlightControl'):
    folder=Path('jar-ponder-'+profile)
    log=check_log(folder/'client.log',['Sable Horizon 0.8.0 (sablehorizon)','LESSON passed'])
    require(('(create_flight_control)' in log)==profile.endswith('withFlightControl'),profile)
    scenes=set(re.findall(r'LESSON id=(\w+)',log))
    require(len(scenes)==11 and log.count('LESSON item=')==8 and all((out/folder/('scene-'+scene+'.png')).is_file() for scene in scenes),profile)
    require('Ponder schematic missing' not in log and 'ERROR' not in log,profile)
    print(profile,'11 scenes, 8 items')
for role in ['Host','Guest']:
    log=check_log('pair-nativeProbe/pair-Orbit'+role+'.log',['Sable Horizon 0.8.0 (sablehorizon)','PAIR client received body'])
    require('ERROR' not in log and '(create_flight_control)' not in log,role)
    if role=='Host':
        require('PAIR passed' in log and 'PAIR preview marks=1' in log,role)
    else:
        require('PAIR rejoined' in log and log.count('PAIR preview marks=0')==2 and log.count('PAIR client received body')==2,role)
check_log('legacy.log',['Sable Horizon 0.7.1','All 1 required tests passed'])
for stage in ['upgrade','reopen']:
    check_log(stage+'.log',['Sable Horizon 0.8.0 (sablehorizon)','UPGRADE passed stations=29 bindings=1','All 1 required tests passed'])
for size in (1,2,10):
    check_log(f'fleet-{size}.log',[f'FLEET docked={size} ', 'GUARD passed', 'All 2 required tests passed'])
replay=check_log('replay.log',['REPLAY passed all stops','Sable Horizon 0.8.0 (sablehorizon)'])
require('TERRAIN_LIMIT' not in replay and 'TERRAIN_BLOCKED' not in replay,'unexpected hold')
resumed=check_log('replay-resume.log',['REPLAY resumed ', 'REPLAY passed all stops', 'flights=4', 'Sable Horizon 0.8.0 (sablehorizon)'])
require('TERRAIN_LIMIT' not in resumed and 'TERRAIN_BLOCKED' not in resumed,'unexpected hold on resume')
bench=check_log('bench-release/client.log',['Sable Horizon 0.8.0 (sablehorizon)','BENCH frames=', 'JET t=580','JET t=650','JET bare click=','JET drive=690','JET drive=725'])
require('ERROR' not in bench and 'Saving chunks for level' in bench and 'partial=27.8' in bench,'client bench')
for tick in [580,608,611,650]:require((out/f'bench-release/jet-{tick}.png').exists(),'jet screenshot missing')
meta={
    'displayName':'Create: Sable Horizon 0.8.0 (NeoForge 1.21.1)',
    'releaseType':'release',
    'gameVersions':[16115,10150,9638,9639],
    'changelogType':'markdown',
    'changelog':(root/'CHANGELOG.md').read_text(encoding='utf-8'),
    'relations':{'projects':[
        {'slug':slug, 'type':kind+'Dependency'}
        for slug,kind in [('create','required'),('sable','required'),('create-flight-control','optional'),('create-simurail','optional')]
    ]}
}
draft={'project':1844497,'jar':jar.name,'sha256':hashlib.sha256(jar.read_bytes()).hexdigest(),'metadata':meta}
(out/'curseforge-draft.json').write_text(json.dumps(draft,ensure_ascii=False,indent=2)+'\n',encoding='utf-8')
print('Local draft for project', draft['project'],jar.name,draft['sha256'])
print('No upload. This check covers automated tests only.')

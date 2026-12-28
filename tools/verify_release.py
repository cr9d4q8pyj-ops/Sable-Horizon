"""Verify the two installable profiles and summarize independent flight trials."""
import json, re, zipfile, csv
from pathlib import Path
root=Path(__file__).resolve().parents[1]
d=root/'artifacts'
for name,standalone in [('mods',False),('standalone',True)]:
    path,=(root/name).glob('*.jar')
    with zipfile.ZipFile(path) as z:
        assert z.testzip() is None
        assert b'version="0.8.0"' in z.read('META-INF/neoforge.mods.toml')
        old,=(root.parent/'Sable Horizon 0.8.0-beta.12'/name).glob('*.jar')
        with zipfile.ZipFile(old) as beta:
            assert set(z.namelist())==set(beta.namelist())
            for entry in z.namelist():
                reference=beta.read(entry)
                if entry=='META-INF/neoforge.mods.toml':
                    reference=reference.replace(b'0.8.0-beta.12',b'0.8.0')
                assert reference==z.read(entry),entry
        entries=z.namelist()
        assert not any('gametest' in n.lower() or 'nativeprobe' in n.lower() for n in entries)
        assert any(n.endswith('/NativeCockpit.class') for n in entries)
        assert any(n.endswith('/FlightCockpit.class') for n in entries)!=standalone
        assert ('PropellerAirflowMixin' in json.loads(z.read('sablehorizon.mixins.json'))['mixins'])!=standalone
        assert not any(n.endswith('/PonderTest.class') for n in entries)
        assert any(n.endswith('/client/ponder/HorizonPonderPlugin.class') for n in entries)
        assert any(n.endswith('/client/ponder/EngineGroupScene.class') for n in entries)
        assert not any('LoopbackTest' in n or 'PonderTest' in n for n in entries)
        for structure in ('bridge','airfield','propulsion'):
            key='assets/sablehorizon/ponder/'+structure+'.nbt'
            assert z.read(key)==(root/'source/src/main/resources'/key).read_bytes()
        nbt='assets/sablehorizon/ponder/engine_group.nbt' 
        assert z.read(nbt)==(root/'source/src/main/resources'/nbt).read_bytes()
        for kind in ("block","item"):
            model=json.loads(z.read(f"assets/sablehorizon/models/{kind}/shaft_thruster.json"))
            assert sum(el.get("name")=="axle" for el in model["elements"])==int(kind=="item")
        for lang in ('zh_cn','en_us'):
            strings=json.loads(z.read('assets/sablehorizon/lang/'+lang+'.json'))
            for key in ("readout","speed","rating"):
                assert strings["sablehorizon.thruster."+key]
            assert len([k for k in strings if k.startswith('sablehorizon.ponder.') and k.endswith('.header')])==11
            prefix='sablehorizon.ponder.engine_group.'
            assert all(strings[prefix+t] for t in ['header']+['text_'+str(n) for n in range(1,11)])
        assert any(n.endswith('/EngineLinker.class') for n in entries)
        assert any(n.endswith('/LinkerDisplay.class') for n in entries)
        assert not any('OrbitWorldTest' in n or 'LinkerPreview' in n for n in entries)
        base = 'assets/sablehorizon/models/item/engine_linker.json'
        overrides = json.loads(z.read(base))['overrides']
        assert [o['predicate']['sablehorizon:pulse'] for o in overrides] == [.2,.4,.6,.8,1]
        for o in overrides:
            assert 'assets/sablehorizon/models/' + o['model'].split(':')[1] + '.json' in entries
        assert json.loads(z.read('data/sablehorizon/recipe/engine_linker.json'))['result'] == dict(id='sablehorizon:engine_linker', count=1)
        if standalone:
            for entry in entries:
                if entry.endswith('.class'):
                    assert b'Lace/flight/' not in z.read(entry),entry
        print(path.name,'verified')
rows=[]
for profile,count in [('standalone',15),('aero',18),('native',15),('native-aero',18),('core',18),('more',22),('restart-write',1),('restart-read',1)]:
    log=(d/(profile+'.log')).read_text()
    assert f'All {count} required tests passed' in log and 'BUILD SUCCESSFUL' in log
    if profile=='more':assert "batch 'engine_linker:" in log
    if profile not in ("native","aero","native-aero","standalone"):continue
    assert "batch 'native_linker:" in log
    assert 'ROUTE_RELOAD' in log and 'TERRAIN passed' in log and 'QUEUE passed handoff' in log
    visits=re.findall(r'DOCKED stop=(\d+) t=(\d+) err=(\S+)',log)
    assert [v[0] for v in visits]==['0','1','2','0'] and max(float(v[2]) for v in visits)<1
    damage=re.search(r'DAMAGE t=450 .*?peak=\[([^,]+), ([^\]]+)\] engines=12',log)
    assert damage and float(damage[1])<5 and float(damage[2])<3
    print(profile, 'peak damage',damage.groups(),'visits',visits)
    if 'aero' in profile:
        assert "UNMANAGED_AERO y=" in log
        for kind in ['wooden','andesite']:
            assert re.search('AERO '+kind+' t=180 .*controlled=2',log)
            assert re.search('AERO '+kind+' t=200 .*controlled=0',log)
    for cruise in ('true','false'):
        peak,tilt=re.search(r'NATIVE_YAW cruise='+cruise+r' t=220 .*?peakY=(\S+) tilt=(\S+)',log).groups()
        speed=re.search(r'TURN_END cruise='+cruise+r' speed=(\S+)',log).group(1)
        assert float(peak)<.5 and float(tilt)<2 and float(speed)<.5
        rows.append([profile,cruise,peak,tilt,speed])
    def y(t):
        return float(re.search(r'NATIVE_CAB t='+str(t)+r' mass=\S+ y=(\S+)',log).group(1))
    print(profile,'5s hold error',abs(y(100)-180),'recovery error',abs(y(420)-y(210)))
with (d/'native-turns.csv').open('w') as out:
    writer=csv.writer(out)
    writer.writerow(['profile','cruise','peakHeightError','peakTiltDegrees','endSpeed'])
    writer.writerows(rows)
write=(d/'restart-write.log').read_text()
read=(d/'restart-read.log').read_text()
saved=re.search(r'SAVE_IN_FLIGHT id=(\S+)',write)[1]
resumed=re.search(r'RESUMED_DOCK id=(\S+) error=(\S+)',read)
assert saved==resumed[1] and float(resumed[2])<1
print('Restart same craft',saved,'dock error',resumed[2])
hybrid=(d/'more.log').read_text()
assert re.search(r'HYBRID t=100 .*count=3 vent=true',hybrid)
assert re.search(r'HYBRID t=260 .*count=2',hybrid)
assert len(list(csv.DictReader((d/'results.csv').open())))==40
assert '1000 bounded' in (d/'allocator.log').read_text()
print('Release 0.8.0 verified')

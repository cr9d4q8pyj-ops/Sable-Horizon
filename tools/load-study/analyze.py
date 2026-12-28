import csv,math,sys
from collections import defaultdict
from pathlib import Path
root=Path(__file__).resolve().parents[2]/'artifacts/load-study'
output=[]
errors=[]
for trial in sys.argv[1:] or ['trial1','trial2','trial3']:
    assert 'All 3 required tests passed' in (root/(trial+'.log')).read_text()
    for rig in ('base','heavy','offset'):
        groups=defaultdict(list)
        with (root/f'{trial}-{rig}.csv').open() as f:
            for r in csv.DictReader(f):
                groups[r['scene']].append({k:v if k in ('scene','mode','state') else float(v) for k,v in r.items()})
        assert len(groups)==9
        for name,rows in groups.items():
            assert [r['t'] for r in rows]==list(range(500))
            assert all(math.isfinite(x) for r in rows for x in r.values() if isinstance(x,float))
            a=rows[60];end=rows[-1]
            angle=[0]
            for r,s in zip(rows,rows[1:]):
                angle.append(angle[-1]+math.degrees(math.remainder(s['yaw']-r['yaw'],2*math.pi)))
            release=140 if name=='loss' else 200 if name=='handoff' else 300
            active=rows[60:361]
            m=dict(trial=trial,rig=rig,scene=name,mass=a['mass'],yaw=angle[release]-angle[60],
                peak3=max(abs(x-angle[release]) for x in angle[release:release+61]),
                cabDrift=max(abs(r['y']-a['y']) for r in active),
                comDrift=max(abs(r['cy']-a['cy']) for r in active),
                tilt=max(math.degrees(r['tilt']) for r in active),
                minEngines=min(r['engines'] for r in active),maxForce=max(r['allocated'] for r in rows),
                speed=max(math.hypot(r['vx'],r['vz']) for r in active),
                postYawRate=max(abs(math.degrees(r['omega'])) for r in rows[release:release+60]),
                endHeight=end['y']-a['y'],endVy=end['vy'],
                targetError=math.dist([end[k] for k in ('x','y','z')],[4096,180,4120]) if name=='handoff' else '',
                brakeXZ=max(math.hypot(r['x']-rows[360]['x'],r['z']-rows[360]['z']) for r in rows[360:]),
                climbStop=max(r['y']-rows[120]['y'] for r in rows[120:260]) if name=='vertical' else '',
                descentStop=max(rows[320]['y']-r['y'] for r in rows[320:]) if name=='vertical' else '')
            def check(ok,why):
                if not ok:errors.append((trial,rig,name,why))
            check(m['minEngines']=={'side':5,'loss':0}.get(name,6) and end['engines']==6,'engine count')
            if name=='loss':check(all(r['state']=='NO_ENABLED_ENGINES' for r in rows[121:141]),'fault indication')
            if name=='handoff':check(m['targetError']<1 and rows[210]['state']=='HOLDING','handoff')
            if name in ('left6','right6') and rig=='base':
                check(m['peak3']<=15 and m['cabDrift']<=.5 and m['tilt']<=2 and abs(m['yaw'])>270,'baseline')
            output.append({k:round(v,5) if isinstance(v,float) else v for k,v in m.items()})
with (root/'summary.csv').open('w') as f:
    w=csv.DictWriter(f,fieldnames=output[0])
    w.writeheader();w.writerows(output)
print(len(output),'cases',errors)
if errors:sys.exit(1)

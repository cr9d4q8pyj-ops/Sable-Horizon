import csv,math,collections,sys
from pathlib import Path
verify='--verify' in sys.argv
root=Path(__file__).resolve().parents[2]/'artifacts'/('verification' if verify else 'distance-study')
summary=[]
trials=('run1','run2','run3')
for name in trials if verify else trials+('step1','step4','raw'):
    log=(root/(name+'.log')).read_text()
    assert 'BUILD SUCCESSFUL' in log and 'All 1 required tests passed' in log,name
    groups=collections.defaultdict(list)
    with (root/(name+'.csv')).open() as f:
        for r in csv.DictReader(f):
            mode=r.pop('mode')
            r={k:float(v) for k,v in r.items()}
            assert all(map(math.isfinite,r.values()))
            groups[mode,r['start'],r['speed']].append(r)
    assert len(groups)==230
    for (mode,d,s),rows in groups.items():
        free=mode=='free'
        assert [r['t'] for r in rows]==list(range(6 if free else 300))
        assert all(r['engines']==(0 if free else 6) for r in rows[1:])
        a,b=(rows[0],rows[1]) if free else (rows[40],rows[280])
        cut=rows[:6] if free else rows[40:281]
        dx,dz=b['x']-a['x'],b['z']-a['z']
        ulp=2**(math.floor(math.log2(abs(d)))-23)
        summary.append(dict(trial=name,mode=mode,start=d,inputSpeed=s if free else 6,
            dx=dx,dz=dz,cabDz=b['cabZ']-a['cabZ'],vx=b['vx'],vz=b['vz'],
            maxAbsVz=max(abs(r['vz']) for r in cut),maxAbsDz=max(abs(r['z']-a['z']) for r in cut),
            integratedZ=sum(r['vz']*.05 for r in cut[:-1]),floatSpacing=ulp,quantumCount=dz/ulp))
with (root/'summary.csv').open('w') as f:
    w=csv.DictWriter(f,fieldnames=summary[0])
    w.writeheader();w.writerows(summary)
for r in summary:
    if r['start']==1000000 and (r['mode']!='free' or r['inputSpeed']==6):
        print(*(r[k] for k in ('trial','mode','dx','dz','maxAbsVz','maxAbsDz','integratedZ')))

if verify:
    for r in summary:
        if r['mode']=='free':continue
        if abs(r['start'])>=524288:
            assert r['maxAbsVz'] < 7 and abs(r['vz']) < .1 and r['maxAbsDz'] < .1,r
        if r['mode'] in ('auto','straight') and r['start'] in (20480,65536,131072):
            assert 54 < r['dz'] < 75,r
    for name in trials:
        assert 'HORIZON_MOTION_GUARD' in (root/(name+'.log')).read_text()
    print('Verified',len(summary),'cases including coast controls.')

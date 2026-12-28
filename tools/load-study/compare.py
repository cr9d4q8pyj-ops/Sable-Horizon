"""Validate the saturation sweep and compare the offset boat with preserved Beta.3 measurements."""
from pathlib import Path
import csv,math,collections
d=Path(__file__).resolve().parents[2]/'artifacts/load-study'
previous=d.parents[2]/'Sable Horizon 0.8.0-beta.3/artifacts/load-study'
def read(p):
    with p.open() as f:return list(csv.DictReader(f))
for name in ['limited','hover']:
    for root in [previous,d]:
        rows=[r for r in read(root/(name+'.csv')) if r['rig']=='offset']
        assert len(rows)==3
        print(root.parents[1].name,name,*(k+'='+str(max(float(r[k]) for r in rows)) for k in ['tiltDeg','maxLoss','fallAfterRestore','settledSec']))
        if root==d:
            assert all(float(r['fallAfterRestore'])<10 and float(r['settledSec'])<7 and float(r['tiltDeg'])<2 and float(r['finalError'])<.1 and float(r['warningSec'])<=1.1 for r in rows)
sweep=[]
for test in ['west1','turnwest1']:
    assert 'All 3 required tests passed' in (d/(test+'.log')).read_text()
    for rig in ['base','offset','heavy']:
        groups=collections.defaultdict(list)
        for r in read(d/(test+'-'+rig+'.csv')):groups[int(r['scene'])].append(r)
        assert set(groups)=={60,80,100,120,150}
        for ratio,rows in groups.items():
            assert len(rows)==500
            for r in rows[121:161]:
                assert float(r['maxMotor'])<=float(r['limit'])+1e-4
                assert abs(float(r['limit'])*6/(11*float(r['mass']))-ratio/100)<1e-5
            sweep.append(dict(test=test,rig=rig,percent=ratio,
                peakTilt=max(math.degrees(float(r['tilt'])) for r in rows[120:]),
                drop=float(rows[120]['y'])-min(float(r['y']) for r in rows[120:]),
                endY=float(rows[-1]['y'])))
with (d/'sweep.csv').open('w') as f:
    w=csv.DictWriter(f,fieldnames=sweep[0])
    w.writeheader();w.writerows(sweep)

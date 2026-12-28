import csv,math
from pathlib import Path
root=Path(__file__).resolve().parents[2]/'artifacts/load-study'
import sys
prefix="cab" if "--cab" in sys.argv else "hover" if "--hover" in sys.argv else "limit"
out=[]
for i in range(1,2 if prefix=="cab" else 4):
    trial=f'{prefix}{i}'
    assert 'All 3 required tests passed' in (root/(trial+'.log')).read_text()
    for rig in ['base','heavy','offset']:
        with (root/f'{trial}-{rig}.csv').open() as f:
            rows=[{k:float(v) for k,v in r.items() if k not in ('scene','mode','state')} for r in csv.DictReader(f)]
        assert [r['t'] for r in rows]==list(range(500))
        for r in rows: assert all(map(math.isfinite,r.values()))
        limited=rows[121:161]
        assert all(r['engines']==6 and r['maxMotor']<=r['limit']+1e-4 for r in limited)
        assert all(abs(r['limit']*6/(11*r['mass'])-.8)<.0001 for r in limited)
        warn=next(r['t'] for r in limited if int(r['shortage'])&16)
        low=min(rows[120:],key=lambda r:r['y'])
        tilt=max(rows[120:],key=lambda r:r['tilt'])
        stable=next(t for t in range(160,480) if all(abs(r['y']-180)<.5 and math.degrees(r['tilt'])<2 for r in rows[t:]))
        m=dict(trial=trial,rig=rig,cap=limited[0]['limit'],peakMotor=max(r['maxMotor'] for r in limited),
               warningSec=(warn-120)/20,tiltDeg=math.degrees(tilt['tilt']),peakTiltTick=tilt['t'],
               lossAtRestore=rows[120]['y']-rows[160]['y'],maxLoss=rows[120]['y']-low['y'],
               fallAfterRestore=rows[160]['y']-low['y'],bottomSec=(low['t']-160)/20,
               settledSec=(stable-160)/20,peakRecoveryYawRate=max(abs(math.degrees(r['omega'])) for r in rows[161:221]),
               finalError=abs(rows[-1]['y']-180))
        out.append({k:round(v,5) if isinstance(v,float) else v for k,v in m.items()})
with (root/(prefix+".csv" if prefix!="limit" else "limited.csv")).open('w') as f:
    w=csv.DictWriter(f,fieldnames=out[0])
    w.writeheader();w.writerows(out)

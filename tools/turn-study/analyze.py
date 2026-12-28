"""Run after run.sh final1 final2 final3. All angles in summary are degrees."""
import csv,math,statistics,sys
from pathlib import Path
root=Path(__file__).resolve().parents[2]/'artifacts/turn-study'
reports=[]
errors=[]
for trial in sys.argv[1:] or ['final1','final2','final3']:
    groups={}
    with (root/(trial+'.csv')).open() as f:
        for row in csv.DictReader(f):
            scene=row.pop('scene')
            groups.setdefault(scene,[]).append({k:float(v) for k,v in row.items()})
    assert len(groups)==25
    for name,data in groups.items():
        def check(value,message):
            if not value:errors.append((trial,name,message))
        check({r['tick'] for r in data}==set(range(5,341)),'missing ticks')
        check(all(r['mass']==7 and r['engines']==6 for r in data),'rig')
        rows=[r for r in data if r['tick']>=40]
        stop=140 if name in ('releaseBlocked','fixedRelease') else 280
        i=next(i for i,r in enumerate(rows) if r['tick']==stop)
        after=[r for r in rows[i:] if r['tick']<=stop+60]
        angles=[0]
        for a,b in zip(rows,rows[1:]):
            angles.append(angles[-1]+math.degrees(math.remainder(b['yaw']-a['yaw'],2*math.pi)))
        delta=[a-angles[i] for a in angles[i:i+len(after)]]
        active=rows[:i]
        avg=lambda key:statistics.mean(abs(r[key]) for r in active)
        xz=max(math.hypot(r['x']-rows[0]['x'],r['z']-rows[0]['z']) for r in active)
        height=active[-1]['y']-rows[0]['y']
        peak=max(map(abs,delta))
        if name in ('fixedBlocked','fixedBack','fixedRelease'):
            check(abs(angles[i])<15 and avg('request')>1 and avg('allocated')>1,'obstruction')
        if name in ('open','fixedClear','fixedFloor','fixedRise'):
            check(angles[i]>270 and peak<15 and xz>5,'free steering')
        if name=='fixedRise':check(height>5,'no climb')
        if name=='fixedRelease':check(peak<15,'stored turn')
        if name.startswith('fixed'):check((data[0]['x'],data[0]['y'],data[0]['z'])==(20488.5,180.5,32776.5),'start')
        if name=='removed':check(angles[i]>270,'barrier removal')
        info=dict(trial=trial,scene=name,x=data[0]['x'],y=data[0]['y'],z=data[0]['z'],
                  yaw=angles[i],peak3s=peak,net3s=delta[-1],rise=height,maxXZ=xz,
                  meanAbsRequested=avg('request'),meanAbsAllocated=avg('allocated'),
                  peakLead=max(abs(math.degrees(math.remainder(r['goal']-r['yaw'],2*math.pi))) for r in active))
        reports.append({k:round(v,5) if isinstance(v,float) else v for k,v in info.items()})
with (root/'summary.csv').open('w') as f:
    out=csv.DictWriter(f,fieldnames=reports[0])
    out.writeheader();out.writerows(reports)
if errors:sys.exit(str(errors))
print(len(reports),'scenes passed')

from pathlib import Path
import sys,shutil
lab=Path(sys.argv[1])
src=lab/'source'
if src.exists():shutil.rmtree(src)
shutil.copytree('source',src)
def edit(name,old,new):
    p=next(src.rglob(name+'.java'))
    s=p.read_text()
    assert s.count(old)==1
    p.write_text(s.replace(old,new))
edit('HoverController','    private PilotTargets pilot;', '    PilotTargets pilot;')
edit('FlightCockpit','super.sable$physicsTick(sub, handle, step);','''super.sable$physicsTick(sub, handle, step);
            var r=getLastResult();
            if(study!=null && r!=null && navigation!=null && navigation.pilot!=null){
                var q=sub.logicalPose().orientation();
                var f=q.transform(new org.joml.Vector3d(0,0,1));
                var right=q.transform(new org.joml.Vector3d(1,0,0));
                var up=q.transform(new org.joml.Vector3d(0,1,0));
                var goal=navigation.pilot.heading().transform(new org.joml.Vector3d(0,0,1));
                var p=com.vicoleagues.sablehorizon.navigation.NavigationService.cockpitPosition(sub,this);
                var v=handle.getLinearVelocity(new org.joml.Vector3d());
                var w=handle.getAngularVelocity(new org.joml.Vector3d());
                StringBuilder row=new StringBuilder(study);
                for(double val:new double[]{step,claimed.size(),p.x,p.y,p.z,v.x,v.y,v.z,w.y,Math.atan2(f.x,f.z),
                        Math.atan2(goal.x,goal.z),navigation.pilot.height(),Math.asin(Math.clamp(-f.y,-1,1)),Math.atan2(right.y,up.y),
                        r.targetTorque()[1],r.actualTorque()[1],r.targetForce()[2],r.actualForce()[2],sub.getMassTracker().getMass()})
                    row.append(',').append(val);
                trace.println(row);
            }''')
edit('FlightCockpit','    private long sampled', '''    public String study;
    public java.io.PrintWriter trace;
    private long sampled''')
p=next(src.rglob('PilotFlightTests.java'))
s=p.read_text()
s=s[:s.index('    @GameTest')]+'''    @GameTest(template="empty",timeoutTicks=9000,batch="turn_study")
    public static void study(GameTestHelper h) {
        int sign=1;
'''+s[s.index('        var level=') :s.index('        h.onEachTick')]
p.write_text(s+Path('tools/turn-study/body.txt').read_text())

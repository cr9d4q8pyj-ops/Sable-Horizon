"""Inject an allocator budget into the disposable lab copy only."""
from pathlib import Path
root=Path('artifacts/load-study/lab/source/src')
p=next(root.rglob('PilotFlightTests.java'))
s=p.read_text().replace('public final class PilotFlightTests {','public final class PilotFlightTests { private static float testLimit;').replace('String[] scenes={"left6","right6","left12","right12","side","loss","handoff","reverse","vertical"};', 'String[] scenes={"limited"};')
s=s.replace('            if((i==4||i==5)', '''            if(t==120||t==160){
                testLimit=t==120?(float)(mass.getMass()*11*.8/6):Float.MAX_VALUE;
                for(var side:Direction.values()){
                    var motor=level.getBlockEntity(cab.getBlockPos().relative(side));
                    cab.setEngineControlEnabled(motor,false);
                    cab.setEngineControlEnabled(motor,true);
                }
            }
            if((i==4||i==5)''').replace('actualTorque,state','actualTorque,state,shortage,limit,maxMotor').replace('out.println(row+","+cab.telemetry().state());','''double max=0;
            if(active)for(int k=0;k<r.thrusterForces().length;k++)max=Math.max(max,r.thrusterForceMag(k));
            out.println(row+","+cab.telemetry().state()+","+cab.telemetry().shortages()+","+testLimit+","+max);''')
p.write_text(s)
s=p.read_text().replace('                    cab.setEngineControlEnabled(motor,false);','''                    var thruster=(ace.flight.block.SmartVectorThrusterBlockEntity)motor;
                    thruster.setThrustLimitMultiplier(1f,level);
                    if(t==120)thruster.setThrustLimitMultiplier(testLimit/thruster.getEffectiveMaxThrustForComputer(),level);
                    cab.setEngineControlEnabled(motor,false);''')
p.write_text(s)
import os
if os.environ.get("HOVER_ONLY")=="1":
    p.write_text(p.read_text().replace('            if(i==7)keys=', '            keys=0;\n            if(i==7)keys='))

if os.environ.get('LADDER')=='1':
    s=p.read_text().replace('String[] scenes={"limited"};', 'String[] scenes={"60","80","100","120","150"};')
    s=s.replace('mass.getMass()*11*.8/6','mass.getMass()*11*Double.parseDouble(scene)/600')
    s=s.replace('b=center.east(2);','b=center.west(2);').replace('new BoundingBox3i(center.getX()-1','new BoundingBox3i(center.getX()-2')
    s=s.replace('if(i==5)keys=', 'if(false)keys=').replace('if(i==7)keys=', 'if(false)keys=')
    s=s.replace('if((i==4||i==5)', 'if(false')
    p.write_text(s)

if os.environ.get('CAB_HOLD')=='1':
    s=p.read_text().replace('            if(auto){','''            if(t==0)cab.holdPosition(new Vector3d(pos),q);
            if(false){''')
    s=s.replace('}else cab.pilot(session,keys,Direction.SOUTH);','}')
    s=s.replace('String mode=auto?"auto":i==6&&t>=200&&t<240?"hold":"pilot";','String mode="hold"; keys=0;')
    p.write_text(s)

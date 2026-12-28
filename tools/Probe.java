import com.vicoleagues.sablehorizon.navigation.*;
import com.vicoleagues.sablehorizon.control.PilotInput;
import net.minecraft.core.Direction;
import org.joml.Quaterniond;
import org.joml.Vector3d;
import org.joml.Matrix3d;
class Probe {

 public static void main(String[] args){

  checkMotionGuard();
  for(int hz:new int[]{20,120}) checkTransitions(1.0/hz);
  System.out.println("hz,mode,speed,disturbance,peakAbsY,peakTiltDeg,lastTiltAbove1SecAfterImpulse,yawDuring12sDeg,yawNext10sDeg,endY");
  for(int hz:new int[]{20,120})for(String mode:new String[]{"straight","left","right","autoStraight","auto90"})
   for(int speed:new int[]{6,12})for(boolean disturb:new boolean[]{false,true}) run(hz,mode,speed,disturb);
 }
 static void checkMotionGuard() {
  var h=new HoverGuidance();
  var out=new Vector3d();
  var observed=new Vector3d(4,1,0);
  var physical=new Vector3d(4.2,.8,6);
  for(int t=0;t<39;t++)for(int j=0;j<4;j++)h.velocityCorrection(t,observed,physical,out);
  if(h.blockedAxes()!=0||Math.abs(out.x+.2)>1e-8||Math.abs(out.y-.2)>1e-8||out.z!=0)
   throw new AssertionError("premature latch or wrong feedback");
  for(int t=41;t<80;t++)h.velocityCorrection(t,observed,physical,out);
  if(h.blockedAxes()!=0)throw new AssertionError("gap did not reset");
  h.velocityCorrection(80,observed,physical,out);
  if(h.blockedAxes()!=2)throw new AssertionError("axis latch");
  var g=new MotionGuard();
  for(int t=0;t<40;t++)g.correction(t,0,-6,6);
  if(g.command(-6,.025)!=0||g.command(6,.025)!=0)throw new AssertionError("blocked command");
  for(int i=0;i<19;i++)g.command(0,.025);
  if(!g.blocked())throw new AssertionError("early release");
  g.command(0,.025);
  if(g.blocked()||g.command(6,.025)!=6)throw new AssertionError("rearm");
  System.err.println("Motion guard passed: per-axis feedback, duplicate ticks, gaps, braking and rearm");
 }
 static void checkTransitions(double dt) {
  var q=new Quaterniond();
  var pilot=new com.vicoleagues.sablehorizon.control.PilotTargets(q);
  pilot.update(1,q,0,false,180,0,5,dt);
  double stepAngle=AttitudeGuidance.MAX_YAW_RATE*dt;
  if(Math.abs(HeadingGuidance.error(q,pilot.heading())-stepAngle)>1e-7)throw new AssertionError("tap");
  // Jam the hull for 30 seconds, then reverse. No accumulated command may survive.
  for(int i=0;i<30/dt;i++)pilot.update(1,q,0,false,179,0,5,dt);
  if(HeadingGuidance.error(q,pilot.heading())>Math.toRadians(25.001))throw new AssertionError("jam");
  pilot.update(-1,q,0,false,179,0,5,dt);
  if(pilot.heading().transform(new Vector3d(0,0,1)).x>=0)throw new AssertionError("reverse");
  pilot.update(0,q,0,false,179,0,5,dt);
  if(HeadingGuidance.error(q,pilot.heading())>1e-6||pilot.height()!=180)throw new AssertionError("release");
  // Simulate uninterrupted loss of height after descent input ends.
  pilot.update(0,q,0,true,178,-6,5,dt);
  for(int i=0;i<10/dt;i++)pilot.update(0,q,0,false,178-6*i*dt,-6,5,dt);
  double fixed=pilot.height();
  pilot.update(0,q,0,false,110,-6,5,dt);
  if(fixed<164||fixed>166||fixed!=pilot.height())throw new AssertionError("unbounded capture "+fixed);
  System.err.println("Pilot transitions passed at dt="+dt+", descent target="+fixed);
 }
 static void run(int hz,String mode,int speed,boolean disturb){
  var h=new HoverGuidance();h.limits(speed,5);
  var q=new Quaterniond();var target=new Quaterniond();var pilot=new com.vicoleagues.sablehorizon.control.PilotTargets(q);
  var p=new Vector3d();var v=new Vector3d(0,0,speed);var w=new Vector3d();
  var g=new Vector3d(0,-9.81,0);var inertia=new Matrix3d();
  double dt=1.0/hz,peak=0,tilt=0,last=0,yaw=0,release=0;
  for(int i=0;i<22*hz;i++){
   if(disturb&&i==2*hz){v.y-=1;w.x+=.4;w.z-=.3;}
   var r=q.transform(new Vector3d(3,1,2));
   var pos=new Vector3d(p).add(r).sub(3,1,2);
   var vel=w.cross(r,new Vector3d()).add(v);
   HoverGuidance.Demand d;
   if(mode.startsWith("auto")){
    boolean turn=mode.equals("auto90");
    h.target(turn?new Vector3d(500,0,0):new Vector3d(0,0,500),target.rotationY(turn?Math.PI/2:0));
    d=h.compute(pos,vel,q,w,1,inertia,g,dt,r);
   }else{
    int mask=1|(i>=12*hz?0:mode.equals("left")?64:mode.equals("right")?128:0);
    pilot.update(PilotInput.turn(mask),q,w.y,false,pos.y,vel.y,5,dt);
    h.target(new Vector3d(pos.x,pilot.height(),pos.z),pilot.heading());
    d=h.computeVelocityHoldingAltitude(pos,vel,q,w,1,inertia,g,dt,r,PilotInput.velocity(mask,Direction.SOUTH,HeadingGuidance.upright(q),speed));
   }
   peak=Math.max(peak,Math.abs(pos.y));
   double angle=Math.toDegrees(Math.acos(Math.clamp(q.transform(new Vector3d(0,1,0)).y,-1,1)));
   tilt=Math.max(tilt,angle);if(angle>1)last=i*dt-2;
   v.fma(dt,d.force()).fma(dt,g);p.fma(dt,v);
   w.fma(dt,d.torque());q.integrate(dt,w.x,w.y,w.z).normalize();
   yaw+=Math.toDegrees(w.y*dt);if(i+1==12*hz)release=yaw;
  }
  if(!Double.isFinite(yaw+peak+tilt)||peak>1.7||tilt>5||last>1.3)throw new AssertionError(mode);
  if((mode.equals("left")||mode.equals("right"))&&(Math.abs(release)<300||Math.abs(yaw-release)>12))throw new AssertionError("steering");
  if(mode.equals("auto90")&&Math.abs(90-yaw)>.1)throw new AssertionError("navigation");
  System.out.printf(java.util.Locale.ROOT,"%d,%s,%d,%b,%.4f,%.3f,%.3f,%.2f,%.2f,%.4f%n",hz,mode,speed,disturb,peak,tilt,last,release,yaw-release,p.y+q.transform(new Vector3d(3,1,2)).y-1);
 }
}

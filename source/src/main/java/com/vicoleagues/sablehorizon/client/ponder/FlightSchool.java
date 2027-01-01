package com.vicoleagues.sablehorizon.client.ponder;

import com.vicoleagues.sablehorizon.cockpit.CockpitContent;
import com.vicoleagues.sablehorizon.cockpit.LookHereBlock;
import net.createmod.catnip.math.Pointing;
import net.createmod.ponder.api.PonderPalette;
import net.createmod.ponder.api.scene.*;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.component.DataComponents;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.CustomData;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.RedstoneLampBlock;
import net.minecraft.world.level.block.RepeaterBlock;
import net.minecraft.world.phys.Vec3;
import static net.createmod.ponder.api.PonderPalette.*;

/** Small, replayable cutaways. World sections are illustrative, never live physics bodies. */
final class FlightSchool {
    private final SceneBuilder s;
    private final SceneBuildingUtil u;
    private static final BlockPos CAB=new BlockPos(4,2,4), A=new BlockPos(7,1,4), B=new BlockPos(1,1,4);
    private static final int PAGE=84;
    FlightSchool(SceneBuilder scene,SceneBuildingUtil util){s=scene;u=util;}
    private void begin(String id,String title){
        s.title(id,title);s.configureBasePlate(0,0,9);s.scaleSceneView(.75f);
        s.showBasePlate();s.idle(6);
    }
    private void line(String text){
        s.overlay().showText(PAGE-6).text(text).independent().attachKeyFrame();
        s.idle(PAGE);
    }
    private void show(Selection area){s.world().showSection(area,Direction.DOWN);s.idle(10);}
    private void focus(BlockPos pos,PonderPalette color){
        s.overlay().showOutline(color,pos,u.select().position(pos),PAGE-8);
    }
    private void click(BlockPos pos,ItemStack item,boolean sneak){
        var tip=s.overlay().showControls(Vec3.atCenterOf(pos).add(0,1,0),Pointing.DOWN,55).rightClick();
        if(!item.isEmpty())tip.withItem(item);
        if(sneak)tip.whileSneaking();
    }
    private Selection hull(){return u.select().fromTo(2,1,4,6,2,4);}
    private Selection ship(){return u.select().fromTo(6,2,4,8,2,4);}
    private void stations(){show(u.select().position(A).add(u.select().position(B)));}
    private void signal(boolean on){
        s.world().setBlock(B.east(),Blocks.REDSTONE_LAMP.defaultBlockState().setValue(RedstoneLampBlock.LIT,on),false);
    }
    void power(){
        begin("power","Powering a shaft thruster");
        show(u.select().fromTo(4,1,4,4,2,4));focus(CAB,GREEN);
        s.overlay().showBigLine(BLUE,new Vec3(4,2.5,4.5),new Vec3(1,2.5,4.5),76);
        line("The open nozzle points along the blue line. Thrust pushes the craft the other way.");
        show(u.select().fromTo(5,1,4,7,2,4));
        s.overlay().showOutline(INPUT,"shaft",u.select().fromTo(5,2,4,6,2,4),76);
        line("Connect a powered shaft to the back of the nozzle.");
        focus(CAB.east(3),GREEN);s.effects().indicateSuccess(CAB);
        line("More speed gives more thrust up to 256 RPM. Reversing the shaft does not reverse thrust.");
        s.world().hideSection(u.select().position(CAB.east()),Direction.UP);focus(CAB,RED);
        line("A stopped or overstressed drive cannot lift the craft. Check the shaft before takeoff.");
    }
    void bridge(){
        begin("bridge","One cockpit and one heading");
        show(hull());focus(CAB,GREEN);
        line("Assemble one Blaze Cockpit on the same craft as its engines.");
        show(u.select().position(CAB.above()));focus(CAB.above(),BLUE);
        line("Point the Look Here arrow toward the bow. This sets the direction used in cruise.");
        var wrong=CAB.east(2).above();show(u.select().position(wrong));focus(wrong,RED);
        line("Opposing arrows prevent automatic navigation.");
        s.world().setBlock(wrong,CockpitContent.LOOK_HERE.get().defaultBlockState().setValue(LookHereBlock.FACING,Direction.NORTH),false);
        s.effects().indicateSuccess(wrong);focus(wrong,GREEN);
        line("Use a wrench to align all arrows before binding a schedule.");
    }
    private ItemStack gun(int mode){
        var stack=new ItemStack(CockpitContent.LINKER.get());
        CustomData.update(DataComponents.CUSTOM_DATA,stack,root->{
            var tag=new net.minecraft.nbt.CompoundTag();tag.putInt("Mode",mode);root.put("sablehorizon:linker",tag);
        });
        return stack;
    }
    void edit(){
        begin("edit_group","Editing a selection");
        show(hull());var jet=CAB.east();
        click(jet,gun(1),false);focus(jet,BLUE);
        line("Right-click an engine to mark it. Click again to unmark it.");
        click(CAB,gun(1),false);s.effects().indicateSuccess(jet);
        line("Right-click air to cycle modes. In cyan, click the cockpit to include only the marked additions.");
        click(jet,gun(2),false);focus(jet,OUTPUT);
        line("Orange excludes marked engines when you confirm. Other settings stay unchanged.");
        click(CAB.above().east(2),gun(2),true);
        line("Sneak and right-click air to discard the preview. No changes are applied.");
    }
    void pilot(){
        begin("pilot","Taking manual control");
        show(hull());var seat=CAB.north();show(u.select().position(seat));focus(seat,GREEN);
        line("Place the controller against any face of the cockpit. Assemble both on the same craft.");
        click(seat,ItemStack.EMPTY,false);
        line("Right-click with an empty hand to pilot. Your first input pauses the route.");
        var craft=s.world().makeSectionIndependent(hull().add(u.select().position(seat)));
        s.world().configureCenterOfRotation(craft,Vec3.atCenterOf(CAB));
        s.world().moveSection(craft,new Vec3(0,1.2,0),32);
        s.world().rotateSection(craft,0,40,0,45);
        line("Steer independently of the camera. On exit the cockpit tries to hold position.");
        s.world().rotateSection(craft,0,-40,0,32);s.world().moveSection(craft,new Vec3(0,-1.2,0),32);
        s.idle(34);click(seat,ItemStack.EMPTY,true);
        line("Sneak and right-click to configure controls. Choose a starting stop and resume the route.");
    }
    void schedule(){
        begin("schedule","Planning a two-stop route");
        stations();focus(A,BLUE);focus(B,BLUE);
        line("Place stations on fixed ground at two different locations. Set the docking height and heading.");
        var item=new ItemStack(CockpitContent.SCHEDULE.get());
        click(A,item,false);focus(A,GREEN);
        line("Use the schedule on the first station to record it.");
        click(B,item,false);focus(B,GREEN);s.overlay().showLine(GREEN,Vec3.atCenterOf(A).add(0,.6,0),Vec3.atCenterOf(B).add(0,.6,0),70);
        line("Add the second station. Edit the schedule in air and set cruise height above both docking points.");
        show(ship());click(A.above(),item,false);
        line("Right-click the assembled vehicle to bind it. Bind again after editing the schedule.");
    }
    void route(){
        begin("route","From takeoff to touchdown");
        stations();show(u.select().fromTo(4,1,4,4,2,5));var craft=s.world().showIndependentSection(ship(),Direction.DOWN);
        s.idle(14);s.world().moveSection(craft,new Vec3(0,2,0),46);
        line("The craft climbs before heading to the next stop. Keep the departure column clear.");
        focus(new BlockPos(4,2,4),OUTPUT);
        s.world().moveSection(craft,new Vec3(-6,0,0),74);
        line("Loaded terrain can raise the cruise target. Leave enough clearance over unsurveyed terrain.");
        s.world().moveSection(craft,new Vec3(0,-2,0),70);
        line("Align before descending. For ground contact, match the hull bottom to a flat, solid pad.");
        s.effects().indicateSuccess(B);
        line("After settling, the craft waits. A higher docking point keeps it hovering instead.");
        s.world().moveSection(craft,new Vec3(0,2,0),30);s.idle(32);
        s.world().moveSection(craft,new Vec3(6,0,0),64);
        line("Once released, it climbs and continues the loop.");
    }
    void radar(){
        begin("radar","Finding a flight");
        var radar=new BlockPos(4,1,1);stations();show(u.select().position(radar));click(radar,ItemStack.EMPTY,false);
        line("Open the radar with an empty hand. Check the vehicle name, status and next stop.");
        var craft=s.world().showIndependentSection(ship(),Direction.DOWN);s.idle(14);
        s.world().moveSection(craft,new Vec3(-6,0,0),65);focus(B,BLUE);
        line("Recall needs a free station in the same dimension. Check the pearl cost before confirming.");
        show(u.select().position(B.east()));signal(true);s.effects().indicateRedstone(B);
        line("A docked flight powers the station. Use its redstone signal to run platform equipment.");
        signal(false);s.world().moveSection(craft,new Vec3(0,1,0),34);
        line("A display link can show arrival time, stops remaining or flight status.");
    }
    void dispatch(){
        begin("dispatch","Sharing a berth");
        stations();var craft=s.world().showIndependentSection(ship(),Direction.DOWN);
        show(u.select().position(B.east()));signal(true);focus(B,RED);
        line("A reserved berth admits one flight at a time.");
        s.world().moveSection(craft,new Vec3(-2,1.5,2),46);
        line("Waiting flights use separate holding slots. Check radar for queue position.");
        signal(false);focus(B,GREEN);
        line("The next flight is admitted after the departing craft clears the berth.");
        s.world().moveSection(craft,new Vec3(-4,0,-2),44);s.idle(46);
        s.world().moveSection(craft,new Vec3(0,-1.5,0),30);
        line("Set holding offsets away from the runway. Leave room for the whole queue.");
    }
    void damage(){
        begin("damage","Balancing an uneven craft");
        show(hull());
        for(int i:new int[]{-2,-1,1,2})focus(CAB.east(i),GREEN);
        line("Spread thrust around the centre of mass. Leave capacity for braking and turning.");
        focus(CAB.east(2),RED);s.idle(25);
        s.world().hideSection(u.select().position(CAB.east(2)),Direction.UP);
        line("Losing an engine changes both the available force and the turning moment.");
        for(int i:new int[]{-2,-1,1})s.overlay().showBigLine(GREEN,new Vec3(4.5+i,2.5,3.95),new Vec3(4.5+i,2.5,i==-2?3.4:1.9),75);
        line("The controller redistributes demand among surviving engines within their limits.");
        show(u.select().position(CAB.east(2)));s.effects().indicateSuccess(CAB.east(2));
        line("Check power on every drive in a mixed setup. Replace missing lift before flying again.");
    }
    private void feed(boolean on){
        for(int x=2;x<=5;x++){
            s.world().setBlock(new BlockPos(x,1,4),Blocks.REPEATER.defaultBlockState()
                    .setValue(RepeaterBlock.FACING,Direction.WEST).setValue(RepeaterBlock.POWERED,on),false);
            s.idle(3);
        }
    }
    void interchange(){
        begin("interchange","Connecting a train to a departure gate");
        // Face the screen. The incoming line is on the viewer's left.
        s.rotateCameraY(180);s.idle(36);
        var radar=new BlockPos(6,1,4);
        var lamp=radar.east();
        show(u.select().position(B));focus(B,GREEN);
        line("Mark a platform on a Simurail line. The station powers up after a scheduled train stops for one second.");
        show(u.select().fromTo(6,1,4,6,2,4));focus(radar.above(),BLUE);
        click(radar.above(),CockpitContent.SCHEDULE.get().getDefaultInstance(),false);
        line("Put a radar under the airport station. Select Wait for signal at this stop in the flight schedule.");
        show(u.select().fromTo(2,1,4,5,1,4));
        s.overlay().showBigLine(GREEN,new Vec3(1.5,2,4.5),new Vec3(6,2,4.5),76);
        line("Face the radar. Feed a repeater into its left side. Use a straight line of dust and repeaters up to 128 blocks long.");
        show(u.select().position(radar.south()).add(u.select().position(radar.north())).add(u.select().position(lamp)));
        feed(true);click(radar.south(),ItemStack.EMPTY,false);focus(radar.south(),GREEN);
        line("Fit a front button and a rear lever. With the lever off, wait for both vehicles to dock before pressing the button.");
        s.world().setBlock(lamp,Blocks.REDSTONE_LAMP.defaultBlockState().setValue(RedstoneLampBlock.LIT,true),false);
        focus(lamp,GREEN);s.effects().indicateSuccess(lamp);
        line("Passengers have 25 seconds to board. The right lamp grants permission. The runway must still be clear.");
        feed(false);s.world().setBlock(lamp,Blocks.REDSTONE_LAMP.defaultBlockState(),false);focus(radar.west(),RED);
        line("A broken line before the takeoff roll cancels clearance. Restore the connection and confirm again.");
        s.rotateCameraY(160);s.idle(32);click(radar.north(),ItemStack.EMPTY,false);focus(radar.north(),BLUE);
        line("Switch on the rear lever for direct operation. A train arrival grants permission immediately, without boarding time.");
    }
    void limits(){
        begin("limits","Full power and automatic braking");
        show(hull());focus(CAB,BLUE);click(CAB,ItemStack.EMPTY,false);
        line("Open the cockpit. Use driving settings under consist and speed for trains, or flight settings for aircraft.");
        focus(CAB.west(),GREEN);focus(CAB.east(),GREEN);
        line("Select MAX and save. Power and drag determine straight-line speed. Enter a number to restore a limit.");
        s.overlay().showBigLine(GREEN,new Vec3(1,1,6),new Vec3(6,1,6),76);
        s.overlay().showBigLine(RED,new Vec3(6,1,6),new Vec3(7,1,5),76);
        s.overlay().showBigLine(GREEN,new Vec3(7,1,5),new Vec3(7,1,2),76);
        line("Automatic trains brake for the actual track and axle limits. They accelerate again as the rear clears the bend.");
        show(u.select().position(CAB.north()));focus(CAB.north(),BLUE);
        line("Planes slow before turns and approaches while keeping enough lift. In pilot cruise, V toggles MAX by default.");
        click(CAB,CockpitContent.SCHEDULE.get().getDefaultInstance(),false);
        line("Airships slow according to available distance and braking authority. Set individual leg speeds to fine-tune an approach.");
    }
    void tuning(){
        begin("tuning","Tuning the cockpit");
        show(hull());click(CAB,ItemStack.EMPTY,false);
        line("Open the cockpit with an empty hand. Local settings take priority over the schedule.");
        var craft=s.world().makeSectionIndependent(hull());
        s.world().moveSection(craft,new Vec3(0,1.7,0),20);s.idle(22);
        s.world().moveSection(craft,new Vec3(0,-1.1,0),20);s.idle(22);s.world().moveSection(craft,new Vec3(0,.7,0),22);
        line("P corrects error. Excessive gain can cause overshoot. Change one axis at a time.");
        s.world().moveSection(craft,new Vec3(0,-.35,0),36);
        line("D damps rapid changes. Start small and compare settling time.");
        s.world().moveSection(craft,new Vec3(0,-.95,0),62);
        line("Recheck altitude, speed, tilt and heading. Tuning cannot make up for missing thrust.");
    }
}

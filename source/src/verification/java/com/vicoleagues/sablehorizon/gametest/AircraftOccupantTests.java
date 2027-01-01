package com.vicoleagues.sablehorizon.gametest;

import com.mojang.authlib.GameProfile;
import com.simibubi.create.content.contraptions.actors.seat.SeatBlock;
import com.simibubi.create.content.contraptions.actors.seat.SeatEntity;
import com.vicoleagues.sablehorizon.SableHorizon;
import com.vicoleagues.sablehorizon.airport.AircraftOccupants;
import com.vicoleagues.sablehorizon.airport.AircraftSeatReturn;
import com.vicoleagues.sablehorizon.navigation.NavigationService;
import dev.ryanhcode.sable.Sable;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.MoverType;
import net.minecraft.world.level.GameType;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.common.util.FakePlayer;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;
import org.joml.Vector3d;
import static com.vicoleagues.sablehorizon.airport.AirlineFlight.Phase.*;

@GameTestHolder("sablehorizon_airport")
@PrefixGameTestTemplate(false)
public final class AircraftOccupantTests {
    private static void place(AirportTests.Rig r,LivingEntity who,BlockPos block,double height){
        var p=r.sub.logicalPose().transformPosition(new Vector3d(block.getX()+.5,block.getY()+height,block.getZ()+.5));
        who.setPos(p.x,p.y,p.z);
    }
    private static boolean aboard(AirportTests.Rig r,LivingEntity who){
        return AircraftOccupants.aboard(r.l,r.sub,who);
    }
    // NeoForge FakePlayer refuses every startRiding call. Exercise the real
    // passenger lifecycle with a server player and a silent connection.
    private static net.minecraft.server.level.ServerPlayer passenger(AirportTests.Rig r,GameProfile profile){
        var server=r.l.getServer();
        var p=new net.minecraft.server.level.ServerPlayer(server,r.l,profile,net.minecraft.server.level.ClientInformation.createDefault());
        var connection=new net.minecraft.network.Connection(net.minecraft.network.protocol.PacketFlow.SERVERBOUND);
        p.connection=new net.minecraft.server.network.ServerGamePacketListenerImpl(server,connection,p,
                net.minecraft.server.network.CommonListenerCookie.createInitial(profile,false)){
            @Override public void send(net.minecraft.network.protocol.Packet<?> packet){}
            @Override public void send(net.minecraft.network.protocol.Packet<?> packet,net.minecraft.network.PacketSendListener listener){}
        };
        return p;
    }
    @GameTest(template="empty",timeoutTicks=220)
    public static void passengerRejoin(GameTestHelper h){
        var r=new AirportTests.Rig(h,36700);
        var second=com.vicoleagues.sablehorizon.aero.Trainer.assemble(r.l,r.b.pad().above(3),r.b.direction().getOpposite(),null);
        var otherCab=NavigationService.cockpit(second).getBlockPos();
        var otherPos=java.util.stream.Stream.of(Direction.NORTH,Direction.SOUTH,Direction.WEST,Direction.EAST)
                .map(d->otherCab.relative(d,2)).filter(at->r.l.getBlockState(at).getBlock() instanceof SeatBlock)
                .findFirst().orElseThrow();
        var cab=NavigationService.cockpit(r.sub).getBlockPos();
        var pos=java.util.stream.Stream.of(Direction.NORTH,Direction.SOUTH,Direction.WEST,Direction.EAST)
                .map(d->cab.relative(d,2)).filter(at->r.l.getBlockState(at).getBlock() instanceof SeatBlock)
                .findFirst().orElseThrow();
        var profile=new GameProfile(UUID.randomUUID(),"SeatReturn");
        var old=passenger(r,profile);
        var player=passenger(r,profile);
        var others=passenger(r,new GameProfile(UUID.randomUUID(),"OtherRider"));
        var service=new AircraftSeatReturn();
        Runnable stand=()->{
            double height=r.l.getBlockState(pos).getCollisionShape(r.l,pos).max(Direction.Axis.Y);
            place(r,player,pos,height);
            h.assertTrue(aboard(r,player),"seat does not support reconnecting player");
        };
        Runnable depart=()->{
            place(r,old,pos,.375);
            SeatBlock.sitDown(r.l,pos,old);
            h.assertTrue(old.isPassenger() && aboard(r,old),"setup seated passenger");
            var entity=old.getVehicle();
            service.leave(old,100);
            old.stopRiding();entity.discard();
            h.assertTrue(!SeatBlock.isSeatOccupied(r.l,pos),"stale seat entity");
            stand.run();
        };
        h.runAtTickTime(25,()->{
            r.bind();
            depart.run();service.join(player,120);service.tick(123);
            h.assertTrue(!player.isPassenger(),"wait for position sync");
            service.tick(124);
            h.assertTrue(player.isPassenger() && player.getVehicle().blockPosition().equals(pos)
                    && aboard(r,player) && !r.drive.piloted(),"same physical seat and no pilot lease");
            var restored=player.getVehicle();
            player.stopRiding();restored.discard();stand.run();
            service.leave(player,126);service.join(player,130);service.tick(140);
            h.assertTrue(!player.isPassenger(),"standing passenger must stay standing");
            depart.run();service.join(player,211);place(r,player,pos,1.35);
            service.tick(215);service.tick(216);
            h.assertTrue(!player.isPassenger(),"do not mount before position sync");
            stand.run();service.tick(217);
            h.assertTrue(player.isPassenger() && player.getVehicle().blockPosition().equals(pos),"late floor contact at tick six");
            var delayed=player.getVehicle();
            player.stopRiding();delayed.discard();
            depart.run();service.join(player,120);
            place(r,others,pos,.375);SeatBlock.sitDown(r.l,pos,others);
            service.tick(124);
            h.assertTrue(!player.isPassenger() && others.isPassenger(),"another rider kept their seat");
            var occupied=others.getVehicle();
            others.stopRiding();occupied.discard();service.tick(125);
            h.assertTrue(!player.isPassenger(),"do not retry after a conflict");
            depart.run();service.join(player,120);player.setShiftKeyDown(true);
            service.tick(121);player.setShiftKeyDown(false);service.tick(124);
            h.assertTrue(!player.isPassenger(),"sneaking cancels the pending mount");
            depart.run();service.join(player,120);place(r,player,cab.north(7),1);
            service.tick(124);service.tick(140);
            h.assertTrue(!player.isPassenger(),"do not bring a passenger back from the aisle");
            stand.run();service.tick(141);
            h.assertTrue(!player.isPassenger(),"do not retry after the position window");
            depart.run();service.join(player,120);
            var feet=second.logicalPose().transformPosition(new Vector3d(otherPos.getX()+.5,otherPos.getY()+.375,otherPos.getZ()+.5));
            player.setPos(feet.x,feet.y,feet.z);
            SeatBlock.sitDown(r.l,otherPos,player);
            var newSeat=player.getVehicle();
            service.tick(124);
            h.assertTrue(newSeat!=null && player.getVehicle()==newSeat && AircraftOccupants.aboard(r.l,second,player),
                    "do not change an occupied seat on another aircraft");
            player.stopRiding();newSeat.discard();
            depart.run();service.join(player,120);
            var state=r.l.getBlockState(pos);
            r.l.removeBlock(pos,false);service.tick(124);r.l.setBlockAndUpdate(pos,state);
            h.assertTrue(!player.isPassenger(),"seat removed after login");
            depart.run();service.join(player,701);service.tick(705);
            h.assertTrue(!player.isPassenger(),"expired after 600 ticks");
            depart.run();service.join(player,120);
            NavigationService.unbind(r.l,r.sub.getUniqueId());r.bind();stand.run();service.tick(124);
            h.assertTrue(!player.isPassenger(),"flight binding replaced");
            SableHorizon.LOG.info("SEAT rejoin original, late sync, no control, standing, conflict, sneak, away, other aircraft, removal, expiry and rebind passed");
            r.close(h);
        });
    }
    @GameTest(template="empty",timeoutTicks=350)
    public static void standingPassengers(GameTestHelper h){
        var r=new AirportTests.Rig(h,29800);
        var cab=NavigationService.cockpit(r.sub).getBlockPos();
        var center=cab.north(3);
        var deck=center.north(4);
        var wing=center.east(6).north();
        var rider=EntityType.ARMOR_STAND.create(r.l);
        var pedestrian=EntityType.ARMOR_STAND.create(r.l);
        var player=new FakePlayer(r.l,new GameProfile(UUID.randomUUID(),"Passenger"));
        var cow=EntityType.COW.create(r.l);
        var runway=r.a.point(110,0).above();
        h.onEachTick(()->{
            int tick=(int)h.getTick();
            if(tick==25){
                r.bind();
                var seat=new SeatEntity(r.l);
                var pos=cab.north(2);
                seat.setPos(pos.getX()+.5,pos.getY(),pos.getZ()+.5);
                place(r,rider,pos,1);
                h.assertTrue(rider.startRiding(seat,true),"failed to sit");
                h.assertTrue(aboard(r,rider),"Create seat on aircraft");
                rider.stopRiding();
                seat.discard();
                place(r,player,cab.south(2),.5);
                h.assertTrue(aboard(r,player),"nose slab");
                place(r,player,wing,11/16.);
                h.assertTrue(aboard(r,player),"thin wing");
                place(r,player,wing,1);
                h.assertTrue(!aboard(r,player),"above wing without contact");
                place(r,player,center.east(5).north(6),1);
                h.assertTrue(!aboard(r,player),"empty space beside fuselage");
                place(r,player,deck,1);
                player.setGameMode(GameType.SURVIVAL);
                var before=player.position();
                player.move(MoverType.SELF,new Vec3(.6,0,0));
                h.assertTrue(player.getX()-before.x>.5 && aboard(r,player),"walking over deck edge");
                player.move(MoverType.SELF,new Vec3(.4,0,0));
                h.assertTrue(!aboard(r,player),"stepped clear of deck");

                place(r,rider,deck,1);
                place(r,pedestrian,wing,11/16.);
                r.l.addFreshEntity(rider);
                r.l.addFreshEntity(pedestrian);
                r.lever(r.from,true);
            }
            if(tick==60){
                h.assertTrue(Sable.HELPER.getTrackingSubLevel(pedestrian)==r.sub && aboard(r,pedestrian),"wing contact");
                // Step onto the pavement without giving Sable another collision tick.
                pedestrian.setPos(pedestrian.getX(),r.a.floor(),pedestrian.getZ());
                h.assertTrue(!aboard(r,pedestrian),"stale wing contact");
                player.setPos(pedestrian.position());
                r.l.addNewPlayer(player);
                cow.setNoAi(true);
                cow.setPersistenceRequired();
                cow.setPos(runway.getBottomCenter());
                h.assertTrue(r.l.addFreshEntity(cow),"cow spawn on runway");
            }
            if(tick==100){
                var f=r.binding.airline;
                h.assertTrue(Sable.HELPER.getTrackingSubLevel(rider)==r.sub && aboard(r,rider),"standing on deck");
                h.assertTrue(pedestrian.onGround() && !aboard(r,pedestrian),"under wing on pavement");
                h.assertTrue(player.isAlive() && !player.isSpectator() && !aboard(r,player),"player on pavement");
                h.assertTrue(f.phase()==STAND && f.reason().equals("OCCUPIED"),"pedestrian ignored: "+f.reason());
                long start=System.nanoTime();
                int hits=0;
                for(int i=0;i<1000;i++){
                    if(aboard(r,rider))hits++;
                    if(!aboard(r,pedestrian))hits++;
                }
                h.assertTrue(hits==2000,"inconsistent passenger classification");
                SableHorizon.LOG.info("AIRPORT 2000 passenger checks in {} us",(System.nanoTime()-start)/1000);
            }
            // Follow the real standing passenger. FakePlayer has no movement tick.
            if(tick>=100)player.setPos(rider.position());
            if(tick==140){
                var f=r.binding.airline;
                h.assertTrue(aboard(r,rider) && aboard(r,player),"lost passenger while taxiing");
                h.assertTrue(cow.isAlive() && cow.blockPosition().equals(runway) && !aboard(r,cow),"cow left runway");
                h.assertTrue(pedestrian.isAlive() && !aboard(r,pedestrian),"pavement control moved");
                h.assertTrue(f.phase()==TAXI_OUT && r.binding.berth!=null && !f.reason().equals("OCCUPIED"),
                        "passenger or animal blocked taxi: "+f.phase()+" "+f.reason());
                SableHorizon.LOG.info("AIRPORT pedestrian stopped departure; passenger and runway cow cleared for taxi");
                r.l.removePlayerImmediately(player,Entity.RemovalReason.DISCARDED);
                cow.discard();
                pedestrian.discard();
                rider.discard();
                r.close(h);
            }
        });
    }
}

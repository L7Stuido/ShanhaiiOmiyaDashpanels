package com.shanhaii.couplingsmoke;

import com.shanhaii.dashpanels.reverser.content.*;
import com.shanhaii.dashpanels.reverser.index.ReverserModules;
import com.shanhaii.dashpanels.reverser.traction.PhysicalTraction;
import com.shanhaii.omiyadashpanels.operations.RailwayOperations;
import dev.rew1nd.sableschematicapi.blueprint.*;
import dev.ryanhcode.sable.api.sublevel.SubLevelContainer;
import dev.ryanhcode.sable.sublevel.ServerSubLevel;
import edn.lakeopossmc.drivebysable.cable.CableNetworkManager;
import moth.boxxed.panels.api.module.Module;
import moth.boxxed.panels.api.panel.AbstractPanelBlockEntity;
import net.minecraft.core.*;
import net.minecraft.gametest.framework.*;
import net.minecraft.nbt.*;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.gametest.*;
import java.nio.file.Path;
import java.util.*;

@GameTestHolder("door_consist_trial") @PrefixGameTestTemplate(false)
public class DoorConsistTrial {
    record Sink(BlockPos pos,Direction face,boolean left){}
    record Car(TrainControlModule desk,Module left,Module right,Module reverser,CouplingSocketModule front,
               CouplingSocketModule rear,List<Sink> doors){}

    static Car place(GameTestHelper h,String name,int index) throws Exception {
        var file=Path.of(System.getProperty("doorBlueprints"),name);
        var tag=NbtIo.readCompressed(file,NbtAccounter.unlimitedHeap());
        // Keep the original seats, panels, door blocks and their real DBS destinations.
        // Only the test lead selector and the six electrical trainline links are supplied separately.
        var wires=tag.getCompound("global_extra_data").getCompound("sable_schematic_api:drivebysable/cables")
                .getList("connections",Tag.TAG_COMPOUND);
        wires.removeIf(t->!((CompoundTag)t).getString("channel").contains("侧车门"));
        // Set the saved pose itself: Sable restores it during placement and cable updates.
        boolean flipped=index==3;
        double yaw=Math.toRadians(index*4)+(flipped?Math.PI:0);
        var pose=tag.getList("sub_levels",Tag.TAG_COMPOUND).getCompound(0).getCompound("relative_pose").getCompound("orientation");
        pose.putDouble("x",0);pose.putDouble("y",Math.sin(yaw/2));pose.putDouble("z",0);pose.putDouble("w",Math.cos(yaw/2));
        var level=h.getLevel();
        var placement=SableBlueprintPlacer.place(level,SableBlueprint.load(tag),
                Vec3.atCenterOf(h.absolutePos(new BlockPos(index*24,10,0))));
        var body=(ServerSubLevel)SubLevelContainer.getContainer(level).getSubLevel(placement.subLevelUuidMap().values().iterator().next());
        var modules=new ArrayList<Module>();
        for(var holder:body.getPlot().getLoadedChunks())for(var be:holder.getChunk().getBlockEntities().values())
            if(be instanceof AbstractPanelBlockEntity panel){panel.init();CouplingPanels.observe(panel);modules.addAll(panel.getModules().values());}
        var desk=(TrainControlModule)modules.stream().filter(TrainControlModule.class::isInstance).findFirst().orElseThrow();
        var left=named(modules,"左侧车门");var right=named(modules,"右侧车门");
        var reverser=named(modules,"换向器");
        var cab=PhysicalTraction.cab(desk);
        h.assertTrue(cab!=null && cab.forward==(index==0?Direction.EAST:Direction.NORTH),"original seat orientation on car "+index);
        var front=CouplingSmoke.module(desk.parentBlockEntity,ReverserModules.COUPLING_SOCKET.get(),"test front",24);
        var rear=CouplingSmoke.module(desk.parentBlockEntity,ReverserModules.COUPLING_SOCKET.get(),"test rear",28);
        var doors=new ArrayList<Sink>();
        for(var t:wires){
            var w=(CompoundTag)t;
            if(w.contains("sink_channel"))continue;
            var dest=w.getCompound("sink_ref").getCompound("local_pos");
            var src=w.getCompound("source_ref").getCompound("local_pos");
            boolean isLeft=w.getString("channel").startsWith("左");
            var p=(isLeft?left:right).getParentPos().offset(dest.getInt("x")-src.getInt("x"),dest.getInt("y")-src.getInt("y"),dest.getInt("z")-src.getInt("z"));
            var face=Direction.from3DDataValue(w.getByte("direction"));
            if(!level.getBlockState(p).getBlock().builtInRegistryHolder().key().location().toString().equals("omiyadoors:configurable_door"))continue;
            doors.add(new Sink(p,face,isLeft));
        }
        h.assertTrue(doors.size()==4,"four real Omiya door destinations on car "+index+" found "+doors.size());
        return new Car(desk,left,right,reverser,front,rear,doors);
    }
    static Module named(List<Module> modules,String name){return modules.stream().filter(m->m.getName().equals(name)).findFirst().orElseThrow();}

    @GameTest(template="empty",timeoutTicks=600)
    public static void seven_car_push_button_doors(GameTestHelper h) throws Exception {
        var level=h.getLevel();var cars=new ArrayList<Car>();
        for(int i=0;i<7;i++)cars.add(place(h,i==0?"189-tn-dec2.nbt":i%2==1?"189-mt-nov8.nbt":"189-t-nov8.nbt",i));
        for(int i=1;i<cars.size();i++){
            var prev=cars.get(i-1).rear;var next=cars.get(i).front;
            // Compensate the copied desk offset on the reversed car before coupling.
            var delta=prev.port(0).worldPoint().add(18,0,0).subtract(next.port(0).worldPoint());
            var body=CouplingPanels.body(next);body.logicalPose().position().add(delta.x,delta.y,delta.z);body.updateLastPose();
            h.assertTrue(CouplingNetworkSavedData.connect(level,CouplingEndpointReference.of(prev),CouplingEndpointReference.of(next)),"connect "+i);
        }
        var lead=cars.getFirst();
        var source=lead.desk.getParentPos().above(2);
        level.setBlockAndUpdate(source,net.minecraft.world.level.block.Blocks.REDSTONE_BLOCK.defaultBlockState());
        CableNetworkManager.createConnection(level,source,lead.desk.getParentPos(),Direction.UP,CableNetworkManager.WORLD_CHANNEL,lead.desk.getName()+" - switch");
        CableNetworkManager.trySetSignalAt(level,source,CableNetworkManager.WORLD_CHANNEL,15);
        CableNetworkManager.get(level).flushPendingGraphRebuild(level);
        var ops=RailwayOperations.get(level.getServer());
        RailwayOperations.Run stop=null;
        var update=Class.forName("com.shanhaii.omiyadashpanels.operations.TimetableDoors").getDeclaredMethod("update",
                net.minecraft.server.level.ServerLevel.class,RailwayOperations.class,RailwayOperations.Run.class,TrainControlModule.class,
                List.class,long.class,boolean.class,boolean.class);
        update.setAccessible(true);
        for(boolean automatic:List.of(false,true))for(int sign:List.of(1,-1))for(int side:List.of(1,0,2,0)){
            h.assertTrue(CouplingControls.command(lead.reverser,sign),"reverser ready");
            if(automatic){
                if(side!=0){
                    var step=new RailwayOperations.Step(RailwayOperations.Action.STOP,"189",0,0,"","",null,null,null,
                            .5,2000,2000,60,null,null,side==1?RailwayOperations.DoorSide.LEFT:RailwayOperations.DoorSide.RIGHT);
                    var route=new RailwayOperations.Route(UUID.randomUUID(),"189",1,List.of(step),true,true);
                    stop=new RailwayOperations.Run(UUID.randomUUID(),UUID.randomUUID(),"189",route,(long)ops.seconds());
                    stop.arrived=(long)ops.seconds();
                }else{
                    stop.arrived-=2000;
                    stop.doorsOpenedAt=level.getGameTime()-25;
                }
                update.invoke(null,level,ops,stop,lead.desk,PhysicalTraction.cabModules(lead.desk),level.getGameTime(),false,sign<0);
            }else{
                DoorControls.setPressed(lead.left,side==1);DoorControls.setPressed(lead.right,side==2);
            }
            TrainControlNetwork.tick(level);
            for(int i=0;i<cars.size();i++){
                var car=cars.get(i);var view=TrainControlNetwork.view(level,car.desk);
                h.assertTrue(view!=null && view.vehicles()==7 && view.transmitter()==lead.desk,"seven connected, lead elected, car "+i);
                if(i>0)h.assertTrue(TrainControlMonitor.match(car.left,view,false,car.desk.status()).equals("controlled"),
                        "door takeover on car "+i+", alignment="+view.doorAlignment());
                var leftPos=car.doors.stream().filter(Sink::left).findFirst().orElseThrow().pos;
                var rightPos=car.doors.stream().filter(s->!s.left && s.pos.getX()==leftPos.getX()).findFirst().orElseThrow().pos;
                var body=CouplingPanels.body(car.desk);
                var across=body.logicalPose().transformNormal(new org.joml.Vector3d(
                        leftPos.getX()-rightPos.getX(),0,leftPos.getZ()-rightPos.getZ()));
                var travel=CouplingPanels.body(lead.desk).logicalPose().transformNormal(new org.joml.Vector3d(sign,0,0));
                boolean localLeftIsTravelLeft=travel.x*across.z-travel.z*across.x<0;
                for(var sink:car.doors){
                    boolean want=side!=0 && (sink.left==localLeftIsTravelLeft)==(side==1);
                    int signal=CableNetworkManager.get(level).getSignalAt(sink.pos,sink.face);
                    var entity=level.getBlockEntity(sink.pos);
                    entity.getClass().getMethod("onRedstoneChanged").invoke(entity);
                    boolean opened=entity.saveWithoutMetadata(level.registryAccess()).getBoolean("TargetOpen");
                    h.assertTrue(opened==want,"physical door target car="+i+" side="+side+" sign="+sign+" wire="+signal+" expected="+want+" target="+opened);
                    h.assertTrue(signal==(want?1:0),"Selected Button output car="+i+" sign="+sign+" side="+side+" automatic="+automatic+" signal="+signal+" localLeft="+sink.left+" alignment="+view.doorAlignment()
                            +" buttons="+CouplingControls.read(car.left)+"/"+CouplingControls.read(car.right)
                            +" sink="+sink.pos);
                }
            }
        }
        System.out.println("SEVEN_189_CARS_28_DOOR_INPUTS_MANUAL_AUTO_FORWARD_REVERSE_OK");
        h.succeed();
    }
}

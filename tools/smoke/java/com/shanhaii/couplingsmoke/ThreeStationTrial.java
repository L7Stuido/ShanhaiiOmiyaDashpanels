package com.shanhaii.couplingsmoke;

import com.google.gson.*;
import com.shanhaii.dashpanels.reverser.content.*;
import com.shanhaii.dashpanels.reverser.index.*;
import com.shanhaii.dashpanels.reverser.traction.*;
import com.shanhaii.omiyadashpanels.cab.CabBindings;
import com.shanhaii.omiyadashpanels.operations.*;
import com.simibubi.create.Create;
import com.simibubi.create.content.trains.graph.*;
import com.simibubi.create.content.trains.track.*;
import dev.ryanhcode.sable.api.SubLevelAssemblyHelper;
import dev.ryanhcode.sable.companion.math.BoundingBox3i;
import dev.ryanhcode.sable.sublevel.ServerSubLevel;
import jp.omiyalab.omiyasignals.data.DispatchSavedData;
import jp.omiyalab.omiyasignals.model.*;
import jp.omiyalab.omiyasignals.rail.RailIds;
import net.createmod.catnip.data.Couple;
import moth.boxxed.panels.api.panel.AbstractPanelBlockEntity;
import moth.boxxed.panels.index.PanelBlocks;
import net.minecraft.core.*;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.gametest.framework.*;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.*;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.gametest.*;
import java.util.*;

@GameTestHolder("three_station_trial") @PrefixGameTestTemplate(false)
public class ThreeStationTrial {
    static final int X=8,Y=-59;
    static final String[] NAMES={"南岸","中央","北港"};
    final int[] STOPS={16,56,96};
    int trackX=X,spawnZ=9;
    String number="T03";
    boolean lead=true,cycleService=false;
    Direction hookDirection;
    UUID endId;
    ServerLevel level;
    ServerSubLevel train;
    TrainControlModule cab;
    RailwayOperations.Run run;
    int firstTick,lastChange,previousStep=-1;
    final Map<String,UUID> stations=new HashMap<>();
    String last="";
    boolean observedReservation;
    boolean releasedTestTickets, observedUnloadedTrack;
    boolean observedCurve, routedThroughYard, usedLoop, heldAtExit, clearedYard, injectedEarlyPass;
    int turnoutMarker;
    String exitNode;
    UUID remoteYard;
    BlackSwitchModule leftDoor,rightDoor,leftClose,rightClose;
    int missingDoorTicks;
    final Set<Integer> opened=new HashSet<>(),closed=new HashSet<>(),wired=new HashSet<>();
    PlatformDoorTrial platformDoors;
    final boolean fastApproach=Boolean.getBoolean("fastApproachTrial");
    final boolean legacyTurnout=Boolean.getBoolean("legacyTurnoutTrial");
    final boolean slowTurnout=Boolean.getBoolean("slowTurnoutTrial") || legacyTurnout;
    double peakKmh,firstBrakeDistance=-1;
    final String overrunMode=System.getProperty("overrunTrial","");
    final boolean overrunTrial=!overrunMode.isEmpty();
    RailwayOperations.Step missedMark;
    boolean reversedToStop,verifiedReturn;
    final boolean doorTrial=Boolean.getBoolean("stationDoorTrial");
    final boolean splitDoors=Boolean.getBoolean("splitDoorTrial");
    @GameTest(template="empty",timeoutTicks=9500)
    public static void two_reversals(GameTestHelper h){
        var trial=new ThreeStationTrial();
        trial.level=h.getLevel();
        if(trial.overrunTrial)trial.spawnZ=trial.overrunMode.equals("ORIGIN") || trial.overrunMode.equals("TERMINATE")?30:70;
        if(trial.fastApproach){
            trial.STOPS[2]=1296;
            trial.level.getGameRules().getRule(net.minecraft.world.level.GameRules.RULE_SPAWN_CHUNK_RADIUS)
                    .set(0,trial.level.getServer());
        }
        trial.build();
        h.runAfterDelay(30,()->{
            trial.publish();
            if(Boolean.getBoolean("platformDoorTrial") && !trial.fastApproach)trial.platformDoors=new PlatformDoorTrial(trial);
            trial.assemble();
            h.runAfterDelay(40,()->{
                if(Boolean.getBoolean("stationAuthorityTrial"))trial.startProtected(h);
                else {trial.enableAutomatic();trial.monitor(h);}
            });
        });
    }
    void startProtected(GameTestHelper h){
        var settings=cab.vehicleParameters().save();settings.putBoolean("internal_ats",true);
        PhysicalTraction.saveSharedConfiguration(cab,cab.traction(),TrainControlModule.VehicleParameters.load(settings));
        signalChannel(cab.getParentPos().north(4),TrainControlModule.ATS_ENABLE);
        var brake=PhysicalTraction.cabModules(cab).stream().filter(AutomaticDriving::isBrake).findFirst().orElseThrow();
        h.runAfterDelay(4,()->{
            CouplingControls.command(brake,7);
            h.runAfterDelay(4,()->{
                signalChannel(cab.getParentPos().north(5),TrainControlModule.ATS_CONFIRM);
                h.runAfterDelay(4,()->{
                    h.assertTrue(cab.atsEnabled() && !cab.protection.needsStartupBrake(),"ATS startup check completed");
                    CouplingControls.command(brake,8);enableAutomatic();monitor(h);
                });
            });
        });
    }
    static BlockState block(String id){return BuiltInRegistries.BLOCK.get(ResourceLocation.parse(id)).defaultBlockState();}
    BlockPos pos(int dx,int dy,int z){return new BlockPos(trackX+dx,Y+dy,z);}
    void build(){
        level.setWeatherParameters(100000,0,false,false);
        for(int cx=-1;cx<=1;cx++)for(int cz=-3;cz<=(fastApproach?83:9);cz++)level.setChunkForced(cx,cz,true);
        var track=block("create:track").setValue(TrackBlock.SHAPE,TrackShape.ZO);
        for(int z=-28;z<=(fastApproach?1320:140);z++){
            for(int x=-2;x<=2;x++)level.setBlockAndUpdate(pos(x,-1,z),Blocks.STONE.defaultBlockState());
            level.setBlockAndUpdate(pos(0,0,z),track);
        }
        if(fastApproach){
            for(int z=352;z<=383;z++){
                level.setBlockAndUpdate(pos(8,-1,z),Blocks.STONE.defaultBlockState());
                level.setBlockAndUpdate(pos(8,0,z),track);
            }
            curve(pos(0,0,191),pos(8,0,352),track);
            curve(pos(8,0,383),pos(0,0,544),track);
        }
        for(int i=0;i<3;i++)for(int z=STOPS[i]-7;z<=STOPS[i]+7;z++)for(int x=3;x<=6;x++)
            level.setBlockAndUpdate(pos(x,0,z),(x==3?Blocks.YELLOW_CONCRETE:Blocks.SMOOTH_STONE).defaultBlockState());
        for(int i=0;i<3;i++){
            int z=STOPS[i];
            for(int dz:List.of(-5,0,5))for(int y=1;y<=3;y++)
                level.setBlockAndUpdate(pos(6,y,z+dz),Blocks.POLISHED_ANDESITE.defaultBlockState());
            for(int dz=-6;dz<=6;dz++)for(int x=4;x<=7;x++)
                level.setBlockAndUpdate(pos(x,4,z+dz),(x==4?Blocks.CYAN_CONCRETE:dz%5==0?Blocks.SEA_LANTERN:Blocks.WHITE_CONCRETE).defaultBlockState());
            var board=pos(5,1,z);
            level.setBlockAndUpdate(board,Blocks.OAK_SIGN.defaultBlockState().setValue(StandingSignBlock.ROTATION,4));
            if(level.getBlockEntity(board) instanceof net.minecraft.world.level.block.entity.SignBlockEntity sign){
                var face=sign.getFrontText().setMessage(1,net.minecraft.network.chat.Component.literal(NAMES[i]+"站"))
                        .setMessage(2,net.minecraft.network.chat.Component.literal("T03  试验线")).setHasGlowingText(true);
                sign.setText(face,true);sign.setText(face,false);sign.setChanged();
            }
        }
        for(int z:List.of(-27,fastApproach?1319:139))for(int x=-1;x<=1;x++)level.setBlockAndUpdate(pos(x,1,z),Blocks.RED_CONCRETE.defaultBlockState());
        level.setDefaultSpawnPos(pos(5,1,16),90);
    }
    private void curve(BlockPos start,BlockPos end,BlockState track){
        var state=track.setValue(TrackBlock.HAS_BE,true);
        level.setBlockAndUpdate(start,state);
        level.setBlockAndUpdate(end,state);
        var rail=(ITrackBlock)state.getBlock();
        var along=new Vec3(0,0,1);
        var back=along.scale(-1);
        var up=new Vec3(0,1,0);
        var bend=new BezierConnection(Couple.create(start,end),
                Couple.create(rail.getCurveStart(level,start,state,along),rail.getCurveStart(level,end,state,back)),
                Couple.create(along,back),Couple.create(up,up),true,false,TrackMaterial.ANDESITE);
        ((TrackBlockEntity)level.getBlockEntity(start)).addConnection(bend);
        ((TrackBlockEntity)level.getBlockEntity(end)).addConnection(bend.secondary());
    }
    OperationalPathfinder.Point point(int z,int dir){
        return pointAt(trackX,z,dir);
    }
    OperationalPathfinder.Point pointAt(int targetX,int z,int dir){
        Vec3 target=new BlockPos(targetX,Y,z).getCenter();
        for(var graph:Create.RAILWAYS.trackNetworks.values())for(var loc:graph.getNodes()){
            var a=graph.locateNode(loc);
            for(var e:graph.getConnectionsFrom(a).values()){
                var start=e.getPosition(graph,0);var end=e.getPosition(graph,1);
                if((end.z-start.z)*dir<.1 || Math.abs(start.x-target.x)>.1 || Math.abs(end.x-target.x)>.1)continue;
                double f=(target.z-start.z)/(end.z-start.z);
                if(f>=0&&f<=1)return new OperationalPathfinder.Point(RailIds.edge(e),RailIds.node(a),f);
            }
        }
        throw new IllegalStateException("No generated track at z="+z+" dir="+dir);
    }
    JsonObject step(String action,String name,OperationalPathfinder.Point point){
        var obj=new Gson().toJsonTree(point).getAsJsonObject();
        obj.addProperty("action",action);obj.addProperty("station",name);
        if(stations.containsKey(name))obj.addProperty("stationId",stations.get(name).toString());
        obj.addProperty("speedLimit",fastApproach?100:15);obj.addProperty("minimumDwell",action.equals("STOP")?144:0);return obj;
    }
    void publish(){
        var data=DispatchSavedData.get(level.getServer());
        for(var graph:Create.RAILWAYS.trackNetworks.values())for(var loc:graph.getNodes()){
            var node=graph.locateNode(loc);
            for(var edge:graph.getConnectionsFrom(node).values()){
                var a=edge.getPosition(graph,0);var b=edge.getPosition(graph,1);
                if(b.z<=a.z||Math.min(a.x,b.x)<X || Math.max(a.x,b.x)>X+21)continue;
                for(String dir:List.of("up","down"))data.putSignalSection(new SignalSection(UUID.randomUUID(),
                        "区间 "+(int)a.z+"–"+(int)b.z+" "+dir,dir,RailIds.node(edge.node1),RailIds.node(edge.node2),List.of(RailIds.edge(edge)),false));
            }
        }
        for(int i=0;i<3;i++){
            int z=STOPS[i];var id=UUID.randomUUID();stations.put(NAMES[i],id);
            var track=new StationTrack(UUID.randomUUID(),"正线",List.of(point(z,1).edgeId()),"");
            data.putStation(new StationZone(id,NAMES[i],"#5ca394","","minecraft:overworld",List.of(),X-3,z-8,X+7,z+8,List.of(),List.of(track)));
        }
        var steps=new JsonArray();var start=point(16,1);steps.add(step("ORIGIN",NAMES[0],start));
        String[] names={"中央","北港","北折返线","北港","中央","南岸","南折返线","南岸"};
        String[] actions={"STOP","STOP","REVERSE","STOP","STOP","STOP","REVERSE","TERMINATE"};
        int[] zs={STOPS[1],96,120,96,STOPS[1],16,-8,16};
        // Keep the stopped cab inside the platform edge for the next departure.
        if(doorTrial)zs[zs.length-1]=20;
        if(fastApproach){
            remoteYard=UUID.randomUUID();
            var loop=new StationTrack(UUID.randomUUID(),"侧线",List.of(pointAt(X+8,365,1).edgeId()),"");
            data.putStation(new StationZone(remoteYard,"无人岔区","#5ca394","","minecraft:overworld",
                    List.of(),X-4,177,X+12,557,List.of(),List.of(loop)));
            names=new String[]{"",NAMES[2]};
            actions=new String[]{"PASS","TERMINATE"};
            zs=new int[]{365,STOPS[2]};
        }
        String turnout=fastApproach?point(192,1).fromNodeId():"";
        if(fastApproach)exitNode=point(545,1).fromNodeId();
        boolean reverse=false;int dir=1;
        for(int i=0;i<names.length;i++){
            if(reverse)dir=-dir;
            var end=fastApproach && i==0?pointAt(X+8,zs[i],dir):point(zs[i],dir);
            var path=OperationalPathfinder.find(start,end,reverse,false,true);
            for(int j=0;j<path.points().size();j++){
                var p=path.points().get(j);boolean last=j==path.points().size()-1;
                var row=step(last?actions[i]:"PASS",last?names[i]:"",new OperationalPathfinder.Point(p.edgeId(),p.fromNodeId(),p.position()));
                // A through marker just past the points must not retire on the approach edge.
                if(fastApproach && i==0 && !last && p.fromNodeId().equals(turnout)){
                    turnoutMarker=steps.size();
                    row.addProperty("position",.0001);
                    if(slowTurnout)row.addProperty("speedLimit",1.4);
                }
                steps.add(row);
            }
            start=end;reverse=actions[i].equals("REVERSE");
        }
        publishSteps("南岸—中央—北港 · 两端折返",steps,1);
    }
    void publishSteps(String name,JsonArray steps,int cycles){
        publishSteps(name,steps,cycles,number,650,null);
    }
    void publishSteps(String name,JsonArray steps,int cycles,String serviceNumber,int after,UUID requiredVehicle){
        var data=DispatchSavedData.get(level.getServer());
        if(cycleService){var end=steps.get(steps.size()-1).getAsJsonObject();end.addProperty("action","LOOP");end.addProperty("loopTo",0);cycles=2;}
        var request=new JsonObject();request.addProperty("name",name);request.add("steps",steps);
        if(fastApproach && slowTurnout)request.addProperty("untimed",true);
        request.addProperty("acceleration",.45);request.addProperty("deceleration",.5);request.addProperty("maxKmh",fastApproach?100:15);
        if(doorTrial){
            int i=0;
            for(var item:steps){
                var row=item.getAsJsonObject();
                if(row.get("action").getAsString().equals("STOP"))
                    row.addProperty("doorSide",List.of("LEFT","RIGHT","BOTH","LEFT","NONE").get(i++));
                if(row.get("action").getAsString().equals("REVERSE"))row.addProperty("doorSide","RIGHT");
            }
        }
        var ops=RailwayOperations.get(level.getServer());
        var times=TimetableTiming.estimate(request,ops.clockRate()).getAsJsonArray("times");
        for(int i=0;i<steps.size();i++){
            var row=steps.get(i).getAsJsonObject();var t=times.get(i).getAsJsonObject();
            row.add("offsetSeconds",t.get("arrival"));row.add("departureOffsetSeconds",t.get("departure"));
        }
        var route=ops.putRoute(request);var valid=OperationalRouteValidator.validate(route,data,ops.clockRate());
        if(!valid.valid())throw new IllegalStateException(valid.errors().toString());
        route=ops.publish(route.id(),route.revision());
        var service=new JsonObject();service.addProperty("route",route.id().toString());service.addProperty("trainNumber",serviceNumber);service.addProperty("maxCycles",cycles);
        service.addProperty("departureSecond",((long)ops.seconds()+after)%86400);
        if(requiredVehicle!=null)service.addProperty("requiredVehicle",requiredVehicle.toString());
        var scheduled=ops.putService(service);
        if(overrunTrial){
            run=ops.departNow(scheduled.id());
            var missed=switch(overrunMode){
                case "ORIGIN" -> RailwayOperations.Action.ORIGIN;
                case "TERMINATE" -> RailwayOperations.Action.TERMINATE;
                default -> RailwayOperations.Action.STOP;
            };
            while(run.route.steps().get(run.step).action()!=missed)run.step++;
            missedMark=run.route.steps().get(run.step);
            run.departure-=missedMark.offsetSeconds();
            run.pathOnly=false;ops.setDirty();
        }
        System.out.println("TRIAL_LINE published "+steps);
    }
    void assemble(){
        List<BlockPos> parts=new ArrayList<>();int z=spawnZ;
        for(int dz=-4;dz<=4;dz++)parts.add(pos(0,3,z+dz));
        for(var p:parts)level.setBlockAndUpdate(p,Blocks.IRON_BLOCK.defaultBlockState());
        for(int dz:List.of(-3,3)){
            var p=pos(0,2,z+dz);parts.add(p);
            level.setBlockAndUpdate(p,block("simurail:physics_bogey").setValue(BlockStateProperties.HORIZONTAL_FACING,Direction.SOUTH));
        }
        var deck=pos(0,4,z);parts.add(deck);level.setBlockAndUpdate(deck,PanelBlocks.CONTROL_PANEL.get().defaultBlockState());
        var seat=deck.north();parts.add(seat);level.setBlockAndUpdate(seat,block("create:white_seat"));
        var airPos=deck.south();parts.add(airPos);level.setBlockAndUpdate(airPos,block("railbrakes:l_auto_mv"));
        for(int side:List.of(-1,1)){
            for(int span=1;span<=2;span++){
                var support=airPos.below().offset(side*span,0,0);
                parts.add(support);level.setBlockAndUpdate(support,Blocks.IRON_BLOCK.defaultBlockState());
            }
            var input=airPos.offset(side*2,0,0);
            parts.add(input);level.setBlockAndUpdate(input,block(side<0?"railbrakes:l_air_cp":"railbrakes:l_air_sg"));
            var red=input.above();parts.add(red);level.setBlockAndUpdate(red,Blocks.REDSTONE_BLOCK.defaultBlockState());
        }
        for(int i=2;i<=3;i++){parts.add(deck.north(i));level.setBlockAndUpdate(deck.north(i),Blocks.REDSTONE_BLOCK.defaultBlockState());}
        if(hookDirection!=null){
            int dz=hookDirection.getStepZ();
            var hook=deck.below().offset(0,0,5*dz);parts.add(hook);
            level.setBlockAndUpdate(hook,block("simurail:automatic_coupler").setValue(BlockStateProperties.HORIZONTAL_FACING,hookDirection));
            var bp=deck.offset(1,0,4*dz);parts.add(bp);level.setBlockAndUpdate(bp,block("railbrakes:bp_connector").setValue(BlockStateProperties.HORIZONTAL_FACING,hookDirection));
            var support=bp.below();parts.add(support);level.setBlockAndUpdate(support,Blocks.IRON_BLOCK.defaultBlockState());
            var box=deck.offset(0,0,4*dz);parts.add(box);level.setBlockAndUpdate(box,Blocks.BARREL.defaultBlockState());
        }
        train=SubLevelAssemblyHelper.assembleBlocks(level,deck,parts,BoundingBox3i.from(parts));train.setName(number);((dev.ryanhcode.sable.api.sublevel.ServerSubLevelContainer)dev.ryanhcode.sable.api.sublevel.SubLevelContainer.getContainer(level)).addForceLoadTicket(train,dev.ryanhcode.sable.api.sublevel.ticket.SubLevelLoadingTicketType.COMMAND_FORCED,net.minecraft.util.Unit.INSTANCE);
        AbstractPanelBlockEntity panel=null;
        for(var c:train.getPlot().getLoadedChunks())for(var be:c.getChunk().getBlockEntities().values())if(be instanceof AbstractPanelBlockEntity p)panel=p;
        if(panel==null)throw new IllegalStateException("cab panel was not assembled");
        panel.init();CouplingPanels.observe(panel);BlockPos plot=panel.getBlockPos();
        cab=CouplingSmoke.module(panel,ReverserModules.TRAIN_CONTROL.get(),"master",0);
        var power=CouplingSmoke.module(panel,ReverserModules.M_THROTTLE_CONTROLLER.get(),"power",3);
        var brake=CouplingSmoke.module(panel,ReverserModules.M_BRAKE_CONTROLLER.get(),"brake",6);
        CouplingControls.command(brake,lead?8:1);
        var reverse=CouplingSmoke.module(panel,ReverserModules.KEYED_REVERSER.get(),"rev",9);
        reverse.setItem(0,ReverserItems.KEYED_REVERSER_KEY.get().getDefaultInstance());
        if(doorTrial){
            if(splitDoors)leftDoor=CouplingSmoke.module(panel,ReverserModules.BLACKSWITCH.get(),"左侧开门",11);
            rightDoor=CouplingSmoke.module(panel,ReverserModules.BLACKSWITCH.get(),splitDoors?"右侧开门":"右侧车门",12);
            if(splitDoors){
                leftClose=CouplingSmoke.module(panel,ReverserModules.BLACKSWITCH.get(),"左侧关门",13);
                rightClose=CouplingSmoke.module(panel,ReverserModules.BLACKSWITCH.get(),"右侧关门",14);
            }
        }
        var bindings=CabBindings.get(level);
        if(!bindings.bind(level,plot.north(),plot))throw new IllegalStateException("seat binding failed");
        bindings.at(plot.north()).forward=Direction.SOUTH;bindings.setDirty();
        cab.trainNumber.set(number);cab.serviceDeceleration.set(fastApproach?.8:.35d);PhysicalTraction.saveSharedConfiguration(cab,new TractionSettings(true,fastApproach?2000:400,fastApproach?200:30,40,fastApproach?100:20,1,.24,5),cab.vehicleParameters());
        if(lead){signalChannel(plot.north(2),"switch");CouplingControls.command(reverse,1);}
        if(hookDirection!=null){
            int dz=hookDirection.getStepZ();
            var socket=CouplingSmoke.module(panel,ReverserModules.COUPLING_SOCKET.get(),"end",12);
            var config=socket.endConfig(0);config.enabled.set(true);config.brake.set("brake");
            config.coupler.set(new Vec3(0,-1,5*dz));config.air.set(new Vec3(0,0,1));
            config.bp.set(new Vec3(1,0,4*dz));config.supplies.set(new Vec3(0,0,4*dz));
            endId=socket.socketId();
            var end=VehicleEnds.resolve(level,endId);
            var hook=(com.crystaelix.simurail.content.automatic_coupler.AutomaticCouplerBlockEntity)end.equipment(config.coupler);
            hook.setCouplerType(com.crystaelix.simurail.content.SimurailCouplers.KNUCKLE);
            var inv=end.inventory();
            inv.setItem(0,new net.minecraft.world.item.ItemStack(BuiltInRegistries.ITEM.get(ResourceLocation.parse("railbrakes:brake_pipe")),8));
            inv.setItem(1,new net.minecraft.world.item.ItemStack(BuiltInRegistries.ITEM.get(ResourceLocation.parse("reverser_addon:coupling_cable")),8));
            if(!lead)CouplingControls.command(brake,1);
        }
        var air=(cn.wanggong.railbrakes.blockentity.AirBrakeBlockEntity)com.shanhaii.dashpanels.reverser.compat.SableDashpanelsAccess.findBlockEntity(level,plot.south());
        for(int side:List.of(-1,1)){
            var controller=air.getBlockPos().offset(side*2,0,0);
            var source=controller.above();
            var cable=edn.lakeopossmc.drivebysable.cable.CableNetworkManager.createConnection(level,source,controller,Direction.UP,
                    edn.lakeopossmc.drivebysable.cable.CableNetworkManager.WORLD_CHANNEL,"");
            if(!cable.isSuccess())throw new IllegalStateException("air enable wire "+cable);
            edn.lakeopossmc.drivebysable.cable.CableNetworkManager.trySetSignalAt(level,source,
                    edn.lakeopossmc.drivebysable.cable.CableNetworkManager.WORLD_CHANNEL,15);
        }
        air.applyBaseState(850,lead?500:380,lead?0:220,500);
        var face=cn.wanggong.railbrakes.block.AirBrakeBlock.getFront(air.getBlockState());
        edn.lakeopossmc.drivebysable.cable.CableNetworkManager.createConnection(level,plot,air.getBlockPos(),face,brake.getName(),"");
        firstTick=level.getServer().getTickCount();lastChange=firstTick;
    }
    void signalChannel(BlockPos pos,String channel){
        var manager=edn.lakeopossmc.drivebysable.cable.CableNetworkManager.get(level);
        edn.lakeopossmc.drivebysable.cable.CableNetworkManager.createConnection(level,pos,cab.getParentPos(),Direction.UP,
                edn.lakeopossmc.drivebysable.cable.CableNetworkManager.WORLD_CHANNEL,cab.getName()+" - "+channel);
        edn.lakeopossmc.drivebysable.cable.CableNetworkManager.trySetSignalAt(level,pos,edn.lakeopossmc.drivebysable.cable.CableNetworkManager.WORLD_CHANNEL,15);
        manager.flushPendingGraphRebuild(level);
    }
    void enableAutomatic(){signalChannel(cab.getParentPos().north(3),"auto_mode");}
    void checkDoors(GameTestHelper h){
        if(leftDoor==null && run.reason.contains("缺少左侧开门开关")){
            h.assertTrue(run.state.equals("BLOCKED") && RailwayOperations.stopped(run.lastSpeed),"missing handle holds the stopped train");
            if(++missingDoorTicks==30)leftDoor=CouplingSmoke.module(cab.parentBlockEntity,ReverserModules.BLACKSWITCH.get(),"左侧车门",11);
        }
        var side=run.route.steps().get(run.step).doorSide();
        boolean left=Boolean.TRUE.equals(CouplingControls.read(leftDoor)),right=Boolean.TRUE.equals(CouplingControls.read(rightDoor));
        boolean lc=leftClose!=null && Boolean.TRUE.equals(CouplingControls.read(leftClose));
        boolean rc=rightClose!=null && Boolean.TRUE.equals(CouplingControls.read(rightClose));
        if(left||right||lc||rc){
            if (left || right) h.assertTrue(Math.abs(run.lastSpeed) * 3.6 < .05, "doors only after standstill");
            var step=run.route.steps().get(run.step);
            h.assertTrue((step.action()==RailwayOperations.Action.STOP || step.passengerReversal()) && RailwayOperations.stopped(run.lastSpeed),"commands only while stopped at a scheduled stop");
            boolean wantL=side==RailwayOperations.DoorSide.LEFT||side==RailwayOperations.DoorSide.BOTH;
            boolean wantR=side==RailwayOperations.DoorSide.RIGHT||side==RailwayOperations.DoorSide.BOTH;
            if(left||right){
                h.assertTrue(left==wantL && right==wantR && !lc && !rc,"open only selected sides");
                opened.add(run.step);
                if(run.doorsOpenedAt!=null && level.getGameTime()>run.doorsOpenedAt){
                    boolean reverse=run.automaticDirection<0;
                    int wireL=CabOutputAuthority.publishedSignal(leftDoor,leftDoor.getName()+" - signal",leftDoor.getAnalog());
                    int wireR=CabOutputAuthority.publishedSignal(rightDoor,rightDoor.getName()+" - signal",rightDoor.getAnalog());
                    h.assertTrue(wireL==((reverse?wantR:wantL)?15:0) && wireR==((reverse?wantL:wantR)?15:0),
                            "physical door wires follow travel after reversing "+run.step+" outputs="+wireL+"/"+wireR);
                    wired.add(run.step);
                }
            }else h.assertTrue(lc==wantL && rc==wantR,"close selected sides");
        }
        if(run.doorsClosingAt!=null){
            h.assertTrue(run.doorsClosingAt - run.doorsOpenedAt >= 40, "allow BP101 door to finish opening");
            boolean pulse=level.getGameTime()-run.doorsClosingAt<6;
            h.assertTrue(!left && !right && (!splitDoors || (lc || rc)==pulse),
                    "open released and close pulse timed independently of platform door travel");
            closed.add(run.step);
        }
    }
    void monitor(GameTestHelper h){
        if(run==null)run=RailwayOperations.get(level.getServer()).runs().stream().filter(r->r.trainNumber.equals("T03")).findFirst().orElse(null);
        if(run==null){
            if(level.getServer().getTickCount()-firstTick>200){h.fail("Automatic cab did not collect its published service");return;}
            h.runAfterDelay(5,()->monitor(h));return;
        }
        int now=level.getServer().getTickCount();
        if(fastApproach && !releasedTestTickets && run.controller!=null && !run.loadingChunks.isEmpty()){
            h.assertTrue(level.players().isEmpty(),"remote operation without players");
            for(int cx=-1;cx<=1;cx++)for(int cz=-3;cz<=83;cz++)level.setChunkForced(cx,cz,false);
            dev.ryanhcode.sable.api.sublevel.ServerSubLevelContainer container=
                    dev.ryanhcode.sable.api.sublevel.SubLevelContainer.getContainer(level);
            container.removeForceLoadTicket(train,dev.ryanhcode.sable.api.sublevel.ticket.SubLevelLoadingTicketType.COMMAND_FORCED,net.minecraft.util.Unit.INSTANCE);
            releasedTestTickets=true;
            System.out.println("REMOTE_DRIVER_RELEASED_TEST_TICKETS tick="+(now-firstTick));
        }
        if(fastApproach && releasedTestTickets && !observedUnloadedTrack && !level.isLoaded(pos(0,0,STOPS[2]))
                && !level.isLoaded(pos(0,0,191)) && !level.isLoaded(pos(0,0,544))){
            observedUnloadedTrack=true;
            System.out.println("REMOTE_DRIVER_DESTINATION_UNLOADED tick="+(now-firstTick));
        }
        var p=RailPosition.sample(level,cab.getParentPos(),Direction.SOUTH,0);
        var xyz=train.logicalPose().position();var state=run.state+" "+run.reason;
        if(!last.equals(state)||run.step!=previousStep||(now-firstTick)%100==0){
            System.out.printf(Locale.ROOT,"TRIAL_OBS tick=%d step=%d actual=%d z=%.3f y=%.3f v=%.3f auto=%s cab=%d attached=%s %s%n",now-firstTick,run.step,run.actual.size(),xyz.z(),xyz.y(),p==null?0:p.speed(),cab.automatic(),cab.status(),p!=null,state);
            if((now-firstTick)%100==0)System.out.println("TRIAL_EQUIPMENT "+PhysicalTraction.status(cab)+" pressures="+PhysicalTraction.pressures(train));
            if(now-firstTick==100){
                for(var holder:train.getPlot().getLoadedChunks())for(var be:holder.getChunk().getBlockEntities().values())
                    if(be instanceof cn.wanggong.railbrakes.blockentity.AirControlBlockEntity ac)
                        System.out.println("TRIAL_AIR "+ac.channel()+" value="+ac.inputSignal()+" sensed="+cn.wanggong.railbrakes.AirBrakeNetwork.fourSideSignal(ac.getLevel(),ac.getBlockPos(),ac.getBlockState())+" above="+ac.getLevel().getBlockState(ac.getBlockPos().above()));
            }
            last=state;
        }
        if(!observedReservation && Boolean.getBoolean("stationAuthorityTrial")){
            var routes=DispatchSavedData.get(level.getServer()).activeStationRoutes().values();
            var sample=AutomaticDriving.atsSample(level,cab);
            var route=routes.stream().filter(r->r.source().equals("run:"+run.id) && sample!=null
                    && r.occupyingTrainId().equals(sample.trainId()) && r.permits(sample.edgeId(),sample.headingNodeId())).findFirst();
            if(route.isPresent() && cab.automatic() && cab.atsEnabled()){
                var aspect=jp.omiyalab.omiyasignals.SignalRuntimeAccess.provider().signalForTrain(sample);
                observedReservation=aspect!=null && aspect.power()==0;
                if(observedReservation)System.out.println("AUTOMATIC_AUTHORITY train="+number+" movement="+route.get().movement()+" rails="+route.get().pathEdgeIds().size()+" ATS="+aspect.power());
            }
        }
        if(fastApproach && releasedTestTickets){
            h.assertTrue(p!=null,"lost bogey attachment during remote operation at "+xyz.z());
            h.assertTrue(!run.state.equals("BLOCKED") && !run.state.equals("FAULT"),"remote operation at "+xyz.z()+" "+state);
            if(legacyTurnout && !injectedEarlyPass && run.step==turnoutMarker && run.distanceKnown
                    && run.remaining>.7 && run.remaining<.85 && !p.edge().isTurn()){
                var ops=RailwayOperations.get(level.getServer());
                h.assertTrue(ops.completeAction(run.id,run.actionId(),run.step),"simulate early PASS recorded by 1.1.165");
                injectedEarlyPass=true;
                System.out.println("REMOTE_LEGACY_EARLY_PASS z="+xyz.z());
            }
            if(!legacyTurnout && previousStep==turnoutMarker && run.step==turnoutMarker+1)
                h.assertTrue(p.edge().isTurn(),"turnout marker recorded before the train committed to its branch");
            var data=DispatchSavedData.get(level.getServer());
            var yardRoutes=data.routesForStation(remoteYard);
            if(!routedThroughYard && xyz.z()<177 && yardRoutes.stream().anyMatch(r->r.source().equals("run:"+run.id)
                    && r.switches().size()==2 && r.switches().entrySet().stream()
                    .allMatch(e->e.getValue().equals(data.getSwitchRoute(e.getKey()))))){
                routedThroughYard=true;
                System.out.println("REMOTE_YARD_SWITCHES_LOCKED_BEFORE_ENTRY z="+xyz.z());
            }
            if(xyz.z()>356 && xyz.z()<378 && Math.abs(xyz.x()-(X+8.5))<.5
                    && yardRoutes.stream().anyMatch(r->r.source().equals("run:"+run.id)
                    && r.phase().equals(ActiveStationRoute.PHASE_OCCUPIED)))usedLoop=true;
            if(xyz.z()>544 && xyz.z()<547){
                h.assertTrue(yardRoutes.stream().anyMatch(r->r.source().equals("run:"+run.id)
                                && r.switches().containsKey(exitNode)
                                && r.switches().get(exitNode).equals(data.getSwitchRoute(exitNode))),
                        "route released with the rear bogey still on the exit turnout");
                if(!heldAtExit)System.out.println("REMOTE_EXIT_SWITCH_LOCKED z="+xyz.z());
                heldAtExit=true;
            }
            if(!clearedYard && xyz.z()>620 && xyz.z()<700 && yardRoutes.isEmpty() && data.getSwitchRoute(exitNode)==null){
                clearedYard=true;
                System.out.println("REMOTE_YARD_EXIT_CLEAR z="+xyz.z()+" usedLoop="+usedLoop);
            }
            if(!observedCurve && xyz.z()>240 && xyz.z()<300){
                observedCurve=true;
                h.assertTrue(p.edge().isTurn() && level.isLoaded(pos(0,0,191)) && level.isLoaded(pos(8,0,352)),
                        "both remote curve endpoints must be loaded during traversal");
                System.out.println("REMOTE_LONG_CURVE start="+level.isLoaded(pos(0,0,191))+" end="+level.isLoaded(pos(8,0,352))
                        +" onCurve="+p.edge().isTurn());
            }
            peakKmh=Math.max(peakKmh,Math.abs(p.speed())*3.6);
            h.assertTrue(run.returnDirection==0,"first approach must stop without reversing");
            var axle=p.edge().getPosition(p.graph(),p.position()/p.edge().getLength());
            if(xyz.z()>600 && PhysicalTraction.status(cab).brakeKN()>.015 && p.speed()>10 && firstBrakeDistance<0)
                firstBrakeDistance=STOPS[2]+.5-axle.z;
            if(run.state.equals("COMPLETE")){
                h.assertTrue(observedUnloadedTrack && level.players().isEmpty(),"drove into unloaded territory without players");
                h.assertTrue(!level.isLoaded(pos(0,0,191)) && !level.isLoaded(pos(8,0,352))
                        && !level.isLoaded(pos(8,0,383)) && !level.isLoaded(pos(0,0,544)),
                        "old curve endpoints must unload after clearing the station");
                h.assertTrue(turnoutMarker>0 && routedThroughYard && observedCurve && usedLoop && heldAtExit && clearedYard,
                        "turnouts, siding and yard release");
                h.assertTrue(injectedEarlyPass==legacyTurnout && run.actual.size()==run.route.steps().size()
                        && run.actual.stream().map(RailwayOperations.ActionResult::step).distinct().count()==run.actual.size(),
                        "each marker recorded once");
                double error=Math.abs(STOPS[2]+.5-axle.z);
                System.out.printf(Locale.ROOT,"FAST_APPROACH peak=%.1f km/h brake=%.1f m error=%.3f m%n",peakKmh,firstBrakeDistance,error);
                h.assertTrue((slowTurnout || peakKmh>=72) && firstBrakeDistance>150 && error<=.75 && RailwayOperations.stopped(p.speed()),
                        "high-speed first stop on the correct mark");
            }
        }
        if(overrunTrial && !verifiedReturn && p!=null){
            if(run.returnMoving && p.speed()<-.12)reversedToStop=true;
            if(run.arrived>=0 || !run.actual.isEmpty()){
                var mark=missedMark;
                double error=Math.abs(mark.position()*p.edge().getLength()-p.position());
                h.assertTrue(reversedToStop && RailIds.edge(p.edge()).equals(mark.edgeId()) && error<=.75 && RailwayOperations.stopped(p.speed()),
                        "real bogey reversed to missed stop, error="+error);
                verifiedReturn=true;System.out.printf(Locale.ROOT,"OVERRUN_RETURN %s error=%.3f m speed=%.3f km/h%n",mark.action(),error,Math.abs(p.speed())*3.6);
            }
        }
        if(doorTrial){
            checkDoors(h);
            // The production close-to-departure interlock measures wall time.
            if(run.doorsClosingAt!=null)java.util.concurrent.locks.LockSupport.parkNanos(20_000_000);
        }
        if(platformDoors!=null)platformDoors.observe(h,run,now);
        if(previousStep!=run.step){previousStep=run.step;lastChange=now;}
        if(run.state.equals("COMPLETE")|| now-lastChange>650 || now-firstTick>8900){
            System.out.println("TRIAL_FINISH "+state+" records="+new Gson().toJson(run.actual));
            level.getServer().saveEverything(true,true,true);
            if(run.state.equals("COMPLETE")){
                if(Boolean.getBoolean("stationAuthorityTrial"))h.assertTrue(observedReservation,"green cab authority on this automatic reservation");
                if(platformDoors!=null)h.assertTrue(platformDoors.finished,"station screen door obstruction, pause, clearance and departure");
                if(overrunTrial)h.assertTrue(verifiedReturn,"returned to missed stop before completing service");
                if(doorTrial){
                    h.assertTrue(opened.size()==6 && closed.equals(opened) && wired.equals(opened),"six scheduled door cycles including two reversals: "+opened+" / "+closed);
                    System.out.println("DOOR_TRIAL confirmed "+opened.size()+" stops, split="+splitDoors);
                    verifyHandoff(h);
                    return;
                }
                h.succeed();
            }else h.fail("Three-station run stalled: "+state);
            return;
        }
        h.runAfterDelay(doorTrial || fastApproach?1:5,()->monitor(h));
    }
    private RailwayOperations.Route returnService(RailwayOperations ops){
        var data=DispatchSavedData.get(level.getServer());
        String destination="南折返线";
        var end=point(-8,-1);
        var terminal=new StationTrack(UUID.randomUUID(),"折返线",List.of(end.edgeId()),"");
        var station=data.putStation(new StationZone(UUID.randomUUID(),destination,"#5ca394","","minecraft:overworld",
                List.of(),X-3,-13,X+7,-5,List.of(),List.of(terminal)));
        stations.put(destination,station.id());
        // Exercise both a matching origin edge and a mark further along the same berth.
        var origin=point(splitDoors?20:8,-1);
        if(!splitDoors){
            var yard=data.getStation(stations.get(NAMES[0]));
            var track=yard.tracks().getFirst();
            var extended=new StationTrack(track.id(),track.name(),List.of(point(20,1).edgeId(),origin.edgeId()),"");
            data.putStation(yard.withTracks(List.of(extended)));
        }
        var steps=new JsonArray();
        steps.add(step("ORIGIN",NAMES[0],origin));
        if(splitDoors)steps.add(step("PASS","",point(8,-1)));
        steps.add(step("TERMINATE",destination,end));
        var request=new JsonObject();
        request.addProperty("name","南岸反向发车");
        request.add("steps",steps);
        request.addProperty("untimed",splitDoors);
        if(!splitDoors){
            steps.get(0).getAsJsonObject().addProperty("offsetSeconds",0);
            steps.get(1).getAsJsonObject().addProperty("offsetSeconds",600);
        }
        var route=ops.putRoute(request);
        return ops.publish(route.id(),route.revision());
    }
    private void verifyHandoff(GameTestHelper h){
        var ops=RailwayOperations.get(level.getServer());
        var reverse=PhysicalTraction.cabModules(cab).stream().filter(KeyedReverserModule.class::isInstance)
                .map(KeyedReverserModule.class::cast).findFirst().orElseThrow();
        h.assertTrue(reverse.getPosition()==1,"previous service finished facing forward");
        var service=new JsonObject();
        service.addProperty("route",returnService(ops).id().toString());
        service.addProperty("trainNumber",run.trainNumber);
        service.addProperty("departureSecond",((long)ops.seconds()+450)%86400);
        var next=ops.putService(service);
        var body=run.vehicle;
        h.assertTrue(run.controller==null && body!=null,"completed service releases cab");
        h.runAfterDelay(65,()->{
            var at=RailPosition.sample(level,cab.getParentPos(),Direction.SOUTH,0);
            h.assertTrue(at!=null && Math.abs(at.speed())<.03 && cab.automatic(),"standby holds train stopped");
            h.assertTrue(ops.runs().stream().noneMatch(r->r.service.equals(next.id())),"does not collect early after completing a service");
            h.runAfterDelay(90,()->{
                var claimed=ops.runs().stream().filter(r->r.service.equals(next.id())).findFirst().orElse(null);
                h.assertTrue(claimed!=null && claimed.controller!=null && body.equals(claimed.vehicle),"same train collects next dispatch");
                System.out.println("AUTOMATIC_STANDBY_AND_NEXT_SERVICE_OK");
                verifyDeparture(h,claimed,reverse,0,false);
            });
        });
    }
    private void verifyDeparture(GameTestHelper h,RailwayOperations.Run next,KeyedReverserModule lever,int ticks,boolean departed){
        var p=RailPosition.sample(level,cab.getParentPos(),Direction.SOUTH,0);
        h.assertTrue(p!=null && p.speed()<.3,"next service never drives out in the old direction");
        if(ticks%100==0)System.out.println("HANDOFF_DIRECTION ticks="+ticks+" lever="+lever.getPosition()
                +" drive="+next.automaticDirection+" speed="+p.speed()+" step="+next.step+" "+next.state+" "+next.reason);
        boolean moving=departed || p.speed()<-.5;
        if(moving && !departed){
            var sample=AutomaticDriving.atsSample(level,cab);
            h.assertTrue(lever.getPosition()==-1 && next.automaticDirection==-1,"automatic cab and lever reversed");
            h.assertTrue(sample!=null && sample.headingNodeId().equals(RailIds.node(p.edge().node1)),"ATS follows return direction");
        }
        if(next.state.equals("COMPLETE")){
            h.assertTrue(moving && RailwayOperations.stopped(p.speed()),"return train stopped at completion");
            h.runAfterDelay(15,()->{
                var parked=RailPosition.sample(level,cab.getParentPos(),Direction.NORTH,0);
                var mark=next.route.steps().getLast();
                h.assertTrue(parked!=null && RailIds.edge(parked.edge()).equals(mark.edgeId())
                        && RailIds.node(parked.edge().node1).equals(mark.fromNodeId()),"arrived on return track");
                double error=Math.abs(parked.position()-mark.position()*parked.edge().getLength());
                System.out.println("AUTOMATIC_REVERSE_HANDOFF_COMPLETE error="+error+" speed="+parked.speed());
                h.assertTrue(error<=.75 && Math.abs(parked.speed())<.03,"return cab stopped at the published mark");
                h.succeed();
            });
            return;
        }
        h.assertTrue(ticks<650,"opposite service stalled: "+next.state+" "+next.reason);
        h.runAfterDelay(5,()->verifyDeparture(h,next,lever,ticks+5,moving));
    }
}

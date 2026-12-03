package com.shanhaii.couplingsmoke;

import com.google.gson.*;
import com.shanhaii.omiyadashpanels.operations.*;
import com.shanhaii.dashpanels.reverser.content.*;
import com.shanhaii.dashpanels.reverser.index.ReverserModules;
import com.simibubi.create.Create;
import com.simibubi.create.content.trains.graph.*;
import com.simibubi.create.content.trains.track.TrackMaterial;
import edn.lakeopossmc.drivebysable.cable.CableNetworkManager;
import jp.omiyalab.omiyasignals.DispatchManager;
import jp.omiyalab.omiyasignals.config.OmiyaConfig;
import jp.omiyalab.omiyasignals.data.DispatchSavedData;
import jp.omiyalab.omiyasignals.model.*;
import jp.omiyalab.omiyasignals.rail.RailIds;
import net.minecraft.core.*;
import net.minecraft.gametest.framework.*;
import net.minecraft.nbt.*;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.gametest.*;
import java.io.*;
import java.net.URI;
import java.net.http.*;
import java.util.*;
import java.util.concurrent.*;
import static com.shanhaii.couplingsmoke.CouplingExtensionsSmoke.check;

@GameTestHolder("coupling_smoke") @PrefixGameTestTemplate(false)
public class TimetableRecordingSmoke {
    @GameTest(template="empty",timeoutTicks=100)
    public static void recording_distance_stops_reversal_and_draft(GameTestHelper h){
        var g=new TrackGraph();var a=node(h,g,0,1600);var b=node(h,g,100,1600);var ab=edge(g,a,b);var ba=g.getConnectionsFrom(b).get(a);
        var signals=new DispatchSavedData();var r=journey(h);long tick=0;
        for(int i=0;i<25;i++)sample(r,tick++,g,ab,20,0,0,signals);
        for(int i=21;i<=80;i++)sample(r,tick++,g,ab,i,20,1,signals);
        for(int i=0;i<30;i++)sample(r,tick++,g,ab,80,0,0,signals);
        sample(r,tick++,g,ba,20,0,0,signals);
        for(int i=21;i<=80;i++)sample(r,tick++,g,ba,i,20,2,signals);
        for(int i=0;i<25;i++)sample(r,tick++,g,ba,80,0,0,signals);
        r.finish("test");
        check(Math.abs(r.meters-120)<1e-6,"out-and-back measures traveled distance, not displacement");
        check(!r.hasGap&&r.points.getFirst().action==RailwayOperations.Action.ORIGIN&&r.points.getLast().action==RailwayOperations.Action.TERMINATE,"complete route endpoints");
        check(r.points.stream().filter(p->p.action==RailwayOperations.Action.REVERSE).count()==1,"stopped reverse detected exactly once");
        var operation=r.events.stream().filter(e->e.kind().equals("CONTROL")&&e.after().endsWith(" = 1")).findFirst().orElseThrow();
        check(operation.meters()==1&&Math.abs(operation.location().position()-.21)<1e-6,"control event carries same-tick mileage and location");
        check(r.points.getFirst().departure>1&&r.points.getLast().departure>r.points.getLast().arrival,"origin waiting and terminal dwell retained");
        signals.putStation(new StationZone(UUID.randomUUID(),"录制站","#00ff00","",r.dimension,List.of(),0,0,100,100,List.of(),List.of(new StationTrack(UUID.randomUUID(),"一股道",List.of(RailIds.edge(ab)),""))));
        Create.RAILWAYS.trackNetworks.put(g.id,g);
        try{
            var ops=new RailwayOperations();var route=ops.importRecording(r.id,r.name,TimetableRecorder.steps(r,signals));
            var validation=OperationalRouteValidator.validate(route,signals);
            check(validation.valid(),"generated rounded timetable passes actual graph validation: "+validation.errors());
            check(!route.published()&&ops.snapshot().getAsJsonArray("services").isEmpty(),"recording creates a draft, never a live departure");
            check(ops.importRecording(r.id,"retry",route.steps()).id().equals(r.id)&&ops.snapshot().getAsJsonArray("routes").size()==1,"retry import is idempotent");
        }finally{Create.RAILWAYS.trackNetworks.remove(g.id);}
        h.succeed();
    }

    @GameTest(template="empty",timeoutTicks=100)
    public static void recording_actual_branch_and_gaps(GameTestHelper h){
        var g=new TrackGraph();var a=node(h,g,0,1800);var b=node(h,g,100,1800);var c=node(h,g,200,1800);var u=node(h,g,200,1820);var d=node(h,g,300,1800);var e=node(h,g,400,1800);
        var ab=edge(g,a,b);edge(g,b,c);edge(g,c,d);var bu=edge(g,b,u);var ud=edge(g,u,d);var de=edge(g,d,e);
        var data=DispatchManager.data();String key=RailIds.node(b),old=data.getSwitchRoute(key);data.setSwitchRoute(key,RailIds.route(RailIds.edge(ab),RailIds.edge(bu)));
        try{
            var r=journey(h);long tick=0;
            sample(r,tick++,g,ab,95,20,0,data);
            for(double p=96;p<=100;p++)sample(r,tick++,g,ab,p,20,0,data);
            data.setSwitchRoute(key,null); // The observed next edge proves a manual turnout's branch.
            for(var next:List.of(bu,ud)){
                for(double p=0;p<next.getLength();p++)sample(r,tick++,g,next,p,20,0,data);
                sample(r,tick++,g,next,next.getLength(),20,0,data);
            }
            for(double p=0;p<=20;p++)sample(r,tick++,g,de,p,20,0,data);
            check(!r.hasGap&&Math.abs(r.meters-(25+bu.getLength()+ud.getLength()))<1e-6,"recorder follows observed longer branch without Signals turnout selection, including partial endpoints");
            check(r.points.stream().anyMatch(p->p.location.edgeId().equals(RailIds.edge(bu))),"actual detour retained");
            double measured=r.meters;
            sample(r,tick++,g,de,90,0,0,data);
            check(r.hasGap&&r.meters==measured,"teleport is flagged without invented distance");
            r.sample(tick++,tick/20D,null,Map.of(),data);r.finish("missing");
            check(r.points.getLast().action==RailwayOperations.Action.TERMINATE&&r.points.getLast().location.position()==.9,"finish during missing feedback retains last known terminal");
        }finally{data.setSwitchRoute(key,old);}
        h.succeed();
    }

    @GameTest(template="empty",timeoutTicks=100)
    public static void recording_capacity_and_large_nbt_restore(GameTestHelper h)throws Exception{
        var g=new TrackGraph();var a=node(h,g,0,2000);var b=node(h,g,100,2000);var ab=edge(g,a,b);var ba=g.getConnectionsFrom(b).get(a);var signals=new DispatchSavedData();var r=journey(h);
        sample(r,0,g,ab,50,0,0,signals);
        for(int i=1;i<126;i++)sample(r,i,g,i%2==1?ba:ab,50,0,i,signals);
        check(r.full(),"point limit requests automatic finish");r.finish("capacity");
        check(r.points.size()<=128&&r.points.getLast().action==RailwayOperations.Action.TERMINATE,"capacity always reserves a terminal slot");
        var active=journey(h);sample(active,0,g,ab,20,0,0,signals);
        for(int i=0;i<1500;i++)active.event("CONTROL","测试操作 "+i,"old","new value "+i);
        var data=new TimetableRecorder();records(data).put(active.id,active);
        var nbt=data.save(new CompoundTag(),h.getLevel().registryAccess());var bytes=new ByteArrayOutputStream();NbtIo.write(nbt,new DataOutputStream(bytes));
        check(bytes.size()>65535,"fixture exceeds NBT UTF string size");
        var loaded=TimetableRecorder.load(NbtIo.read(new DataInputStream(new ByteArrayInputStream(bytes.toByteArray()))),h.getLevel().registryAccess());
        var restored=loaded.active(active.controller);check(restored!=null&&restored.events.size()==active.events.size(),"large recording and active identity survive binary NBT round trip");
        var unloaded=TimetableRecorder.load(nbt,h.getLevel().registryAccess()).active(active.controller);unloaded.finish("unloaded");
        check(unloaded.points.getLast().action==RailwayOperations.Action.TERMINATE&&unloaded.points.getLast().location.position()==.2,"web can finish an unloaded restored vehicle at last confirmed position");
        sample(restored,1,g,ab,21,20,1,signals);check(restored.hasGap&&restored.meters==0,"restored process does not bridge missing physical history");
        check(loaded.detail(active.id,999).get("page").getAsInt()==15,"event paging clamps to last page");
        restored.finish("restored");check(restored.points.getLast().action==RailwayOperations.Action.TERMINATE,"restored recording can finish");
        h.succeed();
    }

    @GameTest(template="empty",timeoutTicks=100)
    public static void recording_real_drive_channel(GameTestHelper h)throws Exception{
        var level=h.getLevel();var body=CouplingSmoke.body(h,2);var panel=CouplingExtensionsSmoke.panel(body,0);
        var control=CouplingSmoke.module(panel,ReverserModules.TRAIN_CONTROL.get(),"recorder",0);
        var throttle=CouplingSmoke.module(panel,ReverserModules.M_THROTTLE_CONTROLLER.get(),"牵引",3);
        var g=new TrackGraph();var a=node(h,g,0,2200);var b=node(h,g,100,2200);var ab=edge(g,a,b);
        var provider=RailPosition.class.getDeclaredField("provider");provider.setAccessible(true);var initialized=RailPosition.class.getDeclaredField("initialized");initialized.setAccessible(true);Object old=provider.get(null);boolean init=initialized.getBoolean(null);
        provider.set(null,(RailPosition.Provider)(l,p,f,o)->new RailPosition(body.getUniqueId(),g,ab,20,0));initialized.setBoolean(null,true);
        var source=h.absolutePos(new BlockPos(0,2,0));var data=TimetableRecorder.get(level.getServer());UUID id=((ModuleIdentity)(Object)control).moduleId();
        try{
            power(level,source,control,15);TrainControlNetwork.tick(level);var first=data.active(id);
            check(control.recordingRequested()&&first!=null,"real Drive sink starts recording");
            TrainControlNetwork.tick(level);check(data.active(id)==first,"held-high input cannot create duplicate recordings");
            CouplingControls.command(throttle,3);power(level,source,control,0);TrainControlNetwork.tick(level);
            check(data.active(id)==null&&first.routeId!=null,"falling edge saves a route draft");
            check(first.events.stream().anyMatch(ev->ev.kind().equals("CONTROL")&&ev.after().endsWith(" = 3")),"falling tick captures final control operation");
            power(level,source,control,1);TrainControlNetwork.tick(level);var second=data.active(id);
            check(second!=null&&!second.id.equals(first.id),"new low-to-high transition creates new recording");
            data.finishFromWeb(level.getServer(),second.id);TrainControlNetwork.tick(level);
            check(data.active(id)==null,"web finish while high does not restart recording");
            var state=new CompoundTag();control.saveData(state,level.registryAccess());check(state.getString("record_status").equals(second.message),"web finish synchronizes controller display status");
            var saved=TimetableRecorder.load(data.save(new CompoundTag(),level.registryAccess()),level.registryAccess());
            var high=TimetableRecorder.class.getDeclaredField("highInputs");high.setAccessible(true);check(((Set<?>)high.get(saved)).contains(id),"high edge latch survives save/reload");
        }finally{
            power(level,source,control,0);provider.set(null,old);initialized.setBoolean(null,init);
            dev.ryanhcode.sable.api.sublevel.SubLevelContainer.getContainer(level).removeSubLevel(body,dev.ryanhcode.sable.sublevel.storage.SubLevelRemovalReason.REMOVED);
        }
        h.succeed();
    }

    @GameTest(template="empty",timeoutTicks=300)
    public static void recording_web_read_finish_and_delete(GameTestHelper h)throws Exception{
        var r=journey(h);for(int i=0;i<205;i++)r.event("CONTROL","switch "+i,"false","true");
        records(TimetableRecorder.get(h.getLevel().getServer())).put(r.id,r);var config=OmiyaConfig.load();
        var future=CompletableFuture.runAsync(()->{
            try(var client=HttpClient.newHttpClient()){
                String base="http://127.0.0.1:"+config.port+"/api/v1/operations/";
                var uri=URI.create(base+"recordings/"+r.id+"?page=1");
                check(client.send(HttpRequest.newBuilder(uri).GET().build(),HttpResponse.BodyHandlers.ofString()).statusCode()==401,"recording read requires authentication");
                var result=client.send(HttpRequest.newBuilder(uri).header("Authorization","Bearer "+config.accessToken).GET().build(),HttpResponse.BodyHandlers.ofString());
                var json=JsonParser.parseString(result.body()).getAsJsonObject();
                check(result.statusCode()==200&&json.getAsJsonArray("events").size()==100&&json.get("pages").getAsInt()==3,"real server serves bounded event page");
                for(String action:List.of("remove-recording","finish-recording","remove-recording")){
                    var response=client.send(HttpRequest.newBuilder(URI.create(base+action)).header("Authorization","Bearer "+config.accessToken).POST(HttpRequest.BodyPublishers.ofString("{\"id\":\""+r.id+"\"}")).build(),HttpResponse.BodyHandlers.ofString());
                    check(response.statusCode()==(action.equals("remove-recording")&&r.active()?400:200),"recording lifecycle API "+action+": "+response.statusCode());
                }
            }catch(Exception ex){throw new CompletionException(ex);}
        });
        h.succeedWhen(()->{h.assertTrue(future.isDone(),"waiting for recording API");try{future.join();}catch(CompletionException ex){h.fail("recording API: "+ex.getCause());}});
    }
    @SuppressWarnings("unchecked") private static Map<UUID,RecordedJourney> records(TimetableRecorder d)throws Exception{var f=TimetableRecorder.class.getDeclaredField("journeys");f.setAccessible(true);return (Map<UUID,RecordedJourney>)f.get(d);}
    private static void power(net.minecraft.server.level.ServerLevel l,BlockPos source,TrainControlModule m,int value){l.setBlockAndUpdate(source,(value>0?Blocks.REDSTONE_BLOCK:Blocks.STONE).defaultBlockState());CableNetworkManager.createConnection(l,source,m.getParentPos(),Direction.UP,CableNetworkManager.WORLD_CHANNEL,m.getName()+" - record");CableNetworkManager.trySetSignalAt(l,source,CableNetworkManager.WORLD_CHANNEL,value);CableNetworkManager.get(l).flushPendingGraphRebuild(l);m.refreshSwitch(l);}
    private static RecordedJourney journey(GameTestHelper h){return new RecordedJourney(UUID.randomUUID(),UUID.randomUUID(),h.getLevel().dimension().location().toString(),"R001",0);}
    private static void sample(RecordedJourney r,long tick,TrackGraph g,TrackEdge e,double pos,double speed,int control,DispatchSavedData data){r.sample(tick,tick/20D,new RailPosition(r.vehicle,g,e,pos,speed),Map.of("power",new RecordedJourney.Control("牵引","m_throttle_controller",Integer.toString(control))),data);}
    private static TrackNode node(GameTestHelper h,TrackGraph g,double x,double z){var n=new TrackNode(new TrackNodeLocation(x,64,z).in(h.getLevel()),TrackGraph.nextNodeId(),new Vec3(0,1,0));g.addNode(n);return n;}
    private static TrackEdge edge(TrackGraph g,TrackNode a,TrackNode b){var e=new TrackEdge(a,b,null,TrackMaterial.ANDESITE);g.putConnection(a,b,e);g.putConnection(b,a,new TrackEdge(b,a,null,TrackMaterial.ANDESITE));return e;}
}

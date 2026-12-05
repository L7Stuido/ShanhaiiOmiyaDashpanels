package com.shanhaii.couplingsmoke;

import com.simibubi.create.Create;
import com.simibubi.create.content.trains.graph.*;
import com.simibubi.create.content.trains.track.TrackMaterial;
import jp.omiyalab.omiyasignals.compat.*;
import jp.omiyalab.omiyasignals.data.DispatchSavedData;
import jp.omiyalab.omiyasignals.model.*;
import jp.omiyalab.omiyasignals.rail.*;
import net.minecraft.gametest.framework.*;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.gametest.*;
import java.util.*;
import static com.shanhaii.couplingsmoke.CouplingExtensionsSmoke.check;

@GameTestHolder("drive_validation_smoke")
@PrefixGameTestTemplate(false)
public class WaysideInterlockSmoke {
    private static final String DIM = "minecraft:overworld";

    @GameTest(template="empty",timeoutTicks=100)
    public static void bidirectional_yard_authority(GameTestHelper h) {
        var g = new TrackGraph();
        TrackNode[][] n = new TrackNode[2][5];
        String[][] edges = new String[2][4];
        for (int row=0;row<2;row++) for (int i=0;i<5;i++) {
            n[row][i] = new TrackNode(new TrackNodeLocation(1600+30*i,64,1600+4*row).in(h.getLevel()),TrackGraph.nextNodeId(),new Vec3(0,1,0));
            g.addNode(n[row][i]);
            if(i>0)edges[row][i-1]=connect(g,n[row][i-1],n[row][i]);
        }
        connect(g,n[0][1],n[1][2]);
        Create.RAILWAYS.trackNetworks.put(g.id,g);
        try {
            var data=new DispatchSavedData();
            var routes=new StationRouteService();
            var service=new SignalSectionService();
            var server=h.getLevel().getServer();
            var entries = List.of(new StationApproach(UUID.randomUUID(),"上行","up",edges[0][0]),new StationApproach(UUID.randomUUID(),"下行","down",edges[1][0]));
            var berths = List.of(new StationTrack(UUID.randomUUID(),"1道",List.of(edges[0][2]),""),new StationTrack(UUID.randomUUID(),"2道",List.of(edges[1][2]),""));
            var station=data.putStation(new StationZone(UUID.randomUUID(),"试验场","#008080","",DIM,List.of(),0,0,4000,4000,entries,berths));
            var id=station.id();
            var e0=entries.get(0).id(); var e1=entries.get(1).id();
            var b0=berths.get(0).id(); var b1=berths.get(1).id();
            service.rebuildTopology();
            var ends=List.of(RailIds.node(n[0][0]),RailIds.node(n[1][0]),RailIds.node(n[0][3]),RailIds.node(n[1][3]));
            var area=service.configure(UUID.randomUUID(),"双向","both",ends,false,data);
            var ahead=service.configure(UUID.randomUUID(),"前方","up",List.of(ends.get(2),RailIds.node(n[0][4])),true,data);
            var approach=car("test",edges[0][0],n[0][1],Set.of(edges[0][0]));
            var parked=car("parked",edges[1][2],n[1][3],Set.of(edges[1][2]));
            var traffic=List.of(approach,parked);
            routes.tick(server,data,traffic);service.refresh(data,traffic);
            var arrival="r;"+id+";"+e0+";"+b0;
            check(service.power(area.id())==9 && service.indication(arrival).power()==9,"idle bidirectional station shows stop");
            var entryEdge=edges[0][0];
            var heading=RailIds.node(n[0][1]);
            var mast=new SignalPoint("entry",entryEdge,.5,heading);
            boolean increasing=entryEdge.endsWith("~"+heading);
            var behind=increasing?new TrainOccupancy.Extent(.1,.4):new TrainOccupancy.Extent(.6,.9);
            var beyond=increasing?new TrainOccupancy.Extent(.4,.7):new TrainOccupancy.Extent(.3,.6);
            var wrongBearing=RailIds.node(n[0][0]);
            var stopped=entryTrain(entryEdge,wrongBearing,0,behind);
            routes.tick(server,data,List.of(stopped,parked));
            var waitingRoute=routes.prepareRoute(data,id,e0,b0,"manual",1,null,true,mast,null);
            check(waitingRoute.occupyingTrainId().equals(stopped.id()),"stopped before the mast despite an undefined velocity bearing");
            routes.tick(server,data,List.of(stopped));
            check(data.getActiveRoute(waitingRoute.id()).phase().equals("approach"),"waiting train leaves entry open");
            var inThroat=car(stopped.id(),edges[0][1],n[0][2],Set.of(entryEdge,edges[0][1]));
            routes.tick(server,data,List.of(inThroat));
            check(data.getActiveRoute(waitingRoute.id()).phase().equals("occupied"),"stopped but still fouling throat");
            var inBerth=car(stopped.id(),edges[0][2],n[0][3],Set.of(edges[0][2]));
            routes.tick(server,data,List.of(inBerth));
            check(data.getActiveRoute(waitingRoute.id())==null,"stopped owner clears reception automatically without a cancel request");
            for(var invalid:List.of(entryTrain(entryEdge,heading,0,beyond),entryTrain(entryEdge,wrongBearing,.2,behind))){
                routes.tick(server,data,List.of(invalid));
                blocked(()->routes.prepareRoute(data,id,e0,b0,"manual",1,null,true,mast,null),"passed mast or moving away from it");
            }
            routes.tick(server,data,traffic);
            var preview=routes.prepareRoute(data,id,e0,b0,"manual",1,null,false);
            check(data.activeStationRoutes().isEmpty(),"preview must not reserve track");
            var first=routes.prepareRoute(data,id,e0,b0,"manual",1,preview.pathEdgeIds(),true);
            check(service.indication(arrival).power()==0 && power(service,approach)==0 && service.power(area.id())==0,"reserved reception is green with adjacent occupied berth and closed downstream block");
            check(power(service,car("opposing",edges[0][0],n[0][0],Set.of()))==9,"opposing traffic receives stop");
            blocked(()->routes.openRoute(data,id,e1,b1,"manual"),"normal arrival into occupied berth");
            var parallel=routes.openRoute(data,id,e1,b1,"coupling");
            check(parallel.couplingTarget().equals("parked") && service.indication("r;"+id+";"+e1+";*").power()==6,"disjoint routes in same section and occupied coupling berth");
            var incoming=car("incoming",edges[1][0],n[1][1],Set.of(edges[1][0]));
            routes.tick(server,data,List.of(approach,parked,incoming));
            service.refresh(data,List.of(approach,parked,incoming));
            var atEntry=new PhysicalSignalSample("incoming",DIM,edges[1][0],RailIds.node(n[1][1]),0,.25);
            check(service.signalForTrain(atEntry).couplingTarget().equals("parked"),"authority carries the designated target identity");
            var replacement=car("different",edges[1][2],n[1][3],Set.of(edges[1][2]));
            service.refresh(data,List.of(approach,replacement,incoming));
            check(service.signalForTrain(atEntry).power()==9,"another train cannot replace the coupling target");
            service.refresh(data,List.of(approach,incoming));
            check(service.signalForTrain(atEntry).power()==9,"a missing target withdraws the cab authority");
            service.refresh(data,traffic);
            blocked(()->routes.openRoute(data,id,e0,b1,"departure"),"opposing crossover conflict");
            data.releaseStationRoute(parallel.id());
            data.putSignalSection(new SignalSection(ahead.id(),ahead.name(),ahead.direction(),ahead.startNodeId(),ahead.endNodeId(),ahead.edgeIds(),false,ahead.endpointIds()));
            service.refresh(data,traffic);
            check(service.indication(arrival).power()==0,"unrelated branch occupancy must not block the reserved route");
            var inside=car("test",edges[0][1],n[0][2],Set.of(edges[0][0],edges[0][1]));
            routes.tick(server,data,List.of(inside));service.refresh(data,List.of(inside));
            check(service.indication(arrival).power()==9 && power(service,inside)==0,"passed signal is red while owner keeps forward authority");
            check(data.getActiveRoute(first.id()).pathEdgeIds().contains(edges[0][0]),"rear still protects entry");
            inside=car("test",edges[0][2],n[0][3],Set.of(edges[0][2]),.2);
            routes.tick(server,data,List.of(inside));
            check(data.getActiveRoute(first.id()).pathEdgeIds().equals(List.of(edges[0][2])) && data.getActiveRoute(first.id()).switches().isEmpty(),"tail cleared turnout and entry");
            routes.requestRelease(data,first.id(),server.overworld().getGameTime()-RouteInterlock.RELEASE_DELAY_TICKS,false);routes.requestRelease(data,first.id(),21,false);
            routes.tick(server,data,List.of(inside));
            check(data.getActiveRoute(first.id()).phase().equals("delay") && power(service,inside)==9,"repeated cancellation preserves delay and stops the owner");
            inside=car("test",edges[0][2],n[0][3],Set.of(edges[0][2]));
            routes.tick(server,data,List.of(inside));
            check(data.getActiveRoute(first.id())==null,"normal delay expires and releases a fully berthed stopped owner");
            service.refresh(data,List.of(inside));
            check(service.views().stream().anyMatch(v->v.id().equals(area.id()) && v.trains().contains("test")),"berth occupancy survives route release");
            blocked(()->routes.openRoute(data,id,e0,b0,"manual"),"occupied berth still blocks ordinary reception");
            routes.tick(server,data,List.of());service.refresh(data,List.of());
            var longBerth=new StationTrack(b0,"1道",List.of(edges[0][2],edges[0][3]),"");
            station=data.putStation(new StationZone(id,station.name(),"#008080","",DIM,List.of(),0,0,4000,4000,entries,List.of(longBerth,berths.get(1))));
            service.configure(ahead.id(),"长股道","both",List.of(ends.get(2),RailIds.node(n[0][4])),false,data);
            var waiting=car("departing",edges[0][3],n[0][3],Set.of(edges[0][2],edges[0][3]));
            var second=car("second",edges[0][3],n[0][3],Set.of(edges[0][3]));
            routes.tick(server,data,List.of(waiting,second));
            blocked(()->routes.openRoute(data,id,e0,b0,"departure"),"two waiting trains on one berth");
            var straddling=car("straddling",edges[0][2],n[0][2],Set.of(edges[0][1],edges[0][2]));
            routes.tick(server,data,List.of(straddling));
            blocked(()->routes.openRoute(data,id,e0,b0,"departure"),"train straddling exit throat");
            var exitOccupied = car("next-train",edges[0][1],n[0][1],Set.of(edges[0][1]));
            routes.tick(server,data,List.of(waiting,exitOccupied));
            blocked(()->routes.openRoute(data,id,e0,b0,"departure"),"waiting owner's clearance never includes another train on exit");
            routes.tick(server,data,List.of(waiting));service.refresh(data,List.of(waiting));
            var outgoing=routes.openRoute(data,id,e0,b0,"departure");
            check(outgoing.pathEdgeIds().getFirst().equals(edges[0][3]) && service.indication("d;"+id+";"+b0+";"+e0).power()==0,"departure uses reverse traversal and dedicated source");
            String berthEdge=outgoing.pathEdgeIds().getFirst(),permitted=outgoing.headings().getFirst();
            var along=new PhysicalSignalSample(waiting.id(),DIM,berthEdge,permitted,0,.5);
            String opposite=Arrays.stream(berthEdge.split("~")).filter(nid->!nid.equals(permitted)).findFirst().orElseThrow();
            var against=new PhysicalSignalSample(waiting.id(),DIM,berthEdge,opposite,0,.5);
            check(service.signalForTrain(along).power()==0 && service.signalForTrain(against).power()==9,"departure grants only the selected direction at rest");
            check(outgoing.occupyingTrainId().equals(waiting.id()),"all carriages on the berth share departure authority");
            routes.tick(server,data,List.of(waiting));
            check(data.getActiveRoute(outgoing.id()).phase().equals("approach"),"rear on departure route leaves starting signal open for the waiting train");
            var layout=new YardLayout(2,Map.of(edges[0][0],2),Map.of(),Map.of());
            data.putLayout(id,layout);
            var reg=h.getLevel().registryAccess();
            var copy=DispatchSavedData.factory().deserializer().apply(data.save(new CompoundTag(),reg),reg);
            check(copy.layouts().get(id).equals(layout) && copy.getActiveRoute(outgoing.id()).equals(data.getActiveRoute(outgoing.id())),"saved diagram and directed locks round trip");
            var points = List.of(edges[0][2]+"#200000000",edges[0][2]+"#800000000");
            var partial = new StationTrack(b0,"端点道",List.of(),"",points,null,List.of())
                    .withSpans(service.berthSpans(station,points,null));
            check(partial.contains(edges[0][2],.2,.8) && !partial.contains(edges[0][2],.19,.7),"sub-edge train extent must fit");
            var linked = new StationTrack(b1,"跟随",List.of(),"",List.of(),ahead.id(),List.of());
            station=data.putStation(station.withTracks(List.of(partial,linked)));service.refresh(data,List.of());
            check(data.getStation(id).tracks().getLast().edgeIds().equals(ahead.edgeIds()),"link resolved to station signal");
            var newEnds = List.of(edges[0][3]+"#125000000",edges[0][3]+"#750000000");
            service.configure(ahead.id(),"新范围","up",newEnds,true,data);service.refresh(data,List.of());
            var updated=data.getStation(id).tracks().getLast();
            check(updated.contains(edges[0][3],.13,.7) && !updated.contains(edges[0][3],.1,.5),"edited signal span updates the berth immediately");
            var restored=DispatchSavedData.factory().deserializer().apply(data.save(new CompoundTag(),reg),reg);
            check(restored.getStation(id).tracks().equals(data.getStation(id).tracks()),"persist exact points, coverage and linked source");
            data.removeSignalSection(ahead.id());service.refresh(data,List.of());
            check(data.getStation(id).tracks().getLast().edgeIds().isEmpty(),"removed signal cannot leave an active berth");
            h.succeed();
        } finally {Create.RAILWAYS.trackNetworks.remove(g.id);}
    }
    @GameTest(template="empty",timeoutTicks=100)
    public static void successive_directed_blocks(GameTestHelper h) {
        var graph=new TrackGraph();
        var nodes=new TrackNode[4];String[] edge=new String[3];
        for(int i=0;i<4;i++){
            nodes[i]=new TrackNode(new TrackNodeLocation(6000+40*i,80,3200).in(h.getLevel()),TrackGraph.nextNodeId(),new Vec3(0,1,0));
            graph.addNode(nodes[i]);
            if(i>0)edge[i-1]=connect(graph,nodes[i-1],nodes[i]);
        }
        Create.RAILWAYS.trackNetworks.put(graph.id,graph);
        try {
            var data=new DispatchSavedData();var service=new SignalSectionService();service.rebuildTopology();
            for(int i=0;i<3;i++)service.configure(UUID.randomUUID(),"block"+i,i==0?"up":"both",
                    List.of(RailIds.node(nodes[i]),RailIds.node(nodes[i+1])),false,data);
            service.refresh(data,List.of());
            var train=car("own",edge[0],nodes[1],Set.of());
            check(power(service,train)==6,"unreserved bidirectional successor");
            var station=UUID.randomUUID();
            var middle=leg(station,edge[1],nodes[2],"own",null);data.applyStationRoute(middle);
            check(power(service,train)==3,"two blocks to stop");
            var reverse=leg(station,edge[2],nodes[2],"own",null);data.applyStationRoute(reverse);
            check(power(service,train)==3,"opposing authority does not propagate");
            data.releaseStationRoute(reverse.id());
            var foreign=leg(station,edge[2],nodes[3],"other",null);data.applyStationRoute(foreign);
            check(power(service,train)==3,"other owner's authority does not propagate");
            data.releaseStationRoute(foreign.id());
            var terminal=new SignalPoint("terminal",edge[2],.5,RailIds.node(nodes[3]));
            var last=leg(station,edge[2],nodes[3],"own",terminal);data.applyStationRoute(last);
            check(power(service,train)==0,"same direction reserved throughout");
            var lastSection=data.signalSections().stream().filter(s->s.edgeIds().contains(edge[2])).findFirst().orElseThrow();
            String towardEnd="s;"+lastSection.id()+";"+edge[2]+";"+RailIds.node(nodes[3]);
            check(service.indication(towardEnd,terminal.block()).power()==9,"the selected terminal mast gives no onward authority");
            check(service.indication(towardEnd,"intermediate").power()==0,"an intermediate mast can clear in the running direction");
            var at=new PhysicalSignalSample("own",DIM,edge[2],RailIds.node(nodes[3]),0,.5);
            check(service.signalForTrain(at).power()==9,"authority ends at exact terminal");
            service.refresh(data,List.of(car("intruder",edge[2],nodes[3],Set.of(edge[2]))));
            check(power(service,train)==3,"occupied successor propagates through two blocks");
            data.releaseStationRoute(middle.id());
            check(power(service,train)==6,"withdrawn middle route restricts approach");
            data.releaseStationRoute(last.id());
            var fixedTerminal=new SignalPoint("fixed-terminal",edge[0],.5,RailIds.node(nodes[1]));
            data.applyStationRoute(leg(station,edge[0],nodes[1],"own",fixedTerminal));
            var fixedSection=data.signalSections().stream().filter(s->s.edgeIds().contains(edge[0])).findFirst().orElseThrow();
            var fixedKey="s;"+fixedSection.id()+";"+edge[0]+";"+RailIds.node(nodes[1]);
            check(service.indication(fixedKey,fixedTerminal.block()).power()==9 && service.indication(fixedKey,"before").power()!=9,
                    "exact terminal on a one-way section stays at stop");
            h.succeed();
        } finally {Create.RAILWAYS.trackNetworks.remove(graph.id);}
    }
    @GameTest(template="empty",timeoutTicks=100)
    public static void station_approach_indications(GameTestHelper h) {
        var graph=new TrackGraph();
        var nodes=new TrackNode[4];
        var edges=new String[3];
        for(int i=0;i<nodes.length;i++){
            nodes[i]=new TrackNode(new TrackNodeLocation(7800+40*i,80,3600).in(h.getLevel()),TrackGraph.nextNodeId(),new Vec3(0,1,0));
            graph.addNode(nodes[i]);
            if(i>0)edges[i-1]=connect(graph,nodes[i-1],nodes[i]);
        }
        Create.RAILWAYS.trackNetworks.put(graph.id,graph);
        try {
            var data=new DispatchSavedData();
            var service=new SignalSectionService();
            service.rebuildTopology();
            var blocks=new SignalSection[3];
            for(int i=0;i<3;i++)blocks[i]=service.configure(UUID.randomUUID(),"approach"+i,i==2?"both":"up",
                    List.of(RailIds.node(nodes[i]),RailIds.node(nodes[i+1])),false,data);
            service.refresh(data,List.of());
            var cab=new PhysicalSignalSample("booked",DIM,edges[0],RailIds.node(nodes[1]),0,.5);
            var first=blocks[1];var second=blocks[0];
            String secondHead="s;"+second.id()+";"+edges[0]+";"+RailIds.node(nodes[1]);
            check(service.power(first.id())==6 && service.power(second.id())==3,"closed station gives yellow then green-yellow");
            var station=UUID.randomUUID();
            var route=new ActiveStationRoute(UUID.randomUUID(),station,UUID.randomUUID(),UUID.randomUUID(),"manual","set",
                    Map.of(),List.of(edges[1],edges[2]),Set.of(),Set.of(),Set.of(),0,0,"booked",Set.of(),"",
                    List.of(RailIds.node(nodes[2]),RailIds.node(nodes[3])));
            data.applyStationRoute(route);
            int near=service.power(first.id()),far=service.power(second.id());
            check(near==0 && far==0,"station route open, both upstream blocks must clear: near="+near+" far="+far);
            var web=service.views().stream().filter(v->v.id().equals(second.id())).findFirst().orElseThrow();
            check(web.aspect()==0 && web.spans().stream().allMatch(s->s.aspect()==0) && service.indication(secondHead).power()==0
                    && service.signalForTrain(cab).power()==0,"WebUI strokes, wayside mast and owner's ATS agree");
            var other=new PhysicalSignalSample("other",DIM,edges[0],RailIds.node(nodes[1]),0,.5);
            check(service.signalForTrain(other).power()!=0,"different train cannot inherit the station authority");
            service.refresh(data,List.of(car("intruder",edges[1],nodes[2],Set.of(edges[1]))));
            check(service.power(second.id())==6 && service.signalForTrain(cab).power()==6,"occupied intervening block limits approach");
            service.refresh(data,List.of());
            data.releaseStationRoute(route.id());
            check(service.power(first.id())==6 && service.power(second.id())==3 && service.indication(secondHead).power()==3,
                    "release restores both approach aspects on the next reading");

            // The route may start at the mast instead of extending into the first approach block.
            var atStation=leg(station,edges[2],nodes[3],"booked",null);
            data.applyStationRoute(atStation);
            check(service.power(first.id())==0 && service.power(second.id())==0 && service.signalForTrain(cab).power()==0,
                    "a booked authority propagates through two ordinary blocks");
            check(service.signalForTrain(other).power()==3,"opposing owner still sees the approach to a stop");
            data.replaceStationRoute(atStation.withReleaseAt(10,20));
            check(service.power(first.id())==6 && service.power(second.id())==3,"delayed release withdraws authority immediately");
            data.releaseStationRoute(atStation.id());
            data.applyStationRoute(leg(station,edges[2],nodes[2],"booked",null));
            check(service.power(first.id())==6 && service.power(second.id())==3,"opposite facing station route grants no clearance");
            h.succeed();
        } finally {Create.RAILWAYS.trackNetworks.remove(graph.id);}
    }
    private static ActiveStationRoute leg(UUID station,String edge,TrackNode heading,String owner,SignalPoint terminal){
        return new ActiveStationRoute(UUID.randomUUID(),station,UUID.randomUUID(),UUID.randomUUID(),"manual","set",
                Map.of(),List.of(edge),Set.of(),Set.of(),Set.of(),0,0,owner,Set.of(),"",List.of(RailIds.node(heading)),null,terminal);
    }

    @GameTest(template="empty",timeoutTicks=100)
    public static void physical_train_waiting_for_track(GameTestHelper h) {
        String entry = "a~b", rear = "x~y";
        var before = TrainOccupancy.Extent.point(.25);
        var after = TrainOccupancy.Extent.point(.75);
        var server = h.getLevel().getServer();
        var data = new DispatchSavedData();
        var routes = new StationRouteService();
        var route = new ActiveStationRoute(UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID(),
                "manual", "set", Map.of(), List.of(entry), Set.of(), Set.of(), Set.of(), 0, 0, "",
                Set.of(), "", List.of("b"), new SignalPoint("mast", entry, .5, "b"), null);
        data.applyStationRoute(route);

        routes.tick(server, data, List.of(physicalSample(null, null, Map.of())));
        check(data.getActiveRoute(route.id()).phase().equals("set"), "unlocated train with no contacts leaves the route set");
        routes.tick(server, data, List.of(physicalSample(null, null, Map.of(rear, after))));
        check(data.getActiveRoute(route.id()).phase().equals("set"), "unrelated contact is not the train front");
        h.runAfterDelay(1, () -> {
            routes.tick(server, data, List.of(physicalSample(entry, null, Map.of(entry, before))));
            check(data.getActiveRoute(route.id()).phase().equals("approach"), "relocated train approaching mast");
            routes.tick(server, data, List.of(physicalSample(rear, entry, Map.of(rear, after, entry, before))));
            check(data.getActiveRoute(route.id()).phase().equals("approach"), "explicit head edge takes priority");
            routes.tick(server, data, List.of(physicalSample(entry, entry, Map.of(rear, after))));
            check(data.getActiveRoute(route.id()).phase().equals("approach"), "missing head extent cannot establish passage");
            routes.tick(server, data, List.of(physicalSample(entry, null, Map.of(entry, after))));
            check(data.getActiveRoute(route.id()).phase().equals("occupied"), "fallback edge extent establishes passage");

            data.applyStationRoute(route);
            routes.tick(server, data, List.of(physicalSample(null, null, Map.of(entry, before))));
            var occupied = data.getActiveRoute(route.id());
            check(occupied.phase().equals("occupied") && occupied.occupyingTrainId().equals("recovering"),
                    "known occupancy and identity survive missing head and current edge");
            h.succeed();
        });
    }

    private static PhysicalTrainView physicalSample(String current, String head, Map<String,TrainOccupancy.Extent> spans) {
        var occupied = new HashSet<>(spans.keySet());
        if (current != null) occupied.add(current);
        return new PhysicalTrainView("recovering", null, "", "", "", "", false, DIM, 0, 0, 0, 0,
                current, current == null ? null : "b", head, 0, 0, 0, 0, 0, 0, List.of(), Set.of(), occupied, spans);
    }

    private static void blocked(Runnable open,String why){
        try {open.run();} catch(StationRouteService.RouteBlocked expected){return;}
        throw new AssertionError(why);
    }
    private static int power(SignalSectionService service,PhysicalTrainView train){
        var result=service.signalForTrain(new PhysicalSignalSample(train.id(),DIM,train.edgeId(),train.headingNodeId(),0,.5));
        return result==null?-1:result.power();
    }
    private static String connect(TrackGraph g,TrackNode a,TrackNode b){
        g.putConnection(a,b,new TrackEdge(a,b,null,TrackMaterial.ANDESITE));
        g.putConnection(b,a,new TrackEdge(b,a,null,TrackMaterial.ANDESITE));
        return RailIds.edge(a,b);
    }
    private static PhysicalTrainView entryTrain(String edge,String heading,double speed,TrainOccupancy.Extent extent){
        return new PhysicalTrainView("waiting",null,"","","","",false,DIM,0,0,0,speed,edge,heading,edge,
                0,0,0,0,0,0,List.of(),Set.of(),Set.of(edge),Map.of(edge,extent));
    }
    private static PhysicalTrainView car(String id,String edge,TrackNode head,Set<String> occupied){
        return car(id,edge,head,occupied,0);
    }
    private static PhysicalTrainView car(String id,String edge,TrackNode head,Set<String> occupied,double speed){
        return new PhysicalTrainView(id,null,"","","","",false,DIM,0,0,0,speed,edge,RailIds.node(head),edge,0,0,0,0,0,0,List.of(),Set.of(),occupied,Map.of());
    }
}

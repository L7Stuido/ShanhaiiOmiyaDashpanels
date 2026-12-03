package com.shanhaii.couplingsmoke;

import com.shanhaii.omiyadashpanels.operations.*;
import com.simibubi.create.content.trains.graph.*;
import com.simibubi.create.content.trains.track.TrackMaterial;
import jp.omiyalab.omiyasignals.rail.RailIds;
import jp.omiyalab.omiyasignals.data.DispatchSavedData;
import net.minecraft.gametest.framework.*;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.gametest.*;
import java.util.*;
import static com.shanhaii.couplingsmoke.CouplingExtensionsSmoke.check;

@GameTestHolder("coupling_smoke") @PrefixGameTestTemplate(false)
public class TrackNavigationSmoke {
    @GameTest(template="empty",timeoutTicks=100)
    public static void directional_track_path(GameTestHelper h){
        var graph=new TrackGraph();var a=node(h,graph,0,0);var b=node(h,graph,100,0);
        var c=node(h,graph,200,0);var d=node(h,graph,300,0);var branch=node(h,graph,300,10);
        var adjacentA=node(h,graph,0,4);var adjacentB=node(h,graph,300,4);
        var ab=edge(graph,a,b);var bc=edge(graph,b,c);var cd=edge(graph,c,d);var cb=edge(graph,c,branch);var adjacent=edge(graph,adjacentA,adjacentB);
        var signals=new DispatchSavedData();var position=new RailPosition(UUID.randomUUID(),graph,ab,20,5);
        var scan=TrackPath.forward(position,200,signals);
        check(scan.ambiguous(),"unselected fork stops the search");
        check(TrackPath.distance(scan,RailIds.edge(bc),RailIds.node(b),.5,true)==130,"distance follows actual connected track");
        check(TrackPath.distance(scan,RailIds.edge(bc),RailIds.node(c),.5,true)==null,"opposite-direction marker excluded");
        check(TrackPath.distance(scan,RailIds.edge(adjacent),RailIds.node(adjacentA),.4,true)==null,"nearby parallel track excluded");
        check(TrackPath.distance(scan,RailIds.edge(cd),RailIds.node(c),.1,true)==null,"unknown branch never guessed");
        signals.setSwitchRoute(RailIds.node(c),RailIds.route(RailIds.edge(bc),RailIds.edge(cd)));
        scan=TrackPath.forward(position,200,signals);
        check(!scan.ambiguous()&&TrackPath.distance(scan,RailIds.edge(cd),RailIds.node(c),.2,true)==200,"selected route includes exact 200 metre boundary");
        check(TrackPath.distance(scan,RailIds.edge(cb),RailIds.node(c),.1,true)==null,"other switch route excluded");
        var reverse=TrackPath.reversed(position);var behind=TrackPath.forward(reverse,30,signals);
        check(TrackPath.distance(behind,RailIds.edge(ab),RailIds.node(a),.1,false)==10,"overshoot uses reverse path without changing marker orientation");
        check(TrackPath.distance(behind,RailIds.edge(ab),RailIds.node(a),.1,true)==null,"reversed travel rejects forward-facing marker");
        h.succeed();
    }
    @GameTest(template="empty",timeoutTicks=100)
    public static void published_route_validation(GameTestHelper h){
        var graph=new TrackGraph();var a=node(h,graph,0,20);var b=node(h,graph,100,20);var c=node(h,graph,200,20);
        var ab=edge(graph,a,b);var bc=edge(graph,b,c);var ba=graph.getConnectionsFrom(b).get(a);
        var signals=new DispatchSavedData();com.simibubi.create.Create.RAILWAYS.trackNetworks.put(graph.id,graph);
        try{
            var start=step(RailwayOperations.Action.PASS,ab,.2,0);
            var end=step(RailwayOperations.Action.PASS,bc,.5,20);
            var request=new com.google.gson.JsonObject();
            request.addProperty("acceleration",.5); request.addProperty("deceleration",.5);request.addProperty("maxKmh",80);
            request.add("steps",new com.google.gson.Gson().toJsonTree(List.of(
                    step(RailwayOperations.Action.ORIGIN,ab,.2,0),step(RailwayOperations.Action.TERMINATE,bc,.5,0))));
            long seconds=TimetableTiming.estimate(request,1).getAsJsonArray("times").get(1).getAsJsonObject().get("arrival").getAsLong();
            long doubleClock=TimetableTiming.estimate(request,2).getAsJsonArray("times").get(1).getAsJsonObject().get("arrival").getAsLong();
            check(seconds==33 && doubleClock==65,"130 m rest-to-rest triangular profile and operating clock ratio");
            check(valid(signals,start,end),"contiguous directed edges have enough running time");
            check(!valid(signals,start,step(RailwayOperations.Action.PASS,bc,.5,1)),"unrealistic travel time rejected");
            check(!valid(signals,start,step(RailwayOperations.Action.PASS,ba,.9,20)),"reverse direction requires an explicit reverse action");
            check(valid(signals,step(RailwayOperations.Action.REVERSE,ab,.5,0),step(RailwayOperations.Action.PASS,ba,.8,10)),"same-edge reversal uses complementary distance");
            check(!valid(signals,start,step(RailwayOperations.Action.PASS,ab,.1,20)),"backward progress on same directed edge rejected");
            check(!valid(signals,start,step(RailwayOperations.Action.LOOP,ab,.8,30)),"loop must actually return to its start");
            var missing=new RailwayOperations.Step(RailwayOperations.Action.PASS,"",10,0);
            check(!valid(signals,start,missing,end),"deleted edge returns validation errors without crashing subsequent points");
        }finally{com.simibubi.create.Create.RAILWAYS.trackNetworks.remove(graph.id);}
        h.succeed();
    }
    @GameTest(template="empty",timeoutTicks=100)
    public static void automatic_station_interlocking(GameTestHelper h){
        var graph=new TrackGraph();var a=node(h,graph,0,900);var b=node(h,graph,50,900);
        var c=node(h,graph,100,900);var d=node(h,graph,100,904);
        var x=node(h,graph,0,920);var y=node(h,graph,100,920);
        var ab=edge(graph,a,b);var bc=edge(graph,b,c);var bd=edge(graph,b,d);var xy=edge(graph,x,y);
        var data=new DispatchSavedData();
        var stationId=UUID.randomUUID();
        var station=data.putStation(new jp.omiyalab.omiyasignals.model.StationZone(stationId,"Yard","#ffffff","","minecraft:overworld",
                List.of(),-5,890,105,925,List.of(),List.of()));
        var service=new jp.omiyalab.omiyasignals.rail.StationRouteService();
        var route=new RailwayOperations.Route(UUID.randomUUID(),"test",1,List.of(step(RailwayOperations.Action.STOP,bc,.8,20)),true);
        var first=new RailwayOperations.Run(UUID.randomUUID(),UUID.randomUUID(),"1",route,0);
        var second=new RailwayOperations.Run(UUID.randomUUID(),UUID.randomUUID(),"2",route,0);
        service.lineAutomatic(data,graph,List.of(ab,bc),first,0,"one",120,0);
        check(RailIds.route(RailIds.edge(ab),RailIds.edge(bc)).equals(data.getSwitchRoute(RailIds.node(b))),"automatic station selected the planned turnout");
        service.lineAutomatic(data,graph,List.of(xy),second,0,"two",120,0);
        check(data.routesForStation(station.id()).size()==2,"parallel paths coexist");
        try {
            service.lineAutomatic(data,graph,List.of(ab,bd),second,1,"two",120,0);
            throw new AssertionError("conflicting diverging route accepted");
        } catch(IllegalArgumentException expected) {
            check(expected.getMessage().contains("冲突"),"conflict includes physical location");
        }
        for(var active:data.routesForStation(station.id())) if(active.source().equals("run:"+first.id))data.releaseStationRoute(active.id());
        service.lineAutomatic(data,graph,List.of(ab,bd),second,2,"two",120,0);
        check(RailIds.route(RailIds.edge(ab),RailIds.edge(bd)).equals(data.getSwitchRoute(RailIds.node(b))),"free turnout retries correctly");
        var registries = h.getLevel().registryAccess();
        var saved = data.save(new net.minecraft.nbt.CompoundTag(), registries);
        var routes = saved.getList("ActiveStationRoutes", net.minecraft.nbt.Tag.TAG_COMPOUND);
        for (int i = 0; i < routes.size(); i++) routes.getCompound(i).remove("CrossingEdges");
        var legacy = DispatchSavedData.factory().deserializer().apply(saved, registries);
        check(legacy.hasLegacyRoutes(), "old active routes require graph migration");
        com.simibubi.create.Create.RAILWAYS.trackNetworks.put(graph.id, graph);
        try {
            service.tick(h.getLevel().getServer(), legacy, List.of());
            check(!legacy.hasLegacyRoutes() && legacy.routesForStation(station.id()).size() == 2,
                    "graph migration retains both live reservations");
            var migrated = legacy.save(new net.minecraft.nbt.CompoundTag(), registries);
            check(!DispatchSavedData.factory().deserializer().apply(migrated, registries).hasLegacyRoutes(),
                    "saved migrated routes do not require another rebuild");
        } finally {
            com.simibubi.create.Create.RAILWAYS.trackNetworks.remove(graph.id);
        }
        h.succeed();
    }
    private static RailwayOperations.Step step(RailwayOperations.Action action,TrackEdge edge,double fraction,long time){return new RailwayOperations.Step(action,"",time,0,RailIds.edge(edge),RailIds.node(edge.node1),null,null,null,fraction,time,0,80,null,null);}
    private static boolean valid(DispatchSavedData signals,RailwayOperations.Step... steps){return OperationalRouteValidator.validate(new RailwayOperations.Route(UUID.randomUUID(),"fixture",1,List.of(steps)),signals).valid();}
    private static TrackNode node(GameTestHelper h,TrackGraph graph,double x,double z){var node=new TrackNode(new TrackNodeLocation(x,64,z).in(h.getLevel()),TrackGraph.nextNodeId(),new Vec3(0,1,0));graph.addNode(node);return node;}
    private static TrackEdge edge(TrackGraph graph,TrackNode a,TrackNode b){var edge=new TrackEdge(a,b,null,TrackMaterial.ANDESITE);graph.putConnection(a,b,edge);graph.putConnection(b,a,new TrackEdge(b,a,null,TrackMaterial.ANDESITE));return edge;}
}

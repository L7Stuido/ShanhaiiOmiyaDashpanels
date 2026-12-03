package com.shanhaii.couplingsmoke;

import com.google.gson.*;
import com.shanhaii.omiyadashpanels.operations.*;
import com.simibubi.create.Create;
import com.simibubi.create.content.trains.graph.*;
import com.simibubi.create.content.trains.track.TrackMaterial;
import jp.omiyalab.omiyasignals.DispatchManager;
import jp.omiyalab.omiyasignals.config.OmiyaConfig;
import jp.omiyalab.omiyasignals.data.DispatchSavedData;
import jp.omiyalab.omiyasignals.rail.*;
import net.minecraft.gametest.framework.*;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.gametest.*;
import java.net.URI;
import java.net.http.*;
import java.util.*;
import java.util.concurrent.*;
import static com.shanhaii.couplingsmoke.CouplingExtensionsSmoke.check;

@GameTestHolder("coupling_smoke") @PrefixGameTestTemplate(false)
public class TimetablePathSmoke {
    @GameTest(template="empty",timeoutTicks=100)
    public static void shortest_directed_timetable_path(GameTestHelper h) {
        var graph=new TrackGraph();
        var a=node(h,graph,0,1000);var b=node(h,graph,100,1000);var c=node(h,graph,200,1000);
        var d=node(h,graph,300,1000);var e=node(h,graph,400,1000);var f=node(h,graph,500,1000);
        var u=node(h,graph,300,1020);var bad=node(h,graph,100,1100);
        var ab=edge(graph,a,b);var bc=edge(graph,b,c);var cd=edge(graph,c,d);var de=edge(graph,d,e);var ef=edge(graph,e,f);
        var cu=edge(graph,c,u);edge(graph,u,e);var sharp=edge(graph,b,bad);
        var isolatedA=node(h,graph,0,1200);var isolatedB=node(h,graph,100,1200);var isolated=edge(graph,isolatedA,isolatedB);
        var data=DispatchManager.data();String switchNode=RailIds.node(c),old=data.getSwitchRoute(switchNode);
        Create.RAILWAYS.trackNetworks.put(graph.id,graph);
        try {
            data.setSwitchRoute(switchNode,RailIds.route(RailIds.edge(bc),RailIds.edge(cu)));
            var path=OperationalPathfinder.find(point(ab,.2),point(ef,.8),false,false,false,127);
            check(path.points().size()==4,"non-adjacent clicks expand intermediate edges");
            check(Math.abs(path.distanceMeters()-460)<1e-6,"distance includes partial start and end edges");
            check(path.points().get(1).edgeId().equals(RailIds.edge(cd)),"shortest branch ignores temporary turnout setting");
            check(path.points().getFirst().distanceMeters()==130,"intermediate distance is measured from clicked origin");
            check(path.points().getLast().position()==.8,"destination fraction retained");
            for(int i=0;i<10;i++)check(OperationalPathfinder.find(point(ab,.2),point(ef,.8),false,false,false,127).equals(path),"stable repeated search");
            var steps=new ArrayList<RailwayOperations.Step>();steps.add(step(path.start(),0));
            for(var p:path.points())steps.add(step(new OperationalPathfinder.Point(p.edgeId(),p.fromNodeId(),p.position()),(long)Math.ceil(p.distanceMeters()/10)));
            check(OperationalRouteValidator.validate(new RailwayOperations.Route(UUID.randomUUID(),"auto",1,steps),new DispatchSavedData()).valid(),"expanded path passes publication validation despite other selected switch");
            check(data.getSwitchRoute(switchNode).equals(RailIds.route(RailIds.edge(bc),RailIds.edge(cu))),"planning does not throw the turnout");
            var ba=graph.getConnectionsFrom(b).get(a);
            var oriented=OperationalPathfinder.find(point(ba,.8),point(ef,.8),false,true,false,127);
            check(oriented.start().fromNodeId().equals(RailIds.node(a))&&Math.abs(oriented.start().position()-.2)<1e-6,"first pair may choose opposite initial direction");
            rejected(()->OperationalPathfinder.find(point(ba,.8),point(ef,.8),false,false,false,127),"subsequent points cannot silently reverse");
            var back=OperationalPathfinder.find(point(ef,.8),point(ab,.2),true,false,false,127);
            check(back.distanceMeters()==460&&back.points().getLast().fromNodeId().equals(RailIds.node(b)),"REVERSE travels back through multiple edges");
            check(OperationalPathfinder.find(point(ab,.2),point(ab,.7),false,false,false,127).points().size()==1,"same-edge forward needs no intermediate edge");
            rejected(()->OperationalPathfinder.find(point(ab,.7),point(ab,.2),false,false,false,127),"same-edge behind requires reversal");
            check(Math.abs(OperationalPathfinder.find(point(ab,.7),point(ab,.2),true,false,false,127).distanceMeters()-50)<1e-6,"same-edge explicit reversal distance");
            rejected(()->OperationalPathfinder.find(point(ab,.2),point(sharp,.5),false,false,false,127),"connected but geometrically impossible turn rejected");
            rejected(()->OperationalPathfinder.find(point(ab,.2),point(isolated,.5),false,false,false,127),"disconnected rails in graph rejected");
            rejected(()->OperationalPathfinder.find(point(ab,.2),point(graph.getConnectionsFrom(f).get(e),.2),false,false,true,127),"opposite-facing parking marker rejected");
            rejected(()->OperationalPathfinder.find(point(ab,.2),point(ef,.8),false,false,false,2),"step bound rejected atomically");
            rejected(()->OperationalPathfinder.find(point(ab,Double.NaN),point(ef,.8),false,false,false,127),"nonfinite position rejected");
            graph.getConnectionsFrom(d).remove(e);graph.getConnectionsFrom(e).remove(d);
            var detour=OperationalPathfinder.find(point(ab,.2),point(ef,.8),false,false,false,127);
            check(detour.distanceMeters()>460&&detour.points().get(1).edgeId().equals(RailIds.edge(cu)),"alternate connected path used after rail deletion");
        } finally {data.setSwitchRoute(switchNode,old);Create.RAILWAYS.trackNetworks.remove(graph.id);}
        h.succeed();
    }

    @GameTest(template="empty",timeoutTicks=300)
    public static void timetable_path_web_api(GameTestHelper h) {
        var graph=new TrackGraph();var a=node(h,graph,0,1400);var b=node(h,graph,100,1400);var c=node(h,graph,200,1400);var d=node(h,graph,300,1400);
        var ab=edge(graph,a,b);edge(graph,b,c);var cd=edge(graph,c,d);
        Create.RAILWAYS.trackNetworks.put(graph.id,graph);
        var request=new JsonObject();var gson=new Gson();request.add("start",gson.toJsonTree(point(ab,.2)));request.add("end",gson.toJsonTree(point(cd,.8)));request.addProperty("maxPoints",127);
        var config=OmiyaConfig.load();
        var future=CompletableFuture.runAsync(()->{
            try(var client=HttpClient.newBuilder().connectTimeout(java.time.Duration.ofSeconds(3)).build()) {
                var uri=URI.create("http://127.0.0.1:"+config.port+"/api/v1/operations/pathfind");
                var unauthorized=client.send(HttpRequest.newBuilder(uri).POST(HttpRequest.BodyPublishers.ofString(request.toString())).build(),HttpResponse.BodyHandlers.ofString());
                check(unauthorized.statusCode()==401,"path planner requires existing authentication");
                var response=client.send(HttpRequest.newBuilder(uri).header("Authorization","Bearer "+config.accessToken).POST(HttpRequest.BodyPublishers.ofString(request.toString())).build(),HttpResponse.BodyHandlers.ofString());
                check(response.statusCode()==200,"path endpoint runs on server thread");
                var result=JsonParser.parseString(response.body()).getAsJsonObject();
                check(result.getAsJsonArray("points").size()==2&&result.get("distanceMeters").getAsDouble()==260,"web response returns usable continuous path");
                request.getAsJsonObject("end").addProperty("position",2);
                var invalid=client.send(HttpRequest.newBuilder(uri).header("Authorization","Bearer "+config.accessToken).POST(HttpRequest.BodyPublishers.ofString(request.toString())).build(),HttpResponse.BodyHandlers.ofString());
                check(invalid.statusCode()==400,"invalid planner requests are client errors");
            }catch(Exception ex){throw new CompletionException(ex);}
        });
        h.succeedWhen(()->{
            h.assertTrue(future.isDone(),"waiting for path API");
            try{future.join();}catch(CompletionException failure){h.fail("Path API: "+failure.getCause());}
            finally{Create.RAILWAYS.trackNetworks.remove(graph.id);}
        });
    }
    private static void rejected(Runnable action,String message){try{action.run();throw new AssertionError(message);}catch(IllegalArgumentException expected){}}
    private static OperationalPathfinder.Point point(TrackEdge edge,double position){return new OperationalPathfinder.Point(RailIds.edge(edge),RailIds.node(edge.node1),position);}
    private static RailwayOperations.Step step(OperationalPathfinder.Point p,long time){return new RailwayOperations.Step(RailwayOperations.Action.PASS,"",time,0,p.edgeId(),p.fromNodeId(),null,null,null,p.position(),time,0,80,null,null);}
    private static TrackNode node(GameTestHelper h,TrackGraph graph,double x,double z){var node=new TrackNode(new TrackNodeLocation(x,64,z).in(h.getLevel()),TrackGraph.nextNodeId(),new Vec3(0,1,0));graph.addNode(node);return node;}
    private static TrackEdge edge(TrackGraph graph,TrackNode a,TrackNode b){var edge=new TrackEdge(a,b,null,TrackMaterial.ANDESITE);graph.putConnection(a,b,edge);graph.putConnection(b,a,new TrackEdge(b,a,null,TrackMaterial.ANDESITE));return edge;}
}

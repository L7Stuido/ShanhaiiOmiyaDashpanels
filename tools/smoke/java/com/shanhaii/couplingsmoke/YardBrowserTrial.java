package com.shanhaii.couplingsmoke;
import com.simibubi.create.Create;
import com.simibubi.create.content.trains.graph.*;
import com.simibubi.create.content.trains.track.TrackMaterial;
import jp.omiyalab.omiyasignals.data.DispatchSavedData;
import com.shanhaii.omiyadashpanels.operations.RailwayOperations;
import jp.omiyalab.omiyasignals.rail.StationRouteService;
import java.util.List;
import java.util.UUID;
import net.minecraft.gametest.framework.*;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.gametest.*;
@GameTestHolder("yard_browser_trial") @PrefixGameTestTemplate(false)
public class YardBrowserTrial {
    @GameTest(template="empty",timeoutTicks=9000) public static void live_web_editor(GameTestHelper h){
        var g=new TrackGraph(); TrackNode[] nodes=new TrackNode[7];
        int[][] coords={{120,100},{160,100},{220,100},{220,120},{270,100},{60,100},{60,115}};
        for(int i=0;i<nodes.length;i++){
            var n=new TrackNode(new TrackNodeLocation(coords[i][0],64,coords[i][1]).in(h.getLevel()),TrackGraph.nextNodeId(),new Vec3(0,1,0));
            nodes[i]=n;g.addNode(n);
        }
        for(int[] pair:new int[][]{{0,1},{1,2},{1,3},{2,4},{0,5},{0,6}}){
            var a=nodes[pair[0]];var b=nodes[pair[1]];
            g.putConnection(a,b,new TrackEdge(a,b,null,TrackMaterial.ANDESITE));g.putConnection(b,a,new TrackEdge(b,a,null,TrackMaterial.ANDESITE));
        }
        // Long timetable legs must keep their rail geometry without numbering every edge.
        var previous=nodes[4];
        for(int i=1;i<=80;i++){
            var next=new TrackNode(new TrackNodeLocation(270+i*10,64,100).in(h.getLevel()),TrackGraph.nextNodeId(),new Vec3(0,1,0));
            g.addNode(next);
            g.putConnection(previous,next,new TrackEdge(previous,next,null,TrackMaterial.ANDESITE));
            g.putConnection(next,previous,new TrackEdge(next,previous,null,TrackMaterial.ANDESITE));
            previous=next;
        }
        Create.RAILWAYS.trackNetworks.put(g.id,g);
        var data=DispatchSavedData.get(h.getLevel().getServer());
        var entry=new jp.omiyalab.omiyasignals.model.StationApproach(java.util.UUID.randomUUID(),"西侧正线出口","up",jp.omiyalab.omiyasignals.rail.RailIds.edge(nodes[0],nodes[5]));
        var track=new jp.omiyalab.omiyasignals.model.StationTrack(java.util.UUID.randomUUID(),"1道",java.util.List.of(jp.omiyalab.omiyasignals.rail.RailIds.edge(nodes[1],nodes[2])),"");
        var west2=new jp.omiyalab.omiyasignals.model.StationApproach(java.util.UUID.randomUUID(),"西侧支线出口","down",jp.omiyalab.omiyasignals.rail.RailIds.edge(nodes[0],nodes[6]));
        var east=new jp.omiyalab.omiyasignals.model.StationApproach(java.util.UUID.randomUUID(),"东侧出口","up",jp.omiyalab.omiyasignals.rail.RailIds.edge(nodes[2],nodes[4]));
        var zone=data.putStation(new jp.omiyalab.omiyasignals.model.StationZone(java.util.UUID.randomUUID(),"browser-yard","#00aabb","","minecraft:overworld",java.util.List.of(),0,0,500,500,java.util.List.of(entry,west2,east),java.util.List.of(track)));
        // Put a signal interval on each branch of a manually selectable turnout.
        var isolated=new DispatchSavedData();
        isolated.putStation(zone);
        var stop=new RailwayOperations.Step(RailwayOperations.Action.STOP,zone.name(),0,0,track.edgeIds().getFirst(),
                jp.omiyalab.omiyasignals.rail.RailIds.node(nodes[1]),zone.id(),track.id(),null,.75,20,20,60,null,null);
        var service=new StationRouteService();
        var route=new RailwayOperations.Route(UUID.randomUUID(),"arrival",1,List.of(stop));
        var run=new RailwayOperations.Run(UUID.randomUUID(),UUID.randomUUID(),"S10",route,0);
        var rails=List.of(g.getConnectionsFrom(nodes[5]).get(nodes[0]),g.getConnectionsFrom(nodes[0]).get(nodes[1]),
                g.getConnectionsFrom(nodes[1]).get(nodes[2]));
        service.lineAutomatic(isolated,g,rails.subList(1,3),run,0,"consist-A",200,0);
        var original=isolated.routesForStation(zone.id()).getFirst();
        isolated.replaceStationRoute(original.withPhase("occupied",1,"consist-A"));
        for(int tick=2;tick<=12;tick++){
            service.lineAutomatic(isolated,g,rails.subList(tick%3,3),run,tick,"consist-A",200,0);
            var active=isolated.routesForStation(zone.id());
            h.assertTrue(active.size()==1 && active.getFirst().id().equals(original.id())
                    && active.getFirst().phase().equals("occupied"),"one S10 arrival survives changing route extent");
        }
        try{
            service.lineAutomatic(isolated,g,rails,run,13,"consist-B",200,0);
            h.fail("second consist claimed the same arrival");
        }catch(StationRouteService.RouteBlocked expected){
            h.assertTrue(isolated.routesForStation(zone.id()).size()==1,"foreign arrival remained blocked");
        }
        System.out.println("SAME_RUN_STATION_RENEWAL_AND_FOREIGN_CONFLICT_OK");
        for(int i=2;i<=3;i++){
            var start=jp.omiyalab.omiyasignals.rail.RailIds.node(nodes[1]);
            var end=jp.omiyalab.omiyasignals.rail.RailIds.node(nodes[i]);
            var edge=jp.omiyalab.omiyasignals.rail.RailIds.edge(nodes[1],nodes[i]);
            data.putSignalSection(new jp.omiyalab.omiyasignals.model.SignalSection(java.util.UUID.randomUUID(),
                    "branch-"+i,"both",start,end,java.util.List.of(edge),false));
        }
        var westSection=java.util.UUID.randomUUID();
        var westEdge=jp.omiyalab.omiyasignals.rail.RailIds.edge(nodes[0],nodes[1]);
        var westNode=jp.omiyalab.omiyasignals.rail.RailIds.node(nodes[0]);
        var innerNode=jp.omiyalab.omiyasignals.rail.RailIds.node(nodes[1]);
        data.putSignalSection(new jp.omiyalab.omiyasignals.model.SignalSection(westSection,"west","both",westNode,innerNode,java.util.List.of(westEdge),false));
        long[] ids=new long[5];
        for(int i=0;i<ids.length;i++){
            int part=i==1 || i==2?1:0;
            var a=nodes[part].getLocation().getLocation();var b=nodes[part+1].getLocation().getLocation();
            if (i==0) a=nodes[5].getLocation().getLocation();
            var at=net.minecraft.core.BlockPos.containing(a.lerp(b,switch(i){case 2,3 -> .8;case 4 -> .65;default -> .3;}).add(0,1,2));
            h.getLevel().setChunkForced(at.getX()>>4,at.getZ()>>4,true);
            h.getLevel().setBlockAndUpdate(at,jp.omiyalab.omiyasignals.block.OmiyaBlocks.OMIYA_SIGNAL.get().defaultBlockState());
            var be=(jp.omiyalab.omiyasignals.block.OmiyaSignalBlockEntity)h.getLevel().getBlockEntity(at);
            String key=switch(i){
                case 0 -> "r;"+zone.id()+";"+entry.id()+";*";
                case 1 -> "d;"+zone.id()+";"+track.id()+";"+entry.id()+","+west2.id();
                case 2 -> "d;"+zone.id()+";"+track.id()+";"+east.id();
                default -> "s;"+westSection+";"+westEdge+";"+(i==3?westNode:innerNode);
            };
            be.configure(new jp.omiyalab.omiyasignals.block.SignalSettings("b",0,0,0,0,false,
                    key,false,"X"+i));
            ids[i]=at.asLong();
        }
        System.out.println("YARD_BROWSER_READY");
        h.succeedWhen(()->{try {Thread.sleep(20);}catch(InterruptedException e){throw new RuntimeException(e);}
           h.assertTrue(data.layouts().containsKey(zone.id()) && data.routesForStation(zone.id()).stream().anyMatch(r->r.origin()!=null && r.terminal()!=null &&
             r.origin().block().equals(Long.toString(ids[0])) && r.terminal().block().equals(Long.toString(ids[2]))),"waiting for diagram save and route registration");});
    }
}

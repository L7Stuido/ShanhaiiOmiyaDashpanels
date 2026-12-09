package jp.omiyalab.omiyasignals.rail;

import java.util.*;
import jp.omiyalab.omiyasignals.model.*;
import net.minecraft.world.phys.Vec3;
import org.junit.jupiter.api.Test;
import static jp.omiyalab.omiyasignals.rail.RailSnapshotService.*;
import static jp.omiyalab.omiyasignals.rail.GogglesScene.Kind.*;
import static org.junit.jupiter.api.Assertions.*;

class GogglesSceneTest {
    @Test void lockedTurnoutPointsIntoTheJunctionThenOutAlongTheReservedRoute() {
        String dim="minecraft:overworld";
        var a=new TrackSegmentView("1","a~b","g",dim,null,"rail",List.of(new PointView(0,0,0),new PointView(10,0,0)),"a","b",0,1,10);
        var b=new TrackSegmentView("2","b~c","g",dim,null,"rail",List.of(new PointView(10,0,0),new PointView(20,0,0)),"b","c",0,1,10);
        var junction=new JunctionView("b",dim,10,0,0,List.of(new RouteView("straight","a~b","b~c","")));
        var route=new ActiveStationRoute(UUID.randomUUID(),UUID.randomUUID(),UUID.randomUUID(),UUID.randomUUID(),"manual","set",
                Map.of("b","straight"),List.of("a~b","b~c"),Set.of(),Set.of(),Set.of(),0,0,"",Set.of(),"",List.of("b","c"));
        var state=new StateSnapshot(1,1,1,List.of(),List.of(),List.of(),List.of(),List.of(),Map.of("b","straight"),
                List.of(route),Map.of(),null,List.of(),List.of(),List.of(),List.of(),Map.of(),List.of());
        var legs=new GogglesScene(List.of(a,b),List.of(junction),state).nearby(dim,Vec3.ZERO,128)
                .stream().filter(mark->mark.kind()==TURNOUT).toList();
        assertEquals(2,legs.size());
        for(var leg:legs)assertTrue(leg.points().getLast().x>leg.points().getFirst().x);
    }
    @Test void slopingPartialBerthAndOccupiedSectionUseTheSameCoordinatesAsDispatch(){
        String dim="minecraft:overworld",edge="a~b";
        var track=new StationTrack(UUID.randomUUID(),"2道",List.of(edge),"",List.of(),null,List.of(new StationTrack.Span(edge,.1,.5)));
        var station=new StationZone(UUID.randomUUID(),"南站","","",dim,List.of(),0,0,100,40,List.of(),List.of(track));
        var segment=new TrackSegmentView("seg",edge,"graph",dim,null,"rail",
                List.of(new PointView(100,12,80),new PointView(0,12,60)),"b","a",0,1,Math.hypot(100,20));
        var section=new SignalSectionService.View(UUID.randomUUID(),"上行","both","a","b",List.of(edge),List.of("a","b"),
                List.of(new SignalSectionService.Span(edge,0,1)),true,true,false,true,9,Set.of("T023"),"","#12ab34",station.id());
        var state=new StateSnapshot(1,1,1,List.of(),List.of(),List.of(),List.of(station),List.of(),Map.of(),
                List.of(),Map.of(),null,List.of(section),List.of(),List.of(),List.of(),Map.of(),List.of());
        var scene=new GogglesScene(List.of(segment),List.of(),state);
        var marks=scene.nearby(dim,new Vec3(30,66,12),200);
        var label=marks.stream().filter(m->m.kind()==BERTH_NAME).findFirst().orElseThrow();
        assertEquals("南站 · 2道",label.label());
        assertTrue(label.points().getFirst().distanceTo(new Vec3(30,72,12))<1e-8);
        var occupied=marks.stream().filter(m->m.kind()==OCCUPIED).findFirst().orElseThrow();
        assertEquals(0x12ab34,occupied.color());
        assertTrue(occupied.label().contains("占用 T023") && occupied.label().contains("人工封锁"));
        var near=scene.nearby(dim,new Vec3(30,66,12),5);
        assertTrue(near.stream().noneMatch(m->m.kind()==BERTH_NAME));
        var clip=near.stream().filter(m->m.kind()==OCCUPIED).findFirst().orElseThrow();
        assertEquals(10,clip.points().getFirst().distanceTo(clip.points().getLast()),1e-7);
        assertTrue(scene.nearby("minecraft:the_nether",new Vec3(30,66,12),200).isEmpty());
    }
}

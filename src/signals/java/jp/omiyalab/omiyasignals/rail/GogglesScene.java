package jp.omiyalab.omiyasignals.rail;

import jp.omiyalab.omiyasignals.model.ActiveStationRoute;
import jp.omiyalab.omiyasignals.model.StationTrack;
import jp.omiyalab.omiyasignals.model.StationZone;
import net.minecraft.world.phys.Vec3;
import java.util.*;
import static jp.omiyalab.omiyasignals.rail.RailSnapshotService.*;

/** Read-only projection of the same topology, positions and interlocking state used by the dispatch map. */
public final class GogglesScene {
    public enum Kind { SECTION, OCCUPIED, BOUNDARY, BERTH, BERTH_NAME, ROUTE, TURNOUT, JUNCTION, SIGNAL }
    public record Mark(Kind kind, int color, String label, List<Vec3> points) {}
    private final Map<String,List<Mark>> dimensions = new HashMap<>();
    private final Map<String,List<TrackSegmentView>> edges = new HashMap<>();

    public GogglesScene(List<TrackSegmentView> segments, List<JunctionView> junctions, StateSnapshot state) {
        if (state == null) return;
        for (var seg : segments) edges.computeIfAbsent(seg.edgeId(), k -> new ArrayList<>()).add(seg);
        var trains = new HashMap<String,String>();
        for (var t : state.trains()) trains.put(t.id(), t.trainNumber().isBlank() ? t.name() : t.trainNumber());
        for (var s : state.signalSections()) {
            var occupants = s.trains().stream().map(id -> trains.getOrDefault(id,id)).sorted().toList();
            String label = s.name() + (s.occupied() ? " · 占用 " + String.join("、",occupants) : " · 空闲")
                    + (s.closed() ? " · 人工封锁" : "") + (s.emergency() ? " · 紧急封锁" : "")
                    + (s.valid() ? "" : " · 区间无效");
            var groupColor = color(s.color(), 0x8095ac);
            var boundaries = new HashSet<>(s.endpointIds());
            for (var span : s.spans()) for (var seg : segments(span.edgeId())) {
                var points = slice(seg,span.start(),span.end());
                if (points.isEmpty()) continue;
                put(seg.dimension(),s.occupied()?Kind.OCCUPIED:Kind.SECTION,groupColor,label,points);
                for (double f : new double[]{span.start(),span.end()}) {
                    String node = f==0 ? lesser(seg) : f==1 ? greater(seg) : "";
                    if (!boundaries.contains(node) && !boundaries.contains(span.edgeId()+"#"+Math.round(f*1e9))) continue;
                    tickAt(seg,f,groupColor);
                }
            }
        }
        var stations = new HashMap<UUID,StationZone>();
        for (var station : state.stations()) {
            stations.put(station.id(),station);
            for (var track : station.tracks()) berth(station,track);
        }
        var names = new HashMap<UUID,String>();
        var lockedRoutes = new HashMap<String,ActiveStationRoute>();
        for (var route : state.activeStationRoutes()) {
            var name = routeName(route,stations.get(route.stationId()),state.waysideHeads());
            names.put(route.id(),name);
            for (var node : route.switches().keySet()) lockedRoutes.put(node,route);
            if ("delay".equals(route.phase())) continue;
            for (int i=0; i<Math.min(route.pathEdgeIds().size(),route.headings().size()); i++) {
                String edge=route.pathEdgeIds().get(i), heading=route.headings().get(i);
                for (var seg : segments(edge)) {
                    if (!heading.equals(seg.fromNodeId()) && !heading.equals(seg.toNodeId())) continue;
                    boolean increasing=heading.equals(greater(seg));
                    double start=increasing?0:1, end=1-start;
                    if (route.origin()!=null && route.origin().edge().equals(edge)) start=route.origin().fraction();
                    if (route.terminal()!=null && route.terminal().edge().equals(edge)) end=route.terminal().fraction();
                    put(seg.dimension(),Kind.ROUTE,0x9aff85,name,slice(seg,start,end));
                }
            }
        }
        for (var j : junctions) {
            var at=new Vec3(j.x(),j.y(),j.z());
            var selected=state.switches().get(j.id());
            var locked=lockedRoutes.get(j.id());
            var name=locked!=null?"道岔 · 进路锁闭 · "+names.get(locked.id()):selected==null?"道岔 · 自动待定":"道岔 · 手动";
            put(j.dimension(),Kind.JUNCTION,selected==null?0xa6b8c3:0x63ffc5,name,List.of(at));
            for (var route : j.routes()) if (route.id().equals(selected)) {
                for (var edge : List.of(route.firstEdgeId(),route.secondEdgeId())) {
                    for (var seg : segments(edge)) {
                        boolean from=seg.fromNodeId().equals(j.id());
                        if (from ? seg.startFraction()>1e-8 : seg.endFraction()<1-1e-8) continue;
                        var path=seg.points().stream().map(GogglesScene::vec).toList();
                        var leg=firstMetres(from?path:path.reversed(),5);
                        if(locked!=null && locked.permits(edge,j.id()))leg=leg.reversed();
                        put(j.dimension(),Kind.TURNOUT,0x63ffc5,name,leg);
                    }
                }
            }
        }
        for (var h : state.waysideHeads()) {
            int lamp=switch(h.power()){case 0->0x58ee87;case 3->0xcded51;case 6->0xffc549;default->0xff6464;};
            String name=(h.number().isBlank()?"信号机":h.number())+" · "+h.power()+"码";
            put(h.dimension(),Kind.SIGNAL,lamp,name,List.of(new Vec3(h.x()+.5,h.y()+1,h.z()+.5)));
        }
    }
    private static String routeName(ActiveStationRoute route,StationZone station,List<HeadView> heads) {
        String prefix=station==null?"进路":station.name();
        String berth=station==null?"":station.tracks().stream().filter(t->t.id().equals(route.trackId())).map(StationTrack::name).findFirst().orElse("");
        String entry=station==null?"":station.approaches().stream().filter(a->a.id().equals(route.approachId())).map(a->a.name()).findFirst().orElse("");
        boolean departure="departure".equals(route.source());
        String from=departure?berth:entry,to=departure?entry:berth;
        if (from.isBlank()) from=headName(route.origin(),heads,"始端");
        if (to.isBlank()) to=headName(route.terminal(),heads,"终端");
        return prefix+" · "+from+" → "+to;
    }
    private static String headName(jp.omiyalab.omiyasignals.model.SignalPoint pos,List<HeadView> heads,String fallback) {
        if(pos==null)return fallback;
        return heads.stream().filter(h->h.point()!=null && h.point().block().equals(pos.block()) && !h.number().isBlank())
                .map(HeadView::number).findFirst().orElse(fallback);
    }
    private void berth(StationZone station,StationTrack track) {
        String name=station.name()+" · "+track.name();
        var spans=track.spans().isEmpty()?track.edgeIds().stream().map(e->new StationTrack.Span(e,0,1)).toList():track.spans();
        var paths=new ArrayList<List<Vec3>>();
        var ends=new LinkedHashMap<Vec3,List<Vec3>>();
        int color=0x76c6ff;
        for(var span:spans) for(var seg:segments(span.edgeId())){
            if(!station.dimension().equals(seg.dimension()))continue;
            var line=slice(seg,span.start(),span.end());
            if(line.isEmpty())continue;
            paths.add(line);
            put(station.dimension(),Kind.BERTH,color,"",line);
            ends.computeIfAbsent(line.getFirst(),k->new ArrayList<>()).add(line.get(1));
            ends.computeIfAbsent(line.getLast(),k->new ArrayList<>()).add(line.get(line.size()-2));
        }
        ends.forEach((at,others)->{if(others.size()==1)boundary(station.dimension(),at,others.getFirst(),color);});
        // Pick a point ON the surveyed track, including its vertical grade and interior cuts.
        double length=0;
        for(var line:paths) for(int i=1;i<line.size();i++) length+=line.get(i-1).distanceTo(line.get(i));
        if(length<=0)return;
        double remaining=length/2;
        for(var line:paths) for(int i=1;i<line.size();i++){
            var a=line.get(i-1);var b=line.get(i);double part=a.distanceTo(b);
            if(part>0 && remaining<=part){
                put(station.dimension(),Kind.BERTH_NAME,color,name,List.of(a.lerp(b,remaining/part).add(0,6,0)));
                return;
            }
            remaining-=part;
        }
    }
    private static String lesser(TrackSegmentView s){return s.fromNodeId().compareTo(s.toNodeId())<0?s.fromNodeId():s.toNodeId();}
    private static String greater(TrackSegmentView s){return lesser(s).equals(s.fromNodeId())?s.toNodeId():s.fromNodeId();}
    private List<TrackSegmentView> segments(String edge){return edges.getOrDefault(edge,List.of());}
    private static int color(String hex,int fallback){try{return Integer.parseInt(hex.substring(1),16);}catch(RuntimeException invalid){return fallback;}}
    private static Vec3 vec(PointView p){return new Vec3(p.x(),p.y(),p.z());}
    private void put(String dim,Kind kind,int color,String label,List<Vec3> path){
        if(!path.isEmpty())dimensions.computeIfAbsent(dim,k->new ArrayList<>()).add(new Mark(kind,color,
                label.length()>500?label.substring(0,499)+"…":label,List.copyOf(path)));
    }
    private void tickAt(TrackSegmentView seg,double fraction,int color){
        double f=seg.fromNodeId().equals(lesser(seg))?fraction:1-fraction;
        if(f<seg.startFraction()-1e-9 || f>seg.endFraction()+1e-9)return;
        double t=Math.clamp((f-seg.startFraction())/(seg.endFraction()-seg.startFraction()),0,1);
        boundary(seg.dimension(),point(seg,t),point(seg,t<.5?t+.001:t-.001),color);
    }
    private void boundary(String dimension,Vec3 at,Vec3 along,int color){
        var d=along.subtract(at);var side=new Vec3(-d.z,0,d.x).normalize().scale(.85);
        put(dimension,Kind.BOUNDARY,color,"",List.of(at.subtract(side),at.add(side)));
    }
    private static Vec3 point(TrackSegmentView s,double t){
        var path=s.points();double u=t*(path.size()-1);int i=Math.min((int)u,path.size()-2);
        return vec(path.get(i)).lerp(vec(path.get(i+1)),u-i);
    }
    private static List<Vec3> slice(TrackSegmentView seg,double start,double end){
        if(seg.points().size()<2)return List.of();
        if(!seg.fromNodeId().equals(lesser(seg))){start=1-start;end=1-end;}
        double span=seg.endFraction()-seg.startFraction();
        double a=Math.max(0,(Math.min(start,end)-seg.startFraction())/span);
        double b=Math.min(1,(Math.max(start,end)-seg.startFraction())/span);
        if(b-a<1e-9)return List.of();
        var path=new ArrayList<Vec3>();path.add(point(seg,a));
        for(int i=1;i<seg.points().size()-1;i++){
            double t=(double)i/(seg.points().size()-1);
            if(t>a && t<b)path.add(vec(seg.points().get(i)));
        }
        path.add(point(seg,b));
        return start<end?path:path.reversed();
    }
    private static List<Vec3> firstMetres(List<Vec3> path,double metres){
        if(path.size()<2)return List.of();
        var result=new ArrayList<Vec3>();result.add(path.getFirst());
        for(int i=1;i<path.size();i++){
            var a=path.get(i-1);var b=path.get(i);double length=a.distanceTo(b);
            if(length>=metres){result.add(a.lerp(b,metres/length));break;}
            result.add(b);metres-=length;
        }
        return result;
    }
    /** Clip long segments crossing the viewing sphere even if neither endpoint is in range. */
    public List<Mark> nearby(String dimension,Vec3 center,double radius){
        var result=new ArrayList<Mark>();double rr=radius*radius;
        for(var m:dimensions.getOrDefault(dimension,List.of())){
            var pts=m.points();
            if(pts.stream().allMatch(p->p.distanceToSqr(center)<=rr)){result.add(m);continue;}
            var run=new ArrayList<Vec3>();
            for(int i=1;i<pts.size();i++){
                var a=pts.get(i-1);var b=pts.get(i);var d=b.subtract(a);
                double len=d.lengthSqr();if(len<1e-12)continue;
                double t=center.subtract(a).dot(d)/len;
                double chord=(rr-a.add(d.scale(t)).distanceToSqr(center))/len;
                if(chord<=0)continue;
                double half=Math.sqrt(chord), lo=Math.max(0,t-half),hi=Math.min(1,t+half);
                if(lo>=hi)continue;
                if(lo>0 || run.isEmpty())run.add(a.lerp(b,lo));
                run.add(a.lerp(b,hi));
                if(hi<1){result.add(new Mark(m.kind(),m.color(),m.label(),List.copyOf(run)));run.clear();}
            }
            if(!run.isEmpty())result.add(new Mark(m.kind(),m.color(),m.label(),List.copyOf(run)));
        }
        return List.copyOf(result);
    }
}

package jp.omiyalab.omiyasignals.api;

import java.util.*;
import jp.omiyalab.omiyasignals.model.StationTrack;
import jp.omiyalab.omiyasignals.rail.RailSnapshotService.PointView;
import jp.omiyalab.omiyasignals.rail.RailSnapshotService.TrackSegmentView;

record PlatformGeometry(List<Part> ranges, List<Tip> endCandidates, boolean complete, boolean simple) {
    record Part(String edgeId, double start, double end, List<PointView> points) {}
    record Vector(double x, double z) {}
    record Tip(String key, PointView position, Vector outward) {}
    private record Limit(double lo, double hi) {}

    static PlatformGeometry of(String dimension, StationTrack track, Map<String,List<TrackSegmentView>> rails) {
        Map<String,List<Limit>> limits = new TreeMap<>();
        for (var span : track.spans()) limits.computeIfAbsent(span.edgeId(), k -> new ArrayList<>())
                .add(new Limit(Math.min(span.start(),span.end()),Math.max(span.start(),span.end())));
        if (limits.isEmpty()) for (String edge : track.edgeIds()) limits.put(edge,List.of(new Limit(0,1)));
        var pieces = new ArrayList<Part>();
        var tips = new TreeMap<String,Tip>();
        var neighbors = new HashMap<String,List<String>>();
        boolean complete = !limits.isEmpty();
        for (var entry : limits.entrySet()) {
            var merged = new ArrayList<Limit>();
            for (Limit next : entry.getValue().stream().sorted(Comparator.comparingDouble(Limit::lo)).toList()) {
                if (!merged.isEmpty() && merged.getLast().hi >= next.lo-1e-9) {
                    var prev = merged.removeLast();
                    merged.add(new Limit(prev.lo, Math.max(prev.hi,next.hi)));
                } else merged.add(next);
            }
            for (Limit span : merged) {
                double covered = 0;
                for (var s : rails.getOrDefault(entry.getKey(),List.of())) {
                    if (!dimension.equals(s.dimension()) || s.points().size()<2) continue;
                    boolean forward = s.fromNodeId().compareTo(s.toNodeId())<0;
                    var pts = forward ? s.points() : s.points().reversed();
                    double start = forward ? s.startFraction() : 1-s.endFraction();
                    double end = forward ? s.endFraction() : 1-s.startFraction();
                    double lo = Math.max(start,span.lo), hi = Math.min(end,span.hi);
                    if (hi-lo<=1e-10) continue;
                    double a=(lo-start)/(end-start)*(pts.size()-1), b=(hi-start)/(end-start)*(pts.size()-1);
                    var path=new ArrayList<PointView>();path.add(interpolate(pts,a));
                    for(int i=(int)Math.floor(a)+1;i<b;i++)path.add(pts.get(i));
                    path.add(interpolate(pts,b));
                    pieces.add(new Part(s.edgeId(),lo,hi,path));
                    String first=key(s,lo,forward),last=key(s,hi,forward);
                    neighbors.computeIfAbsent(first,k->new ArrayList<>()).add(last);
                    neighbors.computeIfAbsent(last,k->new ArrayList<>()).add(first);
                    tips.put(first,tip(first,path));tips.put(last,tip(last,path.reversed()));
                    covered+=hi-lo;
                }
                if (covered<=0 || Math.abs(covered-(span.hi-span.lo))>1e-7) complete=false;
            }
        }
        var ends=tips.values().stream().filter(t->neighbors.get(t.key).size()==1).toList();
        var seen=new HashSet<String>();
        if(!ends.isEmpty()){
            var queue=new ArrayDeque<String>();queue.add(ends.getFirst().key);
            while(!queue.isEmpty()){
                String node=queue.remove();
                if(seen.add(node))queue.addAll(neighbors.get(node));
            }
        }
        pieces.sort(Comparator.comparing(Part::edgeId).thenComparingDouble(Part::start));
        boolean simple=complete && ends.size()==2 && seen.size()==neighbors.size()
                && neighbors.values().stream().allMatch(list->list.size()<=2);
        return new PlatformGeometry(pieces,ends,complete,simple);
    }
    private static String key(TrackSegmentView s,double f,boolean forward){
        if(f<1e-9)return forward?s.fromNodeId():s.toNodeId();
        if(f>1-1e-9)return forward?s.toNodeId():s.fromNodeId();
        return s.edgeId()+"#"+Math.round(f*1e9);
    }
    private static PointView interpolate(List<PointView> pts,double index){
        int i=Math.clamp((int)Math.floor(index),0,pts.size()-2);
        var a=pts.get(i);var b=pts.get(i+1);double f=Math.clamp(index-i,0,1);
        return new PointView(a.x()+f*(b.x()-a.x()),a.z()+f*(b.z()-a.z()),a.y()+f*(b.y()-a.y()));
    }
    private static Tip tip(String key,List<PointView> path){
        var p=path.getFirst();
        for(var q:path){
            double dx=p.x()-q.x(),dz=p.z()-q.z(),d=Math.hypot(dx,dz);
            if(d>1e-8)return new Tip(key,p,new Vector(dx/d,dz/d));
        }
        return new Tip(key,p,null);
    }
}

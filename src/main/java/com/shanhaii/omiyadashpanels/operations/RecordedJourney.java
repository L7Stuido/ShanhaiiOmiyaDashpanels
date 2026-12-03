package com.shanhaii.omiyadashpanels.operations;

import jp.omiyalab.omiyasignals.data.DispatchSavedData;
import jp.omiyalab.omiyasignals.rail.RailIds;
import java.util.*;

/** Durable observations. A route is assembled from observed directed edges, never a shortest-path guess. */
public final class RecordedJourney {
    public static final int MAX_EVENTS = 8192, MAX_POINTS = 126;
    public record Location(String edgeId, String fromNodeId, double position) {}
    public record Control(String name, String type, String value) {}
    public record Event(double seconds, double operatingSeconds, double meters, String kind, String name,
                        String before, String after, Location location) {}
    public static final class Point {
        public RailwayOperations.Action action;
        public Location location;
        public double arrival, departure, meters;
        public UUID vehicleEndId, targetEndId;
        public Point(RailwayOperations.Action action, Location location, double seconds, double meters) {
            this.action=action;this.location=location;arrival=departure=seconds;this.meters=meters;
        }
    }
    public static final class Traversal {
        public Location start, end;
        public double fromMeters, toMeters;
        public Traversal(Location start,double distance){this.start=start;end=start;fromMeters=toMeters=distance;}
    }
    public UUID id=UUID.randomUUID(), controller, vehicle, routeId;
    public String dimension, trainNumber, name, status="RECORDING", message="";
    public double startOperatingSeconds, operatingSeconds, seconds, meters, maximumSpeed;
    public List<Point> points=new ArrayList<>();
    public List<Traversal> traversals=new ArrayList<>();
    public List<Event> events=new ArrayList<>();
    public List<String> issues=new ArrayList<>();
    public boolean hasGap;
    private boolean capacityReached;
    private Location lastLocation;
    private double lastSpeed;
    private transient RailPosition previous;
    private transient long previousTick=Long.MIN_VALUE, stationaryTick=Long.MIN_VALUE;
    private transient double previousClock, stationaryTime;
    private transient Location stationaryLocation;
    private transient boolean stopped, missing;
    private transient Map<String,Control> controls;

    private RecordedJourney() {} // Gson must run field initializers when restoring transient cursors.

    public RecordedJourney(UUID controller,UUID vehicle,String dimension,String trainNumber,double clock){
        this.controller=controller;this.vehicle=vehicle;this.dimension=dimension;this.trainNumber=trainNumber;
        startOperatingSeconds=clock;name="录制 "+(trainNumber.isBlank()?"未命名列车":trainNumber)+" · D"+((long)clock/86400+1)+" "+String.format(Locale.ROOT,"%02d:%02d:%02d",(long)clock/3600%24,(long)clock/60%60,(long)clock%60);
    }
    public boolean active(){return status.equals("RECORDING");}
    public boolean full(){return capacityReached||points.size()>=MAX_POINTS||events.size()>=MAX_EVENTS-8||operatingSeconds>=604790;}
    public Location location(){return previous==null?null:location(previous);}
    public void issue(String text){if(issues.size()<32&&!issues.contains(text))issues.add(text);}
    public void event(String kind,String name,String before,String after){
        if(events.size()<MAX_EVENTS)events.add(new Event(seconds,operatingSeconds,meters,kind,name,before,after,location()));
        else {capacityReached=true;issue("操作记录已达容量上限，超出部分未收录");}
    }
    public void gap(String reason){
        if(!missing){hasGap=true;issue(reason);event("GAP","定位中断","",reason);}
        missing=true;previous=null;stationaryTick=Long.MIN_VALUE;stopped=false;
    }

    public void sample(long tick,double clock,RailPosition current,Map<String,Control> readings,DispatchSavedData signals){
        sample(tick, clock, 3.6, current, readings, signals);
    }

    public void sample(long tick,double clock,double expectedStepSeconds,RailPosition current,Map<String,Control> readings,DispatchSavedData signals){
        if(!active())return;
        long elapsed=previousTick==Long.MIN_VALUE?0:tick-previousTick;
        if(previousTick!=Long.MIN_VALUE&&elapsed!=1){gap("录制期间区块卸载、游戏重启或采样中断，缺失区间未补线");elapsed=0;}
        if(previousTick==Long.MIN_VALUE&&!points.isEmpty())gap("录制从存档恢复，需核对中断前后的路径");
        if(elapsed>0){
            seconds+=elapsed/20D;
            double delta=clock-previousClock;
            if(delta<-.001||delta>elapsed*expectedStepSeconds+1){issue("录制期间运营时钟发生跳变，时刻表时间需复核");delta=0;}
            operatingSeconds+=Math.max(0,delta);
        }
        previousTick=tick;previousClock=clock;
        if(current==null||!Double.isFinite(current.position())||!Double.isFinite(current.speed())){gap("实际轨道定位不可用，缺失路径不计入里程");controls(readings);return;}
        if(!Objects.equals(vehicle,current.vehicle())){gap("录制车辆物理体身份变化，请重新录制该段");return;}
        // A point outside its edge cannot be stored in a timetable. Normalize only through confirmed track.
        current=normalize(current,signals);
        if(current==null){gap("停车参考点跨越未确定的道岔，无法记录准确位置");return;}
        maximumSpeed=Math.max(maximumSpeed,Math.abs(current.speed())*3.6);
        if(previous==null){
            boolean initial=points.isEmpty();
            previous=current;missing=false;
            append(initial?RailwayOperations.Action.ORIGIN:RailwayOperations.Action.PASS,location(current),operatingSeconds);
            traversals.add(new Traversal(location(current),meters));
            if(initial){event("START","开始录制","",trainNumber);if(Math.abs(current.speed())>=.05)issue("开始录制时车辆未停稳，始发点需要核对");}
        }else{
            boolean reversed=RailIds.edge(previous.edge()).equals(RailIds.edge(current.edge()))
                &&!RailIds.node(previous.edge().node1).equals(RailIds.node(current.edge().node1));
            if(reversed){
                if(Math.abs(previous.speed())>.15&&Math.abs(current.speed())>.15)issue("行驶中改变方向，请核对换向点");
                reverse();
                previous=TrackPath.reversed(previous);
                if(previous==null){gap("换向后的反向轨道不可用");controls(readings);return;}
                traversals.add(new Traversal(location(previous),meters));
            }
            if(previous!=null&&!advance(current,signals)){
                gap("轨道不连续、道岔分支不明或位置跳变，未推测补齐路径");
                previous=current;missing=false;append(RailwayOperations.Action.PASS,location(current),operatingSeconds);
                traversals.add(new Traversal(location(current),meters));
            }else previous=current;
        }
        stopDetection(tick,current);
        lastLocation=location(current);lastSpeed=current.speed();
        controls(readings);
        missing=false;
    }

    private void controls(Map<String,Control> readings){
        if(controls==null){controls=new LinkedHashMap<>(readings);readings.forEach((id,c)->event("INITIAL",c.name,"",c.type+" = "+c.value));return;}
        for(var entry:readings.entrySet()){
            Control old=controls.get(entry.getKey()),next=entry.getValue();
            if(!Objects.equals(old,next))event("CONTROL",next.name,old==null?"未发现":old.value,next.type+" = "+next.value);
        }
        for(var entry:controls.entrySet())if(!readings.containsKey(entry.getKey()))event("REMOVED",entry.getValue().name,entry.getValue().value,"元件不可用");
        controls=new LinkedHashMap<>(readings);
    }
    private void reverse(){
        Point last=points.getLast();
        if(last.action==RailwayOperations.Action.STOP){last.action=RailwayOperations.Action.REVERSE;last.departure=operatingSeconds;}
        else {append(RailwayOperations.Action.REVERSE,location(previous),operatingSeconds);}
        event("REVERSE","改变行驶方向","","");stopped=true;stationaryTick=previousTick;
    }
    private boolean advance(RailPosition current,DispatchSavedData signals){
        if(previous.graph()!=current.graph())return false;
        String edgeId=RailIds.edge(current.edge()),from=RailIds.node(current.edge().node1);
        double maximum=Math.max(3,Math.max(Math.abs(previous.speed()),Math.abs(current.speed()))/20*3+1);
        // Adjacent observed edges prove the chosen branch even if a manual turnout has no Signals route.
        // Only unobserved intermediate edges need the confirmed switch path.
        var scan=previous.edge().node2==current.edge().node1&&OperationalPathfinder.canFollow(previous.edge(),current.edge())
            ?new TrackPath.Scan(List.of(new TrackPath.Segment(previous.edge(),-previous.position()),
                new TrackPath.Segment(current.edge(),previous.edge().getLength()-previous.position())),false)
            :TrackPath.forward(previous,maximum,signals);
        Double traveled=TrackPath.distance(scan,edgeId,from,current.position()/current.edge().getLength(),true);
        if(traveled==null||traveled<-.2||traveled>maximum)return false;
        double delta=Math.max(0,traveled),oldMeters=meters;
        int target=-1;for(int i=0;i<scan.segments().size();i++)if(scan.segments().get(i).id().equals(edgeId)&&scan.segments().get(i).from().equals(from)){target=i;break;}
        if(target<0)return false;
        if(points.size()+target>MAX_POINTS){capacityReached=true;issue("作业点已达容量上限，末段请重新录制");return false;}
        for(int i=0;i<=target;i++){
            var seg=scan.segments().get(i);double end=i==target?current.position()/current.edge().getLength():1;
            if(i>0){
                double entry=Math.max(0,seg.startDistance());meters=oldMeters+entry;
                Location at=new Location(seg.id(),seg.from(),0);
                append(RailwayOperations.Action.PASS,at,operatingSeconds);
                traversals.add(new Traversal(at,meters));
            }
            var trace=traversals.getLast();trace.end=new Location(seg.id(),seg.from(),end);
            trace.toMeters=oldMeters+Math.max(0,seg.distance(end,seg.from()));
        }
        meters=oldMeters+delta;return true;
    }
    private void stopDetection(long tick,RailPosition current){
        if(Math.abs(current.speed())<.05){
            if(stationaryTick==Long.MIN_VALUE){stationaryTick=tick;stationaryTime=operatingSeconds;stationaryLocation=location(current);}
            if(!stopped&&tick-stationaryTick>=20){
                Point last=points.getLast();
                if(last.action==RailwayOperations.Action.ORIGIN&&meters<.25)last.departure=operatingSeconds;
                else append(RailwayOperations.Action.STOP,stationaryLocation,stationaryTime);
                stopped=true;event("STOP","停稳","","持续至少 1 秒");
            }
            if(stopped)points.getLast().departure=operatingSeconds;
        }else{
            if(stopped){points.getLast().departure=operatingSeconds;event("DEPART","再次起动","","");}
            stopped=false;stationaryTick=Long.MIN_VALUE;
        }
    }
    private boolean append(RailwayOperations.Action action,Location at,double time){
        if(points.size()<MAX_POINTS){points.add(new Point(action,at,time,meters));return true;}
        capacityReached=true;issue("作业点已达容量上限，末段请重新录制");return false;
    }
    /** Called only for a verified change of the mechanical joint between configured ends. */
    public void coupling(boolean attached,UUID local,UUID target){
        event(attached?"ATTACH":"DETACH",attached?"机械连挂":"机械解挂",local.toString(),target.toString());
        if(previous==null)return;
        if(Math.abs(previous.speed())>=.05)issue("连解挂发生时车辆仍在移动，请核对作业点");
        Point last=points.getLast();
        if(last.action==RailwayOperations.Action.STOP){last.action=attached?RailwayOperations.Action.ATTACH:RailwayOperations.Action.DETACH;}
        else {if(!append(attached?RailwayOperations.Action.ATTACH:RailwayOperations.Action.DETACH,location(previous),operatingSeconds))return;last=points.getLast();}
        last.vehicleEndId=local;last.targetEndId=target;
        issue("自动识别的连解挂点需核对位置、出发时间、端部配置及至少 5 秒停留");
    }
    public void finish(String reason){
        if(!active())return;
        Location end=previous==null?lastLocation:location(previous);
        if(end!=null&&!points.isEmpty()){
            Point last=points.getLast();
            if(last.action==RailwayOperations.Action.STOP){last.action=RailwayOperations.Action.TERMINATE;last.departure=operatingSeconds;}
            else points.add(new Point(RailwayOperations.Action.TERMINATE,end,operatingSeconds,meters));
            if(Math.abs(lastSpeed)>=.05)issue("停止录制时车辆仍在移动，请核对终到位置");
            if(previous==null)issue("结束时定位不可用，终到点使用最后确认位置，请核对缺失区间");
        }else issue("停止时没有有效定位，请核对末点");
        event("END","结束录制","",reason);status="SAVED";message=reason;
        if(points.size()<2)issue("有效路径不足两个点，暂不能生成可运行时刻表");
    }
    public static Location location(RailPosition p){return new Location(RailIds.edge(p.edge()),RailIds.node(p.edge().node1),Math.clamp(p.position()/p.edge().getLength(),0,1));}
    private static RailPosition normalize(RailPosition p,DispatchSavedData signals){
        if(p.position()>=0&&p.position()<=p.edge().getLength())return p;
        if(p.position()<0){var reverse=TrackPath.reversed(p);var normalized=reverse==null?null:normalizeForward(reverse,signals);return normalized==null?null:TrackPath.reversed(normalized);}
        return normalizeForward(p,signals);
    }
    private static RailPosition normalizeForward(RailPosition p,DispatchSavedData signals){
        var start=new RailPosition(p.vehicle(),p.graph(),p.edge(),0,p.speed());
        for(var segment:TrackPath.forward(start,p.position()+.01,signals).segments())
            if(p.position()>=segment.startDistance()&&p.position()<=segment.startDistance()+segment.edge().getLength())
                return new RailPosition(p.vehicle(),p.graph(),segment.edge(),p.position()-segment.startDistance(),p.speed());
        return null;
    }
}

package com.shanhaii.omiyadashpanels.operations;

import com.google.gson.*;
import com.shanhaii.dashpanels.reverser.content.*;
import jp.omiyalab.omiyasignals.data.DispatchSavedData;
import moth.boxxed.panels.api.module.Module;
import moth.boxxed.panels.api.module.ModuleType;
import moth.boxxed.panels.api.panel.AbstractPanelBlock;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.*;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.saveddata.SavedData;
import java.util.*;

/** World-owned recordings: blueprint copies get new controller UUIDs and never inherit a recording. */
public final class TimetableRecorder extends SavedData {
    private static final Gson GSON=new Gson();
    private final Map<UUID,RecordedJourney> journeys=new LinkedHashMap<>();
    private final Set<UUID> highInputs=new HashSet<>();
    private final Map<UUID,Map<String,Boolean>> joints=new HashMap<>();
    private final Map<UUID,Map<String,String>> connections=new HashMap<>();
    private final Map<UUID,Integer> headings=new HashMap<>();
    public static TimetableRecorder get(MinecraftServer server){return server.overworld().getDataStorage().computeIfAbsent(new Factory<>(TimetableRecorder::new,TimetableRecorder::load),"reverser_addon_recordings");}
    public RecordedJourney active(UUID controller){return journeys.values().stream().filter(r->r.controller.equals(controller)&&r.active()).findFirst().orElse(null);}
    public static void tick(ServerLevel level){
        var data=get(level.getServer());
        var controllers=CouplingPanels.loaded(level).stream().flatMap(p->p.getModules().values().stream()).filter(m->m instanceof TrainControlModule).map(m->(TrainControlModule)m).toList();
        for(var controller:controllers)data.observe(level,controller);
    }
    private void observe(ServerLevel level,TrainControlModule controller){
        UUID id=((ModuleIdentity)(Object)controller).moduleId();
        var journey=active(id);boolean high=controller.recordingRequested();
        var body=CouplingPanels.body(controller);var view=TrainControlNetwork.view(level,controller);
        if(high&&!highInputs.contains(id)){
            highInputs.add(id);setDirty();
            if(journeys.size()>=64){controller.recordingStatus("录制数量已达 64 条，请在 WebUI 删除不需要的录制后重新开关");return;}
            if(body==null||view==null||controller.status()==TrainControlModule.CONFLICT){controller.recordingStatus("无法开始：需要有效物理体及无冲突总控；修正后重新开关录制");return;}
            journey=new RecordedJourney(id,body.getUniqueId(),level.dimension().location().toString(),ControllerTrainIdentity.resolve(controller).number(),RailwayOperations.get(level.getServer()).seconds());
            journeys.put(journey.id,journey);headings.remove(id);joints.remove(id);connections.remove(id);setDirty();
        }
        if(journey==null){if(!high&&highInputs.remove(id))setDirty();return;}
        if(view==null){
            journey.gap("总控状态不可用");
            if(!high){finish(level,journey,"录制开关关闭，已保存草稿");highInputs.remove(id);controller.recordingStatus(journey.message);}
            setDirty();return;
        }
        var cab=com.shanhaii.dashpanels.reverser.traction.PhysicalTraction.cab(controller);
        var facing=cab!=null&&cab.forward!=null?cab.forward:controller.parentBlockEntity.getBlockState().getValue(AbstractPanelBlock.FACING);
        var modules=view.controllable().stream().toList();
        var raw=RailPosition.sample(level,controller.getParentPos(),facing,0);
        int heading=headings.getOrDefault(id,1);
        var reversers=modules.stream().filter(m->m instanceof KeyedReverserModule)
            .filter(m->controller.autoReverser.get().isBlank()||m.getName().equals(controller.autoReverser.get())).toList();
        if(raw!=null&&Math.abs(raw.speed())>=.05)heading=raw.speed()<0?-1:1;
        else if(reversers.size()==1){int position=((KeyedReverserModule)reversers.getFirst()).getPosition();if(position!=0)heading=Integer.signum(position);}
        headings.put(id,heading);
        var p=heading<0&&raw!=null?TrackPath.reversed(raw):raw;
        // Record the same logical controller reference in both directions. Visual/model offsets never add mileage.
        if(controller.frontOffset.get()!=0)journey.issue("录制以总控逻辑位置为停车基准；回放请将 front_offset 设为 0，或在草稿中校准各作业点");
        Map<String,RecordedJourney.Control> readings=new LinkedHashMap<>();
        for(Module m:view.controllable()){
            if(view.modeSelectors().contains(m))continue;
            Object value=CouplingControls.read(m);if(value==null)continue;
            String state=GSON.toJson(value)+(CouplingControls.ready(m)?"":"（钥匙/手柄未就位）");
            readings.put(((ModuleIdentity)m).moduleId().toString(),new RecordedJourney.Control(m.getName(),ModuleType.getKey(m.type).toString(),state));
        }
        readings.put("emergency",new RecordedJourney.Control("总控紧急状态","emergency",Boolean.toString(controller.emergency())));
        readings.put("automatic",new RecordedJourney.Control("自动/手动","auto_mode",Boolean.toString(controller.automatic())));
        var clock = RailwayOperations.get(level.getServer());
        journey.sample(level.getGameTime(),clock.seconds(),clock.expectedStepSeconds(),p,readings,DispatchSavedData.get(level.getServer()));
        captureConnections(level,journey,view.local());
        if(!high){finish(level,journey,"录制开关关闭，已保存草稿");highInputs.remove(id);}
        else if(journey.full())finish(level,journey,"达到录制容量上限，已保存；关闭录制开关后可开始下一段");
        if(!journey.active()||level.getGameTime()%20==0)controller.recordingStatus(journey.active()?String.format(Locale.ROOT,"录制中 · %.1f m · %d 项操作",journey.meters,journey.events.size()):journey.message);
        setDirty();
    }
    private void captureConnections(ServerLevel level,RecordedJourney r,List<Module> modules){
        var states=new LinkedHashMap<String,String>();
        for(var module:modules)if(module instanceof CouplingSocketModule socket)for(var port:socket.ports()){
            String value=port.holder()!=null?"手持":port.linkedEndpoint()!=null?"连接 "+port.linkedEndpoint().socketId():"未连接";
            value+=(port.isCoverOpen()?" / 盖开":" / 盖关");states.put(port.socketId().toString(),socket.getName()+" / "+(port.index()+1)+": "+value);
        }
        var old=connections.put(r.controller,states);
        for(var e:states.entrySet())if(old==null||!Objects.equals(old.get(e.getKey()),e.getValue()))r.event(old==null?"INITIAL":"COUPLING","重联插座",old==null?"":old.getOrDefault(e.getKey(),"未发现"),e.getValue());
        if(level.getGameTime()%5!=0)return;
        var mechanical=MechanicalCoupling.get();if(mechanical==null)return;
        var ends=VehicleEnds.all(level);var current=new HashMap<String,Boolean>();
        var prior=joints.getOrDefault(r.controller,Map.of());
        for(var a:ends)if(Objects.equals(a.body(),r.vehicle))for(var b:ends)if(!Objects.equals(b.body(),r.vehicle)){
            String key=a.id()+"|"+b.id();
            try{
                boolean attached=mechanical.secured(a,b);current.put(key,attached);
                if(prior.containsKey(key)&&prior.get(key)!=attached)r.coupling(attached,a.id(),b.id());
                String hoseKey="hose:"+key;
                boolean hose=PneumaticAutomation.paired(a,b);current.put(hoseKey,hose);
                if(prior.containsKey(hoseKey)&&prior.get(hoseKey)!=hose)r.event("HOSE","BP 软管",hose?"未连接":"已连接",hose?"已连接":"已断开");
            }catch(ReflectiveOperationException|RuntimeException|LinkageError unavailable){/* No confirmed equipment state means no invented operation. */}
        }
        joints.put(r.controller,current);
    }
    public void finish(ServerLevel level,RecordedJourney journey,String reason){
        journey.finish(reason);
        if(journey.routeId==null&&journey.points.size()>=2){
            var steps=steps(journey,DispatchSavedData.get(level.getServer()));
            try{journey.routeId=RailwayOperations.get(level.getServer()).importRecording(journey.id,journey.name,steps).id();}
            catch(IllegalArgumentException full){journey.issue(full.getMessage());journey.message="录制已保留；时刻表草稿创建失败："+full.getMessage();}
        }
        if(journey.routeId==null&&journey.points.size()<2)journey.message="录制已保存，但有效路径不足两个点";
        joints.remove(journey.controller);connections.remove(journey.controller);headings.remove(journey.controller);
        for(var panel:CouplingPanels.loaded(level))for(var module:panel.getModules().values())
            if(module instanceof TrainControlModule control&&((ModuleIdentity)(Object)control).moduleId().equals(journey.controller))control.recordingStatus(journey.message);
        setDirty();
    }
    public static List<RailwayOperations.Step> steps(RecordedJourney r,DispatchSavedData data){
        List<RailwayOperations.Step> steps=new ArrayList<>();
        double limit=Math.min(400,Math.max(20,Math.ceil(r.maximumSpeed/5)*5+5));
        long shift=0,previousDeparture=0;double previousMeters=0;
        for(var p:r.points){
            var stations=data.stations().stream().filter(s->s.dimension().equals(r.dimension)&&s.tracks().stream().anyMatch(t->t.edgeIds().contains(p.location.edgeId()))).toList();
            var station=stations.size()==1?stations.getFirst():null;
            var tracks=station==null?List.<jp.omiyalab.omiyasignals.model.StationTrack>of():station.tracks().stream().filter(t->t.edgeIds().contains(p.location.edgeId())).toList();
            if(station==null&&p.action!=RailwayOperations.Action.PASS)r.issue("部分作业点未唯一匹配站点/股道，请在草稿中补充");
            long observed=steps.isEmpty()?0:Math.max(0,(long)Math.ceil(p.arrival));
            long earliest=previousDeparture+(long)Math.ceil(Math.max(0,p.meters-previousMeters)/(limit/3.6));
            long arrival=Math.max(observed+shift,earliest);shift=arrival-observed;
            long departure=Math.max(arrival,(long)Math.ceil(p.departure)+shift);
            long dwell=p.action==RailwayOperations.Action.PASS?0:Math.max(0,(long)Math.floor(p.departure-p.arrival));
            if(p.action==RailwayOperations.Action.ATTACH||p.action==RailwayOperations.Action.DETACH)dwell=Math.max(5,dwell);
            long extended=Math.max(departure,arrival+dwell);shift+=extended-departure;departure=extended;
            steps.add(new RailwayOperations.Step(p.action,station==null?"":station.name(),arrival,0,p.location.edgeId(),p.location.fromNodeId(),station==null?null:station.id(),tracks.size()==1?tracks.getFirst().id():null,null,p.location.position(),departure,dwell,limit,p.vehicleEndId,p.targetEndId));
            previousDeparture=departure;previousMeters=p.meters;
        }
        r.issue("草稿按整数秒、限速及最短停留顺延时间；精确实录时间见操作记录。发布前核对站点进路和校验结果；开关档位不会逐项重放");
        return List.copyOf(steps);
    }
    public JsonArray summaries(){
        JsonArray rows=new JsonArray();for(var r:journeys.values())rows.add(summary(r));return rows;
    }
    private JsonObject summary(RecordedJourney r){
        var n=new JsonObject();n.addProperty("id",r.id.toString());n.addProperty("name",r.name);n.addProperty("controller",r.controller.toString());n.addProperty("trainNumber",r.trainNumber);
        n.addProperty("status",r.status);n.addProperty("message",r.message);n.addProperty("seconds",r.seconds);n.addProperty("operatingSeconds",r.operatingSeconds);n.addProperty("meters",r.meters);
        n.addProperty("eventCount",r.events.size());n.addProperty("pointCount",r.points.size());n.addProperty("hasGap",r.hasGap);if(r.routeId!=null)n.addProperty("routeId",r.routeId.toString());n.add("issues",GSON.toJsonTree(r.issues));return n;
    }
    public JsonObject detail(UUID id,int page){
        var r=journeys.get(id);if(r==null)throw new IllegalArgumentException("录制不存在");
        int pages=Math.max(1,(r.events.size()+99)/100);page=Math.clamp(page,0,pages-1);
        var n=summary(r);n.add("points",GSON.toJsonTree(r.points));n.add("traversals",GSON.toJsonTree(r.traversals));n.addProperty("page",page);n.addProperty("pages",pages);
        n.add("events",GSON.toJsonTree(r.events.subList(page*100,Math.min(r.events.size(),(page+1)*100))));return n;
    }
    public void remove(UUID id){var r=journeys.get(id);if(r!=null&&r.active())throw new IllegalArgumentException("请先关闭总控录制开关或结束录制");if(journeys.remove(id)!=null)setDirty();}
    public void finishFromWeb(MinecraftServer server,UUID id){
        var r=journeys.get(id);if(r==null)throw new IllegalArgumentException("录制不存在");
        var level=server.getAllLevels().iterator();while(level.hasNext()){var l=level.next();if(l.dimension().location().toString().equals(r.dimension)){finish(l,r,"由调度员结束录制并保存草稿");return;}}
        throw new IllegalArgumentException("录制维度不可用");
    }
    @Override public CompoundTag save(CompoundTag tag,HolderLookup.Provider registries){
        ListTag records=new ListTag();
        for(var r:journeys.values()){
            JsonObject json=GSON.toJsonTree(r).getAsJsonObject();CompoundTag n=new CompoundTag();
            for(String key:List.of("points","traversals","events")){ListTag items=new ListTag();for(var v:json.remove(key).getAsJsonArray())items.add(StringTag.valueOf(v.toString()));n.put(key,items);}
            n.putString("header",json.toString());records.add(n);
        }
        tag.put("records",records);ListTag high=new ListTag();highInputs.forEach(id->high.add(StringTag.valueOf(id.toString())));tag.put("high",high);return tag;
    }
    public static TimetableRecorder load(CompoundTag tag,HolderLookup.Provider registries){
        var data=new TimetableRecorder();
        for(Tag value:tag.getList("records",Tag.TAG_COMPOUND)){
            var n=(CompoundTag)value;var json=JsonParser.parseString(n.getString("header")).getAsJsonObject();
            for(String key:List.of("points","traversals","events")){var array=new JsonArray();for(Tag item:n.getList(key,Tag.TAG_STRING))array.add(JsonParser.parseString(item.getAsString()));json.add(key,array);}
            var r=GSON.fromJson(json,RecordedJourney.class);data.journeys.put(r.id,r);
        }
        for(Tag value:tag.getList("high",Tag.TAG_STRING))data.highInputs.add(UUID.fromString(value.getAsString()));return data;
    }
}

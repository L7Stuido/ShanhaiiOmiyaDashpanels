package com.shanhaii.omiyadashpanels.consist;

import com.google.gson.JsonObject;
import com.shanhaii.dashpanels.reverser.content.*;
import com.shanhaii.dashpanels.reverser.traction.PhysicalTraction;
import com.shanhaii.omiyadashpanels.cab.CabBindings;
import com.shanhaii.omiyadashpanels.instrument.Instruments;
import com.shanhaii.omiyadashpanels.operations.AutomaticDriving;
import dev.ryanhcode.sable.api.sublevel.SubLevelContainer;
import dev.ryanhcode.sable.sublevel.ServerSubLevel;
import edn.lakeopossmc.drivebysable.cable.CableNetworkManager;
import edn.lakeopossmc.drivebysable.compat.dashpanels.DashPanelCableBridge;
import moth.boxxed.panels.api.module.Module;
import net.minecraft.nbt.*;
import net.minecraft.server.level.ServerLevel;
import java.util.*;
import static com.shanhaii.omiyadashpanels.consist.ConsistControls.*;

final class PlacementCab {
    private PlacementCab() {}

    static TrainControlModule select(ServerLevel level,List<Car> cars,int lead,JsonObject cab,String mode) {
        var car=cars.get(lead);
        var desks=car.desks();
        if (desks.isEmpty() && cars.size()==1 && !mode.equals("auto")) return null;
        require(!desks.isEmpty(),car.label+" · 指定本务车无总控");
        for (var c : cars) for (var desk : c.desks()) {
            var seat = PhysicalTraction.cab(desk);
            if (seat != null) require(level.players().stream().noneMatch(p -> seat.seat.equals(CabBindings.occupiedSeat(p))),
                    c.label+" · 驾驶台已被乘用");
        }
        String requested=string(cab,"controller","");
        if (!requested.isEmpty()) desks=desks.stream().filter(m -> requested.equals(m.getName()) || requested.equals(moduleId(m).toString())).toList();
        if (desks.size()>1 && cars.size()==1 && requested.isEmpty()) {
            var outward=car.reverse?net.minecraft.core.Direction.SOUTH:net.minecraft.core.Direction.NORTH;
            desks=desks.stream().filter(d->{
                var seat=PhysicalTraction.cab(d);
                return seat!=null && seat.seatIndex>0 && seat.savedDirection()==outward;
            }).toList();
        }
        if (desks.size()>1 && cars.size()>1) {
            var neighbour=cars.get(lead==0?1:lead-1);
            var away=new org.joml.Vector3d(car.body.logicalPose().position()).sub(neighbour.body.logicalPose().position());
            desks=desks.stream().filter(d -> {
                var seat=PhysicalTraction.cab(d);
                if (seat==null || seat.savedDirection()==null) return false;
                var n=seat.savedDirection().getNormal();
                return car.body.logicalPose().orientation().transform(new org.joml.Vector3d(n.getX(),0,n.getZ())).dot(away)>0;
            }).toList();
        }
        require(desks.size()==1,car.label+" · 本务总控不唯一，请指定驾驶端");
        var selected=desks.getFirst();
        require(PhysicalTraction.cab(selected)!=null,car.label+" · 总控未绑定唯一驾驶席");
        return selected;
    }

    // Resolve the actual source endpoint, including a named sub-channel on a workshop switch.
    static Module source(ServerLevel level,Car car,TrainControlModule desk,String channel) {
        String name=DashPanelCableBridge.channelName(desk.getName(),channel);
        Set<Module> found=new HashSet<>();
        var missing = new boolean[1];
        CableNetworkManager.get(level).getNetwork().forEach((pos,channels) -> channels.forEach((output,sinks) -> {
            if (sinks.stream().noneMatch(s -> s.isModule() && s.position()==desk.getParentPos().asLong() && name.equals(s.sinkChannel()))) return;
            var matches=car.modules.stream().filter(m -> m.getParentPos().asLong()==pos
                    && (output.equals(m.getName()) || output.startsWith(m.getName()+" - "))).toList();
            if (matches.size()!=1) missing[0]=true;
            else {
                var source=matches.getFirst();
                var seat=PhysicalTraction.cab(desk);
                if (seat!=null && seat.seatIndex>0 && PhysicalTraction.cabForModule(source)!=seat) missing[0]=true;
                else found.add(source);
            }
        }));
        require(!missing[0] && found.size()<=1,car.label+" · "+channel+" 源不在本车或不唯一");
        return found.stream().findFirst().orElse(null);
    }

    private static void set(Car car,Module module,Object value,CompoundTag job) {
        var old=CouplingControls.read(module);
        if (Objects.equals(old,value)) return;
        require(old instanceof Boolean || old instanceof Integer,car.label+" · 无法设置 "+module.getName());
        var row=new CompoundTag();
        row.putUUID("body",car.id()); row.putUUID("id",moduleId(module));
        row.putBoolean("switch",old instanceof Boolean);
        row.putInt("old",old instanceof Boolean b ? (b?1:0) : (Integer)old);
        row.putInt("new",value instanceof Boolean b ? (b?1:0) : (Integer)value);
        PlacementLinks.journal(job,"controls").add(row);
        require(CouplingControls.command(module,value) && Objects.equals(CouplingControls.read(module),value),
                car.label+" · "+module.getName()+" 未接受出库指令");
        var panel=module.parentBlockEntity;
        var network=panel.getOrCreate();
        if (network!=null) panel.networkUpdate(network);
    }

    static void toggle(Car car,Module module,boolean on,CompoundTag job) {
        require(CouplingControls.read(module) instanceof Boolean,car.label+" · "+module.getName()+" 不是可写开关");
        set(car,module,on,job);
    }

    static void secure(ServerLevel level,Car car,CompoundTag job) {
        for (var desk:car.desks()) {
            var mode=source(level,car,desk,TrainControlModule.SWITCH);
            if (mode!=null) toggle(car,mode,false,job);
            else require(!desk.isTransmitter(),car.label+" · 无法撤销原主发");
            var auto=source(level,car,desk,TrainControlModule.AUTO_MODE);
            if(auto!=null) toggle(car,auto,false,job);
        }
        var pressure=PhysicalTraction.pressures(car.body);
        for (var m:car.modules) {
            if (m instanceof Instruments.Control handle && handle.combined()!=null) {
                set(car,m,handle.combined().brakeCommand(1,false),job);
            } else if (PhysicalTraction.throttle(m)) set(car,m,0,job);
            else if (m instanceof KeyedReverserModule) set(car,m,0,job);
            else if (m instanceof MultiValveModule) set(car,m,pressure.valid() && pressure.bp()<=358 ? 3 : 1,job);
            else if (m instanceof SingleValveModule) set(car,m,pressure.valid() && pressure.ibc()>=340 ? 2 : 1,job);
            else if (AutomaticDriving.isBrake(m)) set(car,m,1,job);
            var door=DoorControls.handle(m);
            if (door==DoorControls.DoorHandle.LEFT_OPEN || door==DoorControls.DoorHandle.RIGHT_OPEN) {
                if (CouplingControls.read(m) instanceof Boolean) set(car,m,false,job);
            }
        }
    }
    private static void desired(Map<Module,Boolean> outputs,Module source,boolean value,String label) {
        if(source==null) { require(!value,label+" · 缺少实际开关接线"); return; }
        var previous=outputs.put(source,value);
        require(previous==null || previous==value,label+" · 共用开关 "+source.getName()+" 的目标冲突");
    }
    static void activate(ServerLevel level,List<Car> cars,int lead,TrainControlModule selected,JsonObject cab,CompoundTag job) {
        var outputs=new LinkedHashMap<Module,Boolean>();
        for(var car:cars) for(var desk:car.desks()) {
            boolean tx=desk==selected;
            var master=source(level,car,desk,TrainControlModule.SWITCH);
            desired(outputs,master,tx,car.label+" 主发");
            desired(outputs,source(level,car,desk,TrainControlModule.AUTO_MODE),tx && "auto".equals(string(cab,"mode","standby")),car.label+" 自动驾驶");
            if(tx && cab.has("ats")) {
                var ats=source(level,car,desk,TrainControlModule.ATS_ENABLE);
                // A shared master switch powers both inputs. Verify the resulting ATS signal after activation.
                if (ats!=null && ats==master) job.putBoolean("atsFollowsMaster",true);
                else if (ats!=null) desired(outputs,ats,flag(cab,"ats",false),car.label+" ATS");
            }
        }
        for (var car:cars) for(var m:car.modules) if(outputs.containsKey(m)) toggle(car,m,outputs.get(m),job);
        if (selected!=null) activateDrivingEnd(level,cars,lead,selected,cab,job);
        if (selected!=null) prepareLead(cars.get(lead),selected,job);
        for(int i=0;i<cars.size();i++) {
            var car=cars.get(i);
            for(var m:car.modules) {
                if(!(CouplingControls.read(m) instanceof Boolean) || outputs.containsKey(m)) continue;
                String role=TrainControlNetwork.placementLight(m);
                if(role!=null && cab.has("lights")) {
                    boolean head=i==lead, tail=cars.size()>1 && i==(lead==0?cars.size()-1:0);
                    toggle(car,m,flag(cab,"lights",false) && ("role:headlight".equals(role)?head:tail),job);
                }
                String field=switch(m.getName()) {
                    case "受电弓","受電弓" -> "pant";
                    case "客室灯","客室燈" -> "salon";
                    case "驾驶室灯","驾驶台灯","仪表照明","運転室灯" -> "desk";
                    default -> "";
                };
                if(!field.isEmpty() && cab.has(field)) toggle(car,m,flag(cab,field,false),job);
            }
        }
    }

    static void prepareLead(Car lead,TrainControlModule selected,CompoundTag job) {
        var scope=PhysicalTraction.cabModules(selected,lead.modules);
        // Two-position switches have no neutral. The selected cab already defines forward in its own frame.
        var reverser=PhysicalTraction.unique(scope,m->m instanceof KeyedReverserModule
                || m instanceof ReverserControllerModule,selected.autoReverser.get());
        if (reverser instanceof ReverserControllerModule) toggle(lead,reverser,true,job);
        for (var m:scope) {
            if (Set.of("风泵开关","空压机开关","压缩机开关","风泵","空压机","压缩机").stream()
                    .anyMatch(Objects.toString(m.getName(),"")::endsWith)
                    && CouplingControls.read(m) instanceof Boolean) toggle(lead,m,true,job);
        }
        // In full simulation the vacated driving desk holds the physical brakes while the real BP charges.
        // Never put a native/half-mode train into release without a separate parking brake.
        if (!selected.traction().full() || selected.traction().steam() || !selected.driverReleased) return;
        var brake=PhysicalTraction.unique(scope,PhysicalTraction::automaticBrake,selected.autoBrake.get());
        if (brake instanceof MultiValveModule) set(lead,brake,5,job);
        else if (brake instanceof MNotchControllerModule) set(lead,brake,8,job);
        else if (brake instanceof Instruments.Control lever && lever.combined()!=null)
            set(lead,brake,lever.combined().brakeCommand(0,false),job);
    }

    private static void activateDrivingEnd(ServerLevel level,List<Car> cars,int lead,TrainControlModule selected,JsonObject cab,CompoundTag job) {
        var leader=cars.get(lead);
        var old=new CompoundTag(); old.putUUID("id",moduleId(selected)); old.putString("number",selected.trainNumber.get());
        old.putBoolean("noNumber",selected.noTrainNumber()); old.putBoolean("released",selected.driverReleased);
        old.putBoolean("rear",selected.rearActive); old.putBoolean("unattended",selected.allowUnattended());
        job.put("leadBefore",old);
        if(cab.has("trainNumber")) {
            String number=string(cab,"trainNumber","").strip();
            require(number.length()<=128,"车次超长");
            selected.setTrainNumber(number,number.isEmpty() || number.equals("无车次"));
        }
        // Timetable consent belongs to the run. Never overwrite the cab's permission on placement.
        selected.driverReleased=true;
        var seat=PhysicalTraction.cab(selected);
        boolean rear=false;
        if (selected.dualCab() && seat.seatIndex==0) {
            if (cars.size()==1) rear=leader.reverse;
            else {
                var neighbor=cars.get(lead==0?1:lead-1);
                var outward=new org.joml.Vector3d(leader.body.logicalPose().position()).sub(neighbor.body.logicalPose().position());
                require(seat.savedDirection()!=null,leader.label+" · 双端驾驶台缺少基准朝向");
                var axis=seat.savedDirection().getNormal();
                double dot=leader.body.logicalPose().orientation().transform(new org.joml.Vector3d(axis.getX(),0,axis.getZ())).dot(outward);
                require(Math.abs(dot)>1e-5,leader.label+" · 双端驾驶台基准朝向与车列不符");
                rear=dot<0;
            }
        }
        selected.rearActive=rear; seat.drivingEnd(rear); CabBindings.get(level).setDirty();
        CouplingPanels.sync(selected);
    }
    static String pending(List<Car> cars,int lead,TrainControlModule selected,JsonObject cab,CompoundTag job) {
        if(selected==null) return null;
        var scope=PlacementLinks.electricalScope(cars,lead,job);
        if (!selected.isTransmitter() || selected.status()!=TrainControlModule.TRANSMITTING) return cars.get(lead).label+" · 等待唯一主发回读";
        if (selected.automatic()!="auto".equals(string(cab,"mode","standby"))) return cars.get(lead).label+" · 自动驾驶输入回读不符";
        boolean expectedAts=job.getBoolean("atsFollowsMaster") || flag(cab,"ats",false);
        if (cab.has("ats") && expectedAts!=selected.atsEnabled()) return cars.get(lead).label+" · 等待 ATS 开关输入回读";
        for(var car:cars) {
            boolean mu=scope.contains(car.id());
            if(mu && !selected.trainlineCars.contains("body:"+car.id())) return car.label+" · 主发尚未电气可达";
            if(!mu && selected.trainlineCars.contains("body:"+car.id()) && job.getBoolean("perJoint"))
                return car.label+" · 主发越过未接重联的接头，请检查其他接线";
            for(var c:car.desks()) if(c!=selected) {
                if(c.isTransmitter() || c.status()==TrainControlModule.CONFLICT) return car.label+" · 非本务台仍主发";
                if(mu && car!=cars.get(lead) && car.desks().stream().noneMatch(d ->
                        d.status()==TrainControlModule.RECEIVING || d.status()==TrainControlModule.ISOLATED))
                    return car.label+" · 等待总控接收";
            }
        }
        return null;
    }
    static String feedback(ServerLevel level,List<Car> cars,TrainControlModule selected,JsonObject cab,CompoundTag job) {
        var lines=new ArrayList<String>();
        lines.add(selected==null ? "单节无驾驶台，手动放置完成" : "主发与编组结构就绪");
        if (job.getBoolean("atsFollowsMaster") && !flag(cab,"ats",false)) lines.add("ATS 与本务开关联动，已随本务开启");
        if (job.getBoolean("perJoint")) for (var entry:PlacementLinks.journal(job,"pairs")) {
            var row=(CompoundTag)entry;
            if (!row.contains("mx") || !row.contains("bx")) lines.add(PlacementLinks.summary(row));
        }
        for(var car:cars) {
            var p=PhysicalTraction.pressures(car.body);
            lines.add(car.label+(p.valid()?String.format(Locale.ROOT," BP %.1f / BC %.1f kPa",p.bp(),p.bc()):" · 风压未确认"));
            if (p.valid() && p.bp()<350) lines.add(car.label+" · BP 低压，等待充风");
            var readback=new ArrayList<String>();
            for (var m : car.modules) {
                if (PhysicalTraction.throttle(m) || AutomaticDriving.isBrake(m) || m instanceof KeyedReverserModule
                        || m instanceof ReverserControllerModule || TrainControlNetwork.placementLight(m)!=null
                        || Set.of("客室灯","客室燈","驾驶室灯","驾驶台灯","仪表照明","運転室灯").contains(Objects.toString(m.getName(),""))) {
                    Object value=CouplingControls.read(m);
                    String state=value instanceof Boolean b ? (b?"开":"关") : Objects.toString(value,"未确认");
                    if (m instanceof ReverserControllerModule) state=Boolean.TRUE.equals(value)?"前进（二态）":"后退（二态）";
                    readback.add(m.getName()+"="+state);
                }
            }
            if (!readback.isEmpty()) lines.add(car.label+" · 手柄与开关 "+String.join("、",readback));
            if (cab.has("pant")) {
                boolean raise=flag(cab,"pant",false);
                for (var chunk:car.body.getPlot().getLoadedChunks()) for (var be:chunk.getChunk().getBlockEntities().values()) {
                    if (!(be instanceof com.shanhaii.omiyadashpanels.pantograph.PantographOffsetAccess) || be.isRemoved()) continue;
                    var input=TrainControlNetwork.pantographInput(level,be.getBlockPos().asLong());
                    var state=be.saveWithoutMetadata(level.registryAccess());
                    boolean confirmed=input!=null && (input>0)==raise && state.contains("Extended",Tag.TAG_BYTE)
                            && state.getBoolean("Extended")==raise;
                    lines.add(car.label+" · 要求"+(raise?"升弓":"降弓")+(confirmed?"，弓侧输入及伸展指令已确认":"，未确认"));
                }
            }
        }
        if(selected!=null) {
            lines.add("门锁"+(selected.doors!=null && selected.doors.closed()?"已确认":"未确认")+
                    (selected.doors==null?"":"（左"+selected.doors.label(true)+"、右"+selected.doors.label(false)+"）"));
            lines.add("ATS "+(selected.atsEnabled()?"开":"关")+(selected.emergency()?" · 紧急制动有效":""));
            if(flag(cab,"unattended",false) && !selected.allowUnattended()) lines.add("原蓝图总控权限将在运行时按蓝图库版本核验");
        }
        return String.join("；",lines);
    }

    static void undo(ServerLevel level,List<UUID> bodies,CompoundTag job) {
        var modules=new HashMap<UUID,Module>();
        var container=SubLevelContainer.getContainer(level);
        if(container==null) return;
        for(var body:bodies) if(container.getSubLevel(body) instanceof ServerSubLevel live)
            for(var m:new Car(live,"",false).modules) modules.put(moduleId(m),m);
        var actions=PlacementLinks.journal(job,"controls");
        for(int i=actions.size()-1;i>=0;i--) {
            var row=actions.getCompound(i); var m=modules.get(row.getUUID("id"));
            if(m==null || !CouplingPanels.vehicle(m).equals("body:"+row.getUUID("body"))) continue;
            Object previous=row.getBoolean("switch") ? (Object)(row.getInt("old")!=0) : row.getInt("old");
            Object expected=row.getBoolean("switch") ? (Object)(row.getInt("new")!=0) : row.getInt("new");
            if(Objects.equals(CouplingControls.read(m),expected)) CouplingControls.command(m,previous);
        }
        var old=job.getCompound("leadBefore");
        if(old.hasUUID("id") && modules.get(old.getUUID("id")) instanceof TrainControlModule desk) {
            desk.setTrainNumber(old.getString("number"),old.getBoolean("noNumber"));
            desk.allowUnattended(old.getBoolean("unattended")); desk.driverReleased=old.getBoolean("released");
            desk.rearActive=old.getBoolean("rear");
            var seat=PhysicalTraction.cab(desk);
            if(seat!=null) { seat.drivingEnd(desk.rearActive); CabBindings.get(level).setDirty(); }
            CouplingPanels.sync(desk);
        }
    }
}

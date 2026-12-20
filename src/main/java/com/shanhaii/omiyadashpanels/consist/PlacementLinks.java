package com.shanhaii.omiyadashpanels.consist;

import cn.wanggong.railbrakes.BpHose;
import cn.wanggong.railbrakes.PneumaticLinkManager;
import cn.wanggong.railbrakes.block.BpConnectorBlock;
import cn.wanggong.railbrakes.blockentity.BpConnectorBlockEntity;
import cn.wanggong.railbrakes.blockentity.PneumaticEndpointBlockEntity.EndpointReference;
import com.google.gson.JsonObject;
import com.shanhaii.dashpanels.reverser.content.*;
import dev.ryanhcode.sable.api.sublevel.SubLevelContainer;
import dev.ryanhcode.sable.sublevel.ServerSubLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.*;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.phys.Vec3;
import java.util.*;
import java.util.function.Function;
import static com.shanhaii.omiyadashpanels.consist.ConsistControls.*;

final class PlacementLinks {
    private PlacementLinks() {}

    record Pair<T>(T a,T b) {}
    private enum Mode { OFF, AUTO, REQUIRED }

    static void validate(JsonObject spec,int count) {
        if (!spec.has("links")) return;
        require(spec.get("links").isJsonArray() && spec.getAsJsonArray("links").size()==count-1,
                "车间连接设置与车位数量不符");
        for (int i=0;i<count-1;i++) {
            require(spec.getAsJsonArray("links").get(i).isJsonObject(),"第 "+(i+1)+"–"+(i+2)+" 车连接设置无效");
            mode(spec,i,"mu");
            mode(spec,i,"bp");
        }
    }

    private static Mode mode(JsonObject spec,int index,String key) {
        if (spec.has("links")) {
            var link=spec.getAsJsonArray("links").get(index).getAsJsonObject();
            if (link.has(key)) return switch (string(link,key,"")) {
                case "off" -> Mode.OFF;
                case "auto" -> Mode.AUTO;
                case "required" -> Mode.REQUIRED;
                default -> throw new IllegalArgumentException("第 "+(index+1)+"–"+(index+2)+" 车 "+key+" 设置无效");
            };
        }
        return flag(spec,key,true) ? Mode.REQUIRED : Mode.OFF;
    }

    // Split each car at the midpoint of its installed couplers. The centre of mass may be asymmetric.
    private record End(Vec3 origin,Vec3 toward) {
        static End facing(Car car,Car other) {
            var own=car.body.logicalPose().position();
            var next=other.body.logicalPose().position();
            var direction=new Vec3(next.x-own.x,next.y-own.y,next.z-own.z).normalize();
            var center=new Vec3(own.x,own.y,own.z);
            if (car.couplers.size()>=2) {
                var ordered=car.couplers.stream().sorted(Comparator.comparingDouble(direction::dot)).toList();
                center=ordered.getFirst().lerp(ordered.getLast(),.5);
            }
            return new End(center,direction);
        }
        boolean contains(Vec3 point) { return toward.dot(point.subtract(origin))>1e-5; }
        boolean accepts(BpConnectorBlockEntity hose) {
            return contains(BpHose.anchor(hose,1)) && BpHose.outward(hose,1).dot(toward)>0;
        }
    }

    static String summary(CompoundTag row) {
        return row.getString("label")+" · 重联"+status(row,"mx","mu")+"，BP"+status(row,"bx","bp");
    }
    private static String status(CompoundTag row,String end,String key) {
        if (row.contains(end)) return "已连接";
        return row.getBoolean(key+"Off") ? "关闭" : "无匹配端口";
    }

    private static boolean shouldConnect(Mode mode,List<?> left,List<?> right,String label) {
        if (mode==Mode.OFF) return false;
        if (!left.isEmpty() && !right.isEmpty()) return true;
        String missing=left.isEmpty() ? (right.isEmpty() ? "两车" : "前车") : "后车";
        require(mode!=Mode.REQUIRED,label+" · "+missing+"相邻端缺少匹配接口");
        return false;
    }

    static Set<UUID> electricalScope(List<Car> cars,int lead,CompoundTag job) {
        var pairs=journal(job,"pairs");
        int first=lead,last=lead;
        while (first>0 && pairs.getCompound(first-1).contains("mx")) first--;
        while (last+1<cars.size() && pairs.getCompound(last).contains("mx")) last++;
        Set<UUID> scope=new HashSet<>();
        for(int i=first;i<=last;i++) scope.add(cars.get(i).id());
        return scope;
    }
    // Compare installed world-space interfaces after OSP moves the cars (including reversed slots).
    static <T> Pair<T> closest(List<T> left,List<T> right,Function<T,Vec3> point,String label) {
        Pair<T> best = null;
        double minimum = Double.POSITIVE_INFINITY;
        boolean ambiguous = false;
        for (var a : left) for (var b : right) {
            double distance = point.apply(a).distanceToSqr(point.apply(b));
            if (distance < minimum-1e-6) {
                minimum = distance; best = new Pair<>(a,b); ambiguous = false;
            } else if (Math.abs(distance-minimum) <= 1e-6) ambiguous = true;
        }
        require(best != null && !ambiguous,label+" · 端口缺失或等距，请校准蓝图");
        return best;
    }
    static ListTag journal(CompoundTag job,String key) {
        if (!job.contains(key)) job.put(key,new ListTag());
        return job.getList(key,Tag.TAG_COMPOUND);
    }
    static CompoundTag connect(ServerLevel level,Car a,Car b,int index,JsonObject spec,CompoundTag job) {
        String label = a.label+" / "+b.label;
        var row = new CompoundTag();
        row.putString("label",label);
        journal(job,"pairs").add(row);
        var left=End.facing(a,b);
        var right=End.facing(b,a);
        var muMode=mode(spec,index,"mu");
        var bpMode=mode(spec,index,"bp");
        row.putBoolean("muOff",muMode==Mode.OFF);
        row.putBoolean("bpOff",bpMode==Mode.OFF);
        var leftSockets=sockets(a,left);
        var rightSockets=sockets(b,right);
        if (shouldConnect(muMode,leftSockets,rightSockets,label+" 重联")) {
            var mu = closest(leftSockets,rightSockets,s -> s.port(0).worldPoint(),label+" 重联");
            Pair<CouplingPort> ends = installPorts(mu.a,mu.b,label);
            var x = ends.a; var y = ends.b;
            require(x.worldPoint().distanceTo(y.worldPoint()) <= CouplingNetworkSavedData.MAX_INSTALL_DISTANCE,label+" · 重联线超长");
            row.put("mx",ref(level,x)); row.put("my",ref(level,y));
            if (!paired(x,y)) {
                prepare(level,x,job,label); prepare(level,y,job,label);
                row.putBoolean("muOwned",true);
                require(CouplingNetworkSavedData.connect(level,x.reference(),y.reference()),label+" · 重联插接失败");
            }
        }
        if (!row.contains("mx") && spec.has("links")) {
            row.putUUID("isolateLeft",a.id());
            row.putUUID("isolateRight",b.id());
        }
        var leftHoses=a.hoses.stream().filter(left::accepts).filter(BpHose::visible).toList();
        var rightHoses=b.hoses.stream().filter(right::accepts).filter(BpHose::visible).toList();
        if (shouldConnect(bpMode,leftHoses,rightHoses,label+" BP")) {
            var bp = closest(leftHoses,rightHoses,h -> BpHose.anchor(h,1),label+" BP");
            var x = bp.a; var y = bp.b;
            row.put("bx",ref(a,x)); row.put("by",ref(b,y));
            if (!joined(x,y)) {
                require(x.hoseState().holder==null && y.hoseState().holder==null,label+" · 风管在玩家手中");
                require(x.getLink(BpHose.face(x))==null && y.getLink(BpHose.face(y))==null
                        && !x.hasPneumaticNeighbour(BpHose.face(x)) && !y.hasPneumaticNeighbour(BpHose.face(y)),label+" · 风管已被占用");
                double length = BpHose.anchor(x,1).distanceTo(BpHose.anchor(y,1));
                require(length <= x.hoseLength()+y.hoseLength(),label+" · 两根实装风管无法够及，间距 "+String.format(Locale.ROOT,"%.2f",length));
                valve(a,x,false,job); valve(b,y,false,job);
                row.putBoolean("bpOwned",true);
                x.setHoseJoined(true); y.setHoseJoined(true);
                x.setLink(BpHose.face(x),new EndpointReference(y.getBlockPos(),b.id(),Math.max(.25,length),false));
                y.setLink(BpHose.face(y),new EndpointReference(x.getBlockPos(),a.id(),Math.max(.25,length),false));
            }
            valve(a,x,true,job); valve(b,y,true,job);
        } else if (spec.has("links")) {
            parkUnused(a,leftHoses,rightHoses,job,label);
            parkUnused(b,rightHoses,leftHoses,job,label);
        }
        return row;
    }

    // A disabled or absent BP joint leaves two exposed ends, even in the middle of a rake.
    private static void parkUnused(Car car,List<BpConnectorBlockEntity> own,List<BpConnectorBlockEntity> opposite,
                                   CompoundTag job,String label) {
        for (var h:own) {
            require(h.hoseState().holder==null,label+" · BP 风管在玩家手中");
            if (h.simurailCouplingEnabled()) {
                journal(job,"automatic").add(ref(car,h));
                h.setSimurailCouplingEnabled(false);
            }
            if (h.getLink(BpHose.face(h))!=null) {
                var peer=BpHose.peer(h);
                require(h.automaticCouplingLinked() && opposite.contains(peer) && joined(h,peer)
                        && peer.automaticCouplingLinked(),label+" · BP 风管已被占用");
                valve(car,h,false,job);
                require(PneumaticLinkManager.cutAt(h,BpHose.face(h)),label+" · 自动 BP 风管无法断开");
            }
            park(car,h,job);
        }
    }

    private static void park(Car car,BpConnectorBlockEntity h,CompoundTag job) {
        valve(car,h,false,job);
        if (!h.rackEnabled()) { journal(job,"racks").add(ref(car,h)); h.configureRack(0,1); }
    }
    private static List<CouplingSocketModule> sockets(Car car,End end) {
        return car.modules.stream().filter(CouplingSocketModule.class::isInstance).map(CouplingSocketModule.class::cast)
                .filter(socket->end.contains(socket.port(0).worldPoint())).toList();
    }
    private static Pair<CouplingPort> installPorts(CouplingSocketModule left,CouplingSocketModule right,String label) {
        for (var x : left.ports()) for (var y : right.ports()) if (paired(x,y)) return new Pair<>(x,y);
        if (left.tender!=null || right.tender!=null) {
            require(left.portCount()==2 && right.portCount()==2,label+" · 煤水车需要双方 B 口");
            return new Pair<>(left.port(1),right.port(1));
        }
        return new Pair<>(available(left,label),available(right,label));
    }
    private static CouplingPort available(CouplingSocketModule socket,String label) {
        var ports=socket.ports();
        if (ports.size()==2 && paired(ports.getFirst(),ports.getLast())) return ports.getFirst();
        return ports.stream().filter(p->p.linkedEndpoint()==null && p.holder()==null).findFirst()
                .orElseThrow(()->new IllegalArgumentException(label+" · 重联插座没有空口"));
    }
    private static boolean paired(CouplingPort a,CouplingPort b) {
        return a != null && b != null && a.reference().sameSocket(b.linkedEndpoint()) && b.reference().sameSocket(a.linkedEndpoint());
    }
    private static void prepare(ServerLevel level,CouplingPort port,CompoundTag job,String label) {
        require(port.holder()==null,label+" · 插头在玩家手中");
        if (port.linkedEndpoint()!=null) {
            require(port.module().portCount()==2 && paired(port,port.module().port(1-port.index())),label+" · 重联插座已接其他设备");
            var link = CouplingNetworkSavedData.links(level).stream().filter(l -> l.contains(port.reference())).findFirst().orElseThrow();
            var parked = new CompoundTag();
            parked.put("a",ref(level,port)); parked.put("b",ref(level,port.module().port(1-port.index())));
            parked.putDouble("length",link.installedLength()); parked.putDouble("slack",link.slack());
            journal(job,"jumpers").add(parked);
            CouplingNetworkSavedData.disconnect(level,port.reference());
        }
        if (!port.isCoverOpen()) {
            journal(job,"covers").add(ref(level,port)); port.module().openAutomatically();
        }
    }
    private static boolean joined(BpConnectorBlockEntity a,BpConnectorBlockEntity b) {
        return a!=null && b!=null && BpHose.peer(a)==b && BpHose.peer(b)==a;
    }
    private static CompoundTag ref(ServerLevel level,CouplingPort port) {
        var tag = new CompoundTag(); port.reference().save(tag,level.registryAccess()); return tag;
    }
    private static CouplingPort port(ServerLevel level,CompoundTag ref) {
        var r = CouplingEndpointReference.load(ref);
        if (r==null) return null;
        var p = CouplingNetworkSavedData.resolvePort(level,r);
        return p!=null && Objects.equals(p.reference().subLevelId(),r.subLevelId()) ? p : null;
    }
    private static CompoundTag ref(Car car,BpConnectorBlockEntity hose) {
        var tag=new CompoundTag(); tag.putUUID("body",car.id()); tag.putLong("pos",hose.getBlockPos().asLong()); return tag;
    }
    private static BpConnectorBlockEntity hose(ServerLevel level,CompoundTag ref) {
        var container=SubLevelContainer.getContainer(level);
        if (!ref.hasUUID("body") || container==null || !(container.getSubLevel(ref.getUUID("body")) instanceof ServerSubLevel body)) return null;
        var plot=body.getPlot();
        var pos=BlockPos.of(ref.getLong("pos")).subtract(plot.getCenterBlock());
        return plot.getEmbeddedLevelAccessor().getBlockEntity(pos) instanceof BpConnectorBlockEntity be && !be.isRemoved() ? be : null;
    }
    private static void valve(Car car,BpConnectorBlockEntity h,boolean open,CompoundTag job) {
        if (h.isValveOpen()==open) return;
        var change=ref(car,h); change.putBoolean("open",h.isValveOpen()); journal(job,"valves").add(change);
        setValve(h,open);
    }
    private static void setValve(BpConnectorBlockEntity h,boolean open) {
        h.getLevel().setBlock(h.getBlockPos(),h.getBlockState().setValue(BpConnectorBlock.OPEN,open),3);
        require(h.isValveOpen()==open,"折角塞门未响应");
    }
    static void exposed(List<Car> cars,JsonObject spec,CompoundTag job) {
        if (!flag(spec,"bp",true) && journal(job,"pairs").stream().noneMatch(t->((CompoundTag)t).contains("bx"))) return;
        var inner=new HashSet<CompoundTag>();
        for (var t:journal(job,"pairs")) {
            var row=(CompoundTag)t; inner.add(row.getCompound("bx")); inner.add(row.getCompound("by"));
        }
        for (int index=0;index<cars.size();index++) {
            if (index!=0 && index!=cars.size()-1) continue;
            var car=cars.get(index);
            Vec3 away=null;
            if (cars.size()>1) {
                var other=cars.get(index==0?1:index-1);
                var delta=new org.joml.Vector3d(car.body.logicalPose().position()).sub(other.body.logicalPose().position());
                away=new Vec3(delta.x,delta.y,delta.z).normalize();
            }
            for (var h:car.hoses) {
                if (inner.contains(ref(car,h)) || !BpHose.visible(h)) continue;
                if (away!=null && BpHose.outward(h,1).dot(away)<=0) continue;
                require(h.getLink(BpHose.face(h))==null,car.label+" · 外端已有其他风管");
                require(h.hoseState().holder==null,car.label+" · 外端风管在玩家手中");
                park(car,h,job);
            }
        }
    }
    static void verify(ServerLevel level,CompoundTag row) {
        if (row.contains("mx")) {
            var x=port(level,row.getCompound("mx")); var y=port(level,row.getCompound("my"));
            require(paired(x,y) && x.isCoverOpen() && y.isCoverOpen(),row.getString("label")+" · 重联线复核失败");
        }
        if (row.contains("bx")) {
            var x=hose(level,row.getCompound("bx")); var y=hose(level,row.getCompound("by"));
            require(joined(x,y) && x.isValveOpen() && y.isValveOpen(),row.getString("label")+" · BP 风管或端阀复核失败");
        }
    }
    static void undo(ServerLevel level,CompoundTag job) {
        var pairs=journal(job,"pairs");
        for (int i=pairs.size()-1;i>=0;i--) {
            var row=pairs.getCompound(i);
            if (row.getBoolean("muOwned")) {
                var x=CouplingEndpointReference.load(row.getCompound("mx"));
                var y=CouplingEndpointReference.load(row.getCompound("my"));
                for (var link : CouplingNetworkSavedData.links(level)) {
                    if ((sameEndpoint(x,link.first()) && sameEndpoint(y,link.second()))
                            || (sameEndpoint(y,link.first()) && sameEndpoint(x,link.second()))) {
                        CouplingNetworkSavedData.disconnect(level,x);
                        break;
                    }
                }
            }
            if (row.getBoolean("bpOwned")) {
                var x=hose(level,row.getCompound("bx")); var y=hose(level,row.getCompound("by"));
                if (joined(x,y)) {
                    setValve(x,false); setValve(y,false); PneumaticLinkManager.cutAt(x,BpHose.face(x));
                }
            }
        }
        for(var t:journal(job,"jumpers")) {
            var row=(CompoundTag)t; var x=port(level,row.getCompound("a")); var y=port(level,row.getCompound("b"));
            if (x!=null && y!=null && x.linkedEndpoint()==null && y.linkedEndpoint()==null) {
                x.module().setCableSlack(x.index(),row.getDouble("slack"));
                y.module().setCableSlack(y.index(),row.getDouble("slack"));
                require(CouplingNetworkSavedData.restore(level,x.reference(),y.reference(),row.getDouble("length")),"原短接线恢复失败");
            }
        }
        for(var t:journal(job,"covers")) {
            var p=port(level,(CompoundTag)t); if(p!=null) p.module().closeUnusedCover();
        }
        for(var t:journal(job,"racks")) { var h=hose(level,(CompoundTag)t); if(h!=null) h.configureRack(0,0); }
        var valves=journal(job,"valves");
        for(int i=valves.size()-1;i>=0;i--) {
            var change=valves.getCompound(i); var h=hose(level,change);
            if(h!=null) setValve(h,change.getBoolean("open"));
        }
        for (var t:journal(job,"automatic")) {
            var h=hose(level,(CompoundTag)t);
            if (h!=null) h.setSimurailCouplingEnabled(true);
        }
    }
    private static boolean sameEndpoint(CouplingEndpointReference expected,CouplingEndpointReference actual) {
        return expected!=null && expected.sameSocket(actual) && Objects.equals(expected.subLevelId(),actual.subLevelId());
    }
}

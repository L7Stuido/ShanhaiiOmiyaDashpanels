package com.shanhaii.omiyadashpanels.operations;
import com.shanhaii.dashpanels.reverser.content.*;
import com.shanhaii.dashpanels.reverser.compat.SableDashpanelsAccess;
import dev.ryanhcode.sable.api.SubLevelAssemblyHelper;
import moth.boxxed.panels.api.panel.AbstractPanelBlockEntity;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.phys.Vec3;
import java.util.*;
public final class VehicleEndAssembly {
    private record Saved(BlockPos panel,UUID socket,Map<String,BlockPos> targets){}
    private static final ThreadLocal<List<Saved>> PENDING=ThreadLocal.withInitial(ArrayList::new);
    public static void before(ServerLevel level,Iterable<BlockPos> moved){var positions=new HashSet<BlockPos>();moved.forEach(positions::add);var result=new ArrayList<Saved>();
        for(var end:VehicleEnds.all(level))if(positions.contains(end.port().module().getParentPos())){
            var config=end.config();var targets=new HashMap<String,BlockPos>();
            for(var entry:Map.of("coupler",config.coupler,"bp",config.bp,"air",config.air,"supplies",config.supplies).entrySet())try{var pos=end.position(entry.getValue());if(positions.contains(pos))targets.put(entry.getKey(),pos);}catch(IllegalArgumentException invalid){}
            result.add(new Saved(end.port().module().getParentPos(),end.id(),targets));
        }PENDING.set(result);
    }
    public static void after(SubLevelAssemblyHelper.AssemblyTransform transform){var saved=PENDING.get();PENDING.remove();for(var old:saved){var pos=transform.apply(old.panel);
        if(!(SableDashpanelsAccess.findBlockEntity(transform.getLevel(),pos) instanceof AbstractPanelBlockEntity panel))continue;
        for(var m:panel.getModules().values())if(m instanceof CouplingSocketModule socket)for(var port:socket.ports())if(port.socketId().equals(old.socket)){
            var config=socket.endConfig(port.index());if(old.targets.size()!=4)config.enabled.set(false);
            for(var entry:Map.of("coupler",config.coupler,"bp",config.bp,"air",config.air,"supplies",config.supplies).entrySet())if(old.targets.containsKey(entry.getKey())){var delta=transform.apply(old.targets.get(entry.getKey())).subtract(pos);entry.getValue().set(Vec3.atLowerCornerOf(delta));}
            CouplingPanels.sync(socket);
        }
    }}
}

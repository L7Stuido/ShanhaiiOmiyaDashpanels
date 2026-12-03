package com.shanhaii.omiyadashpanels.operations;

import com.shanhaii.dashpanels.reverser.content.*;
import com.shanhaii.omiyadashpanels.telemetry.drive.FloatSources;
import dev.ryanhcode.sable.Sable;
import moth.boxxed.panels.api.module.Module;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.Container;
import net.minecraft.world.level.block.entity.BlockEntity;
import java.util.*;

/** A physical end is identified by its saved socket UUID. Blueprint allocation already rekeys it. */
public final class VehicleEnds {
    public record End(ServerLevel level,CouplingPort port,VehicleEndConfig config) {
        public UUID id(){return port.socketId();}
        public UUID body(){var b=CouplingPanels.body(port.module());return b==null?null:b.getUniqueId();}
        public BlockPos position(moth.boxxed.panels.api.module.config.ModuleConfigValue.Vec3Value value){return port.module().getParentPos().offset(VehicleEndConfig.offset(value.get()));}
        public BlockEntity equipment(moth.boxxed.panels.api.module.config.ModuleConfigValue.Vec3Value value){
            var be=FloatSources.blockEntity(level,position(value));
            var body=be==null?null:Sable.HELPER.getContaining(be);
            return body!=null&&body.getUniqueId().equals(body())?be:null;
        }
        public List<Module> modules(){return CouplingPanels.loaded(level).stream().flatMap(p->p.getModules().values().stream()).filter(m->Objects.equals(CouplingPanels.vehicle(m),CouplingPanels.vehicle(port.module()))).toList();}
        public Module brake(){var matches=modules().stream().filter(m->m.getName().equals(config.brake.get())).toList();return matches.size()==1?matches.getFirst():null;}
        public Double pressure(String channel){var be=equipment(config.air);if(be==null)return null;var sample=FloatSources.read(level,be.getBlockPos(),channel);return sample!=null&&sample.unit().equals("kPa")?sample.value():null;}
        public boolean held(){Module brake=brake();if(brake==null||!CouplingControls.ready(brake))return false;
            if(CouplingControls.read(brake) instanceof Boolean)CouplingControls.command(brake,true);else if(AutomaticDriving.isBrake(brake))AutomaticDriving.stop(null,brake);else return false;
            Double bc=pressure("BC");return bc!=null&&bc>=100;}
        public Container inventory(){return equipment(config.supplies) instanceof Container container?container:null;}
        public boolean stationary(){var body=CouplingPanels.body(port.module());return body!=null&&Sable.HELPER.getVelocity(level,body,port.module().getParentPos().getCenter()).length()<.05;}
    }
    public static List<End> all(ServerLevel level){var result=new ArrayList<End>();for(var p:CouplingPanels.loaded(level))for(var m:p.getModules().values())if(m instanceof CouplingSocketModule socket)
        for(var port:socket.ports())if(socket.endConfig(port.index()).enabled.get())result.add(new End(level,port,socket.endConfig(port.index())));return result;}
    public static End resolve(ServerLevel level,UUID id){if(id==null)return null;var matches=all(level).stream().filter(e->e.id().equals(id)).toList();return matches.size()==1?matches.getFirst():null;}
    public static com.google.gson.JsonArray snapshot(net.minecraft.server.MinecraftServer server){var result=new com.google.gson.JsonArray();for(var level:server.getAllLevels())for(var e:all(level)){
        var row=new com.google.gson.JsonObject();row.addProperty("id",e.id().toString());row.addProperty("name",e.port.module().getName()+" / "+(e.port.index()+1));row.addProperty("dimension",level.dimension().location().toString());if(e.body()!=null)row.addProperty("vehicle",e.body().toString());
        row.addProperty("position",e.port.module().getParentPos().toShortString());result.add(row);
    }return result;}
}

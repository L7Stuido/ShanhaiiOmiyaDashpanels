package com.shanhaii.omiyadashpanels.operations;

import com.shanhaii.dashpanels.reverser.content.TrainControlModule;
import java.util.EnumMap;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.server.level.ServerLevel;
import net.neoforged.fml.ModList;
import com.shanhaii.dashpanels.reverser.content.CouplingControls;
import com.shanhaii.dashpanels.reverser.content.DoorControls;
import com.shanhaii.dashpanels.reverser.content.DoorControls.DoorHandle;
import com.shanhaii.omiyadashpanels.operations.RailwayOperations.DoorSide;
import moth.boxxed.panels.api.module.Module;

/** Commands the transmitting desk. Trainline door mapping handles reversed vehicles. */
final class TimetableDoors {
    private static final int PULSE_TICKS=6;
    private static final int CLOSE_LEAD_SECONDS=5;
    // BP101-P needs 30 ticks to reach the open limit, plus a short fully-open interval.
    private static final int MINIMUM_OPEN_TICKS=40;

    static final boolean PLATFORM_DOORS=platformDoorsAvailable();
    private static boolean platformDoorsAvailable(){
        if(!ModList.get().isLoaded("railxomiyaplus"))return false;
        try{
            Class.forName("com.omiyaplus.railx.platform.door.DoorData",false,TimetableDoors.class.getClassLoader());
            return true;
        }catch(ClassNotFoundException missing){return false;}
    }
    private TimetableDoors() {}

    /** Hold at the berth until departure is due and door clearance has completed. */
    static boolean update(ServerLevel level,RailwayOperations ops,RailwayOperations.Run run,TrainControlModule controller,List<Module> cab,
                          long tick,boolean interrupt,boolean reverse){
        DoorSide side=run.route.steps().get(run.step).doorSide();
        if(side==DoorSide.NONE)return true;
        if (!interrupt && run.doorsOpenedAt == null && !run.readyToOpenDoors(tick)) {
            AutomaticDriving.state(ops, run, "BRAKING", "等待列车连续停稳后开门");
            return false;
        }
        var handles=new EnumMap<DoorHandle,List<Module>>(DoorHandle.class);
        for(var module:cab){
            var handle=DoorControls.handle(module);
            if(handle!=null && selected(handle,side))
                handles.computeIfAbsent(handle,k->new ArrayList<>()).add(module);
        }
        for(var opener:List.of(DoorHandle.LEFT_OPEN,DoorHandle.RIGHT_OPEN)){
            if(selected(opener,side) && !handles.containsKey(opener)){
                AutomaticDriving.state(ops,run,"BLOCKED","本驾驶台缺少"+(opener==DoorHandle.LEFT_OPEN?"左":"右")+"侧开门开关");
                return false;
            }
        }
        if(run.doorsOpenedAt!=null && (run.leftCloseButton && !handles.containsKey(DoorHandle.LEFT_CLOSE)
                || run.rightCloseButton && !handles.containsKey(DoorHandle.RIGHT_CLOSE))){
            AutomaticDriving.state(ops,run,"BLOCKED","本次停站使用的关门开关已失去连接");
            return false;
        }
        for(var controls:handles.values())for(var module:controls){
            if(!CouplingControls.ready(module) || reverse && !DoorControls.hasReverseOutput(module,cab)){
                AutomaticDriving.state(ops,run,"BLOCKED","车门开关未就绪或缺少反向配对："+module.getName());
                return false;
            }
        }
        boolean platformDoors=PLATFORM_DOORS;
        if(!platformDoors && run.platformDoorControls!=null && !run.platformDoorControls.isEmpty()){
            AutomaticDriving.state(ops,run,"BLOCKED","本次停站的屏蔽门反馈不可用");return false;
        }
        boolean fullyOpen=true;
        if(platformDoors){
            try{
                if(run.platformDoorControls==null && !interrupt)RailxPlatformDoors.bind(level,ops,run);
                fullyOpen=RailxPlatformDoors.fullyOpen(level,run);
                if(RailxPlatformDoors.obstructed(level,run) && !run.platformObstruction && !"CANCELLED".equals(run.state)){
                    run.platformObstruction=true;run.paused=true;
                    run.doorsClosingAt=null;run.doorsOpenedAt=tick;
                    AutomaticDriving.state(ops,run,"PAUSED","屏蔽门防夹，已重新开门。清除障碍后在 WebUI 恢复本班次");
                    ops.setDirty();
                }
            }catch(IllegalStateException problem){
                AutomaticDriving.state(ops,run,"BLOCKED",problem.getMessage());return false;
            }
        }
        boolean holdOpen=run.platformObstruction && !"CANCELLED".equals(run.state);
        if(holdOpen && !run.paused){
            run.platformObstruction=false;run.doorsOpenedAt=tick;run.doorsClosingAt=null;ops.setDirty();
        }
        long millis=net.minecraft.Util.getMillis();
        boolean due=run.departureDue((long)ops.seconds());
        boolean closingWindow=due || run.arrived>=0 && run.earliestDeparture()-ops.seconds()<=CLOSE_LEAD_SECONDS*ops.clockRate();
        boolean closing=!holdOpen && (interrupt || run.doorsClosingAt!=null || run.doorsOpenedAt!=null
                && fullyOpen && tick-run.doorsOpenedAt>=MINIMUM_OPEN_TICKS && closingWindow);
        boolean pulseComplete=closing && run.doorsClosingAt!=null && tick-run.doorsClosingAt>=PULSE_TICKS;
        boolean openPulse=run.doorsOpenedAt==null || tick-run.doorsOpenedAt<PULSE_TICKS;
        List<Module> on=new ArrayList<>(),off=new ArrayList<>();
        for(var entry:handles.entrySet()){
            boolean active=switch(entry.getKey()){
                case LEFT_OPEN -> !closing && (openPulse || !handles.containsKey(DoorHandle.LEFT_CLOSE));
                case RIGHT_OPEN -> !closing && (openPulse || !handles.containsKey(DoorHandle.RIGHT_CLOSE));
                case LEFT_CLOSE,RIGHT_CLOSE -> closing && !pulseComplete;
            };
            (active?on:off).addAll(entry.getValue());
        }
        // Release the previous command before applying its opposite.
        for(var module:off)if(!set(ops,run,module,false))return false;
        if(run.doorsOpenedAt==null){
            run.doorsOpenedAt=tick;
            run.leftCloseButton=handles.containsKey(DoorHandle.LEFT_CLOSE);
            run.rightCloseButton=handles.containsKey(DoorHandle.RIGHT_CLOSE);
            ops.setDirty();
        }
        for(var module:on)if(!set(ops,run,module,true))return false;
        controller.automaticDoors=new DoorControls.AutomaticCommand(tick,reverse,side==DoorSide.LEFT || side==DoorSide.BOTH,
                side==DoorSide.RIGHT || side==DoorSide.BOTH,closing,openPulse,!pulseComplete);
        if(closing && (run.doorsClosingAt==null || run.closeStartedMillis==null)){
            run.doorsClosingAt=tick;run.closeStartedMillis=millis;ops.setDirty();
        }
        boolean finished=pulseComplete && (interrupt || due && millis-run.closeStartedMillis>=1000L*CLOSE_LEAD_SECONDS);
        if(platformDoors){
            try{
                boolean sealed=RailxPlatformDoors.command(level,run,!closing);
                if(pulseComplete && !sealed){
                    AutomaticDriving.state(ops,run,"DWELL","等待站台屏蔽门全部关严");return false;
                }
                if(finished)RailxPlatformDoors.release(level,run);
            }catch(IllegalStateException problem){
                AutomaticDriving.state(ops,run,"BLOCKED",problem.getMessage());return false;
            }
        }
        if(finished){
            run.stationaryDoorTicks=0;
            run.platformDoorControls=null;run.platformObstruction=false;
            run.doorsOpenedAt=null;run.doorsClosingAt=null;run.closeStartedMillis=null;
            run.leftCloseButton=false;run.rightCloseButton=false;ops.setDirty();
            return true;
        }
        if(!interrupt && !holdOpen)AutomaticDriving.state(ops,run,"DWELL",closing?"已发出关门指令，等待发车时刻和关门间隔":"已停车开门，等待发车条件");
        return false;
    }

    private static boolean selected(DoorHandle handle,DoorSide side){
        return switch(handle){
            case LEFT_OPEN,LEFT_CLOSE -> side==DoorSide.BOTH || side==DoorSide.LEFT;
            case RIGHT_OPEN,RIGHT_CLOSE -> side==DoorSide.BOTH || side==DoorSide.RIGHT;
        };
    }

    private static boolean set(RailwayOperations ops,RailwayOperations.Run run,Module module,boolean active){
        if(DoorControls.setPressed(module,active))return true;
        AutomaticDriving.state(ops,run,"BLOCKED","车门开关拒绝操作："+module.getName());
        return false;
    }
}

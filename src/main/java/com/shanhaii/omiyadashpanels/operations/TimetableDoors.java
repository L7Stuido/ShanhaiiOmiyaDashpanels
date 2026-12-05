package com.shanhaii.omiyadashpanels.operations;

import java.util.EnumMap;
import java.util.ArrayList;
import java.util.List;
import com.shanhaii.dashpanels.reverser.content.CouplingControls;
import com.shanhaii.dashpanels.reverser.content.DoorControls;
import com.shanhaii.dashpanels.reverser.content.DoorControls.DoorHandle;
import com.shanhaii.omiyadashpanels.operations.RailwayOperations.DoorSide;
import moth.boxxed.panels.api.module.Module;

/** Commands the transmitting desk. Trainline door mapping handles reversed vehicles. */
final class TimetableDoors {
    private static final int PULSE_TICKS=6;
    private static final int MINIMUM_OPEN_TICKS=20;

    private TimetableDoors() {}

    /** A completed closing pulse permits the timetable to advance. */
    static boolean update(RailwayOperations ops,RailwayOperations.Run run,List<Module> cab,
                          long tick,boolean interrupt,boolean reverse){
        DoorSide side=run.route.steps().get(run.step).doorSide();
        if(side==DoorSide.NONE)return true;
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
        boolean closing=interrupt || run.doorsClosingAt!=null || run.doorsOpenedAt!=null
                && tick-run.doorsOpenedAt>=MINIMUM_OPEN_TICKS && run.departureDue((long)ops.seconds());
        boolean finished=closing && run.doorsClosingAt!=null && tick-run.doorsClosingAt>=PULSE_TICKS;
        boolean openPulse=run.doorsOpenedAt==null || tick-run.doorsOpenedAt<PULSE_TICKS;
        List<Module> on=new ArrayList<>(),off=new ArrayList<>();
        for(var entry:handles.entrySet()){
            boolean active=switch(entry.getKey()){
                case LEFT_OPEN -> !closing && (openPulse || !handles.containsKey(DoorHandle.LEFT_CLOSE));
                case RIGHT_OPEN -> !closing && (openPulse || !handles.containsKey(DoorHandle.RIGHT_CLOSE));
                case LEFT_CLOSE,RIGHT_CLOSE -> closing && !finished;
            };
            for(var module:entry.getValue()){
                if(!CouplingControls.ready(module) || reverse && !DoorControls.hasReverseOutput(module,cab)){
                    AutomaticDriving.state(ops,run,"BLOCKED","车门开关未就绪或缺少反向配对："+module.getName());
                    return false;
                }
                (active?on:off).add(module);
            }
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
        if(finished){
            run.doorsOpenedAt=null;run.doorsClosingAt=null;
            run.leftCloseButton=false;run.rightCloseButton=false;ops.setDirty();
            return true;
        }
        if(closing && run.doorsClosingAt==null){run.doorsClosingAt=tick;ops.setDirty();}
        if(!interrupt)AutomaticDriving.state(ops,run,"DWELL",closing?"正在关门，等待开关复位":"已停车开门，等待发车条件");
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

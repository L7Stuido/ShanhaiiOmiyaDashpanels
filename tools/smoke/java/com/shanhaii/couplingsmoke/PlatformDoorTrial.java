package com.shanhaii.couplingsmoke;

import com.omiyaplus.railx.platform.*;
import com.omiyaplus.railx.platform.door.*;
import com.shanhaii.omiyadashpanels.operations.*;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.core.Direction;
import net.minecraft.world.entity.decoration.ArmorStand;
import java.util.*;

final class PlatformDoorTrial {
    private final ThreeStationTrial trial;
    private final DoorGroup chosen,opposite;
    private ArmorStand obstacle;
    private int pausedAt=-1,stop=-1;
    boolean finished;

    PlatformDoorTrial(ThreeStationTrial trial){
        this.trial=trial;
        chosen=platform(3);
        opposite=platform(-2);
    }

    private DoorGroup platform(int dx){
        var level=trial.level;
        var a=trial.pos(dx,0,49);var b=trial.pos(dx,0,63);
        var node=ThreeStationTrial.block("railxomiyaplus:platform_edge");
        level.setBlockAndUpdate(a,node);level.setBlockAndUpdate(b,node);
        var curve=new PlatformCurve(UUID.randomUUID(),a,b,Direction.SOUTH,Direction.NORTH,0,0);
        var platforms=PlatformData.get(level);
        platforms.put(curve);
        var g=new DoorGroup(UUID.randomUUID(),a,DoorConfig.DEFAULT);
        g.inputs.put(a,false);g.inputs.put(b,false);
        g.doors.addAll(DoorPaths.place(platforms.curves(),a,g.config));
        DoorData.get(level).put(g);
        return g;
    }

    void observe(GameTestHelper h,RailwayOperations.Run run,int tick){
        if(finished)return;
        if(stop<0 && run.platformDoorControls!=null && run.platformDoorControls.containsKey(chosen.id)){
            stop=run.step;
            h.assertTrue(!run.platformDoorControls.containsKey(opposite.id),"opposite platform stays closed");
        }
        if(stop<0)return;
        if(run.step!=stop){
            h.assertTrue(pausedAt>=0 && obstacle==null && chosen.doors.stream().allMatch(d->!d.motion.blocked && d.motion.phase==0)
                    && chosen.manual==-1,"released only after all RailX leaves closed");
            finished=true;System.out.println("PLATFORM_DOORS obstruction paused train, reopened, resumed and sealed");return;
        }
        h.assertTrue(!opposite.powered,"wrong side did not open");
        var door=chosen.doors.getFirst();
        if(pausedAt<0 && obstacle==null && door.motion.phase>.95){
            var boxes=DoorCollision.boxes(door,DoorAssets.model(door.model),0,true);
            var box=boxes.stream().max(Comparator.comparingDouble(b->b.getSize())).orElseThrow();
            var at=box.getCenter();
            obstacle=new ArmorStand(trial.level,at.x,box.minY,at.z);
            obstacle.setNoGravity(true);trial.level.addFreshEntity(obstacle);
        }
        if(run.paused && pausedAt<0){
            h.assertTrue(run.platformObstruction && run.doorsOpenedAt!=null,"RailX obstruction paused current timetable stop");
            pausedAt=tick;
        }
        if(pausedAt>=0 && obstacle!=null){
            h.assertTrue(run.paused && run.lastSpeed<.05,"holds train and stop until dispatcher resumes");
            if(tick-pausedAt>=40){
                h.assertTrue(chosen.powered && !door.motion.blocked,"opened obstructed screen door");
                obstacle.discard();obstacle=null;
                RailwayOperations.get(trial.level.getServer()).controlRun(run.id,"resume");
            }
        }
    }
}

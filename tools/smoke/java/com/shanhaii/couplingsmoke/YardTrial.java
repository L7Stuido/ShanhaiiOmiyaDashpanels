package com.shanhaii.couplingsmoke;
import com.google.gson.*;
import com.shanhaii.omiyadashpanels.operations.*;
import com.simibubi.create.Create;
import com.simibubi.create.content.trains.track.*;
import jp.omiyalab.omiyasignals.data.DispatchSavedData;
import jp.omiyalab.omiyasignals.model.*;
import net.createmod.catnip.data.Couple;
import net.minecraft.core.*;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.Vec3;
import net.minecraft.gametest.framework.*;
import net.neoforged.neoforge.gametest.*;
import java.util.*;

@GameTestHolder("yard_trial") @PrefixGameTestTemplate(false)
public class YardTrial extends ThreeStationTrial {
    final ThreeStationTrial shunter=new ThreeStationTrial(),trailer=new ThreeStationTrial();
    static final int YARD=20;
    boolean concurrent,diverged,carried,unhooked;
    int lastCount=-1,unchanged;
    String lastObservation="";
    @GameTest(template="empty",timeoutTicks=13500)
    public static void two_services_with_a_shunt(GameTestHelper h){
        if (Boolean.getBoolean("yardReload")) {
            verifySavedServices(h, 0);
            return;
        }
        var trial=new YardTrial();trial.level=h.getLevel();trial.build();
        h.runAfterDelay(45,()->{trial.startServices();h.runAfterDelay(45,()->{trial.enableAutomatic();trial.shunter.enableAutomatic();
            if(Boolean.getBoolean("yardStartSave")){trial.level.getServer().saveEverything(true,true,true);h.succeed();}
            else trial.observe(h,0);});});
    }
    static void verifySavedServices(GameTestHelper helper, int tick) {
        var operations = RailwayOperations.get(helper.getLevel().getServer());
        var passenger = operations.runs().stream().filter(run -> run.trainNumber.equals("T03")).findFirst();
        var freight = operations.runs().stream().filter(run -> run.trainNumber.equals("Y04")).findFirst();
        if (passenger.isPresent() && freight.isPresent()) {
            var t = passenger.get();
            var y = freight.get();
            if (tick % 200 == 0)
                System.out.println("YARD_RELOAD " + tick + " T03 " + t.actual.size() + " " + t.reason + " Y04 " + y.actual.size() + " " + y.reason);
            if (t.state.equals("COMPLETE") && y.state.equals("COMPLETE")) {
                helper.assertTrue(t.actual.size() == 34 && y.actual.size() == 5, "both service histories must survive");
                helper.succeed();
                return;
            }
        } else if (tick > 1000) {
            helper.fail("saved services missing");
            return;
        }
        helper.runAfterDelay(10, () -> verifySavedServices(helper, tick + 10));
    }
    @Override void build(){
        STOPS[1]=24;super.build();
        var track=block("create:track").setValue(TrackBlock.SHAPE,TrackShape.ZO);
        for(int z=-28;z<=148;z++){
            for(int x=YARD-X-2;x<=YARD-X+2;x++)level.setBlockAndUpdate(pos(x,-1,z),Blocks.STONE.defaultBlockState());
            level.setBlockAndUpdate(pos(YARD-X,0,z),track);
            if(z>=88&&z<=104)for(int x=3;x<=6;x++)level.setBlockAndUpdate(pos(YARD-X+x,0,z),x==3?Blocks.YELLOW_CONCRETE.defaultBlockState():Blocks.SMOOTH_STONE.defaultBlockState());
        }
        var a=pos(0,0,47);var b=pos(YARD-X,0,80);
        var state=track.setValue(TrackBlock.HAS_BE,true);
        level.setBlockAndUpdate(a,state);level.setBlockAndUpdate(b,state);
        var rail=(ITrackBlock)state.getBlock();var along=new Vec3(0,0,1);var back=along.scale(-1);var up=new Vec3(0,1,0);
        var bend=new BezierConnection(Couple.create(a,b),Couple.create(rail.getCurveStart(level,a,state,along),rail.getCurveStart(level,b,state,back)),
                Couple.create(along,back),Couple.create(up,up),true,false,TrackMaterial.ANDESITE);
        ((TrackBlockEntity)level.getBlockEntity(a)).addConnection(bend);
        ((TrackBlockEntity)level.getBlockEntity(b)).addConnection(bend.secondary());
    }
    @Override OperationalPathfinder.Point point(int z,int dir){return pointAt(z>=90?YARD:X,z,dir);}
    void startServices(){
        cycleService=true;publish();assemble();
        var data=DispatchSavedData.get(level.getServer());
        for(var s:new ArrayList<>(data.stations())){
            boolean central=s.name().equals("中央");boolean north=s.name().equals("北港");
            if(central||north)data.putStation(new StationZone(s.id(),s.name(),s.color(),s.group(),s.dimension(),List.of(),
                    central?X-4:YARD-4,central?21:84,YARD+7,central?82:115,s.approaches(),s.tracks()));
        }
        shunter.level=level;shunter.number="Y04";shunter.trackX=YARD;shunter.spawnZ=20;
        shunter.hookDirection=Direction.NORTH;shunter.assemble();
        trailer.level=level;trailer.number="Y04附车";trailer.trackX=YARD;trailer.spawnZ=9;
        trailer.hookDirection=Direction.SOUTH;trailer.lead=false;trailer.assemble();
        var firstEnd=VehicleEnds.resolve(level,shunter.endId);var lastEnd=VehicleEnds.resolve(level,trailer.endId);
        // The two vehicles start with their knuckles presented at contact.
        MechanicalCoupling.get().prepare(firstEnd,lastEnd);
        System.out.println("YARD_START unpaired="+(!MechanicalCoupling.get().paired(firstEnd,lastEnd))+" initial gap="+MechanicalCoupling.get().distance(firstEnd,lastEnd));
        shunter.stations.put("南岸调车线",stations.get("南岸"));shunter.stations.put("中央调车线",stations.get("中央"));
        var steps=new JsonArray();var start=shunter.point(20,1);
        steps.add(shunter.step("ORIGIN","南岸调车线",start));
        String[] actions={"ATTACH","STOP","DETACH","TERMINATE"};
        String[] names={"本务连挂","中央调车线","本务解挂","中央调车线"};
        int[] coords={20,36,36,36};boolean reverse=false;int dir=1;
        for(int i=0;i<coords.length;i++){
            if(reverse)dir=-dir;
            var end=shunter.point(coords[i],dir);
            var path=OperationalPathfinder.find(start,end,reverse,false,true,127).points();
            for(int j=0;j<path.size();j++){
                var w=path.get(j);boolean last=j==path.size()-1;
                var row=shunter.step(last?actions[i]:"PASS",last?names[i]:"",new OperationalPathfinder.Point(w.edgeId(),w.fromNodeId(),w.position()));
                row.addProperty("speedLimit",8);
                if(row.get("action").getAsString().equals("STOP"))row.addProperty("minimumDwell",0);
                if(last&&(actions[i].equals("ATTACH")||actions[i].equals("DETACH"))){
                    row.addProperty("minimumDwell",144);row.addProperty("vehicleEndId",shunter.endId.toString());row.addProperty("targetEndId",trailer.endId.toString());
                }
                steps.add(row);
            }
            start=end;reverse=actions[i].equals("REVERSE");
        }
        shunter.publishSteps("南岸调车线 · 双节连解挂",steps,1);
    }
    static boolean hosePaired(VehicleEnds.End a,VehicleEnds.End b){
        try{return PneumaticAutomation.paired(a,b);}catch(ReflectiveOperationException e){throw new IllegalStateException(e);}
    }
    void observe(GameTestHelper h,int tick){
        var ops=RailwayOperations.get(level.getServer());
        for(var r:ops.runs()){if(r.trainNumber.equals(number))run=r;if(r.trainNumber.equals(shunter.number))shunter.run=r;}
        if(run==null||shunter.run==null){if(tick>100){h.fail("both services were not acquired");return;}h.runAfterDelay(5,()->observe(h,tick+5));return;}
        var y=shunter.run;
        var a=VehicleEnds.resolve(level,shunter.endId);var b=VehicleEnds.resolve(level,trailer.endId);
        var mech=MechanicalCoupling.get();
        var mainPos=train.logicalPose().position();var sh=shunter.train.logicalPose().position();var tr=trailer.train.logicalPose().position();
        if(run.vehicle!=null&&y.vehicle!=null&&!run.state.equals("COMPLETE")&&!y.state.equals("COMPLETE"))concurrent=true;
        if(mainPos.z()>94&&Math.abs(mainPos.x()-YARD-.5)<2)diverged=true;
        if(mech.secured(a,b)&&hosePaired(a,b)&&tr.z()>24)carried=true;
        if(carried&&!mech.paired(a,b)&&!hosePaired(a,b))unhooked=true;
        String why=y.state.equals("RUNNING")?"":y.reason;
        String state=run.step+" "+run.state+" / "+y.cycle+" "+y.step+" "+y.state+" "+y.operationStage+" "+why;
        if(!state.equals(lastObservation)||tick%200==0){
            if(run.state.equals("BLOCKED") && tick%200==0)System.out.println("YARD_SWITCH "+DispatchSavedData.get(level.getServer()).switchRoutes()+" signal="+jp.omiyalab.omiyasignals.compat.PhysicalSignalBridge.sample(level,cab.getParentPos()));
            System.out.printf(Locale.ROOT,"YARD t=%d T03=(%.1f,%.1f) %s; Y04=%.2f wagon=%.2f gap=%.2f BC=%.1f/%.1f %s%n",tick,mainPos.x(),mainPos.z(),run.reason,sh.z(),tr.z(),mech.distance(a,b),a.pressure("BC"),b.pressure("BC"),state);
            if(tick%200==0)for(var car:List.of(this,shunter,trailer))System.out.println("YARD_CAB "+car.number+" "+com.shanhaii.dashpanels.reverser.traction.PhysicalTraction.status(car.cab)+" "+com.shanhaii.dashpanels.reverser.traction.PhysicalTraction.pressures(car.train));
            lastObservation=state;
        }
        int count=run.actual.size()+y.actual.size();
        if(count!=lastCount){lastCount=count;unchanged=tick;}
        if(run.state.equals("COMPLETE")&&y.state.equals("COMPLETE")){
            h.assertTrue(concurrent&&diverged&&carried&&unhooked&&run.cycle==1,"missing measured concurrent/turnout/coupled travel/detach/second cycle");
            level.getServer().saveEverything(true,true,true);
            System.out.println("YARD_COMPLETE "+run.actual.size()+" "+y.actual.size());h.succeed();return;
        }
        if(tick-unchanged>1500 || tick>13000){level.getServer().saveEverything(true,true,true);h.fail(state+" / "+run.reason);return;}
        h.runAfterDelay(5,()->observe(h,tick+5));
    }
}

package com.shanhaii.couplingsmoke;

import com.google.gson.JsonArray;
import com.shanhaii.dashpanels.reverser.content.CouplingControls;
import com.shanhaii.dashpanels.reverser.content.CouplingPanels;
import com.shanhaii.dashpanels.reverser.content.TrainControlModule;
import com.shanhaii.dashpanels.reverser.content.TrainControlNetwork;
import com.shanhaii.omiyadashpanels.instrument.Instrument;
import com.shanhaii.omiyadashpanels.instrument.Instrument.Template;
import com.shanhaii.omiyadashpanels.instrument.InstrumentPack;
import com.shanhaii.omiyadashpanels.instrument.Instruments.Control;
import com.shanhaii.omiyadashpanels.instrument.Workshop;
import com.shanhaii.omiyadashpanels.operations.*;
import jp.omiyalab.omiyasignals.data.DispatchSavedData;
import jp.omiyalab.omiyasignals.model.StationZone;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.*;
import net.neoforged.neoforge.gametest.*;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.util.*;

/** Two powered cabs, four scheduled duties, no switch changes after starting. */
@GameTestHolder("yard_trial")
@PrefixGameTestTemplate(false)
public class CouplingScheduleTrial extends AtsCouplingTrial {
    private boolean movedTogether,splitScheduled;
    private Control leadMode, partnerMode, modeButton, partnerLever;

    @GameTest(template="empty",timeoutTicks=2400)
    public static void mixed_numbers_and_independent_departures(GameTestHelper helper){
        var trial=new CouplingScheduleTrial();
        trial.h=helper;
        trial.b.level=trial.a.level=helper.getLevel();
        trial.b.build();
        helper.runAfterDelay(45,trial::place);
    }

    @Override void place(){
        var level=h.getLevel();
        b.spawnZ=20;
        b.hookDirection=Direction.NORTH;
        b.number="Y04";
        a.spawnZ=9;
        a.hookDirection=Direction.SOUTH;
        a.lead=false;
        a.number="W";
        var data=DispatchSavedData.get(level.getServer());
        var stop=UUID.randomUUID();
        data.putStation(new StationZone(station,"甲","#558899","","minecraft:overworld",List.of(),
                0,1,29,15,List.of(),List.of()));
        data.putStation(new StationZone(stop,"乙","#558899","","minecraft:overworld",List.of(),
                0,33,29,52,List.of(),List.of()));
        b.stations.put("甲",station);
        b.stations.put("乙",stop);
        b.assemble();
        a.assemble();
        installInstruments();
        b.cab.trainName.set("甲车");
        a.cab.trainName.set("乙车");
        var lead=VehicleEnds.resolve(level,b.endId);
        var partner=VehicleEnds.resolve(level,a.endId);
        MechanicalCoupling.get().prepare(lead,partner);
        var steps=new JsonArray();
        steps.add(b.step("ORIGIN","甲",b.point(20,1)));
        work(steps,"ATTACH",20);
        steps.add(b.step("TERMINATE","甲",b.point(20,1)));
        b.publishSteps("本务连挂",steps,1);
        dispatchPartner();
        h.runAfterDelay(45,()->{
            b.enableAutomatic();
            a.signalChannel(a.cab.getParentPos().north(2),"switch");
            a.enableAutomatic();
            observe(0,lead,partner);
        });
    }

    private Control control(TrainControlModule cab, Template template, String name, int x, boolean spring) {
        var spec = new Instrument();
        spec.template = template;
        spec.width = spec.height = 1;
        spec.spring = spring;
        spec.sound = "";
        var model = """
                {"elements":[{"type":"cube","from":[0,0,0],"to":[1,1,1]}]}
                """;
        var module = (Control) CouplingSmoke.module(cab.parentBlockEntity, Workshop.type(template), name, x);
        try {
            module.instrument().bind(InstrumentPack.create(spec, model.getBytes(StandardCharsets.UTF_8)));
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        return module;
    }

    private void installInstruments() {
        leadMode = control(b.cab, Template.SWITCH, "本务开关", 15, false);
        partnerMode = control(a.cab, Template.SWITCH, "本务开关", 15, false);
        modeButton = control(a.cab, Template.BUTTON, "重聯按钮", 16, false);
        var spring = control(a.cab, Template.LEVER, "弹簧手柄", 17, true);
        var leadLever = control(b.cab, Template.LEVER, "重联辅助手柄", 18, false);
        partnerLever = control(a.cab, Template.LEVER, "重联辅助手柄", 18, false);
        leadMode.change(0, 1);
        modeButton.change(0, 1);
        spring.change(0, 2);
        leadLever.change(0, 3);
        h.assertTrue(modeButton.getAnalog() == 15 && spring.position() == 2, "momentary commands active");
        for (var module : List.of(leadMode, modeButton, spring, leadLever)) CouplingControls.release(module);
        h.assertTrue(modeButton.getAnalog() == 0 && spring.position() == 0, "momentary commands released");
        h.assertTrue(leadMode.getAnalog() == 15 && leadLever.position() == 3, "latching controls retained");
    }

    private void verifyModes() {
        var selectors = TrainControlNetwork.view(h.getLevel(), a.cab).modeSelectors();
        h.assertTrue(selectors.containsAll(List.of(leadMode, partnerMode, modeButton)), "local mode selectors");
        h.assertTrue(leadMode.getAnalog() == 15 && partnerMode.getAnalog() == 0, "independent mode switches");
        h.assertTrue(!selectors.contains(partnerLever) && partnerLever.position() == 3, "remote lever follows lead");
    }

    private void work(JsonArray steps,String action,int z){
        var row=b.step(action,action,b.point(z,1));
        row.addProperty("vehicleEndId",b.endId.toString());
        row.addProperty("targetEndId",a.endId.toString());
        row.addProperty("minimumDwell",144);
        row.addProperty("speedLimit",8);
        steps.add(row);
    }

    private void dispatchPartner(){
        var steps=new JsonArray();
        steps.add(b.step("ORIGIN","甲",b.point(20,1)));
        var stop=b.step("STOP","乙",b.point(36,1));
        stop.addProperty("minimumDwell",0);
        stop.addProperty("speedLimit",8);
        steps.add(stop);
        work(steps,"DETACH",36);
        steps.add(b.step("TERMINATE","乙",b.point(36,1)));
        b.publishSteps("借用被挂车车次",steps,1,a.number,1350,a.train.getUniqueId());
    }

    private void depart(String number,int start,int end,int sign){
        var steps=new JsonArray();
        steps.add(b.step("ORIGIN","乙",b.point(start,sign)));
        steps.add(b.step("TERMINATE","甲",b.point(end,sign)));
        b.publishSteps("独立发车"+number,steps,1,number,180,null);
    }

    private void observe(int tick,VehicleEnds.End lead,VehicleEnds.End partner){
        var runs=RailwayOperations.get(h.getLevel().getServer()).runs();
        var mech=MechanicalCoupling.get();
        boolean hose;
        try {hose=PneumaticAutomation.paired(lead,partner);}
        catch(ReflectiveOperationException e){throw new IllegalStateException(e);}
        var completed=runs.stream().filter(t->t.state.equals("COMPLETE")).toList();
        if(tick%200==0)System.out.println("MIXED_MU "+tick+" "+runs.stream()
                .map(run->run.trainNumber+" "+run.step+" "+run.state+" "+run.reason).toList());
        for(var run:runs)if(run.trainNumber.equals(a.number) && run.controller!=null && hose && run.lastSpeed>.5){
            h.assertTrue(completed.size()==1 && mech.secured(lead,partner) && lead.port().linkedEndpoint()!=null,
                    "the attaching duty finished with both vehicles secured");
            h.assertTrue(run.vehicle.equals(lead.body()) && b.cab.trainNumber.get().equals(a.number)
                    && a.cab.trainNumber.get().equals(a.number),"whole consist runs W from the lead");
            h.assertTrue(b.cab.status()==TrainControlModule.TRANSMITTING && a.cab.status()==TrainControlModule.RECEIVING,
                    "only the attaching desk transmits");
            verifyModes();
            if (!movedTogether) {
                var snapshot = VehicleEnds.snapshot(h.getLevel().getServer());
                for (var end : List.of(lead, partner)) {
                    var row = snapshot.asList().stream().map(value -> value.getAsJsonObject())
                            .filter(value -> end.id().toString().equals(value.get("id").getAsString())).findFirst().orElseThrow();
                    h.assertTrue(row.get("localTrainNumber").getAsString().equals(end == lead ? b.number : a.number)
                            && row.get("vehicleName").getAsString().equals(end == lead ? "甲车" : "乙车"),
                            "end retains original number and name during temporary duty W");
                    h.assertTrue(row.get("position").getAsString().equals(net.minecraft.core.BlockPos.containing(
                            CouplingPanels.worldPoint(end.port().module())).toShortString()), "world space socket");
                }
                System.out.println("END_IDENTITIES_OK Y04 / W");
            }
            movedTogether=true;
        }
        if(completed.size()==2 && !splitScheduled){
            h.assertTrue(movedTogether && !hose && !mech.paired(lead,partner) && lead.port().linkedEndpoint()==null,
                    "verified W departure and release");
            h.assertTrue(b.cab.trainNumber.get().equals(b.number) && a.cab.trainNumber.get().equals(a.number),"restored numbers");
            h.assertTrue(leadMode.getAnalog() == 15 && partnerMode.getAnalog() == 0 && partnerLever.position() == 3,
                    "local modes and lever positions retained after split");
            depart(b.number,36,55,1);
            depart(a.number,25,5,-1);
            splitScheduled=true;
        }
        if(completed.size()==4){
            h.assertTrue(b.train.logicalPose().position().z()>54 && a.train.logicalPose().position().z()<7,"independent departures");
            h.assertTrue(completed.stream().anyMatch(r->a.number.equals(r.trainNumber) && partner.body().equals(r.vehicle)),
                    "partner took its own duty");
            System.out.println("INDEPENDENT_DEPARTURES_OK tick="+tick+" lead="+b.train.logicalPose().position().z()
                    +" partner="+a.train.logicalPose().position().z());
            h.succeed();
            return;
        }
        h.assertTrue(tick<2100,"mixed duties did not finish");
        h.runAfterDelay(1,()->observe(tick+1,lead,partner));
    }
}

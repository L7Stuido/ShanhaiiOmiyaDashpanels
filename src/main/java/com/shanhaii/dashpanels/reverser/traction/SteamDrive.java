package com.shanhaii.dashpanels.reverser.traction;

import com.shanhaii.dashpanels.reverser.content.*;
import com.shanhaii.omiyadashpanels.api.SteamAccess;
import com.shanhaii.omiyadashpanels.controls.ControlSessions;
import com.shanhaii.omiyadashpanels.instrument.Instruments;
import dev.ryanhcode.sable.Sable;
import dev.ryanhcode.sable.sublevel.ServerSubLevel;
import moth.boxxed.panels.api.module.Module;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;

import java.util.*;

import static com.shanhaii.omiyadashpanels.api.SteamAccess.Reading.*;

public final class SteamDrive {
    private static final List<String> OUTPUTS=List.of("steam_drain","steam_safety","steam_inject","steam_exhaust");
    private static final Set<String> FIREMAN=Set.of("STEAM_COAL","STEAM_INJECT","STEAM_BLOWER","STEAM_FEED",
            "STEAM_VALVE_4","STEAM_VALVE_5","STEAM_VALVE_6");
    private final SteamPlant plant=new SteamPlant();
    private int firemanSeat;
    private long firemanTick = Long.MIN_VALUE;

    static boolean automaticFiring(boolean active, boolean helper, boolean automatic, boolean direct) {
        return active && !helper && (!automatic || direct);
    }

    public int automaticSeat(long tick) {
        return tick==firemanTick ? firemanSeat : 0;
    }
    private net.minecraft.core.BlockPos station;
    private boolean handback, automatic, lostDriver, hadDriver, manualFire;
    public String mode() {
        if (automatic) return reading("STEAM_AUTO") > 0 ? "自动接管" : "自动请求";
        if (handback) return "关汽后 W/S 确认";
        if (plant.level <= .12) return "低水位停汽";
        return manualFire ? "人工司炉" : "自动司炉";
    }
    private UUID tenderId;
    private double regulator, travel, speed;
    private int lastDirection;
    private float[] samples = new float[SteamAccess.Reading.values().length];

    public void load(CompoundTag tag) {
        plant.load(tag.getCompound("steam"));
        firemanSeat=tag.getInt("fireman_seat");
        tenderId=tag.hasUUID("steam_partner")?tag.getUUID("steam_partner"):null;
        handback=tag.getBoolean("steam_handback");
        double u=tag.getDouble("steam_travel");
        travel=Double.isFinite(u)?Math.clamp(u,-1,1):0;
        lastDirection=(int)Math.signum(travel);
    }

    public void save(CompoundTag tag) {
        tag.put("steam",plant.save());
        tag.putInt("fireman_seat",firemanSeat);
        if(tenderId!=null)tag.putUUID("steam_partner",tenderId);
        tag.putBoolean("steam_handback",handback||automatic);
        tag.putDouble("steam_travel",travel);
    }

    public List<String> outputs(){return OUTPUTS;}
    public int output(String name) {
        return switch(name) {
            case "steam_drain" -> (int)samples[STEAM_DRAIN.ordinal()]*15;
            case "steam_inject" -> (int)samples[STEAM_INJECT.ordinal()]*15;
            case "steam_safety" -> (int)samples[STEAM_SAFETY.ordinal()]*15;
            case "steam_exhaust" -> Math.round(samples[STEAM_EXHAUST.ordinal()]*15);
            default -> 0;
        };
    }
    public double reading(String name){
        if(!name.startsWith("STEAM_"))return Double.NaN;
        try{return samples[SteamAccess.Reading.valueOf(name).ordinal()];}
        catch(IllegalArgumentException ex){return Double.NaN;}
    }
    public double fireKg() { return plant.fire; }

    public static boolean firemanControl(Module module) {
        return module instanceof Instruments.Control control && FIREMAN.contains(channel(control));
    }

    public boolean assistant(ServerPlayer p,ServerSubLevel body){
        var seat=p.getVehicle();
        return firemanSeat>0 && seat!=null && seat.getPersistentData().getInt("OmiyaSeatIndex")==firemanSeat
                && p.isAlive() && !p.isSpectator() && station != null
                && station.equals(ControlSessions.crewAnchor(p))
                && Sable.HELPER.getContaining(p.serverLevel(),station)==body;
    }

    private static String channel(Instruments.Control m){
        var channels=m.instrument().definition.channels;
        return channels.isEmpty()?"":channels.getFirst().name;
    }

    /** Called on server input edges, repeats, and releases. */
    public static boolean input(Instruments.Control control,ServerPlayer player,int increment,boolean held,boolean mouse) {
        String key=channel(control);
        if(!key.startsWith("STEAM_"))return false;
        if(!(CouplingPanels.body(control) instanceof ServerSubLevel body))return true;
        for(var panel:CouplingPanels.loaded(player.serverLevel())){
            for(var m:panel.getModules().values()){
                if(!(m instanceof TrainControlModule desk)||!desk.traction().steam()||CouplingPanels.body(m)!=body)continue;
                var engine=desk.steam;
                boolean helper=engine.assistant(player,body);
                boolean driver=ControlSessions.authorizesPanel(player,desk);
                boolean assigned=FIREMAN.contains(key);
                if (assigned && !helper || !assigned && !driver) return true;
                if((desk.automatic()||engine.automatic)&&!key.equals("STEAM_WHISTLE"))return true;
                if(key.equals("STEAM_REGULATOR")){
                    if(!engine.handback || increment<0)
                        engine.regulator=Math.clamp(engine.regulator+increment*.025,0,1);
                    control.steamPosition(engine.regulator);
                }else if(key.equals("STEAM_REVERSER")){
                    if(increment!=0)engine.shift(increment);
                    control.steamPosition(.5+.5*engine.travel);
                }else if(key.equals("STEAM_WHISTLE")||key.equals("STEAM_COAL")){
                    if(mouse)control.change(0,1);
                    else control.steamPosition(held?1:0);
                }else if(held)control.change(0,control.getAnalog()==0?1:0);
                return true;
            }
        }
        return true;
    }

    private void shift(int step){
        double next=Math.round(Math.clamp(travel+step*.025,-1,1)*40)/40d;
        int direction=(int)Math.signum(next);
        if(direction!=0 && direction!=lastDirection && (regulator>0 || Math.abs(speed)>.05))return;
        if(direction!=0)lastDirection=direction;
        travel=next;
        if(handback && regulator==0 && direction!=0)handback=false;
    }

    private CouplingSocketModule tender(ServerLevel level,ServerSubLevel loco) {
        var connected=TrainDynamicsSampler.connectedBodies(level,loco);
        CouplingSocketModule match=null;
        boolean ambiguous=false;
        for(var panel:CouplingPanels.loaded(level)){
            for(var module:panel.getModules().values()){
                if(!(module instanceof CouplingSocketModule socket)||socket.tender==null)continue;
                var body=CouplingPanels.body(socket);
                if(body==loco||!connected.contains(body))continue;
                if(body.getUniqueId().equals(tenderId))return socket;
                if(match!=null)ambiguous=true;
                match=socket;
            }
        }
        if (ambiguous) return null;
        tenderId=match==null?null:CouplingPanels.body(match).getUniqueId();
        return match;
    }

    double request(){return handback || lostDriver ? 0 : regulator;}
    public int direction(){return (int)Math.signum(travel);}
    boolean unattended(){return lostDriver;}
    double effort(){return plant.force;}

    void tick(ServerLevel level,TrainControlModule c,ServerSubLevel body,List<Module> modules,
              double velocity,double weather,boolean active,boolean direct,int autoDirection,double autoPower,
              PhysicalTraction.Pressure air,double mr,double auxiliary) {
        speed=velocity;
        var cab = PhysicalTraction.cab(c);
        station = cab == null ? null : cab.seat;
        boolean driver=level.players().stream().anyMatch(p->ControlSessions.authorizesPanel(p,c));
        boolean helper=level.players().stream().anyMatch(p->assistant(p,body));
        manualFire=helper;
        firemanTick = automaticFiring(active,helper,c.automatic(),direct) ? level.getGameTime() : Long.MIN_VALUE;
        boolean transition=automatic!=c.automatic();
        if(transition){
            regulator=0;
            handback=!c.automatic();
            automatic=c.automatic();
        }
        if(!automatic && hadDriver && !driver)lostDriver=true;
        if(driver || automatic)lostDriver=false;
        hadDriver=driver;
        if(!active || !driver)regulator=0;
        double opening=automatic?(direct?Math.clamp(autoPower,0,1):0):request();
        if(c.emergency()||c.protection.cutTraction()||!active)opening=0;
        double shown=travel;
        if(automatic && direct && autoDirection!=0){
            shown=autoDirection*Math.clamp(1-Math.abs(speed)/32,.28,1);
            lastDirection=autoDirection;
            travel=shown;
        }
        boolean whistle=false,drain=false,shovel=false,inject=false,blower=false;
        for(var m:modules){
            if(!(m instanceof Instruments.Control ctl)||CouplingPanels.body(m)!=body)continue;
            String id=channel(ctl);
            if(!id.startsWith("STEAM_"))continue;
            if (!ctl.lever() && (transition || (FIREMAN.contains(id) ? !helper : !driver))) ctl.steamPosition(0);
            boolean on=ctl.getAnalog()>0;
            switch(id){
                case "STEAM_REGULATOR" -> ctl.steamPosition(automatic?opening:regulator);
                case "STEAM_REVERSER" -> ctl.steamPosition(.5+.5*shown);
                case "STEAM_WHISTLE" -> whistle=on;
                case "STEAM_DRAIN" -> drain=on;
                case "STEAM_COAL" -> shovel=on;
                case "STEAM_INJECT","STEAM_FEED" -> inject|=on;
                case "STEAM_BLOWER" -> blower=on;
            }
        }
        var socket=tender(level,body);
        var tank=socket==null?plant.onboard:socket.tender;
        if(!automatic){
            double grip=plant.adhesiveT*9.81*c.traction().adhesion()*weather;
            plant.step(new SteamPlant.Inputs(opening,shown,speed,grip,whistle,drain,!helper,shovel,inject,blower),tank,.05);
            if(socket!=null)socket.parentBlockEntity.setChanged();
            c.parentBlockEntity.setChanged();
        }else drain=opening>0&&Math.abs(speed)<1.5;
        int before=outputMask();
        samples=new float[SteamAccess.Reading.values().length];
        set(STEAM_TRAVEL,shown);
        set(STEAM_THROTTLE,opening);
        set(STEAM_EXHAUST,automatic?opening:plant.exhaust);
        set(STEAM_SLIP_MPS,automatic?0:plant.slip);
        set(STEAM_BOILER,plant.pressure);
        set(STEAM_CYLINDER,automatic?plant.pressure*opening:plant.cylinder);
        set(STEAM_FIRE,plant.fire/plant.fireCapacityKg);
        set(STEAM_WATER,plant.level);
        set(STEAM_CUTOFF,plant.maxCutoff*Math.abs(shown));
        set(STEAM_COAL_KG,tank.coal);
        set(STEAM_WATER_KG,tank.water);
        set(STEAM_SAFETY,!automatic&&plant.safety?1:0);
        set(STEAM_INJECT,!automatic&&plant.injecting?1:0);
        set(STEAM_BLOWER,blower?1:0);
        set(STEAM_COAL,shovel?1:0);
        set(STEAM_DRAIN,drain?1:0);
        set(STEAM_WHISTLE,whistle?1:0);
        set(STEAM_AUTO,automatic&&direct&&active?1:0);
        set(STEAM_AUTO_REQUEST,automatic?1:0);
        set(STEAM_SPEED,Math.abs(speed)*3.6);
        set(STEAM_MANIFOLD,plant.pressure);
        set(STEAM_FEED_KPA,!automatic && plant.injecting ? plant.pressure : 0);
        set(STEAM_AUX,auxiliary);
        set(STEAM_ER,air.bp());
        set(STEAM_MR,mr);
        set(STEAM_BP,air.bp());
        set(STEAM_BC,air.bc());
        set(STEAM_IBC,air.ibc());
        if(before!=outputMask())CouplingPanels.sync(c);
        SteamAccess.publish(level,body,c.getParentPos(),CouplingPanels.worldPoint(c),samples);
    }

    private int outputMask(){
        int result=0;
        for(String key:OUTPUTS)result=result*16+output(key);
        return result;
    }
    private void set(SteamAccess.Reading reading,double value){samples[reading.ordinal()]=(float)value;}
}

package com.shanhaii.couplingsmoke;

import com.shanhaii.dashpanels.reverser.content.*;
import com.shanhaii.dashpanels.reverser.index.ReverserModules;
import com.shanhaii.dashpanels.reverser.traction.*;
import net.minecraft.gametest.framework.*;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.neoforged.neoforge.gametest.*;
import io.netty.buffer.Unpooled;
import java.util.UUID;
import static com.shanhaii.couplingsmoke.CouplingExtensionsSmoke.check;

@GameTestHolder("coupling_smoke") @PrefixGameTestTemplate(false)
public class TractionSmoke {
    @GameTest(template="empty",timeoutTicks=100)
    public static void simulation_mode_legacy_and_network(GameTestHelper h){
        var old=TractionSettings.DEFAULT.save();old.remove("mode");
        old.putBoolean("enabled",true);check(TractionSettings.load(old).mode()==TractionSettings.Mode.FULL,"legacy enabled migrates to FULL");
        old.putBoolean("enabled",false);check(TractionSettings.load(old).mode()==TractionSettings.Mode.NONE,"legacy disabled migrates to NONE");
        old.putString("mode","unknown-future-mode");old.putBoolean("enabled",true);
        check(TractionSettings.load(old).mode()==TractionSettings.Mode.NONE,"unknown explicit mode never silently takes over traction");
        for(var mode:TractionSettings.Mode.values()){
            var settings=TractionSettings.DEFAULT.withMode(mode);
            check(settings.equals(TractionSettings.load(settings.save())),"mode settings NBT: "+mode);
            var controller=ReverserModules.TRAIN_CONTROL.get().create(0,0);controller.traction(settings);
            var tag=new CompoundTag();controller.saveData(tag,h.getLevel().registryAccess());
            var restored=ReverserModules.TRAIN_CONTROL.get().create(0,0);restored.loadData(tag,h.getLevel().registryAccess());
            check(restored.traction().equals(settings),"native module save restores mode: "+mode);
            var packet=new TractionPackets.Data(UUID.randomUUID(),1,true,true,settings,TrainControlModule.VehicleParameters.DEFAULT,
                    PhysicalTraction.Status.EMPTY,"",java.util.List.of(),"气压就绪",java.util.List.of("small_l_air · 单阀主机 · BC 12.375 kPa"));
            var buf=new RegistryFriendlyByteBuf(Unpooled.buffer(),h.getLevel().registryAccess());
            try{TractionPackets.Data.CODEC.encode(buf,packet);check(packet.equals(TractionPackets.Data.CODEC.decode(buf))&&!buf.isReadable(),"mode and pressure equipment packet: "+mode);}finally{buf.release();}
        }
        h.succeed();
    }
    @GameTest(template="empty",timeoutTicks=100)
    public static void motor_audio_effort_and_profiles(GameTestHelper h)throws Exception{
        var p=TractionSettings.DEFAULT;
        for(double massT:new double[]{.0075,.5,120}){
            double usable=Math.min(p.forceKN(),massT*9.81*p.adhesion());
            var s=new PhysicalTraction.Status(massT,20,0,0,0,500,usable*.5,0,2,2,"","north");
            double load=TractionAudioModel.effort(p,s,9.81,1,1);
            check(Math.abs(load-Math.sqrt(.5))<1e-9,"usable effort remains audible at every Sable mass");
            check(TractionAudioModel.effort(p,s,9.81,1,0)==0,"power-off overrides stale positive force telemetry");
        }
        for(int profile=0;profile<6;profile++)for(int speed=0;speed<=180;speed++){
            var powered=TractionAudioModel.frame(profile,speed,.7,0);var coasting=TractionAudioModel.frame(profile,speed,0,1);
            for(var layer:java.util.List.of(powered.wheel(),powered.power(),powered.sync(),powered.wind()))check(Double.isFinite(layer.pitch())&&layer.pitch()>=.5&&layer.pitch()<=2&&layer.gain()>=0&&layer.gain()<=1,"safe pitch and gain over complete speed sweep");
            if(profile<4){check(coasting.power().gain()==0&&coasting.sync().gain()==0,"air brake never pretends to regenerate");if(speed>3)check(coasting.wheel().gain()>0,"motor gears remain audible during deceleration");}
            if(profile==5)check(powered.wheel().gain()+powered.power().gain()+powered.sync().gain()+powered.wind().gain()==0,"silent profile includes wind");
            if((profile==2||profile==3)&&speed<30)check(powered.power().gain()>powered.wheel().gain()*2,"AC carrier is audible above gear bed");
        }
        var gto=TractionAudioModel.frame(2,0,1,0);var igbt=TractionAudioModel.frame(3,0,1,0);
        check(TractionAudioModel.frame(2,5,1,0).power().pitch()>gto.power().pitch(),"GTO starting notes advance");
        check(TractionAudioModel.frame(3,5,1,0).power().pitch()>igbt.power().pitch(),"IGBT sweep advances");
        check(TractionAudioModel.frame(2,60,1,0).sync().gain()>0&&TractionAudioModel.frame(3,70,1,0).sync().gain()>0,"high-speed pulse layers engage");
        var csv=new StringBuilder("profile,time,speed,load,brake,wheel_pitch,wheel_gain,power_pitch,power_gain,sync_pitch,sync_gain,wind_pitch,wind_gain\n");
        for(int profile=0;profile<5;profile++){var envelope=new TractionAudioEnvelope();for(int tick=0;tick<500;tick++){
            double time=tick*.05,speed=time<15?time*7:(25-time)*10.5,load=time<15?.8:0,brake=time>=18?.6:0;
            var frame=envelope.step(profile,speed,load,brake,time<15?1:0,0,.05);
            csv.append(String.format(java.util.Locale.ROOT,"%d,%.2f,%.3f,%.3f,%.3f,%.6f,%.6f,%.6f,%.6f,%.6f,%.6f,%.6f,%.6f%n",profile,time,speed,load,brake,frame.wheel().pitch(),frame.wheel().gain(),frame.power().pitch(),frame.power().gain(),frame.sync().pitch(),frame.sync().gain(),frame.wind().pitch(),frame.wind().gain()));
        }}
        java.nio.file.Files.writeString(java.nio.file.Path.of("traction-audio-frames.csv"),csv);
        h.succeed();
    }
    @GameTest(template="empty",timeoutTicks=100)
    public static void continuous_high_speed_audio(GameTestHelper h)throws Exception{
        var csv=new StringBuilder("profile,time,speed,load,brake,wheel_pitch,wheel_gain,power_pitch,power_gain,sync_pitch,sync_gain,wind_pitch,wind_gain\n");
        for(int profile=0;profile<5;profile++){
            var envelope=new TractionAudioEnvelope();double minimum=1,maximum=0;
            for(int tick=0;tick<400;tick++){
                // Server sends at 5 Hz; deliberately alternate full/no measured traction each packet.
                double load=(tick/4)%2==0?.8:0;
                var frame=envelope.step(profile,160,load,0,1,0,.05);
                double gain=frame.power().gain()+frame.sync().gain();
                if(tick>100){minimum=Math.min(minimum,gain);maximum=Math.max(maximum,gain);}
                csv.append(String.format(java.util.Locale.ROOT,"%d,%.2f,160,%.3f,0,%.6f,%.6f,%.6f,%.6f,%.6f,%.6f,%.6f,%.6f%n",profile,tick*.05,load,frame.wheel().pitch(),frame.wheel().gain(),frame.power().pitch(),frame.power().gain(),frame.sync().pitch(),frame.sync().gain(),frame.wind().pitch(),frame.wind().gain()));
            }
            check(minimum>.02&&maximum/minimum<1.12,"high-speed motor envelope stays continuous under 5 Hz full/zero load jitter: "+profile+" "+minimum+".."+maximum);
            if(profile<4){TractionAudioModel.Frame frame=null;for(int i=0;i<16;i++)frame=envelope.step(profile,160,1,1,0,0,.05);
                check(frame.power().gain()+frame.sync().gain()<.002,"intentional power cut fades promptly despite stale measured load");}
            System.out.println("AUDIO_CONTINUITY profile="+profile+" rippleDb="+20*Math.log10(maximum/minimum));
        }
        for(int profile:new int[]{2,3}){double boundary=profile==2?75:85;
            check(Math.abs(TractionAudioModel.frame(profile,boundary-.1,1,0).sync().pitch()-TractionAudioModel.frame(profile,boundary+.1,1,0).sync().pitch())<.03,"speed jitter cannot flip abruptly between pulse modes");}
        check(TractionAudioEnvelope.freshness(.7)==1&&TractionAudioEnvelope.freshness(1)>.7&&TractionAudioEnvelope.freshness(2)==0,"late telemetry fades instead of abruptly restarting the loop");
        for(int profile=0;profile<5;profile++){
            check(TractionAudioModel.frame(profile,0,0,0).wind().gain()==0,"stationary vehicle has no speed wind");
            check(TractionAudioModel.frame(profile,160,0,0).wind().gain()>TractionAudioModel.frame(profile,60,0,0).wind().gain(),"wind grows with vehicle speed even while coasting");
        }
        var sound=new TractionPackets.Sound(UUID.randomUUID(),2,new net.minecraft.core.BlockPos(10485761,70,10485762),160,.5,0,.8);
        var buf=new RegistryFriendlyByteBuf(Unpooled.buffer(),h.getLevel().registryAccess());
        try{TractionPackets.Sound.CODEC.encode(buf,sound);check(TractionPackets.Sound.CODEC.decode(buf).equals(sound)&&!buf.isReadable(),"moving sound anchor and request survive packet roundtrip");}finally{buf.release();}
        java.nio.file.Files.writeString(java.nio.file.Path.of("traction-high-speed-frames.csv"),csv);
        h.succeed();
    }
    @GameTest(template="empty",timeoutTicks=100)
    public static void moving_sound_anchor_follows_body(GameTestHelper h){
        var body=CouplingSmoke.body(h,2);var panel=CouplingExtensionsSmoke.panel(body,0);
        var controller=CouplingSmoke.module(panel,ReverserModules.TRAIN_CONTROL.get(),"motor",0);
        var packet=TractionPackets.sound(controller,PhysicalTraction.Status.EMPTY,.7,1);
        check(packet.body().equals(body.getUniqueId())&&packet.anchor().equals(controller.getParentPos()),"sound uses fixed local anchor of its own physical body");
        var start=new dev.ryanhcode.sable.companion.math.Pose3d(body.logicalPose());
        for(double kmh:new double[]{120,160,300}){
            var snapshot=start.transformPosition(packet.anchor().getCenter());double oldError=0,newError=0;
            for(int tick=0;tick<240;tick++){
                body.logicalPose().set(start);body.logicalPose().position().add(kmh/3.6*tick*.05,0,0);
                var actual=CouplingPanels.worldPoint(controller);
                if(tick%4==0)snapshot=actual;
                // The native MovingSoundInstanceDelegate applies this exact Sable pose to the anchor.
                var attached=body.logicalPose().transformPosition(packet.anchor().getCenter());
                newError=Math.max(newError,attached.distanceTo(actual));oldError=Math.max(oldError,snapshot.distanceTo(actual));
                check(dev.ryanhcode.sable.companion.SableCompanion.INSTANCE.getContaining(h.getLevel(),packet.anchor())==body,"sound anchor continues to resolve original body while moving");
            }
            check(newError<1e-7&&oldError>=kmh/3.6*.149,"native body anchor removes 5 Hz source-position lag");
            System.out.println("AUDIO_SPATIAL kmh="+kmh+" oldMaxLag="+oldError+" attachedLag="+newError);
        }
        dev.ryanhcode.sable.api.sublevel.SubLevelContainer.getContainer(h.getLevel()).removeSubLevel(body,dev.ryanhcode.sable.sublevel.storage.SubLevelRemovalReason.REMOVED);
        h.succeed();
    }
    @GameTest(template="empty",timeoutTicks=100)
    public static void migration_sweep_and_settings(GameTestHelper h)throws Exception{
        var registry=h.getLevel().registryAccess();
        var electric=ReverserModules.ELECTRIC_CONTROLLER.get().create(0,0);
        var throttle=ReverserModules.M_THROTTLE_CONTROLLER.get().create(0,0);
        var brake=ReverserModules.M_BRAKE_CONTROLLER.get().create(0,0);
        var old=new CompoundTag();old.putInt("position",15);electric.loadData(old,registry);
        check(electric.getPosition()==5&&electric.getAnalog()==15,"old electric full power migrates to P5 with full analog output");
        check(ElectricControllerModule.MAX_POSITION*ElectricControllerModule.DETENT_ANGLE==270,"original electric sweep retained");
        old.putInt("position",8);throttle.loadData(old,registry);brake.loadData(old,registry);
        check(throttle.getPosition()==5&&((Number)CouplingControls.invoke(throttle,"getAngle")).floatValue()==80,"old M throttle endstop migrates and retains 80 degrees");
        check(brake.getPosition()==8&&brake.getMaxPosition()==8,"M brake still has nine brake positions");
        for(int notch=0;notch<=5;notch++){var n=new CompoundTag();n.putInt("position",notch);n.putInt("traction_notches",5);
            electric.loadData(n,registry);throttle.loadData(n,registry);
            check(electric.getPosition()==notch&&electric.getAnalog()==notch*3&&throttle.getAnalog()==notch*3,"all six detents carry equal power");
            var round=new CompoundTag();electric.saveData(round,registry);electric.loadData(round,registry);check(electric.getPosition()==notch,"migration applied once");}
        var settings=new TractionSettings(true,6400,300,180,160,2.5,.24,2);
        check(settings.equals(TractionSettings.load(settings.save())),"vehicle settings persist exactly");
        check(!new TractionSettings(true,Double.NaN,300,180,160,2.5,.24,2).valid(),"nonfinite config rejected");
        var parameters=new TrainControlModule.VehicleParameters("T970","测试列车","司机","blue","power","brake","reverser","ats",10000,40,"master");
        var packet=new TractionPackets.Edit(UUID.randomUUID(),12,true,false,settings,parameters);
        var b=new RegistryFriendlyByteBuf(Unpooled.buffer(),registry);try{TractionPackets.Edit.CODEC.encode(b,packet);check(packet.equals(TractionPackets.Edit.CODEC.decode(b))&&!b.isReadable(),"edit packet roundtrip");}finally{b.release();}
        var data=new TractionPackets.Data(packet.token(),12,true,true,settings,parameters,PhysicalTraction.Status.EMPTY,"saved",java.util.List.of(new PhysicalTraction.Handle("牵引","power","1, 2, 3",true,3,96)));
        b=new RegistryFriendlyByteBuf(Unpooled.buffer(),registry);try{TractionPackets.Data.CODEC.encode(b,data);check(data.equals(TractionPackets.Data.CODEC.decode(b))&&!b.isReadable(),"GUI parameters and recognized names packet roundtrip");}finally{b.release();}
        h.succeed();
    }
    @GameTest(template="empty",timeoutTicks=100)
    public static void vehicle_migration_unlimited_and_weather(GameTestHelper h){
        var c=ReverserModules.TRAIN_CONTROL.get().create(0,0);var n=new CompoundTag();n.putString("name","master");
        var config=new CompoundTag();var value=new CompoundTag();value.putString("value","old power");config.put("auto_throttle",value);
        value=new CompoundTag();value.putDouble("value",2.5);config.put("service_deceleration",value);
        value=new CompoundTag();value.putString("value","custom");config.put("instrument_mapping_737769746368_type",value);
        value=new CompoundTag();value.putDouble("value",1e12);config.put("instrument_mapping_737769746368_maximum",value);
        n.put("config",config);c.loadData(n,h.getLevel().registryAccess());
        check(c.autoThrottle.get().equals("old power")&&c.serviceDeceleration.get()==2.5,"old wrench config migrates without loss");
        var ids=c.getConfig().getValues().stream().map(v->v.getId()).collect(java.util.stream.Collectors.toSet());
        check(ids.equals(java.util.Set.of("offset","rotation","control_key_open_gui")),"wrench contains exactly transform and open GUI binding");
        check(c.vehicleParameters().inputs().getFirst().maximum()==1e12,"old signal mapping migrates without upper cap");
        check(((com.shanhaii.omiyadashpanels.telemetry.InstrumentMappings)(Object)c).mappings$channels().get("switch").maximum()==1e12,"moved mapping remains active at runtime");
        ((com.shanhaii.omiyadashpanels.controls.ModuleBindings)(Object)c).controls$bindings().get("open_gui").set(71);
        c.frontOffset.set(-90000.0);c.serviceDeceleration.set(5000.0);
        var saved=new CompoundTag();c.saveData(saved,h.getLevel().registryAccess());var restored=ReverserModules.TRAIN_CONTROL.get().create(0,0);restored.loadData(saved,h.getLevel().registryAccess());
        check(restored.vehicleParameters().equals(c.vehicleParameters()),"moved settings survive native module reload");
        check(((com.shanhaii.omiyadashpanels.controls.ModuleBindings)(Object)restored).controls$bindings().get("open_gui").get()==71,"GUI binding survives reload");
        var huge=new TractionSettings(true,Double.MAX_VALUE,Double.MAX_VALUE,Double.MAX_VALUE,Double.MAX_VALUE,Double.MAX_VALUE,Double.MAX_VALUE,0);
        check(huge.valid()&&TractionSettings.load(huge.save()).equals(huge),"finite settings have no artificial maximum");
        check(Double.isFinite(TractionMath.demand(huge,1,10,1)),"overflow-safe demand");
        var precipitation=net.minecraft.world.level.biome.Biome.Precipitation.values();
        for(var p:precipitation){check(PhysicalTraction.weatherAdhesion(false,p)==1,"dry weather adhesion unchanged");check(PhysicalTraction.weatherAdhesion(true,p)==(p==net.minecraft.world.level.biome.Biome.Precipitation.NONE?1:.8),"rain and snow reduce adhesion by exactly 20 percent");}
        h.succeed();
    }
    @GameTest(template="empty",timeoutTicks=100)
    public static void longitudinal_limits_and_brake(GameTestHelper h){
        var p=TractionSettings.DEFAULT;
        for(int notch=1;notch<=5;notch++)for(int direction:new int[]{-1,1}){
            double v=0;for(int i=0;i<12000;i++){
                double f=TractionMath.demand(p,notch/5.,v,direction,120000)*direction;
                double drag=v==0?0:Math.copySign(Math.min(TractionMath.resistance(120000,v),Math.abs(v)*120000/.05),v);
                v+=(f-drag)/120000*.05;
            }
            check(Math.abs(v)*3.6<p.maxKmh()*notch/5&&Math.abs(v)*3.6>p.maxKmh()*notch/5-20,
                    "fixed notch settles below its speed target with acceleration taper");
        }
        check(TractionMath.demand(p,.2,20,1)==0,"downshift cuts force without velocity teleport");
        check(Math.abs(8000-TractionMath.demand(p,.5,0,1,10000))<1e-6, "maximum acceleration at standstill");
        check(Math.abs(4000-TractionMath.demand(p,.5,p.maxKmh()/3.6*.25,1,10000))<1e-6,
                "acceleration falls with remaining speed gap");
        check(TractionMath.demand(p,.5,p.maxKmh()/3.6*.5,1,10000)==0,
                "traction reaches zero at the selected notch speed");
        check(Math.abs(30000-TractionMath.brakeCapacity(1.5,200,40000,50000))<1e-6,
                "brake deceleration follows BC fraction");
        check(Math.abs(20000-TractionMath.brakeCapacity(1.5,400,40000,20000))<1e-6,
                "brake force is capped by adhesion");
        for(double v:new double[]{-.03,.03}){double force=TractionMath.brake(45000,v,30000,.05,0);check(Math.abs(v+force/30000*.05)<1e-10,"brake stops without reversal");}
        check(TractionMath.brake(45000,0,30000,.05,9000)==-9000,"BC supports static slope hold");
        check(TractionMath.ramp(100,0,300000,2.5,.05)==0,"zero and safety cut are immediate");
        // Regression: fixed 120 t drag previously overwhelmed a lightweight Sable body at every notch.
        for(double mass:new double[]{1,50,500})for(int notch=1;notch<=5;notch++){
            double v=0;for(int i=0;i<18000;i++){
                double drive=Math.min(TractionMath.demand(p,notch/5.,v,1,mass),p.adhesion()*mass*9.81);
                double drag=Math.min(TractionMath.resistance(mass,v),v*mass/.05+drive);v+=(drive-drag)/mass*.05;
            }
            check(v*3.6>p.maxKmh()*notch/5-20&&v*3.6<=p.maxKmh()*notch/5,
                    "light body reaches below its own notch target: "+mass+" kg P"+notch+" "+v*3.6);
        }
        h.succeed();
    }
}

package com.shanhaii.dashpanels.reverser.traction;

import com.shanhaii.dashpanels.reverser.ReverserAddon;
import com.shanhaii.dashpanels.reverser.content.*;
import com.shanhaii.omiyadashpanels.api.VehicleAudioAccess;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.server.level.*;
import net.neoforged.neoforge.network.PacketDistributor;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;
import java.util.UUID;
import java.util.function.Consumer;

public final class TractionPackets {
    public static Consumer<Data> clientSettings=p->{};
    public static Consumer<Sound> clientSound=p->{};
    public static void register(RegisterPayloadHandlersEvent e){var r=e.registrar("traction_13");
        r.playToClient(VehicleAudioAccess.State.TYPE, VehicleAudioAccess.State.CODEC,
                (p,c)->c.enqueueWork(()->p.accept(c.player().level())));
        e.registrar("vehicle_audio_air_1").optional().playToClient(VehicleAudioAccess.AirState.TYPE, VehicleAudioAccess.AirState.CODEC,
                (p,c)->c.enqueueWork(()->p.accept(c.player().level())));
        r.playToClient(com.shanhaii.omiyadashpanels.api.DriveSnapshot.TYPE,
                com.shanhaii.omiyadashpanels.api.DriveSnapshot.CODEC,
                (p,c)->c.enqueueWork(()->p.accept(c.player().level())));
        r.playToClient(com.shanhaii.omiyadashpanels.api.SteamAccess.Telemetry.TYPE,
                com.shanhaii.omiyadashpanels.api.SteamAccess.Telemetry.CODEC,
                (p,c)->c.enqueueWork(()->p.accept(c.player().level())));
        r.playToServer(Edit.TYPE,Edit.CODEC,(p,c)->c.enqueueWork(()->TrainControlMonitor.vehicle((ServerPlayer)c.player(),p)));
        r.playToClient(Data.TYPE,Data.CODEC,(p,c)->c.enqueueWork(()->clientSettings.accept(p)));
        r.playToClient(Sound.TYPE,Sound.CODEC,(p,c)->c.enqueueWork(()->clientSound.accept(p)));}
    public record Edit(UUID token,int revision,boolean save,boolean calibrate,TractionSettings settings,TrainControlModule.VehicleParameters parameters) implements CustomPacketPayload {
        public Edit(UUID token,int revision,boolean save,boolean calibrate,TractionSettings settings){this(token,revision,save,calibrate,settings,TrainControlModule.VehicleParameters.DEFAULT);}
        public static final Type<Edit> TYPE=new Type<>(ReverserAddon.path("vehicle_edit"));
        public static final StreamCodec<RegistryFriendlyByteBuf,Edit> CODEC=StreamCodec.of((b,p)->{b.writeUUID(p.token);b.writeVarInt(p.revision);b.writeBoolean(p.save);b.writeBoolean(p.calibrate);p.settings.write(b);writeParameters(b,p.parameters);},b->new Edit(b.readUUID(),b.readVarInt(),b.readBoolean(),b.readBoolean(),TractionSettings.read(b),readParameters(b)));
        public Type<Edit> type(){return TYPE;}
    }
    public record Data(UUID token,int revision,boolean editable,boolean applied,TractionSettings settings,TrainControlModule.VehicleParameters parameters,PhysicalTraction.Status status,String result,java.util.List<PhysicalTraction.Handle> handles,String pressureStatus,java.util.List<String> brakeDevices, String seatDriver,String detectedNumber,String detectedName,String detectedColor,String serviceMatch) implements CustomPacketPayload {
        public Data(UUID token,int revision,boolean editable,boolean applied,TractionSettings settings,
                    TrainControlModule.VehicleParameters parameters,PhysicalTraction.Status status,String result,
                    java.util.List<PhysicalTraction.Handle> handles,String pressureStatus,java.util.List<String> brakeDevices) {
            this(token,revision,editable,applied,settings,parameters,status,result,handles,pressureStatus,brakeDevices,"","","","","");
        }
        public Data(UUID token,int revision,boolean editable,boolean applied,TractionSettings settings,TrainControlModule.VehicleParameters parameters,PhysicalTraction.Status status,String result,java.util.List<PhysicalTraction.Handle> handles){this(token,revision,editable,applied,settings,parameters,status,result,handles,"",java.util.List.of());}
        public Data(UUID token,int revision,boolean editable,boolean applied,TractionSettings settings,PhysicalTraction.Status status,String result){this(token,revision,editable,applied,settings,TrainControlModule.VehicleParameters.DEFAULT,status,result,java.util.List.of());}
        public static final Type<Data> TYPE=new Type<>(ReverserAddon.path("vehicle_data"));
        public static final StreamCodec<RegistryFriendlyByteBuf,Data> CODEC=StreamCodec.of((b,p)->{
            b.writeUUID(p.token);b.writeVarInt(p.revision);b.writeBoolean(p.editable);b.writeBoolean(p.applied);p.settings.write(b);writeParameters(b,p.parameters);var s=p.status;
            b.writeDouble(s.massT());b.writeDouble(s.speedKmh());b.writeDouble(s.grade());b.writeDouble(s.bc());b.writeDouble(s.ibc());b.writeDouble(s.bp());b.writeDouble(s.tractionKN());b.writeDouble(s.brakeKN());b.writeVarInt(s.bogeys());b.writeVarInt(s.powered());b.writeUtf(s.message(),256);b.writeUtf(s.forward(),32);b.writeUtf(p.result,256);b.writeVarInt(p.handles.size());for(var handle:p.handles){b.writeUtf(handle.role(),32);b.writeUtf(handle.name(),128);b.writeUtf(handle.position(),64);b.writeBoolean(handle.selected());b.writeDouble(handle.positionValue());b.writeDouble(handle.ceiling());}
            b.writeUtf(p.pressureStatus,256);b.writeVarInt(p.brakeDevices.size());for(var device:p.brakeDevices)b.writeUtf(device,256);b.writeUtf(p.seatDriver,128);b.writeUtf(p.detectedNumber,128);b.writeUtf(p.detectedName,128);b.writeUtf(p.detectedColor,128);b.writeUtf(p.serviceMatch,256);
        },b->new Data(b.readUUID(),b.readVarInt(),b.readBoolean(),b.readBoolean(),TractionSettings.read(b),readParameters(b),new PhysicalTraction.Status(b.readDouble(),b.readDouble(),b.readDouble(),b.readDouble(),b.readDouble(),b.readDouble(),b.readDouble(),b.readDouble(),b.readVarInt(),b.readVarInt(),b.readUtf(256),b.readUtf(32)),b.readUtf(256),readHandles(b),b.readUtf(256),readDevices(b),b.readUtf(128),b.readUtf(128),b.readUtf(128),b.readUtf(128),b.readUtf(256)));
        public Type<Data> type(){return TYPE;}
    }
    private static void writeParameters(RegistryFriendlyByteBuf b,TrainControlModule.VehicleParameters p){
        b.writeUtf(p.trainNumber(),128);b.writeUtf(p.trainName(),128);b.writeUtf(p.driverName(),128);b.writeUtf(p.trainColor(),128);
        b.writeUtf(p.autoThrottle(),128);b.writeUtf(p.autoBrake(),128);b.writeUtf(p.autoReverser(),128);b.writeUtf(p.atsOutput(),128);b.writeDouble(p.frontOffset());b.writeDouble(p.serviceDeceleration());b.writeUtf(p.moduleName(),128);b.writeVarInt(p.inputs().size());for(var v:p.inputs()){b.writeUtf(v.channel(),32);b.writeUtf(v.type(),16);b.writeUtf(v.source(),128);b.writeDouble(v.minimum());b.writeDouble(v.maximum());}b.writeBoolean(p.internalAts());b.writeBoolean(p.noTrainNumber());
    }
    private static TrainControlModule.VehicleParameters readParameters(RegistryFriendlyByteBuf b){return new TrainControlModule.VehicleParameters(b.readUtf(128),b.readUtf(128),b.readUtf(128),b.readUtf(128),b.readUtf(128),b.readUtf(128),b.readUtf(128),b.readUtf(128),b.readDouble(),b.readDouble(),b.readUtf(128),readMappings(b),b.readBoolean(),b.readBoolean());}
    private static java.util.List<ControllerInputMapping> readMappings(RegistryFriendlyByteBuf b){int count=b.readVarInt();if(count!=ControllerInputMapping.CHANNELS.size())throw new IllegalArgumentException("Invalid mapping count");var list=new java.util.ArrayList<ControllerInputMapping>();for(int i=0;i<count;i++)list.add(new ControllerInputMapping(b.readUtf(32),b.readUtf(16),b.readUtf(128),b.readDouble(),b.readDouble()));return java.util.List.copyOf(list);}
    private static java.util.List<PhysicalTraction.Handle> readHandles(RegistryFriendlyByteBuf b){int count=b.readVarInt();if(count<0||count>256)throw new IllegalArgumentException("Invalid handle count");var list=new java.util.ArrayList<PhysicalTraction.Handle>();for(int i=0;i<count;i++)list.add(new PhysicalTraction.Handle(b.readUtf(32),b.readUtf(128),b.readUtf(64),b.readBoolean(),b.readDouble(),b.readDouble()));return java.util.List.copyOf(list);}
    private static java.util.List<String> readDevices(RegistryFriendlyByteBuf b){int count=b.readVarInt();if(count<0||count>256)throw new IllegalArgumentException("Invalid brake device count");var list=new java.util.ArrayList<String>();for(int i=0;i<count;i++)list.add(b.readUtf(256));return java.util.List.copyOf(list);}
    public record Sound(UUID body,int profile,net.minecraft.core.BlockPos anchor,double speed,double load,double brake,double request) implements CustomPacketPayload {
        public static final Type<Sound> TYPE=new Type<>(ReverserAddon.path("traction_sound"));
        public static final StreamCodec<RegistryFriendlyByteBuf,Sound> CODEC=StreamCodec.of((b,p)->{b.writeUUID(p.body);b.writeVarInt(p.profile);b.writeBlockPos(p.anchor);b.writeDouble(p.speed);b.writeDouble(p.load);b.writeDouble(p.brake);b.writeDouble(p.request);},b->new Sound(b.readUUID(),b.readVarInt(),b.readBlockPos(),b.readDouble(),b.readDouble(),b.readDouble(),b.readDouble()));
        public Type<Sound> type(){return TYPE;}
    }
    public static void broadcast(ServerLevel level,TrainControlModule c,PhysicalTraction.Status s,double load,double request){var body=CouplingPanels.body(c);if(body==null)return;var pos=CouplingPanels.worldPoint(c);
        var packet=sound(c,s,load,request);
        for(var player:level.players())if(player.position().distanceToSqr(pos)<128*128)PacketDistributor.sendToPlayer(player,packet);
    }
    public static Sound sound(TrainControlModule c,PhysicalTraction.Status s,double load,double request){
        // Native Sable moving sounds take plot coordinates and follow the body between packets.
        var body=CouplingPanels.body(c);if(body==null)throw new IllegalArgumentException("Sound requires a Sable body");
        return new Sound(body.getUniqueId(),c.traction().sound(),c.getParentPos(),Math.abs(s.speedKmh()),load,s.bc()/400,request);
    }
}

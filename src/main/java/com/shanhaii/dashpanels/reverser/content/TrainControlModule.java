package com.shanhaii.dashpanels.reverser.content;

import com.mojang.blaze3d.vertex.PoseStack;
import com.shanhaii.dashpanels.reverser.index.ReverserModules;
import com.shanhaii.dashpanels.reverser.index.ReverserPreloadedModels;
import moth.boxxed.panels.api.module.io.IMultiOutput;
import moth.boxxed.panels.api.module.ModuleHitResult;
import moth.boxxed.panels.api.module.tooltip.*;
import moth.boxxed.panels.api.panel.AbstractPanelBlockEntity;
import moth.boxxed.panels.compat.computercraft.IModuleLuaObject;
import moth.boxxed.panels.util.PolyVoxel;
import net.minecraft.client.renderer.*;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.phys.shapes.VoxelShape;
import net.neoforged.api.distmarker.*;
import java.util.List;
import java.util.UUID;
import com.shanhaii.dashpanels.reverser.traction.ControllerInputMapping;
import java.util.function.BiConsumer;

/** Sink-only: the permanent switch input selects RX=0 and TX=1..15. */
public final class TrainControlModule extends TransformableModule implements IMultiOutput, moth.boxxed.panels.api.module.io.IMultiInput, IModuleLuaObject, IHoverTooltip {
    private static final String UNATTENDED_KEY = "allow_unattended";
    private static final String UNATTENDED_CONFIGURED_KEY = "allow_unattended_configured";
    private final moth.boxxed.panels.api.module.config.ModuleConfigValue.BooleanValue allowUnattendedConfig =
            new moth.boxxed.panels.api.module.config.ModuleConfigValue.BooleanValue(UNATTENDED_KEY, true);
    /** Kept for binary compatibility with older integrations that read this public field. */
    @Deprecated
    public boolean allowUnattended = true;
    private boolean lastUnattendedPermission = true;
    private com.shanhaii.dashpanels.reverser.traction.TractionSettings traction = com.shanhaii.dashpanels.reverser.traction.TractionSettings.DEFAULT;
    // Live interlock feedback from the physical drive, recomputed on each server tick.
    public boolean directionInterlocked;
    public com.shanhaii.omiyadashpanels.cab.DeskDisplay display = com.shanhaii.omiyadashpanels.cab.DeskDisplay.WAIT;
    public jp.omiyalab.omiyasignals.SignalRuntimeAccess.TrainSignal observedSignal;
    private int tractionRevision;
    private List<ControllerInputMapping> inputMappings=ControllerInputMapping.defaults();
    public com.shanhaii.dashpanels.reverser.traction.TractionSettings traction(){return traction;}
    /** Rebuilt by the trainline tick. A mechanical neighbour need not be electrically reachable. */
    public DoorFeedback doors;
    public java.util.Set<String> trainlineCars = java.util.Set.of();
    public final com.shanhaii.dashpanels.reverser.traction.CabMeters meters =
            new com.shanhaii.dashpanels.reverser.traction.CabMeters();
    public int tractionRevision(){return tractionRevision;}
    public void traction(com.shanhaii.dashpanels.reverser.traction.TractionSettings value){
        if(!value.valid())throw new IllegalArgumentException("Invalid vehicle parameters");
        traction=value;tractionRevision++;CouplingPanels.sync(this);
    }
    /** Apply the physical-body shared configuration with one common revision. */
    public void sharedConfiguration(com.shanhaii.dashpanels.reverser.traction.TractionSettings value,
                                    VehicleParameters parameters, int revision) {
        if(value==null||!value.valid()||parameters==null||!parameters.valid())
            throw new IllegalArgumentException("Invalid vehicle parameters");
        traction=value;tractionRevision=Math.max(0,revision);vehicleParameters(parameters);CouplingPanels.sync(this);
    }
    public static final String SWITCH = "switch", AUTO_MODE="auto_mode", EMERGENCY="emergency", ACKNOWLEDGE="acknowledge", RECORD="record", ISOLATE="isolate";
    public DoorControls.AutomaticCommand automaticDoors;
    private boolean recordingRequested;
    private String recordingStatus="";
    public boolean recordingRequested(){return recordingRequested;}
    public void recordingStatus(String value){if(!recordingStatus.equals(value)){recordingStatus=value;CouplingPanels.sync(this);}}
    private boolean emergencyLatched, acknowledgeHigh;
    public boolean emergency(){return emergencyLatched;}
    private boolean automatic, internalAts, emergencyInput;
    public final CabAtsProtection protection=new CabAtsProtection();
    public static final String ATS_CONFIRM="ats_confirm", ATS_RESET="ats_reset", ATS_ENABLE="ats_enable";
    private boolean atsEnabled;
    final java.util.Map<moth.boxxed.panels.api.module.Module,Integer> atsBrakePositions = new java.util.IdentityHashMap<>();
    public boolean atsEnabled(){return atsEnabled;}
    private void atsEnable(boolean powered){
        if (atsEnabled == powered) return;
        atsEnabled = powered;
        if (powered) protection.powerOn();
        else {
            ats.load(new CompoundTag());
            atsBrakePositions.clear();
            protection.switchOff();
        }
    }
    private boolean confirmHigh, resetHigh, confirmPressed, resetPressed;
    private boolean noTrainNumber;
    // The displayed train number belongs to the working consist. Keep the local
    // identity across a coupling and a server restart, including explicit "none".
    private String separateNumber;
    private boolean separateDisabled;
    // Recomputed each server tick from the live trainline. Only the transmitting desk may claim it.
    private boolean mixedNumbers;
    private UUID consistRun,numberVehicle;
    private boolean consistLead;
    public UUID numberVehicle(){return numberVehicle;}
    void selectConsistRun(boolean mixed,UUID run,UUID vehicle){
        mixedNumbers=mixed;
        consistRun=run;
        numberVehicle=vehicle;
    }
    public boolean mixedNumbers(){return mixedNumbers;}
    public boolean selectedRun(UUID id){return id.equals(consistRun);}
    boolean consistLead(){return consistLead;}
    void consistLead(boolean lead){
        if(consistLead==lead)return;
        consistLead=lead;
        parentBlockEntity.setChanged();
    }
    String separateNumber(){return separateNumber==null?trainNumber.get():separateNumber;}
    boolean separateDisabled(){return separateNumber==null?noTrainNumber:separateDisabled;}
    void showConsistNumber(String number,boolean disabled){
        if(separateNumber==null){
            separateNumber=trainNumber.get();
            separateDisabled=noTrainNumber;
            parentBlockEntity.setChanged();
        }
        receiveTrainNumber(number,disabled);
    }
    void assignLocalNumber(String number,boolean disabled){
        separateNumber=null;
        parentBlockEntity.setChanged();
        receiveTrainNumber(number,disabled);
    }
    void restoreLocalNumber(){
        consistLead(false);
        if(separateNumber!=null)assignLocalNumber(separateNumber,separateDisabled);
    }
    public boolean noTrainNumber(){return noTrainNumber;}
    public void setTrainNumber(String number, boolean disabled){
        noTrainNumber = disabled;
        trainNumber.set(disabled ? "" : number);
    }
    void receiveTrainNumber(String number, boolean disabled) {
        if (noTrainNumber == disabled && trainNumber.get().equals(number)) return;
        setTrainNumber(number, disabled);
        tractionRevision++;
        CouplingPanels.sync(this);
    }
    public boolean internalAts(){return internalAts;}
    public boolean emergencyInput(){return emergencyInput;}
    private void atsButton(boolean confirm,boolean high){
        if(parentBlockEntity==null||parentBlockEntity.getLevel()==null||parentBlockEntity.getLevel().isClientSide())return;
        if(high!=(confirm?confirmHigh:resetHigh))parentBlockEntity.setChanged();
        if(confirm){
            confirmPressed|=high&&!confirmHigh;
            confirmHigh=high;
        }else{
            resetPressed|=high&&!resetHigh;
            resetHigh=high;
        }
    }
    boolean takeConfirm(){boolean value=confirmPressed;confirmPressed=false;return value;}
    boolean takeReset(){boolean value=resetPressed;resetPressed=false;return value;}
    public final moth.boxxed.panels.api.module.config.ModuleConfigValue.StringValue trainName=new moth.boxxed.panels.api.module.config.ModuleConfigValue.StringValue("train_name","");
    public final moth.boxxed.panels.api.module.config.ModuleConfigValue.StringValue driverName=new moth.boxxed.panels.api.module.config.ModuleConfigValue.StringValue("driver_name","");
    public final moth.boxxed.panels.api.module.config.ModuleConfigValue.StringValue trainColor=new moth.boxxed.panels.api.module.config.ModuleConfigValue.StringValue("train_color","");
    private final jp.omiyalab.omiyasignals.rail.AtsPulseService ats=new jp.omiyalab.omiyasignals.rail.AtsPulseService();
    public final moth.boxxed.panels.api.module.config.ModuleConfigValue.StringValue trainNumber=new moth.boxxed.panels.api.module.config.ModuleConfigValue.StringValue("train_number","");
    public final moth.boxxed.panels.api.module.config.ModuleConfigValue.StringValue autoThrottle=new moth.boxxed.panels.api.module.config.ModuleConfigValue.StringValue("auto_throttle","");
    public final moth.boxxed.panels.api.module.config.ModuleConfigValue.StringValue autoBrake=new moth.boxxed.panels.api.module.config.ModuleConfigValue.StringValue("auto_brake","");
    public final moth.boxxed.panels.api.module.config.ModuleConfigValue.StringValue autoReverser=new moth.boxxed.panels.api.module.config.ModuleConfigValue.StringValue("auto_reverser","");
    public final moth.boxxed.panels.api.module.config.ModuleConfigValue.StringValue atsOutput=new moth.boxxed.panels.api.module.config.ModuleConfigValue.StringValue("ats_output","");
    /* These values remain public because the timetable/automatic-driving code uses them,
       but they are persisted in vehicle_parameters and edited in the vehicle tab. */
    public final moth.boxxed.panels.api.module.config.ModuleConfigValue.DoubleValue frontOffset=new moth.boxxed.panels.api.module.config.ModuleConfigValue.DoubleValue("front_offset",0,-Double.MAX_VALUE,Double.MAX_VALUE);
    public final moth.boxxed.panels.api.module.config.ModuleConfigValue.DoubleValue serviceDeceleration=new moth.boxxed.panels.api.module.config.ModuleConfigValue.DoubleValue("service_deceleration",.5,-Double.MAX_VALUE,Double.MAX_VALUE);
    @Override public void createConfig(moth.boxxed.panels.api.module.config.ModuleConfig.Builder builder) {
        super.createConfig(builder);
        builder.add(allowUnattendedConfig);
    }
    public boolean allowUnattended() {
        boolean configured = allowUnattendedConfig.get();
        if (configured != lastUnattendedPermission) {
            lastUnattendedPermission = configured;
            allowUnattended = configured;
        } else if (allowUnattended != lastUnattendedPermission) {
            // Keep legacy field writes coherent with the configurable permission.
            lastUnattendedPermission = allowUnattended;
            allowUnattendedConfig.set(lastUnattendedPermission);
        }
        return lastUnattendedPermission;
    }
    public void allowUnattended(boolean value) {
        allowUnattendedConfig.set(value);
        allowUnattended = value;
        lastUnattendedPermission = value;
    }
    public static boolean loadUnattendedPermission(CompoundTag tag) {
        if (!tag.contains(UNATTENDED_CONFIGURED_KEY)) return true;
        if (!tag.contains(UNATTENDED_CONFIGURED_KEY, net.minecraft.nbt.Tag.TAG_BYTE)) return false;
        if (!tag.getBoolean(UNATTENDED_CONFIGURED_KEY)) return true;
        return tag.contains(UNATTENDED_KEY, net.minecraft.nbt.Tag.TAG_BYTE) && tag.getBoolean(UNATTENDED_KEY);
    }
    public record VehicleParameters(String trainNumber,String trainName,String driverName,String trainColor,
                                    String autoThrottle,String autoBrake,String autoReverser,String atsOutput,
                                    double frontOffset,double serviceDeceleration,String moduleName,List<ControllerInputMapping> inputs,boolean internalAts,boolean noTrainNumber) {
        public VehicleParameters {
            if ("无车次".equals(trainNumber == null ? null : trainNumber.strip())) noTrainNumber = true;
            if (noTrainNumber) trainNumber = "";
        }
        public VehicleParameters(String a,String b,String c,String d,String e,String f,String g,String h,double i,double j,String k,List<ControllerInputMapping> inputs,boolean internalAts){this(a,b,c,d,e,f,g,h,i,j,k,inputs,internalAts,false);}
        public VehicleParameters(String a,String b,String c,String d,String e,String f,String g,String h,double i,double j,String k,List<ControllerInputMapping> inputs){this(a,b,c,d,e,f,g,h,i,j,k,inputs,false);}
        public VehicleParameters(String a,String b,String c,String d,String e,String f,String g,String h,double i,double j,String k){this(a,b,c,d,e,f,g,h,i,j,k,ControllerInputMapping.defaults());}
        public VehicleParameters withInputs(List<ControllerInputMapping> values){return new VehicleParameters(trainNumber,trainName,driverName,trainColor,autoThrottle,autoBrake,autoReverser,atsOutput,frontOffset,serviceDeceleration,moduleName,values,internalAts,noTrainNumber);}
        public VehicleParameters withModuleName(String value){return new VehicleParameters(trainNumber,trainName,driverName,trainColor,autoThrottle,autoBrake,autoReverser,atsOutput,frontOffset,serviceDeceleration,value,inputs,internalAts,noTrainNumber);}
        public VehicleParameters(String a,String b,String c,String d,String e,String f,String g,String h,double i,double j){this(a,b,c,d,e,f,g,h,i,j,"");}
        public static final VehicleParameters DEFAULT=new VehicleParameters("","","","","","","","",0,.5);
        public boolean valid(){return finite(frontOffset)&&finite(serviceDeceleration)&&serviceDeceleration>0
                &&valid(trainNumber)&&valid(trainName)&&valid(driverName)&&valid(trainColor)
                &&valid(autoThrottle)&&valid(autoBrake)&&valid(autoReverser)&&valid(atsOutput)&&valid(moduleName)&&ControllerInputMapping.valid(inputs);}
        private static boolean finite(double v){return Double.isFinite(v);}
        private static boolean valid(String s){return s!=null&&s.length()<=128;}
        public CompoundTag save(){var n=new CompoundTag();n.putString("train_number",trainNumber);n.putString("train_name",trainName);n.putString("driver_name",driverName);n.putString("train_color",trainColor);n.putString("auto_throttle",autoThrottle);n.putString("auto_brake",autoBrake);n.putString("auto_reverser",autoReverser);n.putString("ats_output",atsOutput);n.putDouble("front_offset",frontOffset);n.putDouble("service_deceleration",serviceDeceleration);n.putString("module_name",moduleName);n.putBoolean("internal_ats",internalAts);n.putBoolean("no_train_number",noTrainNumber);n.put("inputs",ControllerInputMapping.save(inputs));return n;}
        public static VehicleParameters load(CompoundTag n){var p=new VehicleParameters(n.getString("train_number"),n.getString("train_name"),n.getString("driver_name"),n.getString("train_color"),n.getString("auto_throttle"),n.getString("auto_brake"),n.getString("auto_reverser"),n.getString("ats_output"),n.getDouble("front_offset"),n.getDouble("service_deceleration"),n.getString("module_name"),ControllerInputMapping.load(n.getList("inputs",10)),n.getBoolean("internal_ats"),n.getBoolean("no_train_number"));return p.valid()?p:DEFAULT;}
    }
    public VehicleParameters vehicleParameters(){return new VehicleParameters(trainNumber.get(),trainName.get(),driverName.get(),trainColor.get(),autoThrottle.get(),autoBrake.get(),autoReverser.get(),atsOutput.get(),frontOffset.get(),serviceDeceleration.get(),getName(),inputMappings,internalAts,noTrainNumber);}
    public void vehicleParameters(VehicleParameters p){
        if(p==null||!p.valid())throw new IllegalArgumentException("Invalid vehicle parameters");
        setTrainNumber(p.trainNumber(),p.noTrainNumber());trainName.set(p.trainName());driverName.set(p.driverName());trainColor.set(p.trainColor());
        autoThrottle.set(p.autoThrottle());autoBrake.set(p.autoBrake());autoReverser.set(p.autoReverser());atsOutput.set(p.atsOutput());
        frontOffset.set(p.frontOffset());serviceDeceleration.set(p.serviceDeceleration());inputMappings=List.copyOf(p.inputs());internalAts=p.internalAts();
        var mappings=(com.shanhaii.omiyadashpanels.telemetry.InstrumentMappings)(Object)this;
        for(var input:inputMappings){
            var config=mappings.mappings$channels().get(input.channel());
            if(config!=null)config.configure(input.type(),input.source(),input.minimum(),input.maximum());
        }
    }
    public boolean locomotive;
    public boolean rearActive;
    public boolean driverReleased;
    public final com.shanhaii.dashpanels.reverser.traction.VehicleAudio audio =
            new com.shanhaii.dashpanels.reverser.traction.VehicleAudio();
    public boolean confirmDirection;
    private boolean lastAutomatic;
    public void checkHandover() {
        if (lastAutomatic && !automatic && !traction.steam()) confirmDirection = true;
        lastAutomatic = automatic;
    }
    private double rearOffset = Double.NaN;
    public boolean dualCab() { return Double.isFinite(rearOffset) || dualSeat; }
    public boolean dualSeat;
    public double effectiveOffset() {
        return rearActive && Double.isFinite(rearOffset) ? rearOffset : frontOffset.get();
    }
    public boolean automatic(){return automatic;}
    public static final int WAITING = 0, RECEIVING = 1, TRANSMITTING = 2, CONFLICT = 3, ISOLATED = 4;
    private boolean isolateInput, requireSelectorReset;
    public boolean isolateRequested() { return isolateInput; }
    public void inhibitTransmitter() { if (transmitter) requireSelectorReset = true; }
    public String currentDriver() {
        if(parentBlockEntity==null || !(CouplingPanels.root(this) instanceof net.minecraft.server.level.ServerLevel level)) return "";
        var seat = com.shanhaii.dashpanels.reverser.traction.PhysicalTraction.cab(this);
        if (seat == null) return driverName.get();
        for (var player : level.players()) {
            if (player.isAlive() && !player.isSpectator() && seat.occupiedBy(player))
                return player.getGameProfile().getName();
        }
        return "";
    }
    private boolean transmitter;
    private int status, discovered, controlled, rejected;
    private boolean previouslyReceiving;
    private int lastTravelSign = 1;

    /**
     * Blueprint placement must never restore a live cab claim or a stale
     * transmitter latch from the source vehicle.  Persistent vehicle and
     * traction configuration is kept, while all runtime ownership and ATS
     * edge state starts from the normal waiting state.
     */
    public void resetAfterBlueprintPlacement() {
        consistLead=false;
        selectConsistRun(false,null,null);
        if(separateNumber!=null){
            setTrainNumber(separateNumber,separateDisabled);
            separateNumber=null;
        }
        display = com.shanhaii.omiyadashpanels.cab.DeskDisplay.WAIT;
        observedSignal = null;
        transmitter = false;
        automatic = false;
        isolateInput = false;
        requireSelectorReset = false;
        emergencyLatched = false;
        acknowledgeHigh = false;
        recordingRequested = false;
        recordingStatus = "";
        directionInterlocked = false;
        status = WAITING;
        discovered = 0;
        controlled = 0;
        rejected = 0;
        previouslyReceiving = false;
        lastTravelSign = 1;
        atsEnabled=false;ats.load(new CompoundTag());protection.load(new CompoundTag());confirmHigh=resetHigh=confirmPressed=resetPressed=false;
        if (parentBlockEntity != null && parentBlockEntity.getLevel() != null
                && !parentBlockEntity.getLevel().isClientSide()) {
            CouplingPanels.sync(this);
        }
    }

    public int rememberTravelSign(int sign) {
        if (sign != 0 && sign != lastTravelSign) {
            lastTravelSign = sign;
            parentBlockEntity.setChanged();
        }
        return lastTravelSign;
    }
    public TrainControlModule(int x, int y) { super(ReverserModules.TRAIN_CONTROL.get(), x, y); }
    @Override public net.minecraft.world.InteractionResult onUse(ModuleHitResult hit,
            net.minecraft.world.level.Level level, net.minecraft.world.entity.player.Player player) {
        if (!player.getMainHandItem().isEmpty()) return net.minecraft.world.InteractionResult.PASS;
        if (player instanceof net.minecraft.server.level.ServerPlayer serverPlayer)
            TrainControlMonitor.open(serverPlayer, this);
        return net.minecraft.world.InteractionResult.SUCCESS;
    }
    public final com.shanhaii.dashpanels.reverser.traction.SteamDrive steam = new com.shanhaii.dashpanels.reverser.traction.SteamDrive();

    @Override public void getValues(BiConsumer<String, AnalogResult> output) {
        if (traction.steam()) {
            for (String channel : steam.outputs()) output.accept(channel, () -> steam.output(channel));
        }
    }
    @Override public void setValues(BiConsumer<String, AnalogRunnable> consumer) {
        consumer.accept(ATS_CONFIRM,signal->atsButton(true,signal>0));
        consumer.accept(ATS_RESET,signal->atsButton(false,signal>0));
        consumer.accept(ATS_ENABLE,signal->atsEnable(signal>0));
        consumer.accept(ISOLATE, signal -> {});
        consumer.accept(RECORD,signal->{}); // Server tick samples the physical cable level.
        consumer.accept(EMERGENCY,signal->{if(signal>0&&!emergencyLatched){emergencyLatched=true;if(parentBlockEntity!=null)CouplingPanels.sync(this);}});
        consumer.accept(ACKNOWLEDGE,signal->{}); // Acknowledgement is edge-sampled with the emergency level below.
        consumer.accept(AUTO_MODE,signal->{boolean next=signal==15;if(automatic!=next){automatic=next;if(parentBlockEntity!=null&&!parentBlockEntity.getLevel().isClientSide())CouplingPanels.sync(this);}});
        consumer.accept(SWITCH, signal -> {
            boolean value = signal > 0;
            if (transmitter == value) return;
            transmitter = value;
            if (parentBlockEntity != null && !parentBlockEntity.getLevel().isClientSide()) CouplingPanels.sync(this);
        });
    }
    @Override public boolean saveData(CompoundTag tag, HolderLookup.Provider registries) {
        if (traction.steam()) {
            tag.putString("power_type","STEAM");
            steam.save(tag);
        }
        tag.put("physical_traction",traction.save());tag.putInt("traction_revision",tractionRevision);
        tag.put("vehicle_parameters",vehicleParameters().save());
        tag.putBoolean("locomotive",locomotive);
        tag.putBoolean(UNATTENDED_KEY,allowUnattended());
        tag.putBoolean(UNATTENDED_CONFIGURED_KEY,true);
        if (Double.isFinite(rearOffset)) tag.putDouble("rear_offset",rearOffset);
        if(separateNumber!=null){
            tag.putString("separate_train_number",separateNumber);
            tag.putBoolean("separate_no_train_number",separateDisabled);
            tag.putBoolean("consist_lead",consistLead);
        }
        // Switch power is re-sampled by Drive after load; never restore an unpowered transmitter.
        tag.put("cab_ats",protection.save());tag.putBoolean("ats_confirm_high",confirmHigh);tag.putBoolean("ats_reset_high",resetHigh);
        tag.putBoolean("emergency_latched",emergencyLatched);tag.putBoolean("acknowledge_high",acknowledgeHigh);
        tag.putBoolean("record_requested",recordingRequested);tag.putString("record_status",recordingStatus);
        tag.putBoolean("require_selector_reset",requireSelectorReset);
        tag.putBoolean("transmitter", transmitter);tag.putBoolean("auto_mode",automatic);var atsTag=new CompoundTag();ats.save(atsTag);tag.put("ats",atsTag);
        tag.putInt("status", status); tag.putInt("discovered", discovered);
        tag.putInt("controlled", controlled); tag.putInt("rejected", rejected);
        tag.putBoolean("previously_receiving", previouslyReceiving);
        tag.putBoolean("last_travel_reverse", lastTravelSign < 0);
        return super.saveData(tag, registries);
    }
    @Override public boolean loadData(CompoundTag tag, HolderLookup.Provider registries) {
        separateNumber=tag.contains("separate_train_number",net.minecraft.nbt.Tag.TAG_STRING)?tag.getString("separate_train_number"):null;
        separateDisabled=tag.getBoolean("separate_no_train_number");
        consistLead=tag.getBoolean("consist_lead");
        traction=com.shanhaii.dashpanels.reverser.traction.TractionSettings.load(tag.getCompound("physical_traction"))
                .withSteam("STEAM".equals(tag.getString("power_type")));
        locomotive = tag.getBoolean("locomotive");
        allowUnattended(loadUnattendedPermission(tag));
        rearOffset = tag.contains("rear_offset",99) ? tag.getDouble("rear_offset") : Double.NaN;
        if (traction.steam()) steam.load(tag);
        tractionRevision=tag.getInt("traction_revision");
        if(tag.contains("vehicle_parameters",net.minecraft.nbt.Tag.TAG_COMPOUND)) vehicleParameters(VehicleParameters.load(tag.getCompound("vehicle_parameters")));
        else {
            // Migration for 1.1.69 and older blueprints, where these values lived in config.
            var old=tag.getCompound("config");
            var p=new VehicleParameters(old.getCompound("train_number").getString("value"),old.getCompound("train_name").getString("value"),old.getCompound("driver_name").getString("value"),old.getCompound("train_color").getString("value"),old.getCompound("auto_throttle").getString("value"),old.getCompound("auto_brake").getString("value"),old.getCompound("auto_reverser").getString("value"),old.getCompound("ats_output").getString("value"),old.getCompound("front_offset").getDouble("value"),old.contains("service_deceleration")?old.getCompound("service_deceleration").getDouble("value"):.5);
            if(p.valid())vehicleParameters(p.withInputs(ControllerInputMapping.legacy(old)));
        }
        protection.load(tag.getCompound("cab_ats"));confirmHigh=tag.getBoolean("ats_confirm_high");resetHigh=tag.getBoolean("ats_reset_high");confirmPressed=resetPressed=false;
        emergencyLatched=tag.getBoolean("emergency_latched");acknowledgeHigh=tag.getBoolean("acknowledge_high");
        recordingRequested=tag.getBoolean("record_requested");recordingStatus=tag.getString("record_status");
        requireSelectorReset = tag.getBoolean("require_selector_reset");
        transmitter = tag.getBoolean("transmitter");automatic=tag.getBoolean("auto_mode");ats.load(tag.getCompound("ats"));
        status = Math.clamp(tag.getInt("status"), 0, ISOLATED);
        discovered = Math.max(0, tag.getInt("discovered")); controlled = Math.max(0, tag.getInt("controlled"));
        rejected = Math.max(0, tag.getInt("rejected")); previouslyReceiving = tag.getBoolean("previously_receiving");
        lastTravelSign = tag.getBoolean("last_travel_reverse") ? -1 : 1;
        return super.loadData(tag, registries);
    }
    @OnlyIn(Dist.CLIENT)
    @Override public void render(AbstractPanelBlockEntity panel, PoseStack stack, float partial,
                                  MultiBufferSource buffers, int light, int overlay) {
        stack.pushPose();
        stack.rotateAround(com.mojang.math.Axis.YP.rotationDegrees(180), 3F / 16, 0, 0);
        stack.mulPose(com.mojang.math.Axis.XN.rotationDegrees(90));
        ReverserPreloadedModels.TRAIN_CONTROL.render(stack, RenderType.solid(), light);
        com.shanhaii.dashpanels.reverser.content.client.IncandescentLamps.render(ReverserPreloadedModels.TRAIN_CONTROL_RED,ReverserPreloadedModels.TRAIN_CONTROL_RED_ON,
                stack,buffers,light,com.shanhaii.dashpanels.reverser.content.client.IncandescentLamps.sample(this,0,status==CONFLICT || status==ISOLATED));
        com.shanhaii.dashpanels.reverser.content.client.IncandescentLamps.render(ReverserPreloadedModels.TRAIN_CONTROL_YELLOW,ReverserPreloadedModels.TRAIN_CONTROL_YELLOW_ON,
                stack,buffers,light,com.shanhaii.dashpanels.reverser.content.client.IncandescentLamps.sample(this,1,status==RECEIVING || status==ISOLATED));
        com.shanhaii.dashpanels.reverser.content.client.IncandescentLamps.render(ReverserPreloadedModels.TRAIN_CONTROL_GREEN,ReverserPreloadedModels.TRAIN_CONTROL_GREEN_ON,
                stack,buffers,light,com.shanhaii.dashpanels.reverser.content.client.IncandescentLamps.sample(this,2,status==TRANSMITTING));
        com.shanhaii.omiyadashpanels.cab.client.DeskDisplayRenderer.world(stack, buffers, this);
        stack.popPose();
    }
    @Override public VoxelShape getVoxelShape() { return Block.box(0, 0, 0, 6, 1.1, 4); }
    @Override public PolyVoxel getShape() { return new PolyVoxel(0, 0, 6, 4); }
    @Override public void addLines(TooltipContext context, List<Component> lines) {
        lines.add(Component.translatable("tooltip.reverser_addon.train_mode." + (transmitter ? "tx" : "rx")));
        lines.add(Component.translatable("tooltip.reverser_addon.train_status." + status));
        lines.add(Component.translatable("tooltip.reverser_addon.train_counts", discovered, controlled, rejected));
        if(!recordingStatus.isBlank())lines.add(Component.literal(recordingStatus));
    }
    @Override public void getMethods(BiConsumer<String, ReturnMethod<?>> consumer) {
        consumer.accept("getDriverName", args -> currentDriver());consumer.accept("isTransmitter", args -> isTransmitter());consumer.accept("isAutomatic",args->automatic);
        consumer.accept("isRecordingRequested",args->recordingRequested);consumer.accept("getRecordingStatus",args->recordingStatus);
        consumer.accept("isAtsEnabled",args->atsEnabled());
        consumer.accept("getStatus", args -> status);
        consumer.accept("getDiscovered", args -> discovered);
        consumer.accept("getControlled", args -> controlled);
        consumer.accept("getRejected", args -> rejected);
    }
    public void refreshSwitch(net.minecraft.server.level.ServerLevel level) {
        String channel = edn.lakeopossmc.drivebysable.compat.dashpanels.DashPanelCableBridge.channelName(getName(), SWITCH);
        boolean powered = edn.lakeopossmc.drivebysable.cable.CableNetworkManager.get(level)
                .getModuleSinkSignal(getParentPos(), channel) > 0;
        boolean autoPowered=edn.lakeopossmc.drivebysable.cable.CableNetworkManager.get(level).getModuleSinkSignal(getParentPos(),edn.lakeopossmc.drivebysable.compat.dashpanels.DashPanelCableBridge.channelName(getName(),AUTO_MODE))==15;
        var cables=edn.lakeopossmc.drivebysable.cable.CableNetworkManager.get(level);
        isolateInput = cables.getModuleSinkSignal(getParentPos(),edn.lakeopossmc.drivebysable.compat.dashpanels.DashPanelCableBridge.channelName(getName(),ISOLATE)) > 0;
        if (!powered) requireSelectorReset = false;
        boolean record=cables.getModuleSinkSignal(getParentPos(),edn.lakeopossmc.drivebysable.compat.dashpanels.DashPanelCableBridge.channelName(getName(),RECORD))>0;
        if(recordingRequested!=record){recordingRequested=record;CouplingPanels.sync(this);}
        boolean emergency=cables.getModuleSinkSignal(getParentPos(),edn.lakeopossmc.drivebysable.compat.dashpanels.DashPanelCableBridge.channelName(getName(),EMERGENCY))>0;
        boolean acknowledge=cables.getModuleSinkSignal(getParentPos(),edn.lakeopossmc.drivebysable.compat.dashpanels.DashPanelCableBridge.channelName(getName(),ACKNOWLEDGE))>0;
        emergencyInput=emergency;
        for(var input:inputMappings) if((input.channel().equals(ATS_CONFIRM)||input.channel().equals(ATS_RESET)||input.channel().equals(ATS_ENABLE))&&input.type().equals("legacy")){
            int signal=cables.getModuleSinkSignal(getParentPos(),edn.lakeopossmc.drivebysable.compat.dashpanels.DashPanelCableBridge.channelName(getName(),input.channel()));
            if(input.channel().equals(ATS_ENABLE)) atsEnable(signal>0);
            else atsButton(input.channel().equals(ATS_CONFIRM),signal>0);
        }
        if(inputMappings.stream().anyMatch(m->m.channel().equals(ATS_ENABLE)&&!m.type().equals("legacy"))
                && !com.shanhaii.omiyadashpanels.telemetry.ReadingFreshness.fresh(this,ATS_ENABLE)) atsEnable(false);
        boolean latched=emergency || emergencyLatched && !(acknowledge&&!acknowledgeHigh);
        if(emergencyLatched!=latched||acknowledgeHigh!=acknowledge){emergencyLatched=latched;acknowledgeHigh=acknowledge;CouplingPanels.sync(this);}
        if(automatic!=autoPowered){automatic=autoPowered;CouplingPanels.sync(this);}
        if (transmitter != powered) { transmitter = powered; CouplingPanels.sync(this); }
    }
    public boolean sampleAts(net.minecraft.server.level.ServerLevel level) {
        return ats.sample(jp.omiyalab.omiyasignals.SignalRuntimeAccess.provider().sampleTrain(level,getParentPos()),level.getGameTime());
    }
    public boolean isTransmitter() { return transmitter && !isolateInput && !requireSelectorReset; }
    public int status() { return status; }
    public boolean previouslyReceiving() { return previouslyReceiving; }
    public void updateStatus(int next, int count, int matched, int refused) {
        boolean receiving = next == RECEIVING;
        if (status == next && discovered == count && controlled == matched && rejected == refused
                && previouslyReceiving == receiving) return;
        status = next; discovered = count; controlled = matched; rejected = refused;
        previouslyReceiving = receiving;
        CouplingPanels.sync(this);
    }
}

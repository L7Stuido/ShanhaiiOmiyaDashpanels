package com.shanhaii.dashpanels.reverser.traction;

import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.RegistryFriendlyByteBuf;

/** SI units at the physics boundary; GUI uses kW, kN and km/h. */
public record TractionSettings(Mode mode, double powerKW, double forceKN, double brakeKN,
        double maxKmh, double responseSeconds, double adhesion, double maxAcceleration, int sound, boolean steam) {
    public TractionSettings(Mode mode,double powerKW,double forceKN,double brakeKN,double maxKmh,
                            double responseSeconds,double adhesion,double maxAcceleration,int sound){
        this(mode,powerKW,forceKN,brakeKN,maxKmh,responseSeconds,adhesion,maxAcceleration,sound,false);
    }
    public TractionSettings withSteam(boolean enabled){
        return new TractionSettings(mode,powerKW,forceKN,brakeKN,maxKmh,responseSeconds,adhesion,maxAcceleration,sound,enabled);
    }
    public enum Mode {
        FULL("full","全面模拟","总控接管牵引与制动；功率、牵引力和挡位限速生效"),
        HALF("half","半模拟","原生应力驱动；总控只接管 BC 平滑制动；总控功率和限速不生效"),
        NONE("none","无模拟","原生应力驱动和红石制动；总控不接管物理力");
        public final String id,label,description;
        Mode(String id,String label,String description){this.id=id;this.label=label;this.description=description;}
        public Mode next(){return values()[(ordinal()+1)%values().length];}
        public static Mode from(String id){for(var mode:values())if(mode.id.equals(id))return mode;return NONE;}
    }
    /** Source and old-save compatibility: the old switch only selected full takeover or native operation. */
    public TractionSettings(boolean enabled,double powerKW,double forceKN,double brakeKN,double maxKmh,double responseSeconds,double adhesion,int sound){
        this(enabled?Mode.FULL:Mode.NONE,powerKW,forceKN,brakeKN,maxKmh,responseSeconds,adhesion,.8,sound);
    }
    /** Source compatibility for callers using the mode-aware pre-acceleration constructor. */
    public TractionSettings(Mode mode,double powerKW,double forceKN,double brakeKN,double maxKmh,
                            double responseSeconds,double adhesion,int sound){
        this(mode,powerKW,forceKN,brakeKN,maxKmh,responseSeconds,adhesion,.8,sound);
    }
    public boolean enabled(){return mode!=Mode.NONE;}
    public boolean full(){return mode==Mode.FULL;}
    public TractionSettings withMode(Mode value){return new TractionSettings(value,powerKW,forceKN,brakeKN,maxKmh,responseSeconds,adhesion,maxAcceleration,sound,steam);}
    public static final String[] PROFILES = {"ef63", "series189", "keikyu_gto", "hxd1b", "diesel", "silent"};
    public static final TractionSettings DEFAULT = new TractionSettings(false,6400,300,180,160,2.5,.24,3);
    public boolean valid() {
        return mode!=null && positive(powerKW) && positive(forceKN) && positive(brakeKN)
                && positive(maxKmh) && positive(responseSeconds) && positive(adhesion)
                && positive(maxAcceleration)
                && sound>=0 && sound<PROFILES.length;
    }
    private static boolean positive(double v){return Double.isFinite(v)&&v>0;}
    public CompoundTag save(){var n=new CompoundTag();n.putString("mode",mode.id);n.putBoolean("enabled",enabled());n.putDouble("power",powerKW);
        n.putDouble("force",forceKN);n.putDouble("brake",brakeKN);n.putDouble("speed",maxKmh);
        n.putDouble("response",responseSeconds);n.putDouble("adhesion",adhesion);n.putDouble("acceleration",maxAcceleration);
        n.putInt("sound",sound);return n;}
    public static TractionSettings load(CompoundTag n){var mode=n.contains("mode",8)?Mode.from(n.getString("mode")):(n.getBoolean("enabled")?Mode.FULL:Mode.NONE);var s=new TractionSettings(mode,n.getDouble("power"),
        n.getDouble("force"),n.getDouble("brake"),n.getDouble("speed"),n.getDouble("response"),n.getDouble("adhesion"),
        n.contains("acceleration",6)?n.getDouble("acceleration"):.8,n.getInt("sound"));return s.valid()?s:DEFAULT;}
    public void write(RegistryFriendlyByteBuf b){b.writeEnum(mode);b.writeDouble(powerKW);b.writeDouble(forceKN);b.writeDouble(brakeKN);
        b.writeDouble(maxKmh);b.writeDouble(responseSeconds);b.writeDouble(adhesion);b.writeDouble(maxAcceleration);b.writeVarInt(sound);b.writeBoolean(steam);}
    public static TractionSettings read(RegistryFriendlyByteBuf b){return new TractionSettings(b.readEnum(Mode.class),b.readDouble(),b.readDouble(),b.readDouble(),b.readDouble(),b.readDouble(),b.readDouble(),b.readDouble(),b.readVarInt(),b.readBoolean());}
}

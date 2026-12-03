package jp.omiyalab.omiyasignals.block;

import net.minecraft.nbt.CompoundTag;

/** Offsets are sixteenths of a block. Yaw is relative to the block's placement face. */
public record SignalSettings(String head,int x,int y,int z,int yaw,boolean plate,String source,boolean hanging,String number) {
    public SignalSettings(String head,int x,int y,int z,int yaw,boolean plate,String source){
        this(head,x,y,z,yaw,plate,source,false,"");
    }
    public static final SignalSettings DEFAULT = new SignalSettings("b",0,0,0,0,false,"");
    public SignalSettings {
        if(number==null || number.length()>16 || number.codePoints().anyMatch(Character::isISOControl) || head==null || !head.matches("[a-h]") || source==null || source.length()>4096
                || x < -24 || x > 24 || y < -24 || y > 24 || z < -24 || z > 24)
            throw new IllegalArgumentException("无效的信号机配置");
        yaw=Math.floorMod(yaw,360);
    }
    public CompoundTag save() {
        var n=new CompoundTag();n.putString("Head",head);n.putInt("X",x);n.putInt("Y",y);n.putInt("Z",z);
        n.putInt("Yaw",yaw);n.putBoolean("Plate",plate);n.putString("Source",source);n.putBoolean("Hanging",hanging);n.putString("Number",number);return n;
    }
    public static SignalSettings read(CompoundTag n) {
        return new SignalSettings(n.getString("Head"),n.getInt("X"),n.getInt("Y"),n.getInt("Z"),n.getInt("Yaw"),n.getBoolean("Plate"),n.getString("Source"),n.getBoolean("Hanging"),n.getString("Number"));
    }
}

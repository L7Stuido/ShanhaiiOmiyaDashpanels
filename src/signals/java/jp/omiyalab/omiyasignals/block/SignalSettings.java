package jp.omiyalab.omiyasignals.block;

import net.minecraft.nbt.CompoundTag;

/** Translation and pole dimensions are in sixteenths of a block. */
public record SignalSettings(String head, int x, int y, int z, int yaw, boolean plate,
                             String source, boolean hanging, String number, int pitch, int roll,
                             int poleOffset, int radius, int rust, int plateOffset, int numberOffset,
                             int hangingExtension) {
    public SignalSettings(String head,int x,int y,int z,int yaw,boolean plate,String source,boolean hanging,String number,
                          int pitch,int roll,int poleOffset,int radius,int rust,int plateOffset,int numberOffset) {
        this(head,x,y,z,yaw,plate,source,hanging,number,pitch,roll,poleOffset,radius,rust,plateOffset,numberOffset,0);
    }
    public static final int DEFAULT_RADIUS = 64;
    public static final int MAX_RADIUS = 256;
    public static final int MAX_PLATE_OFFSET = 64;
    public static final int MAX_EXTENSION = 128;
    private static final int[] STOCK_HEIGHT = {19, 23, 27, 21, 22, 19, 11, 12};
    // Leave clearance under the lowest rigid part of each head.
    private static final int[] MIN_OFFSET = {-7, -7, -7, -9, -10, -8, -1, -4};

    public SignalSettings(String head,int x,int y,int z,int yaw,boolean plate,String source,boolean hanging,String number,
                          int pitch,int roll,int poleOffset,int radius,int rust) {
        this(head,x,y,z,yaw,plate,source,hanging,number,pitch,roll,poleOffset,radius,rust,0,0);
    }
    public SignalSettings(String head,int x,int y,int z,int yaw,boolean plate,String source,boolean hanging,String number) {
        this(head,x,y,z,yaw,plate,source,hanging,number,0,0,0,DEFAULT_RADIUS,0);
    }
    public SignalSettings(String head,int x,int y,int z,int yaw,boolean plate,String source){
        this(head,x,y,z,yaw,plate,source,false,"");
    }
    public static final SignalSettings DEFAULT = new SignalSettings("b",0,0,0,0,false,"");
    public SignalSettings {
        if(number==null || number.length()>16 || number.codePoints().anyMatch(Character::isISOControl) || head==null || !head.matches("[a-h]") || source==null || source.length()>4096
                || x < -24 || x > 24 || y < -24 || y > 24 || z < -24 || z > 24
                || numberOffset < -MAX_PLATE_OFFSET || numberOffset > MAX_PLATE_OFFSET
                || plateOffset < -MAX_PLATE_OFFSET || plateOffset > MAX_PLATE_OFFSET
                || hangingExtension<0 || hangingExtension>MAX_EXTENSION
                || radius<1 || radius>MAX_RADIUS || rust<0 || rust>3 || poleOffset<minOffset(head) || poleOffset>MAX_EXTENSION)
            throw new IllegalArgumentException("无效的信号机配置");
        yaw=Math.floorMod(yaw,360);
        pitch=Math.floorMod(pitch,360);
        roll=Math.floorMod(roll,360);
    }
    public static int minOffset(String head){return MIN_OFFSET[head.charAt(0)-'a'];}
    public int poleHeight(){return STOCK_HEIGHT[head.charAt(0)-'a']+poleOffset;}
    public SignalSettings transform(int x,int y,int z,int pitch,int yaw,int roll){
        return new SignalSettings(head,x,y,z,yaw,plate,source,hanging,number,pitch,roll,poleOffset,radius,rust,plateOffset,numberOffset,hangingExtension);
    }
    public SignalSettings appearance(String head,boolean plate,boolean hanging,String number,int offset,int rust){
        return new SignalSettings(head,x,y,z,yaw,plate,source,hanging,number,pitch,roll,Math.clamp(offset,minOffset(head),MAX_EXTENSION),radius,rust,plateOffset,numberOffset,hangingExtension);
    }
    public SignalSettings detection(String source,int radius){
        return new SignalSettings(head,x,y,z,yaw,plate,source,hanging,number,pitch,roll,poleOffset,radius,rust,plateOffset,numberOffset,hangingExtension);
    }
    public SignalSettings withPlateOffset(int value){
        return new SignalSettings(head,x,y,z,yaw,plate,source,hanging,number,pitch,roll,poleOffset,radius,rust,
                Math.clamp(value,-MAX_PLATE_OFFSET,MAX_PLATE_OFFSET),numberOffset,hangingExtension);
    }
    public SignalSettings withNumberOffset(int value){
        return new SignalSettings(head,x,y,z,yaw,plate,source,hanging,number,pitch,roll,poleOffset,radius,rust,
                plateOffset,Math.clamp(value,-MAX_PLATE_OFFSET,MAX_PLATE_OFFSET),hangingExtension);
    }
    public SignalSettings withHangingExtension(int value){
        return new SignalSettings(head,x,y,z,yaw,plate,source,hanging,number,pitch,roll,poleOffset,radius,rust,
                plateOffset,numberOffset,Math.clamp(value,0,MAX_EXTENSION));
    }
    public CompoundTag save() {
        var n=new CompoundTag();n.putString("Head",head);n.putInt("X",x);n.putInt("Y",y);n.putInt("Z",z);
        n.putInt("Yaw",yaw);n.putBoolean("Plate",plate);n.putString("Source",source);n.putBoolean("Hanging",hanging);n.putString("Number",number);
        n.putInt("Pitch",pitch);n.putInt("Roll",roll);n.putInt("PoleOffset",poleOffset);n.putInt("Radius",radius);n.putInt("Rust",rust);n.putInt("PlateOffset",plateOffset);n.putInt("NumberOffset",numberOffset);
        n.putInt("HangingExtension",hangingExtension);
        return n;
    }
    public static SignalSettings read(CompoundTag n) {
        return new SignalSettings(n.getString("Head"),n.getInt("X"),n.getInt("Y"),n.getInt("Z"),n.getInt("Yaw"),n.getBoolean("Plate"),n.getString("Source"),n.getBoolean("Hanging"),n.getString("Number"),
                n.getInt("Pitch"),n.getInt("Roll"),n.getInt("PoleOffset"),n.contains("Radius")?n.getInt("Radius"):DEFAULT_RADIUS,n.getInt("Rust"),n.getInt("PlateOffset"),n.getInt("NumberOffset"),n.getInt("HangingExtension"));
    }
}

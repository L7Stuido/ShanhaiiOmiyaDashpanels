package com.shanhaii.omiyadashpanels.instrument;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.shanhaii.omiyadashpanels.telemetry.InstrumentChannelConfig.DataType;
import java.util.*;

/** Portable, declarative workshop project. Distances are in BB pixels, angles in degrees. */
public final class Instrument {
    public static final Gson JSON = new GsonBuilder().disableHtmlEscaping().create();
    public enum Template {
        DECORATION("装饰件"), GAUGE("仪表"), LAMP("指示灯"), ROTOR("旋转灯"), DIGITAL("数字显示"),
        DISPLAY("电子显示屏"), COMPOUND("复合元件"), SWITCH("开关"), BUTTON("瞬时按钮"),
        LEVER("多档手柄"), POWER("牵引"), BRAKE("制动"), REVERSER("换向"), KEY("带钥匙换向"),
        TRAIN_VALVE("自阀"), ENGINE_VALVE("单阀");
        public final String label;
        Template(String label) { this.label=label; }
        public boolean receiver() { return ordinal() < SWITCH.ordinal(); }
    }
    public enum Mode { VALUE, NOTCH, BOOLEAN, ONCE, LOOP, AND }
    public enum Light { OFF, SURFACE, POINT, SPOT, AREA }
    public String id="local:instrument", name="新仪表", author="", description="", category="驾驶台", version="1";
    public Template template=Template.GAUGE;
    public int width=2, height=2;
    public float depth=0.8f, scale=1, x=0, y=0, z=0, pitch=-90, yaw=0, roll=0;
    public CombinedHandle combined;
    public int pulseTicks=4;
    public boolean spring=false, showUnit=true;
    public String outputs="0,3,6,9,12,15", sound="minecraft:block.lever.click", loopSound="", text="";
    public float textSize=1, textX=0, textY=0, textZ=0;
    public List<Channel> channels=new ArrayList<>(List.of(new Channel()));
    public List<Lamp> lamps=new ArrayList<>();
    public List<Box> boxes=new ArrayList<>();

    public static final class Box {
        public int left=0, top=0, right=1, bottom=1, action=-1;
        public float depth=1;
    }
    public static final class Channel {
        public String name="SPEED", source="SPEED", clip="", visible="";
        public DataType type=DataType.SPEED;
        public Mode mode=Mode.VALUE;
        public float min=0, max=160, gain=1, bias=0, start=0, end=1, smooth=.35f, threshold=0, rate=1;
        public int condition=0;
        public double sample(double value, double other, double elapsed, double length) {
            double progress=switch(mode) {
                case VALUE, NOTCH -> value;
                case BOOLEAN -> value>threshold?1:0;
                case AND -> value>threshold && other>threshold?1:0;
                case LOOP -> value>threshold && length>0 ? (elapsed*rate/length)%1 : 0;
                case ONCE -> elapsed<0 || length<=0 ? 0 : Math.min(1,elapsed*rate/length);
            };
            return start+(end-start)*Math.clamp(progress,0,1);
        }
    }
    public static final class Lamp {
        public String node="", surface="", color="ffce89";
        public Light kind=Light.POINT;
        public int channel=-1;
        public float x=0,y=0,z=0, yaw=0,pitch=0,intensity=.5f,radius=2,cone=45,area=1,fade=.25f;
        public boolean daylight=true, external=false, bloom=true;
    }
    public int[] steps() {
        return Arrays.stream(outputs.split(",",-1)).map(String::trim).mapToInt(Integer::parseInt).toArray();
    }
    public Instrument copy() { return JSON.fromJson(JSON.toJson(this), Instrument.class); }
    public void validate() {
        require(id.matches("[a-z0-9_.-]+:[a-z0-9_./-]+") && id.length()<=128 && !id.contains(".."),"型号应为 namespace:name");
        Objects.requireNonNull(description);
        Objects.requireNonNull(text);
        Objects.requireNonNull(category);
        Objects.requireNonNull(author);
        require(template!=null && !name.isBlank() && name.length()<=80 && !version.isBlank(),"元件名称、版本或模板无效");
        require(JSON.toJson(this).length()<=12000,"元件配置过大");
        require(width>0 && width<=64 && height>0 && height<=64 && depth>0 && depth<=64 && scale>0 && scale<=128,"占地或缩放无效");
        require(channels.size()>=1 && channels.size()<=16 && lamps.size()<=16 && boxes.size()<=32,"需要 1–16 通道，最多 16 盏灯和 32 个区域");
        require(pulseTicks>=1 && pulseTicks<=200 && textSize>0 && textSize<=64,"脉冲或文字大小无效");
        for (String s:List.of(sound,loopSound))
            require(s.isBlank() || s.matches("[a-z0-9_.-]+:[a-z0-9_./-]+"),"声音事件 ID 无效");
        if (combined != null) {
            require(template == Template.LEVER && !spring && channels.size() == 2,
                    "联合手柄需要非回弹 LEVER 和动力、制动两路输出");
            combined.validate();
        }
        int[] steps=steps();
        require(steps.length>=2 && steps.length<=64 && Arrays.stream(steps).allMatch(i->i>=0 && i<=15),"档位需为 2–64 个 0–15 整数");
        Set<String> names=new HashSet<>();
        for(Channel c:channels) {
            Objects.requireNonNull(c.clip);
            Objects.requireNonNull(c.visible);
            require(c.type!=null && c.mode!=null && !c.name.isBlank() && c.name.length()<=32 && names.add(c.name)
                    && !c.name.contains(" - ") && c.source.length()<=64,"通道名称重复或无效");
            require(c.min<c.max && c.smooth>0 && c.smooth<=1 && c.rate>0 && c.start>=0 && c.end>=0
                    && c.start<=1 && c.end<=1 && c.condition>=0 && c.condition<channels.size(),"检查量程、进度、平滑及条件通道");
        }
        for(Lamp l:lamps) require(l.node!=null && l.surface!=null && l.kind!=null && l.color.matches("[0-9a-fA-F]{6}") && l.channel>=-1 && l.channel<channels.size()
                && l.radius>0 && l.radius<=64 && l.intensity>=0 && l.intensity<=16 && l.fade>0 && l.fade<=1
                && l.area>0 && l.area<=16 && l.cone>0 && l.cone<=180,"灯色、亮度、范围或通道无效");
        for(Box b:boxes) require(b.left>=0 && b.top>=0 && b.left<b.right && b.top<b.bottom
                && b.right<=width && b.bottom<=height && b.depth>0 && b.depth<=64
                && b.action>=-1 && b.action<channels.size(),"交互区域或通道越界");
    }
    private static void require(boolean ok,String message) {
        if(!ok)throw new IllegalArgumentException(message);
    }
}

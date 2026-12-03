package com.shanhaii.couplingsmoke;
import com.shanhaii.omiyadashpanels.cab.client.*;
import com.shanhaii.omiyadashpanels.cab.*;
import java.util.*;
public final class CabEditorPreview extends CabHudEditor {
    private static CabPackets.Data fixture;
    private static CabPackets.ParkingOptions parkingFixture;
    public static CabEditorPreview create(List<CabTelemetry.Row> rows){
        var layout=new LinkedHashMap<String,CabBindings.Widget>();
        for(int i=0;i<Math.min(8,rows.size());i++)layout.put(rows.get(i).key(),new CabBindings.Widget(.08+(i%4)*.24,.1+(i/4)*.4,.9,false,i,"gauges",0,i==0?.35:1,1,"{value} {unit}"));
        layout.put("removed/old-meter",new CabBindings.Widget(.1,.7,.8,true));
        try{var field=CabHud.class.getDeclaredField("data");field.setAccessible(true);fixture=new CabPackets.Data(UUID.randomUUID(),rows,layout,layout,1,true);field.set(null,fixture);}catch(Exception failure){throw new IllegalStateException(failure);}
        return new CabEditorPreview();
    }
    public static CabEditorPreview cleanup(){
        var rows=List.of(new CabTelemetry.Row("system/signals","信号",net.minecraft.network.chat.Component.empty(),List.of(),CabTelemetry.Appearance.UNKNOWN),
            new CabTelemetry.Row("system/timetable","运行时刻表",net.minecraft.network.chat.Component.empty(),List.of(),CabTelemetry.Appearance.UNKNOWN),
            new CabTelemetry.Row("live/speed","速度表",net.minecraft.network.chat.Component.literal("0 km/h"),List.of(),CabTelemetry.Appearance.UNKNOWN));
        create(rows);var layout=new LinkedHashMap<>(fixture.layout());for(int i=1;i<8;i++)layout.put("removed/orphan-"+i,new CabBindings.Widget(.3,.6,.8,true));
        fixture=new CabPackets.Data(fixture.cab(),rows,layout,layout,1,true);
        try{var field=CabHud.class.getDeclaredField("data");field.setAccessible(true);field.set(null,fixture);}catch(Exception e){throw new IllegalStateException(e);}
        return new CabEditorPreview();
    }
    public int orphanCount(){try{var field=CabHudEditor.class.getDeclaredField("layout");field.setAccessible(true);var layout=(Map<String,?>)field.get(this);return (int)layout.keySet().stream().filter(k->k.startsWith("removed/")).count();}catch(Exception e){throw new IllegalStateException(e);}}
    public static CabEditorPreview parking(){
        var row=new CabTelemetry.Row("system/parking","停车对标",net.minecraft.network.chat.Component.literal("P2 · 机车停车"),List.of(new CabTelemetry.Reading("",86.5,"m",-30,200)),new CabTelemetry.Appearance(net.minecraft.resources.ResourceLocation.parse("reverser_addon:navigation_parking"),false,0,0,0,true,true,false,0));
        var rows=new ArrayList<CabTelemetry.Row>();rows.add(row);rows.addAll(fixture.rows());
        var screen=create(rows);var first=UUID.randomUUID();var second=UUID.randomUUID();parkingFixture=new CabPackets.ParkingOptions(fixture.cab(),List.of(new CabPackets.ParkingChoice(first,"P1 · 客车停车",40),new CabPackets.ParkingChoice(second,"P2 · 机车停车",86.5)),second);try{var field=CabHud.class.getDeclaredField("parking");field.setAccessible(true);field.set(null,parkingFixture);}catch(Exception e){throw new IllegalStateException(e);}return screen;
    }
    @Override protected boolean valid(){try{var field=CabHud.class.getDeclaredField("data");field.setAccessible(true);field.set(null,fixture);var parking=CabHud.class.getDeclaredField("parking");parking.setAccessible(true);parking.set(null,parkingFixture);}catch(Exception failure){throw new IllegalStateException(failure);}return true;}
    @Override public void tick(){}
    @Override protected void init(){valid();super.init();}
}

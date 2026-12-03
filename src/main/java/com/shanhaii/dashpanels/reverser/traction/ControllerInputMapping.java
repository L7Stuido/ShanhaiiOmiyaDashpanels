package com.shanhaii.dashpanels.reverser.traction;

import com.shanhaii.omiyadashpanels.telemetry.InstrumentChannelConfig;
import net.minecraft.nbt.*;
import java.util.*;

/** Persistent mappings for the total-controller signal inputs. */
public record ControllerInputMapping(String channel,String type,String source,double minimum,double maximum) {
    public static final List<String> CHANNELS=List.of("switch","auto_mode","emergency","acknowledge","record","ats_confirm","ats_reset","ats_enable");
    public static List<ControllerInputMapping> defaults(){return CHANNELS.stream().map(c->new ControllerInputMapping(c,"legacy","",0,15)).toList();}
    public boolean valid(){return CHANNELS.contains(channel)&&Arrays.stream(InstrumentChannelConfig.DataType.values()).anyMatch(t->t.getSerializedName().equals(type))
            &&source!=null&&source.length()<=128&&Double.isFinite(minimum)&&Double.isFinite(maximum)&&maximum>minimum;}
    public static boolean valid(List<ControllerInputMapping> values){return values!=null&&values.size()==CHANNELS.size()&&values.stream().allMatch(ControllerInputMapping::valid)
            &&values.stream().map(ControllerInputMapping::channel).collect(java.util.stream.Collectors.toSet()).size()==CHANNELS.size();}
    public static ListTag save(List<ControllerInputMapping> values){var list=new ListTag();for(var v:values){var n=new CompoundTag();n.putString("channel",v.channel);n.putString("type",v.type);n.putString("source",v.source);n.putDouble("minimum",v.minimum);n.putDouble("maximum",v.maximum);list.add(n);}return list;}
    public static List<ControllerInputMapping> load(ListTag tags){
        var inputs=new LinkedHashMap<String,ControllerInputMapping>();
        for(var entry:defaults()) inputs.put(entry.channel(),entry);
        for(var tag:tags){
            var n=(CompoundTag)tag;
            var entry=new ControllerInputMapping(n.getString("channel"),n.getString("type"),n.getString("source"),n.getDouble("minimum"),n.getDouble("maximum"));
            if(entry.valid()) inputs.put(entry.channel(),entry);
        }
        return List.copyOf(inputs.values());
    }
    public static List<ControllerInputMapping> legacy(CompoundTag config){return CHANNELS.stream().map(c->{String prefix="instrument_mapping_"+HexFormat.of().formatHex(c.getBytes(java.nio.charset.StandardCharsets.UTF_8))+"_";
        var v=new ControllerInputMapping(c,config.contains(prefix+"type")?config.getCompound(prefix+"type").getString("value"):"legacy",config.getCompound(prefix+"source").getString("value"),config.getCompound(prefix+"minimum").getDouble("value"),config.contains(prefix+"maximum")?config.getCompound(prefix+"maximum").getDouble("value"):15);
        return v.valid()?v:new ControllerInputMapping(c,"legacy","",0,15);}).toList();}
}

package com.shanhaii.omiyadashpanels.instrument;

import com.shanhaii.dashpanels.reverser.content.*;
import moth.boxxed.panels.api.module.Module;
import moth.boxxed.panels.api.module.io.IInput;
import net.minecraft.core.component.DataComponents;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.CustomData;
import static com.shanhaii.omiyadashpanels.instrument.InstrumentPack.*;

/** Instance settings survive a missing model. The server rebuilds new placements from installed versions. */
public final class InstrumentState {
    public Instrument definition=new Instrument();
    public String hash="";
    public int[] steps=definition.steps();
    public final double[] values=new double[16];
    public int pulse;
    private String spec="";

    public void bind(InstrumentPack pack) {
        definition=pack.definition();
        hash=pack.hash();
        spec=pack.spec();
        steps=definition.steps();
    }
    public void save(CompoundTag tag) {
        if(hash.isEmpty())return;
        tag.putString(KEY,hash);
        tag.putString(ID,definition.id);
        tag.putString("instrument_spec",spec);
        tag.putInt("instrument_pulse",pulse);
        for(int i=0;i<definition.channels.size();i++)tag.putDouble("iw_"+i,values[i]);
    }
    public void load(CompoundTag tag) {
        String raw=tag.getString("instrument_spec");
        if(raw.isBlank()||raw.length()>12000)return;
        try {
            var next=Instrument.JSON.fromJson(raw,Instrument.class);
            next.validate();
            if(!tag.getString(KEY).matches("[a-f0-9]{64}"))return;
            hash=tag.getString(KEY);
            definition=next;
            steps=next.steps();
            spec=raw;
            pulse=Math.clamp(tag.getInt("instrument_pulse"),0,200);
            for(int i=0;i<definition.channels.size();i++){
                double v=tag.getDouble("iw_"+i);
                values[i]=Double.isFinite(v)?Math.clamp(v,0,1):0;
            }
        }catch(RuntimeException ignored){ /* a broken item keeps its placeholder */ }
    }
    public static CompoundTag data(ItemStack stack) {
        return stack.getOrDefault(DataComponents.CUSTOM_DATA,CustomData.EMPTY).copyTag();
    }
    public ItemStack item() {
        var item=new ItemStack(Workshop.item(definition.template));
        var tag=new CompoundTag();
        tag.putString(KEY,hash);
        tag.putString(ID,definition.id);
        tag.putString("instrument_spec",spec);
        item.set(DataComponents.CUSTOM_DATA,CustomData.of(tag));
        item.set(DataComponents.CUSTOM_NAME,Component.literal(definition.name+" · "+definition.version));
        return item;
    }
    public double value(Module module,int channel) {
        if (module instanceof MNotchControllerModule notch) return notch.getPosition()/(double)notch.getMaxPosition();
        if (module instanceof KeyedReverserModule key) return (key.getPosition()+1)/2d;
        if (module instanceof SingleValveModule valve) return valve.getPosition()/4d;
        if (module instanceof MultiValveModule valve) return valve.getPosition()/5d;
        if (module instanceof Instruments.Control) return values[channel];
        if (module instanceof IInput control) return control.getAnalog()/15d;
        return values[channel];
    }
}

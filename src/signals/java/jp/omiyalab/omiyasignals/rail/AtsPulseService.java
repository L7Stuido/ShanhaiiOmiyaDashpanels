package jp.omiyalab.omiyasignals.rail;

import jp.omiyalab.omiyasignals.SignalRuntimeAccess;
import net.minecraft.nbt.CompoundTag;

/** Original ATS-S semantics: a two-tick output on entering a restrictive section, no startup pulse. */
public final class AtsPulseService {
    private String lastSection="";
    private boolean sampled;
    private int remaining;
    private long lastTick=Long.MIN_VALUE;
    private boolean output;
    public boolean sample(SignalRuntimeAccess.TrainSignal signal,long tick) {
        if(lastTick==tick)return output;
        lastTick=tick;
        String section=signal==null||signal.sectionId()==null?"":signal.sectionId();
        if(!sampled){lastSection=section;sampled=true;}
        else if(!section.equals(lastSection)) {
            if(!section.isEmpty()&&signal.power()>=6)remaining=3;
            lastSection=section;
        }
        if(remaining>0)remaining--;
        output=remaining>0;return output;
    }
    public void save(CompoundTag tag){tag.putString("LastSection",lastSection);tag.putBoolean("Sampled",sampled);}
    public void load(CompoundTag tag){lastSection=tag.getString("LastSection");sampled=tag.getBoolean("Sampled");remaining=0;lastTick=Long.MIN_VALUE;output=false;}
}

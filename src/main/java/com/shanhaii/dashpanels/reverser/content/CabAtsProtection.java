package com.shanhaii.dashpanels.reverser.content;

import java.util.Objects;
import jp.omiyalab.omiyasignals.SignalRuntimeAccess.TrainSignal;
import net.minecraft.nbt.CompoundTag;

/** The consist has one ATS timer. Button edge detectors stay local to each driving desk. */
public final class CabAtsProtection {
    public enum Phase { READY, INITIAL, WINDOW, TRIPPED }
    private Phase phase=Phase.READY;
    private int remaining;
    private String section="", reason="";
    private boolean restrictive, sampled, cut, awaitingMotion;
    public Phase phase(){return phase;}
    public int remaining(){return remaining;}
    public boolean tripped(){return phase==Phase.TRIPPED;}
    boolean needsStandbyUpdate(){return sampled||cut||phase!=Phase.READY;}
    public boolean cutTraction(){return cut||tripped();}
    public boolean switchOff(){
        boolean changed=sampled||restrictive||cut||awaitingMotion||phase!=Phase.READY||remaining!=0
                ||!section.isEmpty()||!reason.isEmpty();
        phase=Phase.READY;
        remaining=0;
        section=reason="";
        sampled=restrictive=cut=awaitingMotion=false;
        return changed;
    }
    public String description(){
        String status=switch(phase){
            case INITIAL -> "ATS 初期警告";
            case WINDOW -> "请点按 ATS 确认 · "+((remaining+19)/20)+" 秒";
            case TRIPPED -> "ATS 紧急制动锁定";
            case READY -> cut?"ATS 限制牵引":"ATS 监控中";
        };
        return reason.isEmpty()?status:status+"\n"+reason;
    }
    public boolean tick(boolean enabled,TrainSignal signal,boolean moving,boolean permittedMissing,
                     boolean located,boolean confirm,boolean reset,boolean stopped,boolean external){
        Phase oldPhase=phase;
        int oldRemaining=remaining;
        boolean oldCut=cut,oldAwaiting=awaitingMotion,oldSampled=sampled,oldRed=restrictive;
        String oldReason=reason,oldSection=section;
        boolean red=signal!=null&&signal.power()>=6;
        String next=signal==null?"":Objects.toString(signal.sectionId(),"");
        // A held confirmation before the five-second window cannot acknowledge a later alarm.
        if(phase==Phase.INITIAL){if(--remaining<=0){phase=Phase.WINDOW;remaining=100;}}
        else if(phase==Phase.WINDOW){
            if(confirm){phase=Phase.READY;remaining=0;}
            else if(--remaining<=0){phase=Phase.TRIPPED;reason="请停稳全列后点按 ATS 复位";}
        }
        if(tripped()&&reset){
            if(!stopped)reason="复位受阻 · 全列尚未停稳或速度不可用";
            else if(external)reason="复位受阻 · 外部紧急输入仍有效";
            else {phase=Phase.READY;reason="";}
        }
        boolean change=enabled&&red&&(!sampled||!restrictive||!section.equals(next));
        if(!enabled||!red)awaitingMotion=false;
        else if(change&&!moving)awaitingMotion=true;
        if(enabled&&red&&moving&&(change||awaitingMotion)&&phase==Phase.READY){
            awaitingMotion=false;
            phase=Phase.INITIAL;remaining=40;reason="";
        }
        sampled=enabled;
        restrictive=red;section=next;
        cut=enabled&&(red||signal==null&&!(located&&permittedMissing));
        if(!tripped())reason=!enabled?"":red?"限制信号":signal!=null?"":!located?"轨道定位不可用":permittedMissing?"已准许无信号行驶":"当前轨段无行车许可";
        return oldPhase!=phase||oldRemaining!=remaining||oldCut!=cut||oldAwaiting!=awaitingMotion
                ||oldSampled!=sampled||oldRed!=restrictive||!oldReason.equals(reason)||!oldSection.equals(section);
    }
    public boolean copyFrom(CabAtsProtection other){
        if(phase==other.phase&&remaining==other.remaining&&section.equals(other.section)&&reason.equals(other.reason)
                &&restrictive==other.restrictive&&sampled==other.sampled&&cut==other.cut&&awaitingMotion==other.awaitingMotion)return false;
        phase=other.phase;remaining=other.remaining;section=other.section;reason=other.reason;
        restrictive=other.restrictive;sampled=other.sampled;cut=other.cut;awaitingMotion=other.awaitingMotion;return true;
    }
    public CompoundTag save(){
        var n=new CompoundTag();n.putString("phase",phase.name());n.putInt("remaining",remaining);
        n.putString("section",section);n.putString("reason",reason);n.putBoolean("red",restrictive);
        n.putBoolean("sampled",sampled);n.putBoolean("cut",cut);n.putBoolean("awaiting_motion",awaitingMotion);return n;
    }
    public void load(CompoundTag n){
        try{phase=Phase.valueOf(n.getString("phase"));}catch(IllegalArgumentException old){phase=Phase.READY;}
        remaining=n.getInt("remaining");section=n.getString("section");reason=n.getString("reason");
        restrictive=n.getBoolean("red");sampled=n.getBoolean("sampled");cut=n.getBoolean("cut");awaitingMotion=n.getBoolean("awaiting_motion");
    }
}


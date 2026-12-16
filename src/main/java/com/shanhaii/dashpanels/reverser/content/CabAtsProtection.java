package com.shanhaii.dashpanels.reverser.content;

import java.util.Objects;
import java.util.UUID;
import jp.omiyalab.omiyasignals.SignalRuntimeAccess.TrainSignal;
import jp.omiyalab.omiyasignals.compat.PhysicalSignalSample;
import jp.omiyalab.omiyasignals.data.DispatchSavedData;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;

/** One warning state per consist. Red protection is independent of advisory acknowledgements. */
public final class CabAtsProtection {
    public enum Phase { READY, INITIAL, WINDOW, TRIPPED }
    private Phase phase=Phase.READY;
    private long deadline, yellowResetAt;
    private boolean sampled, restrictive, cut, awaitingMotion, startup, startupBrake, yellow;
    private boolean redActive, redConfirmed, yellowActive, yellowConfirmed, stationConfirmed;
    private String section="", reason="", stationWarning="", targetEdge="";
    private UUID stationId,trackId;
    private double targetFraction, targetLength;

    public void approachingStop(String station, UUID stationId, UUID trackId, String edge, double fraction,double length) {
        stationWarning=station; this.stationId=stationId; this.trackId=trackId; targetEdge=edge;
        targetFraction=fraction; targetLength=length; stationConfirmed=false;
    }
    public void approachingStop(String station) { approachingStop(station,null,null,"",0,0); }
    public boolean atStopTarget(ServerLevel level, PhysicalSignalSample sample) {
        if(stationWarning.isEmpty() || sample==null || !Double.isFinite(sample.fraction()))return false;
        var data=DispatchSavedData.get(level.getServer());
        var station=stationId==null?null:data.getStation(stationId);
        if(targetEdge.isEmpty() && stationId==null){
            // A pre-1.1.157 save only carries the station name. Require a unique matching platform.
            return data.stations().stream().filter(s->s.name().equals(stationWarning)&&s.dimension().equals(sample.dimension()))
                    .flatMap(s->s.tracks().stream()).filter(t->t.contains(sample.edgeId(),sample.fraction(),sample.fraction())).count()==1;
        }
        if(station!=null){
            var tracks=station.tracks().stream().filter(t->trackId!=null ? trackId.equals(t.id())
                    : t.contains(targetEdge,targetFraction,targetFraction)).toList();
            if(tracks.size()==1)return tracks.getFirst().contains(sample.edgeId(),sample.fraction(),sample.fraction());
        }
        // Legacy routes without a platform still have a surveyed stopping point.
        return trackId==null && targetEdge.equals(sample.edgeId()) && targetLength>0 && Math.abs(targetFraction-sample.fraction())*targetLength<=.75;
    }
    void powerOn(){sampled=false;}
    public boolean needsStartupBrake(){return startup&&!startupBrake;}
    public boolean confirmed() {
        return redActive && redConfirmed || yellowActive && yellowConfirmed || !stationWarning.isEmpty() && stationConfirmed;
    }
    public Phase phase(){return phase;}
    public int remaining(){return phase==Phase.WINDOW?(int)Math.clamp((deadline-System.currentTimeMillis()+49)/50,0,100):0;}
    public boolean tripped(){return phase==Phase.TRIPPED;}
    boolean needsStandbyUpdate(){return sampled||cut||soundMask()!=0;}
    public boolean cutTraction(){return cut||tripped();}
    public int soundMask(){
        boolean unconfirmed=redActive&&!redConfirmed || yellowActive&&!yellowConfirmed || !stationWarning.isEmpty()&&!stationConfirmed;
        if(unconfirmed || startup&&!redActive&&!yellowActive&&stationWarning.isEmpty())return 3;
        return startup||redActive||yellowActive||!stationWarning.isEmpty()?1:0;
    }
    public boolean switchOff(){
        boolean changed=needsStandbyUpdate()||restrictive||awaitingMotion||!reason.isEmpty();
        phase=Phase.READY;deadline=yellowResetAt=0;
        sampled=restrictive=cut=awaitingMotion=startup=startupBrake=yellow=false;
        redActive=redConfirmed=yellowActive=yellowConfirmed=stationConfirmed=false;
        section=reason=stationWarning=targetEdge="";stationId=trackId=null;targetFraction=targetLength=0;
        return changed;
    }
    private String instruction(){
        if(tripped())return redConfirmed?"紧急锁定 · 停稳后点按 ATS 复位":"紧急锁定 · 请点按 ATS 确认";
        if(phase==Phase.WINDOW)return "红灯警告 · 请点按 ATS 确认 · "+((remaining()+19)/20)+" 秒";
        // Once the signal has cleared, a pending stop acknowledgement takes priority
        // over the reminder to reset a previously confirmed red at standstill.
        if(!restrictive && !startup && !stationWarning.isEmpty() && !stationConfirmed)
            return stationWarning+" · 接近停车站，请点按 ATS 确认";
        if(redActive)return "红灯已确认 · 全列停稳后点按 ATS 复位";
        if(startup)return startupBrake?"启动检查 · 请点按 ATS 确认":"启动检查 · 先操作制动手柄，再按 ATS 确认";
        if(!stationWarning.isEmpty())return stationWarning+(stationConfirmed?" · 目标股道停妥后点按 ATS 复位":" · 接近停车站，请点按 ATS 确认");
        if(yellowActive){
            if(!yellowConfirmed)return "黄灯警告 · 请点按 ATS 确认";
            long seconds=Math.max(0,(yellowResetAt-System.currentTimeMillis()+999)/1000);
            return seconds>0?"黄灯已确认 · "+seconds+" 秒后可复位":"黄灯已确认 · 可点按 ATS 复位";
        }
        return reason.isBlank()?"ATS 监控中":reason;
    }
    public String description(){
        String text=instruction();
        if(startup && !text.contains("启动检查"))text+="\n启动检查";
        if(yellowActive&&!yellowConfirmed&&!text.contains("黄灯警告"))text+="\n黄灯警告";
        if(tripped()&&!reason.isEmpty())text+="\n"+reason;
        return text;
    }
    public com.shanhaii.omiyadashpanels.cab.DeskDisplay.Notice notice(TrainSignal signal,boolean enabled,boolean internal,boolean emergency){
        String aspect=signal==null?"无信号":switch(signal.power()){
            case 0->"绿灯";case 3->"减速";case 6->signal.coupling()?"连挂许可":"黄灯";case 9->"红灯";default->"信号码 "+signal.power();};
        String action=!enabled?"ATS 关闭":!internal?"外置 ATS":instruction();
        if(enabled&&internal&&signal!=null&&signal.coupling()){
            String target=jp.omiyalab.omiyasignals.SignalRuntimeAccess.provider().trainLabel(signal.couplingTarget());
            action="目标 "+target+" · 限速 5 km/h"+(cut?" · 切除牵引":"")+(soundMask()!=0?" · "+action:"");
        }
        if(emergency&&!tripped())action="紧急制动";
        return new com.shanhaii.omiyadashpanels.cab.DeskDisplay.Notice(aspect+" · "+action,emergency||enabled&&internal&&(soundMask()!=0||restrictive));
    }
    public boolean tick(boolean enabled,TrainSignal signal,boolean moving,boolean permittedMissing,boolean located,
                        boolean confirm,boolean reset,boolean stopped,boolean external){
        return tick(enabled,signal,moving,permittedMissing,located,confirm,reset,stopped,external,false,0);
    }
    public boolean tick(boolean enabled,TrainSignal signal,boolean moving,boolean permittedMissing,boolean located,
                        boolean confirm,boolean reset,boolean stopped,boolean external,boolean brakeApplied,double speedKmh){
        return tick(enabled,signal,moving,permittedMissing,located,confirm,reset,stopped,external,brakeApplied,speedKmh,false,System.currentTimeMillis());
    }
    boolean tick(boolean enabled,TrainSignal signal,boolean moving,boolean permittedMissing,boolean located,
                 boolean confirm,boolean reset,boolean stopped,boolean external,boolean brakeApplied,double speedKmh,
                 boolean atStation,long now){
        if(!enabled){boolean changed=sampled||cut;sampled=false;cut=false;return changed;}
        boolean oldCut=cut;
        String oldReason=reason;
        boolean changed=false;
        boolean red=signal!=null&&signal.power()==9;
        boolean caution=signal!=null&&signal.power()==6&&!signal.coupling();
        String next=signal==null?"":Objects.toString(signal.sectionId(),"");
        boolean newRed=red&&(!sampled||!restrictive||!section.equals(next));
        boolean newYellow=caution&&(!yellow||!section.equals(next));
        if(phase==Phase.WINDOW && now>=deadline){phase=Phase.TRIPPED;changed=true;}
        if(confirm){
            if(startup&&startupBrake){startup=startupBrake=false;changed=true;}
            if(redActive&&!redConfirmed){
                redConfirmed=changed=true;
                if(!tripped())phase=Phase.READY;
            }
            if(yellowActive&&!yellowConfirmed){yellowConfirmed=changed=true;yellowResetAt=now+10000;}
            if(!stationWarning.isEmpty()&&!stationConfirmed){stationConfirmed=changed=true;}
        }
        if(!sampled){startup=true;startupBrake=false;changed=true;}
        else if(startup&&brakeApplied&&!startupBrake){startupBrake=changed=true;}
        if(newRed&&!moving)awaitingMotion=true;
        if(!red)awaitingMotion=false;
        if(red&&(moving||yellowActive)&&(newRed||awaitingMotion)){
            awaitingMotion=false;
            if(!redActive||redConfirmed&&!tripped()){
                redActive=true;redConfirmed=false;deadline=now+5000;phase=Phase.WINDOW;changed=true;
            }
            yellowActive=yellowConfirmed=false;yellowResetAt=0;
        }
        if(newYellow){yellowActive=true;yellowConfirmed=false;yellowResetAt=0;changed=true;}
        reason=red?"限制信号":signal!=null?"":!located?"轨道定位不可用":permittedMissing?"已准许无信号行驶":"当前轨段无行车许可";
        if(reset&&!confirm){
            if(redActive&&redConfirmed){
                if(!stopped)reason="复位受阻 · 全列尚未停稳或速度不可用";
                else if(external)reason="复位受阻 · 外部紧急输入仍有效";
                else {phase=Phase.READY;redActive=redConfirmed=false;changed=true;}
            }
            if(yellowActive&&yellowConfirmed&&now>=yellowResetAt&&!red){
                yellowActive=yellowConfirmed=false;changed=true;
            }
            if(!stationWarning.isEmpty()&&stationConfirmed&&atStation){
                stationWarning=targetEdge="";stationId=trackId=null;stationConfirmed=false;changed=true;
            }
        }
        cut=red||signal!=null&&signal.coupling()&&speedKmh>=TrainSignal.COUPLING_KMH||signal==null&&!(located&&permittedMissing);
        changed|=yellow!=caution||restrictive!=red||!section.equals(next);
        sampled=true;yellow=caution;restrictive=red;section=next;
        return changed||cut!=oldCut||!reason.equals(oldReason);
    }
    public boolean copyFrom(CabAtsProtection o){
        if(this==o)return false;
        if(phase==o.phase&&deadline==o.deadline&&yellowResetAt==o.yellowResetAt&&sampled==o.sampled&&restrictive==o.restrictive
                &&cut==o.cut&&awaitingMotion==o.awaitingMotion&&startup==o.startup&&startupBrake==o.startupBrake
                &&yellow==o.yellow&&redActive==o.redActive&&redConfirmed==o.redConfirmed&&yellowActive==o.yellowActive
                &&yellowConfirmed==o.yellowConfirmed&&stationConfirmed==o.stationConfirmed&&section.equals(o.section)
                &&reason.equals(o.reason)&&stationWarning.equals(o.stationWarning)&&Objects.equals(stationId,o.stationId)
                &&Objects.equals(trackId,o.trackId)&&targetEdge.equals(o.targetEdge)&&targetFraction==o.targetFraction&&targetLength==o.targetLength)return false;
        phase=o.phase;deadline=o.deadline;yellowResetAt=o.yellowResetAt;sampled=o.sampled;restrictive=o.restrictive;
        cut=o.cut;awaitingMotion=o.awaitingMotion;startup=o.startup;startupBrake=o.startupBrake;yellow=o.yellow;
        redActive=o.redActive;redConfirmed=o.redConfirmed;yellowActive=o.yellowActive;yellowConfirmed=o.yellowConfirmed;
        stationConfirmed=o.stationConfirmed;section=o.section;reason=o.reason;stationWarning=o.stationWarning;
        stationId=o.stationId;trackId=o.trackId;targetEdge=o.targetEdge;targetFraction=o.targetFraction;targetLength=o.targetLength;return true;
    }
    public CompoundTag save(){
        var n=new CompoundTag();n.putString("phase",phase.name());n.putLong("deadline",deadline);n.putLong("yellowResetAt",yellowResetAt);
        n.putBoolean("startup",startup);n.putBoolean("startupBrake",startupBrake);n.putBoolean("yellow",yellow);
        n.putBoolean("yellowWarning",yellowActive);n.putBoolean("yellowConfirmed",yellowConfirmed);
        n.putBoolean("redActive",redActive);n.putBoolean("redConfirmed",redConfirmed);
        n.putString("stationWarning",stationWarning);n.putBoolean("stationConfirmed",stationConfirmed);
        if(stationId!=null)n.putUUID("stationId",stationId);if(trackId!=null)n.putUUID("trackId",trackId);
        n.putString("targetEdge",targetEdge);n.putDouble("targetFraction",targetFraction);n.putDouble("targetLength",targetLength);
        n.putString("section",section);n.putString("reason",reason);n.putBoolean("red",restrictive);
        n.putBoolean("sampled",sampled);n.putBoolean("cut",cut);n.putBoolean("awaiting_motion",awaitingMotion);return n;
    }
    public void load(CompoundTag n){
        try{phase=Phase.valueOf(n.getString("phase"));}catch(IllegalArgumentException old){phase=Phase.READY;}
        deadline=n.contains("deadline")?n.getLong("deadline"):System.currentTimeMillis()+Math.clamp(n.getInt("remaining"),1,100)*50L;
        if(phase==Phase.INITIAL)phase=Phase.WINDOW;
        redActive=n.getBoolean("redActive")||phase!=Phase.READY;redConfirmed=n.getBoolean("redConfirmed");
        startup=n.getBoolean("startup");startupBrake=n.getBoolean("startupBrake");yellow=n.getBoolean("yellow");
        yellowActive=n.getBoolean("yellowWarning");yellowConfirmed=n.getBoolean("yellowConfirmed");yellowResetAt=n.getLong("yellowResetAt");
        stationWarning=n.getString("stationWarning");stationConfirmed=n.getBoolean("stationConfirmed");
        stationId=n.hasUUID("stationId")?n.getUUID("stationId"):null;trackId=n.hasUUID("trackId")?n.getUUID("trackId"):null;
        targetEdge=n.getString("targetEdge");targetFraction=n.getDouble("targetFraction");targetLength=n.getDouble("targetLength");
        section=n.getString("section");reason=n.getString("reason");restrictive=n.getBoolean("red");sampled=n.getBoolean("sampled");
        cut=n.getBoolean("cut");awaitingMotion=n.getBoolean("awaiting_motion");
    }
}

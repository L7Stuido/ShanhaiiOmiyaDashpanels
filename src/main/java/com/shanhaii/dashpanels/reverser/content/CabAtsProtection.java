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
    private boolean startup, startupBrake, yellow, yellowWarning, chime;
    private String stationWarning = "";
    public void approachingStop(String station) {
        stationWarning = station;
        chime = true;
    }
    boolean takeChime() { boolean play = chime; chime = false; return play; }
    void powerOn() {
        sampled = false;
    }
    public boolean needsStartupBrake() { return startup && !startupBrake; }
    public Phase phase(){return phase;}
    public int remaining(){return remaining;}
    public boolean tripped(){return phase==Phase.TRIPPED;}
    boolean needsStandbyUpdate(){return sampled||cut||phase!=Phase.READY;}
    public boolean cutTraction(){return cut||tripped();}
    public boolean switchOff(){
        boolean changed=startup||yellowWarning||!stationWarning.isEmpty()||sampled||restrictive||cut||awaitingMotion||phase!=Phase.READY||remaining!=0
                ||!section.isEmpty()||!reason.isEmpty();
        startup = startupBrake = yellow = yellowWarning = chime = false;
        stationWarning = "";
        phase=Phase.READY;
        remaining=0;
        section=reason="";
        sampled=restrictive=cut=awaitingMotion=false;
        return changed;
    }
    public com.shanhaii.omiyadashpanels.cab.DeskDisplay.Notice notice(TrainSignal signal, boolean enabled, boolean internal, boolean emergency) {
        String aspect = signal == null ? "无信号" : switch (signal.power()) {
            case 0 -> "绿灯"; case 3 -> "减速"; case 6 -> signal.coupling() ? "连挂许可" : "黄灯";
            case 9 -> "红灯"; default -> "信号码 " + signal.power();
        };
        boolean monitored = enabled && internal;
        String action;
        boolean flash = false;
        if (emergency || monitored && tripped()) {
            action = monitored && tripped() ? "紧急锁定 · 停稳后点按 ATS 复位" : "紧急制动";
            flash = true;
        } else if (monitored && (restrictive || phase != Phase.READY)) {
            action = phase == Phase.WINDOW ? "请点按 ATS 确认" : phase == Phase.INITIAL ? "ATS 初期警告" : "切除牵引";
            flash = true;
        } else if (monitored && startup) {
            action = startupBrake ? "启动检查 · 请点按 ATS 确认" : "启动检查 · 先操作制动手柄，再按 ATS 确认";
            flash = true;
        } else if (monitored && !stationWarning.isEmpty()) {
            action = "接近停车站 " + stationWarning + " · 请点按 ATS 确认";
            flash = true;
        } else if (signal != null && signal.coupling()) {
            String target = jp.omiyalab.omiyasignals.SignalRuntimeAccess.provider().trainLabel(signal.couplingTarget());
            action = "目标 " + target + " · 限速 5 km/h" + (monitored && cut ? " · 切除牵引" : "");
        } else if (monitored && (yellowWarning || yellow)) {
            action = yellowWarning ? "黄灯警告 · 请点按 ATS 确认" : "已确认";
            flash = true;
        } else {
            action = !enabled ? "ATS 关闭" : !internal ? "外置 ATS" : reason.isBlank() ? "ATS 监控中" : reason;
        }
        return new com.shanhaii.omiyadashpanels.cab.DeskDisplay.Notice(aspect + " · " + action, flash);
    }

    public String description(){
        String status=switch(phase){
            case INITIAL -> "ATS 初期警告";
            case WINDOW -> "请点按 ATS 确认 · "+((remaining+19)/20)+" 秒";
            case TRIPPED -> "ATS 紧急制动锁定";
            case READY -> cut?"ATS 限制牵引":"ATS 监控中";
        };
        var lines = new java.util.ArrayList<String>();
        lines.add(status);
        if (!reason.isEmpty()) lines.add(reason);
        if (startup) lines.add(startupBrake ? "启动检查 · 请点按 ATS 确认" : "启动检查 · 请先操作制动手柄，再点按 ATS 确认");
        if (yellowWarning) lines.add("黄灯警告 · 请点按 ATS 确认");
        if (!stationWarning.isEmpty()) lines.add("接近停车站 " + stationWarning + " · 请点按 ATS 确认");
        return String.join("\n", lines);
    }
    public boolean tick(boolean enabled,TrainSignal signal,boolean moving,boolean permittedMissing,
                        boolean located,boolean confirm,boolean reset,boolean stopped,boolean external) {
        return tick(enabled,signal,moving,permittedMissing,located,confirm,reset,stopped,external,false,0);
    }
    public boolean tick(boolean enabled,TrainSignal signal,boolean moving,boolean permittedMissing,
                     boolean located,boolean confirm,boolean reset,boolean stopped,boolean external,
                     boolean brakeApplied,double speedKmh){
        boolean alertsChanged = false;
        if (enabled) {
            if (confirm) {
                if (startup && startupBrake) { startup = false; startupBrake = false; alertsChanged = true; }
                alertsChanged |= yellowWarning || !stationWarning.isEmpty();
                yellowWarning = false;
                stationWarning = "";
            }
            if (!sampled) {
                startup = true;
                startupBrake = false;
                chime = alertsChanged = true;
            } else if (startup && brakeApplied && !startupBrake) {
                startupBrake = alertsChanged = true;
            }
            boolean ordinaryYellow = signal != null && signal.power() == 6 && !signal.coupling();
            if (ordinaryYellow && (!yellow || !section.equals(signal.sectionId()))) {
                yellowWarning = true;
                chime = alertsChanged = true;
            }
            alertsChanged |= yellow != ordinaryYellow;
            yellow = ordinaryYellow;
        }
        Phase oldPhase=phase;
        int oldRemaining=remaining;
        boolean oldCut=cut,oldAwaiting=awaitingMotion,oldSampled=sampled,oldRed=restrictive;
        String oldReason=reason,oldSection=section;
        boolean red=signal!=null&&signal.power()==9;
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
            phase=Phase.INITIAL;remaining=40;reason="";chime=true;
        }
        sampled=enabled;
        restrictive=red;section=next;
        boolean shunting = signal != null && signal.coupling();
        boolean overSpeed = shunting && speedKmh >= TrainSignal.COUPLING_KMH;
        cut=enabled&&(red||overSpeed||signal==null&&!(located&&permittedMissing));
        if (!tripped()) {
            if (!enabled) reason = "";
            else if (red) reason = "限制信号";
            else if (shunting) reason = (overSpeed?"连挂限速 · 切除牵引":"连挂许可")+" · "+(int)TrainSignal.COUPLING_KMH+" km/h";
            else if (signal!=null) reason = "";
            else if (!located) reason = "轨道定位不可用";
            else reason = permittedMissing ? "已准许无信号行驶" : "当前轨段无行车许可";
        }
        return alertsChanged||oldPhase!=phase||oldRemaining!=remaining||oldCut!=cut||oldAwaiting!=awaitingMotion
                ||oldSampled!=sampled||oldRed!=restrictive||!oldReason.equals(reason)||!oldSection.equals(section);
    }
    public boolean copyFrom(CabAtsProtection other){
        boolean sameAlerts = startup==other.startup && startupBrake==other.startupBrake && yellow==other.yellow
                && yellowWarning==other.yellowWarning && stationWarning.equals(other.stationWarning);
        startup=other.startup; startupBrake=other.startupBrake; yellow=other.yellow;
        yellowWarning=other.yellowWarning; stationWarning=other.stationWarning;
        if(sameAlerts && phase==other.phase&&remaining==other.remaining&&section.equals(other.section)&&reason.equals(other.reason)
                &&restrictive==other.restrictive&&sampled==other.sampled&&cut==other.cut&&awaitingMotion==other.awaitingMotion)return false;
        phase=other.phase;remaining=other.remaining;section=other.section;reason=other.reason;
        restrictive=other.restrictive;sampled=other.sampled;cut=other.cut;awaitingMotion=other.awaitingMotion;return true;
    }
    public CompoundTag save(){
        var n=new CompoundTag();n.putString("phase",phase.name());n.putInt("remaining",remaining);
        n.putBoolean("startup",startup); n.putBoolean("startupBrake",startupBrake);
        n.putBoolean("yellow",yellow); n.putBoolean("yellowWarning",yellowWarning); n.putString("stationWarning",stationWarning);
        n.putString("section",section);n.putString("reason",reason);n.putBoolean("red",restrictive);
        n.putBoolean("sampled",sampled);n.putBoolean("cut",cut);n.putBoolean("awaiting_motion",awaitingMotion);return n;
    }
    public void load(CompoundTag n){
        try{phase=Phase.valueOf(n.getString("phase"));}catch(IllegalArgumentException old){phase=Phase.READY;}
        startup=n.getBoolean("startup"); startupBrake=n.getBoolean("startupBrake");
        yellow=n.getBoolean("yellow"); yellowWarning=n.getBoolean("yellowWarning"); stationWarning=n.getString("stationWarning"); chime=false;
        remaining=n.getInt("remaining");section=n.getString("section");reason=n.getString("reason");
        restrictive=n.getBoolean("red");sampled=n.getBoolean("sampled");cut=n.getBoolean("cut");awaitingMotion=n.getBoolean("awaiting_motion");
    }
}


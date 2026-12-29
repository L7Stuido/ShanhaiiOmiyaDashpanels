package com.shanhaii.omiyadashpanels.instrument;

import net.minecraft.nbt.CompoundTag;

/** A wiper motor's phase is measured from its park position, one full round trip per turn. */
public record WiperMotion(int mode, long anchor, double phaseAtAnchor, int period) {
    public static final int OFF=0, SINGLE=1, INTERMITTENT=2, LOW=3, HIGH=4;
    static final int SLOW_TICKS=36, FAST_TICKS=20, INTERVAL_TICKS=100;
    public static final WiperMotion PARKED=new WiperMotion(OFF,0,0,SLOW_TICKS);

    public static boolean channel(String source) {
        return "WIPER".equals(source) || "WIPER_A".equals(source) || "WIPER_B".equals(source);
    }

    public static int selected(InstrumentState data) {
        var definition=data.definition;
        if (definition.channels.isEmpty() || !channel(definition.channels.getFirst().source)) return -1;
        if (definition.template==Instrument.Template.SWITCH)
            return data.values[0]>0 ? LOW : OFF;
        if (definition.template!=Instrument.Template.LEVER || definition.combined!=null) return -1;
        if (data.steps.length==2) return data.values[0]>0 ? LOW : OFF;
        return data.steps.length==5 ? (int)Math.round(data.values[0]*4) : -1;
    }

    public static String label(int mode) {
        return switch (mode) {
            case SINGLE -> "点刮";
            case INTERMITTENT -> "间歇";
            case LOW -> "低速";
            case HIGH -> "高速";
            default -> "关";
        };
    }

    private double phase(long now, float partial) {
        if (mode==OFF && phaseAtAnchor==0) return 0;
        // Subtract whole ticks before converting to double, including on long-running servers.
        double elapsed=now<anchor ? 0 : (now-anchor) + (Float.isFinite(partial)?Math.clamp(partial,0f,1f):0f);
        double ticks=phaseAtAnchor*period + elapsed;
        if (mode==INTERMITTENT) ticks%=INTERVAL_TICKS;
        else if (mode==LOW || mode==HIGH) ticks%=period;
        return ticks>=period ? 0 : ticks/period;
    }

    public boolean finished(long tick) {
        return mode==SINGLE && tick-anchor >= (1-phaseAtAnchor)*period;
    }

    /** Preserve direction as well as displacement when changing speed or switching off mid-stroke. */
    public WiperMotion select(int next,long now) {
        if (next==mode) return this;
        double phase=phase(now,0);
        if (next==OFF) return phase==0 ? PARKED : new WiperMotion(OFF,now,phase,period);
        return new WiperMotion(next,now,phase,next==HIGH?FAST_TICKS:SLOW_TICKS);
    }

    public float[] sample(long tick,float partial) {
        double phase=phase(tick,partial);
        int selected=finished(tick) ? OFF : mode;
        return frame(selected,phase);
    }

    static float[] frame(int selected,double phase) {
        return new float[]{selected,(float)(.5-.5*Math.cos(2*Math.PI*phase)),(float)phase};
    }

    void save(CompoundTag tag) {
        tag.putLong("wiper_tick",anchor);
        tag.putDouble("wiper_phase",phaseAtAnchor);
        tag.putInt("wiper_period",period);
    }

    static WiperMotion load(CompoundTag tag,int selected) {
        if (selected<0) return PARKED;
        double phase=tag.getDouble("wiper_phase");
        if (!Double.isFinite(phase) || phase<0 || phase>=1) phase=0;
        int period=selected==HIGH || selected==OFF && tag.getInt("wiper_period")==FAST_TICKS ? FAST_TICKS : SLOW_TICKS;
        return new WiperMotion(selected,tag.getLong("wiper_tick"),phase,period);
    }
}

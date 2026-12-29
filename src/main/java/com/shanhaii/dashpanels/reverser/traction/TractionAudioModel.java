package com.shanhaii.dashpanels.reverser.traction;

/** Audible motor effort is relative to usable axle force, not a nominal 120 t locomotive. */
public final class TractionAudioModel {
    private TractionAudioModel() {}
    public record Layer(double pitch,double gain) {}
    public record Frame(Layer wheel,Layer power,Layer sync,Layer wind) {
        public Layer layer(int index){return switch(index){case 0->wheel;case 1->power;case 2->sync;case 3->wind;default->throw new IllegalArgumentException("sound layer");};}
    }
    private static final Layer SILENT=new Layer(1,0);
    private static double clamp(double v,double lo,double hi){return Math.clamp(v,lo,hi);}
    public static double effort(TractionSettings p,PhysicalTraction.Status s,double gravity,double weather,double request){
        if(request<=0||s.powered()<=0||s.bogeys()<=0||s.tractionKN()<=0)return 0;
        double axleLimit=TractionMath.product(s.massT(),gravity*weather*(double)s.powered()/s.bogeys());
        axleLimit=TractionMath.product(axleLimit,p.adhesion());
        double reference=Math.min(axleLimit,Math.min(p.forceKN(),p.powerKW()/Math.max(1,Math.abs(s.speedKmh())/3.6)));
        return relativeEffort(s.tractionKN(),reference);
    }
    static double relativeEffort(double delivered,double reference){
        if(!(reference>0)||!Double.isFinite(reference)||!Double.isFinite(delivered))return 0;
        return Math.sqrt(clamp(delivered/reference,0,1));
    }
    /** Air brakes leave wheel/gear sound, but never invent regenerative inverter load. */
    public static Frame frame(int profile,double speedKmh,double load,double brake){
        double speed=Double.isFinite(speedKmh)?Math.abs(speedKmh):0;
        load=Double.isFinite(load)?clamp(load,0,1):0;brake=Double.isFinite(brake)?clamp(brake,0,1):0;
        double rolling=clamp(speed/3,0,1);
        if(profile<0||profile>=5)return new Frame(SILENT,SILENT,SILENT,SILENT);
        var wind=new Layer(clamp(.8+speed/400,.8,1.4),Math.min(.22,.12*Math.pow(Math.max(0,speed-8)/152,1.6)));
        if(profile==4)return new Frame(new Layer(clamp(.5+speed/80,.5,2),rolling*.12),
                new Layer(clamp(.6+load*.8+speed/400,.5,2),.16+load*.32),SILENT,wind);
        if(profile<2){double wheelPitch=clamp(.5+speed/(profile==0?60:76),.5,2);
            return new Frame(new Layer(wheelPitch,rolling*(.14+Math.min(.12,speed/700)+brake*.02)),
                    new Layer(wheelPitch,load*.24),SILENT,wind);}
        // AC machines have a quieter gear bed, a distinct asynchronous carrier and
        // a synchronous pulse layer. Crossfades avoid changing whole loops abruptly.
        double transition=clamp((speed-(profile==2?38:48))/12,0,1);
        double lowPitch,highPitch;
        if(profile==2){
            double[] notes={349.23,392,440,466.16,523.25,587.33,659.25,698.46};
            lowPitch=speed<22?notes[Math.min(7,(int)(speed/2.75))]/349.23:2;
            highPitch=clamp(pulses(speed,70,80)*(40+speed*1.65)/810,.5,2);
        }else{
            lowPitch=clamp((920+speed*12)/920,.5,2);
            highPitch=clamp(pulses(speed,80,90)*(60+speed*2.5)/1800,.5,2);
        }
        return new Frame(new Layer(clamp(.5+speed/90,.5,2),rolling*(.055+Math.min(.055,speed/1600)+brake*.015)),
                new Layer(lowPitch,load*.48*Math.sqrt(1-transition)),new Layer(highPitch,load*.42*Math.sqrt(transition)),wind);
    }
    private static double pulses(double speed,double start,double end){double x=clamp((speed-start)/(end-start),0,1);return 9-4*x*x*(3-2*x);}
}

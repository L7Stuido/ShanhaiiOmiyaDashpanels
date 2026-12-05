package dev.ryanhcode.sable.physics.impl.rapier;

/** Exercises the Linux JNI library before publishing it in the companion mod. */
public final class Rapier3D {
    static native long initialize(double gx,double gy,double gz,double drag);
    static native void createBox(long scene,int id,double mass,double x,double y,double z,double[] pose);
    static native void step(long scene,double dt);
    static native void getPose(long scene,int id,double[] pose);
    static native void addLinearAngularVelocities(long scene,int id,double x,double y,double z,double ax,double ay,double az,boolean wake);
    static native void wakeUpObject(long scene,int id);
    static native void getLinearVelocity(long scene,int id,double[] velocity);
    static native void dispose(long scene);

    public static void main(String[] arguments) {
        System.load(arguments[0]);
        for(double speed : new double[]{1.4, -1.4, 2.4, 3.0}){
            long scene=initialize(0,0,0,0);
            try {
                double[] pose={12769,110,18367,0,0,0,1};
                createBox(scene,1,1,.5,.5,.5,pose);
                double[] velocity = new double[3];
                for(int i=0;i<200;i++){
                    wakeUpObject(scene,1);
                    getLinearVelocity(scene,1,velocity);
                    addLinearAngularVelocities(scene,1,0,0,speed/3.6-velocity[2],0,0,0,true);
                    step(scene,.025);
                }
                getPose(scene,1,pose);
                double delta=pose[2]-18367;
                if(Math.abs(delta-speed/3.6*5)>.01)throw new AssertionError("displacement "+delta);
                System.out.println("LINUX_RAPIER_CREEP kmh="+speed+" dz="+delta);
            } finally { dispose(scene); }
        }
    }
}

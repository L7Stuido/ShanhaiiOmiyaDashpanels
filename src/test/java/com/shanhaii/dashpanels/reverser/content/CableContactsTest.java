package com.shanhaii.dashpanels.reverser.content;

import org.joml.Matrix4d;
import org.joml.Vector3d;
import org.junit.jupiter.api.Test;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;

class CableContactsTest {
    @Test void contactBesidePinnedPlugCannotWhipCableOutward(){
        var a=line(1,new Vector3d(0,0,0),new Vector3d(0,-.7,0));
        // Another socket overlaps the first segment very close to its immovable endpoint.
        var box=new CableContacts.Obstacle(new UUID(0,100),new Matrix4d().translation(-.1,-.025,-.1).scale(.2,.04,.2));
        double largestStep=0,largestStretch=0;
        for(int tick=0;tick<150;tick++){
            CableContacts.solve(List.of(a),List.of(box));
            for(int i=1;i<16;i++){
                largestStep=Math.max(largestStep,a.offset[i].distance(a.previous[i]));
                assertTrue(a.offset[i].length()<=.350001,"contact remains local");
                largestStretch=Math.max(largestStretch,a.sample(i,1,new Vector3d()).distance(a.sample(i-1,1,new Vector3d())));
            }
        }
        assertTrue(largestStep<=CableContacts.MAX_TICK_STEP+1e-9,"no single-tick collision kick");
        assertTrue(largestStretch<.1,"no long spike next to a fixed plug: "+largestStretch);
    }
    @Test void crowdedShortCablesStayLocalAndContinuous(){
        var paths=new ArrayList<CableContacts.Path>();
        for(int i=0;i<8;i++)paths.add(line(i+1,new Vector3d(i*.012,0,0),new Vector3d(.1-i*.012,-.5,0)));
        for(int tick=0;tick<160;tick++){
            CableContacts.solve(paths,List.of());
            for(var p:paths)for(int i=1;i<16;i++){
                assertTrue(p.offset[i].distance(p.previous[i])<=CableContacts.MAX_TICK_STEP+1e-9);
                assertTrue(p.offset[i].length()<=.350001);
                assertTrue(p.sample(i,1,new Vector3d()).distance(p.sample(i-1,1,new Vector3d()))<.12,"crowding creates no extended segment");
            }
        }
    }
    private static CableContacts.Path line(int id,Vector3d a,Vector3d b){
        var path=new CableContacts.Path(new UUID(0,id*2),new UUID(0,id*2+1));
        for(int i=0;i<=CableContacts.SEGMENTS;i++)path.base[i].set(a).lerp(b,i/(double)CableContacts.SEGMENTS);
        return path;
    }
    @Test void crossingCablesSeparateWithPinnedAnchors(){
        var a=line(1,new Vector3d(-1,0,0),new Vector3d(1,0,0));
        var b=line(2,new Vector3d(0,-1,0),new Vector3d(0,1,0));
        for(int i=0;i<40;i++)CableContacts.solve(List.of(a,b),List.of());
        assertTrue(a.sample(8,1,new Vector3d()).distance(b.sample(8,1,new Vector3d()))>=2*CableContacts.RADIUS);
        for(var p:List.of(a,b)){
            assertEquals(p.base[0],p.sample(0,1,new Vector3d()));
            assertEquals(p.base[16],p.sample(16,1,new Vector3d()));
            for(var offset:p.offset)assertTrue(offset.isFinite()&&offset.length()<=.750001);
        }
    }
    @Test void parallelAndCoincidentCablesRemainFiniteAndSeparate(){
        var a=line(1,new Vector3d(-1,0,0),new Vector3d(1,0,0));
        var b=line(2,new Vector3d(-1,0,0),new Vector3d(1,0,0));
        for(int i=0;i<50;i++)CableContacts.solve(List.of(a,b),List.of());
        assertTrue(a.sample(8,1,new Vector3d()).distance(b.sample(8,1,new Vector3d()))>.1);
        for(var p:List.of(a,b))for(var offset:p.offset)assertTrue(offset.isFinite());
    }
    @Test void rotatedSocketIsAvoidedAndOwnAnchorIsExempt(){
        Matrix4d cube=new Matrix4d().rotateZ(.5).translate(-.15,-.15,-.15).scale(.3);
        var a=line(1,new Vector3d(-1,0,0),new Vector3d(1,0,0));
        var obstacle=new CableContacts.Obstacle(new UUID(0,100),cube);
        for(int i=0;i<40;i++)CableContacts.solve(List.of(a),List.of(obstacle));
        var inverse=new Matrix4d(cube).invert();
        for(int i=5;i<12;i++){
            Vector3d p=inverse.transformPosition(a.sample(i,1,new Vector3d()));
            assertTrue(p.x<0||p.x>1||p.y<0||p.y>1||p.z<0||p.z>1,"node inside socket "+i);
        }
        a.clear();CableContacts.solve(List.of(a),List.of(new CableContacts.Obstacle(a.a,cube)));
        for(var offset:a.offset)assertEquals(0,offset.length(),1e-9);
    }
    @Test void removalRelaxesAndTeleportClearsCorrections(){
        var a=line(1,new Vector3d(-1,0,0),new Vector3d(1,0,0));
        var b=line(2,new Vector3d(0,-1,0),new Vector3d(0,1,0));
        CableContacts.solve(List.of(a,b),List.of());double before=a.offset[8].length();assertTrue(before>0);
        for(int i=0;i<100;i++)CableContacts.solve(List.of(a),List.of());
        assertTrue(a.offset[8].length()<before*.05);
        for(var p:a.base)p.add(10,0,0);a.resetIfTeleported();
        for(var offset:a.offset)assertEquals(0,offset.length());
    }
    @Test void densityBenchmarkAndWorkCap(){
        for(int n:new int[]{8,16,32}){
            List<CableContacts.Path> paths=new ArrayList<>();
            for(int i=0;i<n;i++){
                double angle=i*Math.PI/n;
                paths.add(line(i+1,new Vector3d(-Math.cos(angle),-Math.sin(angle),0),new Vector3d(Math.cos(angle),Math.sin(angle),0)));
            }
            List<CableContacts.Obstacle> boxes=List.of(new CableContacts.Obstacle(new UUID(0,10000),new Matrix4d().translation(.3,-.1,-.1).scale(.2)));
            for(int i=0;i<100;i++)CableContacts.solve(paths,boxes);
            long[] ns=new long[200];int checks=0;boolean limited=false;
            for(int i=0;i<ns.length;i++){
                long start=System.nanoTime();var stats=CableContacts.solve(paths,boxes);ns[i]=System.nanoTime()-start;
                checks=Math.max(checks,stats.checks());limited|=stats.limited();
            }
            Arrays.sort(ns);
            System.out.printf(Locale.ROOT,"CABLE_CONTACT_BENCH n=%d median_ms=%.3f p95_ms=%.3f max_checks=%d limited=%s%n",n,ns[100]/1e6,ns[190]/1e6,checks,limited);
            assertTrue(checks<=8193);
        }
    }
}

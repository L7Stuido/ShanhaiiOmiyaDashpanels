package cn.wanggong.railbrakes;

import com.shanhaii.dashpanels.reverser.content.CableContacts;
import com.shanhaii.dashpanels.reverser.content.CableCurve;
import org.joml.Vector3d;
import org.junit.jupiter.api.Test;
import java.util.UUID;
import static org.junit.jupiter.api.Assertions.*;

class BpHoseCurveTest {
    @Test void tautHoseLeavesEveryValveHorizontallyBeforeDrooping() {
        for (var out : new Vector3d[]{new Vector3d(1,0,0),new Vector3d(-1,0,0),new Vector3d(0,0,1),new Vector3d(0,0,-1)})
            for (double length : new double[]{.25,.75,1.25,3}) {
                var p = new CableContacts.Path(UUID.randomUUID(),UUID.randomUUID());
                var start = new Vector3d(12,100,-8);
                var end = new Vector3d(start).add(0,-Math.max(.04,length-.2125),0);
                BpHoseCurve.build(p.base,start,end,out,new Vector3d(0,-1,0),0);
                assertEquals(start,p.base[0]); assertEquals(end,p.base[16]);
                var first = p.base[1].sub(start,new Vector3d()).normalize();
                assertTrue(first.dot(out)>.98,"horizontal valve attachment at length "+length);
                assertTrue(p.base[8].y<start.y,"hose droops after outlet");
                assertTrue(p.base[8].sub(start,new Vector3d()).dot(out)>0,"curved outward");
                assertTrue(CableCurve.length(p.base)<start.distance(end)+.2,"bounded short bend");
                for(var v:p.base)assertTrue(v.isFinite());
            }
    }
    @Test void JoinedHoseReachesItsOwnFittingTailAlongTheNeck() {
        for(double slack:new double[]{0,.3,2}) {
            var p=new CableContacts.Path(UUID.randomUUID(),UUID.randomUUID());
            var end=new Vector3d(.7,-.9,0);
            BpHoseCurve.build(p.base,new Vector3d(),end,new Vector3d(1,0,0),new Vector3d(1,0,0),slack);
            assertEquals(end,p.base[16]);
            assertTrue(end.sub(p.base[15],new Vector3d()).normalize().x>.95,"hose joins fitting neck tangentially");
            if(slack>0)assertEquals(end.length()+slack,CableCurve.length(p.base),.001);
        }
    }
    @Test void RotatedAndCoincidentAttachmentsStayFinite() {
        for(var end:new Vector3d[]{new Vector3d(),new Vector3d(0,2,0),new Vector3d(.01,.02,.03)}) {
            var p=new CableContacts.Path(UUID.randomUUID(),UUID.randomUUID());
            BpHoseCurve.build(p.base,new Vector3d(),end,new Vector3d(.6,.8,0),new Vector3d(0,0,1),0);
            assertEquals(end,p.base[16]);for(var v:p.base)assertTrue(v.isFinite());
        }
    }
}

package com.shanhaii.dashpanels.reverser.content;

import org.joml.Vector3d;
import org.junit.jupiter.api.Test;
import java.util.UUID;
import static org.junit.jupiter.api.Assertions.*;

class CableCurveTest {
    @Test void requestedArcLengthAndAnchorsSurviveDifferentOrientations(){
        for(var end:new Vector3d[]{new Vector3d(2,0,0),new Vector3d(0,2,0),new Vector3d(.03,-.5,.02),new Vector3d(10,5,3)})
            for(double slack:new double[]{0,.01,.3,1.5,3}){
                var p=new CableContacts.Path(UUID.randomUUID(),UUID.randomUUID());var start=new Vector3d();
                CableCurve.build(p.base,start,end,new Vector3d(0,-1,0),new Vector3d(0,0,1),slack);
                assertEquals(start,p.base[0]);assertEquals(end,p.base[16]);
                assertEquals(start.distance(end)+slack,CableCurve.length(p.base),.001);
                for(var v:p.base)assertTrue(v.isFinite());
            }
    }
    @Test void moreSlackProducesLongerHangingCable(){
        var p=new CableContacts.Path(UUID.randomUUID(),UUID.randomUUID());double previous=0;
        for(double slack:new double[]{0,.2,.5,1,3}){
            CableCurve.build(p.base,new Vector3d(),new Vector3d(2,0,0),new Vector3d(0,-1,0),new Vector3d(0,-1,0),slack);
            assertTrue(CableCurve.length(p.base)>previous);previous=CableCurve.length(p.base);
            assertTrue(p.base[8].y<=0);
        }
    }
    @Test void invalidAndLegacyValuesAreSafe(){
        for(double value:new double[]{Double.NaN,Double.POSITIVE_INFINITY,Double.NEGATIVE_INFINITY,-2,-1})assertEquals(-1,CableCurve.sanitize(value));
        assertEquals(3,CableCurve.sanitize(100));assertEquals(0,CableCurve.sanitize(0));
    }
}

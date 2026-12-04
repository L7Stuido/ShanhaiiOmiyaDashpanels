package jp.omiyalab.omiyasignals.client;

import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;
import static jp.omiyalab.omiyasignals.client.GogglesLabelLayout.*;

class GogglesLabelLayoutTest {
    @Test void crowdedBerthsFanOutOnBothSidesAndStayAttachedToTheirOwnIds(){
        var anchors=new ArrayList<Anchor>();
        for(int i=0;i<10;i++)anchors.add(new Anchor(i,160,62+i*.5,68,12));
        var result=arrange(anchors,320,190);
        assertEquals(10,result.size());
        assertTrue(result.stream().allMatch(Placed::leader));
        assertTrue(result.stream().anyMatch(p->p.box().right()<160));
        assertTrue(result.stream().anyMatch(p->p.box().left()>160));
        assertEquals(result,arrange(anchors.reversed(),320,190));
        for(var p:result)for(var q:result)if(p.id()!=q.id())assertFalse(p.box().touches(q.box()));
    }
    @Test void edgeLabelsFitAndIsolatedBerthStaysCentred(){
        var result=arrange(List.of(new Anchor(0,2,2,77,12),new Anchor(1,3,2,77,12),
                new Anchor(2,85,73,26,12)),140,100);
        assertEquals(3,result.size());
        for(var p:result){assertTrue(p.box().left()>=2 && p.box().right()<=138 && p.box().top()>=2 && p.box().bottom()<=98);}
        assertTrue(result.contains(new Placed(2,new Box(72,67,26,12),false)));
    }
}

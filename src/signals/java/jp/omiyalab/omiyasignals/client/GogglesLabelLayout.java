package jp.omiyalab.omiyasignals.client;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/** Places the measured text in GUI pixels. The source of each arrow stays in the world. */
final class GogglesLabelLayout {
    record Anchor(int id, double x, double y, double width, double height) {}
    record Box(double left, double top, double width, double height) {
        double right(){ return left+width; }
        double bottom(){ return top+height; }
        boolean touches(Box b){
            return left < b.right()+3 && right()+3 > b.left && top < b.bottom()+3 && bottom()+3 > b.top;
        }
    }
    record Placed(int id, Box box, boolean leader) {}
    private record Item(Anchor anchor, Box preferred) {}

    static List<Placed> arrange(List<Anchor> anchors, int width, int height){
        var items=new ArrayList<Item>();
        for(var a:anchors){
            if(a.width+4>width || a.height+4>height)continue;
            var box=new Box(Math.clamp(a.x-a.width/2,2,width-2-a.width),
                    Math.clamp(a.y-a.height/2,2,height-2-a.height),a.width,a.height);
            items.add(new Item(a,box));
        }
        items.sort(Comparator.comparingDouble(i->i.preferred.left));
        boolean[] crowded=new boolean[items.size()];
        for(int i=0;i<items.size();i++){
            var b=items.get(i).preferred;
            for(int j=i+1;j<items.size() && items.get(j).preferred.left<b.right()+3;j++){
                if(b.touches(items.get(j).preferred)){crowded[i]=true;crowded[j]=true;}
            }
        }
        var placed=new ArrayList<Placed>();
        var pending=new ArrayList<Anchor>();
        for(int i=0;i<items.size();i++){
            var item=items.get(i);
            if(crowded[i])pending.add(item.anchor);
            else placed.add(new Placed(item.anchor.id,item.preferred,false));
        }
        pending.sort(Comparator.comparingDouble(Anchor::y).thenComparingDouble(Anchor::x).thenComparingInt(Anchor::id));
        for(var a:pending){
            Box best=null;
            double score=Double.POSITIVE_INFINITY;
            // A free vertical slot begins next to another label or at the viewport edge.
            for(boolean left:new boolean[]{true,false}){
                double x=Math.clamp(left?a.x-14-a.width:a.x+14,2,width-2-a.width);
                double desired=a.y-12-a.height;
                double low=2, high=height-2-a.height;
                var slots=new ArrayList<Double>();
                slots.add(Math.clamp(desired,low,high));
                slots.add(low);slots.add(high);
                for(var p:placed){
                    var b=p.box;
                    if(x<b.right()+3 && x+a.width+3>b.left){
                        slots.add(b.top-4-a.height);slots.add(b.bottom()+4);
                    }
                }
                for(double y:slots){
                    if(y<low || y>high)continue;
                    double edge=left?x+a.width:x;
                    double cost=Math.abs(y-desired)+Math.abs(edge-a.x)*.35;
                    // A label that had to flip over its source at the screen edge is a last resort.
                    if(left?edge>a.x-4:edge<a.x+4)cost+=width;
                    if(cost>=score)continue;
                    var candidate=new Box(x,y,a.width,a.height);
                    if(placed.stream().noneMatch(p->candidate.touches(p.box))){best=candidate;score=cost;}
                }
            }
            if(best!=null)placed.add(new Placed(a.id,best,true));
        }
        return placed;
    }
}

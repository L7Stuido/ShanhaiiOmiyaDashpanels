package jp.omiyalab.omiyasignals.model;

import net.minecraft.nbt.CompoundTag;

/** Stable block identity plus the projected position along the canonical physical edge. */
public record SignalPoint(String block,String edge,double fraction,String heading) {
    public CompoundTag save(){
        var n=new CompoundTag();
        n.putString("Block",block);n.putString("Edge",edge);n.putDouble("Fraction",fraction);n.putString("Heading",heading);
        return n;
    }
    public static SignalPoint read(CompoundTag n){
        return n.contains("Block")?new SignalPoint(n.getString("Block"),n.getString("Edge"),n.getDouble("Fraction"),n.getString("Heading")):null;
    }
    public boolean passed(double head,String towards){
        if(!Double.isFinite(head))return false;
        return edge.endsWith("~"+towards)?head>=fraction:head<=fraction;
    }
}

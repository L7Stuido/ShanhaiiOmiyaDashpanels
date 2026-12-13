package com.shanhaii.omiyadashpanels.instrument;

import moth.boxxed.panels.util.PolyVoxel;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.phys.shapes.*;

public interface Fitted {
    InstrumentState instrument();

    default PolyVoxel footprint() {
        var d=instrument().definition;
        if(d.boxes.isEmpty())return new PolyVoxel(0,0,d.width,d.height);
        var shape=new PolyVoxel();
        for(var b:d.boxes)shape.add(b.left,b.top,b.right,b.bottom);
        return shape;
    }

    default VoxelShape hitbox() {
        var d=instrument().definition;
        if(d.boxes.isEmpty())return Block.box(0,0,0,d.width,d.depth,d.height);
        var shape=Shapes.empty();
        for(var b:d.boxes)shape=Shapes.or(shape,Block.box(b.left,0,b.top,b.right,b.depth,b.bottom));
        return shape;
    }
}

package com.shanhaii.omiyadashpanels.operations;

import com.simibubi.create.content.trains.graph.*;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.neoforged.fml.ModList;
import java.util.UUID;

/** Position is measured from edge.node1 towards edge.node2, in metres. Speed is m/s. */
public record RailPosition(UUID vehicle,TrackGraph graph,TrackEdge edge,double position,double speed) {
    public interface Provider { RailPosition sample(ServerLevel level,BlockPos panel,Direction facing,double frontOffset); }
    private static Provider provider;
    private static boolean initialized;
    public static RailPosition sample(ServerLevel level,BlockPos panel,Direction facing,double frontOffset) {
        if(!initialized){initialized=true;if(ModList.get().isLoaded("simurail"))try{
            provider=(Provider)Class.forName("com.shanhaii.omiyadashpanels.operations.SimurailPositionProvider").getConstructor().newInstance();
        }catch(ReflectiveOperationException|LinkageError failure){org.slf4j.LoggerFactory.getLogger(RailPosition.class).error("Cannot initialize physical rail positioning",failure);}}
        return provider==null?null:provider.sample(level,panel,facing,frontOffset);
    }
}

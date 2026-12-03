package com.shanhaii.couplingsmoke;
import com.shanhaii.omiyadashpanels.operations.*;
import com.shanhaii.omiyadashpanels.cab.*;
import com.simibubi.create.content.trains.graph.*;
import com.simibubi.create.content.trains.track.TrackMaterial;
import jp.omiyalab.omiyasignals.rail.RailIds;
import net.minecraft.gametest.framework.*;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.gametest.*;
import java.util.*;
import static com.shanhaii.couplingsmoke.CouplingExtensionsSmoke.check;
@GameTestHolder("coupling_smoke") @PrefixGameTestTemplate(false)
public final class ParkingNavigationSmoke {
    @GameTest(template="empty",timeoutTicks=100)
    public static void marker_choices_and_metadata(GameTestHelper h)throws Exception{
        var level=h.getLevel();var body=CouplingSmoke.body(h,2);var panel=CouplingExtensionsSmoke.panel(body,0);
        var graph=new TrackGraph();var a=new TrackNode(new TrackNodeLocation(0,64,0).in(level),TrackGraph.nextNodeId(),new Vec3(0,1,0));var b=new TrackNode(new TrackNodeLocation(200,64,0).in(level),TrackGraph.nextNodeId(),new Vec3(0,1,0));graph.addNode(a);graph.addNode(b);
        var edge=new TrackEdge(a,b,null,TrackMaterial.ANDESITE);graph.putConnection(a,b,edge);graph.putConnection(b,a,new TrackEdge(b,a,null,TrackMaterial.ANDESITE));
        var p=new RailPosition[]{new RailPosition(body.getUniqueId(),graph,edge,20,0)};
        var provider=RailPosition.class.getDeclaredField("provider");var initialized=RailPosition.class.getDeclaredField("initialized");provider.setAccessible(true);initialized.setAccessible(true);Object old=provider.get(null);boolean oldInit=initialized.getBoolean(null);
        var markers=ParkingMarkers.get(level.getServer());var first=UUID.randomUUID();var second=UUID.randomUUID();var cab=UUID.randomUUID();
        try{
            provider.set(null,(RailPosition.Provider)(l,pos,dir,offset)->p[0]);initialized.setBoolean(null,true);
            markers.put(new ParkingMarkers.Marker(first,"P1",level.dimension().location().toString(),RailIds.edge(edge),RailIds.node(a),.25,new Vec3(50,64,0),"客车停车",null,null));
            markers.put(new ParkingMarkers.Marker(second,"P2",level.dimension().location().toString(),RailIds.edge(edge),RailIds.node(a),.5,new Vec3(100,64,0),"机车停车",null,null));
            var sample=CabNavigation.sample(level,cab,panel,null);check(sample.parking().id().equals(first)&&CabNavigation.options(level,cab).choices().size()==2,"default nearest and all forward candidate markers are available");
            check(!CabNavigation.choose(level,cab,UUID.randomUUID()),"client cannot select an unrelated marker");
            check(CabNavigation.choose(level,cab,second),"driver can select the second forward marker");sample=CabNavigation.sample(level,cab,panel,null);check(sample.parking().id().equals(second),"chosen target remains locked even if a nearer marker exists");
            p[0]=new RailPosition(body.getUniqueId(),graph,edge,101,0);sample=CabNavigation.sample(level,cab,panel,null);check(sample.parking().distance()==-1,"selected target preserves negative overshoot");
            p[0]=TrackPath.reversed(p[0]);sample=CabNavigation.sample(level,cab,panel,null);check(sample.parking()==null&&CabNavigation.options(level,cab).selected()==null,"direction change releases manual target");
            var copy=ParkingMarkers.load(markers.save(new net.minecraft.nbt.CompoundTag(),level.registryAccess()),level.registryAccess());check(copy.get(first).purpose().equals("客车停车"),"marker purpose survives saved-data roundtrip");
            var packet=new CabPackets.ParkingOptions(cab,List.of(new CabPackets.ParkingChoice(second,"P2 · 机车停车",80)),second);var buffer=new net.minecraft.network.RegistryFriendlyByteBuf(io.netty.buffer.Unpooled.buffer(),level.registryAccess());
            try{CabPackets.ParkingOptions.CODEC.encode(buffer,packet);check(packet.equals(CabPackets.ParkingOptions.CODEC.decode(buffer)),"parking candidates and selected ID survive network roundtrip");}finally{buffer.release();}
        }finally{provider.set(null,old);initialized.setBoolean(null,oldInit);markers.remove(first);markers.remove(second);dev.ryanhcode.sable.api.sublevel.SubLevelContainer.getContainer(level).removeSubLevel(body,dev.ryanhcode.sable.sublevel.storage.SubLevelRemovalReason.REMOVED);}
        h.succeed();
    }
}

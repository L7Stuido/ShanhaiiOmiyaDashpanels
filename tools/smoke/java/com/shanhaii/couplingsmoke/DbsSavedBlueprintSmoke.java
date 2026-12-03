package com.shanhaii.couplingsmoke;

import dev.rew1nd.sableschematicapi.api.blueprint.*;
import dev.rew1nd.sableschematicapi.blueprint.*;
import dev.rew1nd.sableschematicapi.compat.BlueprintRefTags;
import dev.ryanhcode.sable.api.sublevel.SubLevelContainer;
import dev.ryanhcode.sable.sublevel.ServerSubLevel;
import edn.lakeopossmc.drivebysable.cable.CableNetworkManager;
import net.minecraft.core.*;
import net.minecraft.gametest.framework.*;
import net.minecraft.nbt.*;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.gametest.*;
import java.nio.file.*;
import java.io.*;
import java.util.*;
import com.shanhaii.dashpanels.reverser.content.*;
import cn.wanggong.railbrakes.blockentity.*;
import cn.wanggong.railbrakes.AirBrakeNetwork;
import static com.shanhaii.couplingsmoke.CouplingExtensionsSmoke.check;

/** Read-only snapshots of the two newly saved, failing user blueprints. */
@GameTestHolder("dbs_samples") @PrefixGameTestTemplate(false)
public class DbsSavedBlueprintSmoke {
    @GameTest(template="empty",timeoutTicks=200,batch="dbs_user_sample")
    public static void newly_saved_brake_cables(GameTestHelper h)throws Exception{
        var all=new ArrayList<ServerSubLevel>();
        var sessions=new ArrayList<BlueprintPlaceSession>();
        var commands=new LinkedHashMap<AirBrakeBlockEntity,moth.boxxed.panels.api.module.Module>();
        var beforeBp=new IdentityHashMap<AirBrakeBlockEntity,Double>();
        boolean[] capture={true};
        SableBlueprintEventRegistry.register(new SableBlueprintEvent(){
            public ResourceLocation id(){return ResourceLocation.parse("coupling_smoke:dbs_capture");}
            public void onPlaceAfterBlocks(BlueprintPlaceSession session,CompoundTag ignored){if(capture[0])sessions.add(session);}
        });
        int offset=0;
        for(String name:List.of("blueprint1.nbt","blueprint231243.nbt","blueprint31241.nbt")){
            var file=Path.of(System.getProperty("dbs.fixtures"),name);
            CompoundTag tag;
            try(var raw=new BufferedInputStream(Files.newInputStream(file))){raw.mark(2);boolean gzip=raw.read()==31&&raw.read()==139;raw.reset();
                try(var in=new DataInputStream(gzip?new java.util.zip.GZIPInputStream(raw):raw)){tag=NbtIo.read(in,NbtAccounter.unlimitedHeap());}}
            var blueprint=SableBlueprint.load(tag);
            var result=SableBlueprintPlacer.place(h.getLevel(),blueprint,Vec3.atCenterOf(h.absolutePos(new BlockPos(offset,10,0))));offset+=100;
            var bodies=result.subLevelUuidMap().values().stream().map(id->(ServerSubLevel)SubLevelContainer.getContainer(h.getLevel()).getSubLevel(id)).toList();
            all.addAll(bodies);bodies.forEach(RailBrakesIntegrationSmoke::retain);
            // Missing decorative mod blocks must not make supported panels pop out in this test runtime.
            for(var session:sessions)for(var b:session.placedBlocks().blocks())if(b.blockEntity() instanceof moth.boxxed.panels.api.panel.AbstractPanelBlockEntity){
                var local=b.localPos();var world=b.placedSubLevel().getPlot().getEmbeddedLevelAccessor();
                for(var d:Direction.values())if(world.getBlockState(local.relative(d)).isAir())world.setBlock(local.relative(d),net.minecraft.world.level.block.Blocks.STONE.defaultBlockState(),3);
            }
        }
        capture[0]=false;
        h.runAfterDelay(8,()->{
            try{
                int expected=0,valid=0;
                for(var session:sessions){
                    var blocks=new HashMap<BlueprintBlockRef,BlueprintPlacedBlock>();session.placedBlocks().blocks().forEach(b->blocks.put(b.ref(),b));
                    for(var entry:session.globalExtraData().getCompound("sable_schematic_api:drivebysable/cables").getList("connections",Tag.TAG_COMPOUND)){
                        var tag=(CompoundTag)entry;var a=blocks.get(BlueprintRefTags.read(tag,"source_ref").orElse(null));var b=blocks.get(BlueprintRefTags.read(tag,"sink_ref").orElse(null));
                        if(a==null||b==null)continue;
                        if(!(a.blockEntity() instanceof cn.wanggong.railbrakes.blockentity.AirBrakeBlockEntity)&&!(b.blockEntity() instanceof cn.wanggong.railbrakes.blockentity.AirBrakeBlockEntity))continue;
                        expected++;boolean present=CableNetworkManager.hasConnection(h.getLevel(),a.storagePos(),b.storagePos(),Direction.from3DDataValue(tag.getByte("direction")),tag.getString("channel"),tag.getString("sink_channel"));
                        if(present)valid++;
                        else System.out.println("DBS_SAMPLE_MISSING "+tag+" source="+h.getLevel().getBlockState(a.storagePos())+" sink="+h.getLevel().getBlockState(b.storagePos()));
                        if(a.blockEntity() instanceof moth.boxxed.panels.api.panel.AbstractPanelBlockEntity p && b.blockEntity() instanceof AirBrakeBlockEntity air){
                            var module=p.getModule(tag.getString("channel"));
                            if(module instanceof MNotchControllerModule notch&&!notch.isThrottle()){
                                commands.put(air,module);beforeBp.put(air,air.getBpPressure());
                                check(CouplingControls.command(module,0),"operate only the actual wired brake handle");
                            }
                        }
                    }
                }
                System.out.println("DBS_USER_SAMPLES brakeLinks="+valid+"/"+expected);
                check(expected>0&&valid==expected,"all newly saved brake input/output cables restored: "+valid+"/"+expected);
                check(commands.size()==3,"all three saved vehicles have a wired brake input");
            }catch(AssertionError failure){RailBrakesIntegrationSmoke.remove(h,all);h.fail(failure.getMessage());return;}
            h.runAfterDelay(12,()->{
                try{for(var entry:commands.entrySet()){
                    var air=entry.getKey();
                    check(AirBrakeNetwork.autoCommand(air)==15&&AirBrakeNetwork.roleSignal(air)>=8,"actual wired handle reaches lead host");
                    check(air.getBpPressure()<beforeBp.get(air)&&air.getBcPressure()>0,"saved vehicle actually brakes");
                    System.out.println("DBS_SAMPLE_BRAKE BP="+air.getBpPressure()+" BC="+air.getBcPressure()+" auto="+AirBrakeNetwork.autoCommand(air));
                    beforeBp.put(air,air.getBpPressure());check(CouplingControls.command(entry.getValue(),8),"release actual wired handle");
                }}catch(AssertionError failure){RailBrakesIntegrationSmoke.remove(h,all);h.fail(failure.getMessage());return;}
                h.runAfterDelay(80,()->{
                    try{for(var air:commands.keySet()){
                        check(AirBrakeNetwork.autoCommand(air)==0&&air.getBpPressure()>beforeBp.get(air),"saved vehicle recharges after release");
                        check(air.getBcPressure()<1&&air.getBpPressure()>490,"saved vehicle fully releases cylinder pressure");
                        System.out.println("DBS_SAMPLE_RELEASE BP="+air.getBpPressure()+" BC="+air.getBcPressure());
                    }}catch(AssertionError failure){h.fail(failure.getMessage());return;}finally{RailBrakesIntegrationSmoke.remove(h,all);}
                    h.succeed();
                });
            });
        });
    }
}

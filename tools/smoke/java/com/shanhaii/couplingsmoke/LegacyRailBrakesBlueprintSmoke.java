package com.shanhaii.couplingsmoke;

import cn.wanggong.railbrakes.blockentity.*;
import cn.wanggong.railbrakes.api.BrakePressureSnapshot;
import dev.ryanhcode.sable.sublevel.ServerSubLevel;
import dev.ryanhcode.sable.api.sublevel.SubLevelContainer;
import dev.rew1nd.sableschematicapi.blueprint.*;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.*;
import net.minecraft.nbt.*;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.gametest.*;
import java.io.*;
import java.nio.file.*;
import java.util.*;
import java.util.zip.GZIPInputStream;
import static com.shanhaii.couplingsmoke.CouplingExtensionsSmoke.check;

/** Reads original fixture files; all placements and mutations are confined to the GameTest world. */
@GameTestHolder("coupling_smoke") @PrefixGameTestTemplate(false)
public class LegacyRailBrakesBlueprintSmoke {
    @GameTest(template="empty",timeoutTicks=600)
    public static void original_blueprints_migrate_place_and_resave(GameTestHelper h)throws Exception{
        var all=new ArrayList<ServerSubLevel>();
        var placements=new ArrayList<List<ServerSubLevel>>();var counts=new ArrayList<Integer>();boolean scheduled=false;
        try{
            int offset=0;
            for(String name:List.of("blueprint1.nbt","hdx1b1101.nbt","blueprint3.nbt")){
                var path=Path.of(System.getProperty("railbrakes.blueprintFixtures"),name);byte[] original=Files.readAllBytes(path);
                CompoundTag tag;
                try(var input=new BufferedInputStream(new ByteArrayInputStream(original))){
                    input.mark(2);boolean gzip=input.read()==0x1f&&input.read()==0x8b;input.reset();
                    try(var data=new DataInputStream(gzip?new GZIPInputStream(input):input)){tag=NbtIo.read(data,NbtAccounter.unlimitedHeap());}
                }
                var blueprint=SableBlueprint.load(tag);var sourceTag=tag.copy();
                long expectedAir=blueprint.subLevels().stream().flatMap(s->s.blockEntities().stream())
                        .filter(t->List.of("railbrakes:l_air_mv","railbrakes:l_auto_mv","railbrakes:small_l_air","railbrakes:c_air_ci").contains(t.getString("id"))).count();
                check(expectedAir>0,"fixture contains existing brake equipment: "+name);
                var origin=Vec3.atCenterOf(h.absolutePos(new net.minecraft.core.BlockPos(offset,10,0)));offset+=80;
                var result=SableBlueprintPlacer.place(h.getLevel(),blueprint,origin);
                check(result.placedSubLevels()==blueprint.subLevels().size(),"legacy fixture body count: "+name);
                var bodies=result.subLevelUuidMap().values().stream().map(id->(ServerSubLevel)SubLevelContainer.getContainer(h.getLevel()).getSubLevel(id)).toList();all.addAll(bodies);
                bodies.forEach(RailBrakesIntegrationSmoke::retain);
                var nodes=bodies.stream().flatMap(b->RailBrakesIntegrationSmoke.entities(b).stream()).filter(AirBrakeBlockEntity.class::isInstance).map(AirBrakeBlockEntity.class::cast).toList();
                check(nodes.size()==expectedAir,"all legacy brake entities registered and loaded: "+name);
                check(nodes.stream().allMatch(n->BrakePressureSnapshot.read(n).valid()),"all legacy pressure channels remain readable: "+name);
                int links=RailBrakesIntegrationSmoke.verifyLinks(bodies);check(links==(name.equals("blueprint3.nbt")?0:4),"legacy fixture hose count restored: "+name+" count="+links);
                placements.add(bodies);counts.add(links);
                if(!name.equals("blueprint3.nbt")){
                    var host=nodes.stream().filter(AutoLocomotiveAirBlockEntity.class::isInstance).findFirst().orElseThrow();
                    check(host.getLink(Direction.WEST)!=null,"missing L_AUTO_MV reverse hose recovered from portable peer: "+name);
                }
                var saved=SableBlueprint.load(SableBlueprintExporter.exportSelected(h.getLevel(),origin,List.copyOf(result.subLevelUuidMap().values())).save());
                var second=SableBlueprintPlacer.place(h.getLevel(),saved,origin.add(0,0,50));
                var copies=second.subLevelUuidMap().values().stream().map(id->(ServerSubLevel)SubLevelContainer.getContainer(h.getLevel()).getSubLevel(id)).toList();all.addAll(copies);
                copies.forEach(RailBrakesIntegrationSmoke::retain);
                check(RailBrakesIntegrationSmoke.verifyLinks(copies)==links,"resaved legacy fixture retains reciprocal hoses: "+name);
                placements.add(copies);counts.add(links);
                check(tag.equals(sourceTag)&&Arrays.equals(original,Files.readAllBytes(path)),"original blueprint file and source tag untouched");
                System.out.println("RAILBRAKES_LEGACY "+name+" bodies="+bodies.size()+" air="+nodes.size()+" directedHoses="+links
                        +" unavailablePaletteEntries="+blueprint.subLevels().stream().mapToInt(s->s.unavailablePaletteIds().size()).sum());
            }
            h.runAfterDelay(3,()->{
                try{for(int i=0;i<placements.size();i++)check(RailBrakesIntegrationSmoke.verifyLinks(placements.get(i),true)==counts.get(i),"legacy hoses survive endpoint registration and live pressure/physics ticks");}
                catch(AssertionError failure){h.fail(failure.getMessage());return;}
                finally{RailBrakesIntegrationSmoke.remove(h,all);}
                h.succeed();
            });scheduled=true;
        }finally{if(!scheduled)RailBrakesIntegrationSmoke.remove(h,all);}
    }
}

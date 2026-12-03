package com.shanhaii.couplingsmoke;

import com.george_vi.electroenergetics.content.railway_electrification.pantograph.*;
import com.george_vi.electroenergetics.simulation.infrastructure.InfrastructureSavedData;
import com.shanhaii.omiyadashpanels.pantograph.*;
import dev.rew1nd.sableschematicapi.blueprint.*;
import net.minecraft.core.*;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.gametest.framework.*;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.gametest.*;
import java.util.*;

@GameTestHolder("pantograph_smoke") @PrefixGameTestTemplate(false)
public class PantographSmoke {
    static PantographBlock block(){return (PantographBlock)BuiltInRegistries.BLOCK.get(ResourceLocation.parse("electroenergetics:pantograph"));}
    static void check(boolean value,String message){if(!value)throw new GameTestAssertException(message);System.out.println("PANTOGRAPH_CHECK "+message);}
    static Object invoke(Object owner,String name,Class<?>[] types,Object... args){try{var m=PantographBlockEntity.class.getDeclaredMethod(name,types);m.setAccessible(true);return m.invoke(owner,args);}catch(Exception e){throw new RuntimeException(e);}}
    static Object field(Object owner,String name){try{var f=PantographBlockEntity.class.getDeclaredField(name);f.setAccessible(true);return f.get(owner);}catch(Exception e){throw new RuntimeException(e);}}

    @GameTest(template="empty",timeoutTicks=100)
    public static void pair_menu_nbt_and_contact_geometry(GameTestHelper h){
        var level=h.getLevel();var pos=h.absolutePos(new BlockPos(3,3,3));var offset=new Vec3(2.5,.75,-1.25);
        for(var facing:Direction.Plane.HORIZONTAL){
            var rear=pos.relative(facing.getOpposite());
            level.setBlock(pos,block().defaultBlockState().setValue(PantographBlock.FACING,facing),3);
            level.setBlock(rear,block().defaultBlockState().setValue(PantographBlock.FACING,facing.getOpposite()),3);
            var a=(PantographBlockEntity)level.getBlockEntity(pos);var b=(PantographBlockEntity)level.getBlockEntity(rear);
            check(PantographOffsets.partner(a)==b,"native double assembly "+facing);
            var connector=(Vec3)invoke(a,"getConnectorPos",new Class[]{float.class},.85f);
            var node=block().getNodePosition(level,pos,a.getBlockState(),0);
            var shape=a.getBlockState().getShape(level,pos).bounds();
            PantographOffsets.setGroup(a,offset);
            check(PantographOffsets.offset(b).equals(offset),"both halves share displacement "+facing);
            check(((Vec3)invoke(a,"getConnectorPos",new Class[]{float.class},.85f)).subtract(connector).distanceTo(offset)<1e-6,"collector extension solver moves "+facing);
            check(block().getNodePosition(level,pos,a.getBlockState(),0).subtract(node).equals(offset),"electrical terminal moves");
            check(a.getBlockState().getShape(level,pos).bounds().equals(shape.move(offset)),"selection base moves");
            var tag=a.saveWithFullMetadata(level.registryAccess());
            var loaded=BlockEntity.loadStatic(pos,a.getBlockState(),tag,level.registryAccess());
            check(PantographOffsets.offset(loaded).equals(offset),"native NBT reload "+facing);
            var rotated=BlockEntity.loadStatic(pos,a.getBlockState().setValue(PantographBlock.FACING,facing.getClockWise()),tag,level.registryAccess());
            check(PantographOffsets.offset(rotated).equals(new Vec3(-offset.z,offset.y,offset.x)),"rotated state rotates stored displacement");
            var player=net.neoforged.neoforge.common.util.FakePlayerFactory.get(level,new com.mojang.authlib.GameProfile(UUID.randomUUID(),"pantograph_test"));
            player.setPos(pos.getX()+.5,pos.getY(),pos.getZ()+2);
            var menu=new PantographPositionMenu(3,player.getInventory(),b);
            check(menu.setOffset(player,0,192)&&PantographOffsets.offset(a).x==3,"editing rear half moves pair");
            check(!menu.setOffset(player,0,193)&&!menu.setOffset(player,3,0),"reject invalid axis/range");
            player.setPos(pos.getX()+100,pos.getY(),pos.getZ());check(!menu.setOffset(player,0,0),"reject distant mutation");
            player.setPos(pos.getX()+.5,pos.getY(),pos.getZ()+2);level.removeBlock(pos,false);
            check(!menu.stillValid(player),"pair removal invalidates menu");level.removeBlock(rear,false);
        }
        h.succeed();
    }

    @GameTest(template="empty",timeoutTicks=100)
    public static void translated_native_catenary_contact(GameTestHelper h){
        var level=h.getLevel();var pos=h.absolutePos(new BlockPos(5,3,5));
        level.setBlock(pos,block().defaultBlockState().setValue(PantographBlock.FACING,Direction.NORTH),3);
        var be=(PantographBlockEntity)level.getBlockEntity(pos);
        var start=pos.offset(-4,2,0);var end=pos.offset(4,2,0);
        var sd=InfrastructureSavedData.load(level);sd.connectCatenary(start,end);
        java.util.function.UnaryOperator<Vec3> identity=p->p;
        try{
            invoke(be,"handleOnServer",new Class[]{java.util.function.UnaryOperator.class,java.util.function.UnaryOperator.class},identity,identity);
            check(field(be,"attachedNode")!=null,"native contact establishes electrical cut");
            PantographOffsets.setGroup(be,new Vec3(0,.5,3));
            invoke(be,"handleOnServer",new Class[]{java.util.function.UnaryOperator.class,java.util.function.UnaryOperator.class},identity,identity);
            check(field(be,"attachedNode")==null,"old overhead wire stops supplying moved collector");
            sd.removeCatenary(start,end);start=start.offset(0,1,3);end=end.offset(0,1,3);sd.connectCatenary(start,end);
            invoke(be,"handleOnServer",new Class[]{java.util.function.UnaryOperator.class,java.util.function.UnaryOperator.class},identity,identity);
            check(field(be,"attachedNode")!=null,"wire over displaced collector supplies it");
            be.extended=false;
            be.tick();check(field(be,"attachedNode")==null,"lowering through native tick clears electrical cut");
            if(net.neoforged.fml.ModList.get().isLoaded("ceeconnected")){
                level.setBlockAndUpdate(pos.below(),net.minecraft.world.level.block.Blocks.REDSTONE_BLOCK.defaultBlockState());be.tick();
                check(be.extended&&field(be,"attachedNode")!=null,"anchor redstone still raises displaced collector");
                level.removeBlock(pos.below(),false);be.tick();check(!be.extended&&field(be,"attachedNode")==null,"removing anchor power lowers and disconnects");
            }
        }finally{sd.removeCatenary(start,end);level.removeBlock(pos,false);}
        h.succeed();
    }

    @GameTest(template="empty",timeoutTicks=100)
    public static void sable_blueprint_double_roundtrip(GameTestHelper h){
        var body=CouplingSmoke.body(h,3);var container=dev.ryanhcode.sable.api.sublevel.SubLevelContainer.getContainer(h.getLevel());
        var all=new ArrayList<dev.ryanhcode.sable.sublevel.SubLevel>();all.add(body);
        var local=new BlockPos(3,0,3);var offset=new Vec3(2,.5,-.75);
        try{
            var world=body.getPlot().getEmbeddedLevelAccessor();
            world.setBlock(local,block().defaultBlockState().setValue(PantographBlock.FACING,Direction.NORTH),3);
            world.setBlock(local.south(),block().defaultBlockState().setValue(PantographBlock.FACING,Direction.SOUTH),3);
            var source=world.getBlockEntity(local);check(PantographOffsets.partner(source)!=null,"double detected on Sable plot");
            PantographOffsets.setGroup(source,offset);
            var origin=body.logicalPose().transformPosition(source.getBlockPos().getCenter());
            var current=body;
            for(int i=0;i<2;i++){
                var blueprint=SableBlueprint.load(SableBlueprintExporter.exportSelected(h.getLevel(),origin,List.of(current.getUniqueId())).save());
                var result=SableBlueprintPlacer.place(h.getLevel(),blueprint,origin.add(0,0,15*(i+1)));
                current=(dev.ryanhcode.sable.sublevel.ServerSubLevel)container.getSubLevel(result.subLevelUuidMap().values().iterator().next());all.add(current);
                BlockEntity copy=null;
                for(var holder:current.getPlot().getLoadedChunks())for(var candidate:holder.getChunk().getBlockEntities().values())
                    if(candidate instanceof PantographOffsetAccess&&PantographOffsets.facing(candidate.getBlockState())==Direction.NORTH)copy=candidate;
                check(copy instanceof PantographOffsetAccess,"actual blueprint recreates pantograph");
                check(PantographOffsets.offset(copy).equals(offset),"blueprint generation "+i+" retains offset");
                check(PantographOffsets.partner(copy)!=null&&PantographOffsets.offset(PantographOffsets.partner(copy)).equals(offset),"blueprint retains pair alignment");
                PantographOffsets.setGroup(copy,offset);check(PantographOffsets.offset(source).equals(offset),"copy is independent of source");
            }
        }finally{for(var b:all)container.removeSubLevel(b,dev.ryanhcode.sable.sublevel.storage.SubLevelRemovalReason.REMOVED);}
        h.succeed();
    }
}

package com.shanhaii.couplingsmoke;

import cn.wanggong.railbrakes.*;
import cn.wanggong.railbrakes.block.*;
import cn.wanggong.railbrakes.blockentity.*;
import cn.wanggong.railbrakes.client.*;
import cn.wanggong.railbrakes.registry.*;
import net.minecraft.client.*;
import net.minecraft.core.*;
import net.minecraft.world.*;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.*;
import net.neoforged.neoforge.client.event.InputEvent;
import net.neoforged.neoforge.common.NeoForge;

public final class Hose197Preview {
    static int stage,ticks;static volatile boolean setup;
    static final BlockPos A=new BlockPos(0,100,0),B=new BlockPos(2,100,0);
    static boolean tick() throws Exception {
        var mc=Minecraft.getInstance();var server=mc.getSingleplayerServer();
        if(stage==0){
            if(mc.screen!=null)mc.screen.onClose();stage=1;ticks=0;setup=false;
            server.execute(()->{
                var level=server.overworld();
                for(int x=0;x<=2;x++){
                    var rail=new BlockPos(x,99,0);
                    level.setBlockAndUpdate(rail.below(),net.minecraft.world.level.block.Blocks.STONE.defaultBlockState());
                    level.setBlockAndUpdate(rail,net.minecraft.core.registries.BuiltInRegistries.BLOCK
                            .get(net.minecraft.resources.ResourceLocation.parse("create:track")).defaultBlockState());
                }
                level.setBlockAndUpdate(A,ModBlocks.BP_CONNECTOR.get().defaultBlockState().setValue(PneumaticEndpointBlock.FACING,Direction.EAST));
                level.setBlockAndUpdate(B,ModBlocks.BP_CONNECTOR.get().defaultBlockState().setValue(PneumaticEndpointBlock.FACING,Direction.WEST));
                for(var pos:java.util.List.of(A,B)){var c=(BpConnectorBlockEntity)level.getBlockEntity(pos);c.setHoseLength(80);c.onLoad();}
                var p=server.getPlayerList().getPlayer(mc.player.getUUID());p.teleportTo(1.5,99.1,1.5);p.getAbilities().flying=true;p.onUpdateAbilities();p.setItemInHand(InteractionHand.MAIN_HAND,ItemStack.EMPTY);p.setItemInHand(InteractionHand.OFF_HAND,ItemStack.EMPTY);setup=true;
            });
        }else if(stage==1&&setup&&++ticks>35){
            aim(new Vec3(1.5,100,0.5));stage=2;ticks=0;
        }else if(stage==2&&++ticks>10){shot("bp-hoses-free.png");aimAtRailOverlap();stage=3;ticks=0;}
        else if(stage==3&&++ticks>10){click();check(BpConnectorPickingClient.selectedHead!=null,"free head is picked");stage=4;ticks=0;}
        else if(stage==4&&++ticks>15){
            check(mc.player.getUUID().equals(c(A).hoseState().holder),"pickup syncs holder");aim(BpHoseHead.center(c(B),1));stage=5;ticks=0;
        }else if(stage==5&&++ticks>10){
            mc.gameRenderer.pick(1);
            check(mc.player.getUUID().equals(c(A).hoseState().holder),"source stays held before joining; hand distance="+BpHose.hand(mc.player).distanceTo(BpHose.anchor(c(A),1)));
            check(BpConnectorPickingClient.selectedHead!=null&&BpConnectorPickingClient.selectedHead.connector()==c(B),"held fitting does not obscure second head; hit="+mc.hitResult);
            click();stage=6;ticks=0;
        }
        else if(stage==6&&++ticks>15){
            check(BpHose.peer(c(A))==c(B),"second head joins on server and client");aim(BpHoseHead.center(c(A),1));
            server.execute(()->server.getPlayerList().getPlayer(mc.player.getUUID()).setItemInHand(InteractionHand.MAIN_HAND,new ItemStack(moth.boxxed.panels.index.PanelItems.WRENCH.get())));stage=7;ticks=0;
        }else if(stage==7&&++ticks>15){shot("bp-hoses-joined.png");click();stage=8;ticks=0;}
        else if(stage==8&&++ticks>15){
            check(mc.screen instanceof BpConnectorScreen,"head wrench opens editor");
            var screen=(BpConnectorScreen)mc.screen;
            var slider=screen.children().stream().filter(net.minecraft.client.gui.components.AbstractSliderButton.class::isInstance).map(net.minecraft.client.gui.components.AbstractSliderButton.class::cast).findFirst().orElseThrow();
            slider.mouseClicked(slider.getX()+slider.getWidth()*.7,slider.getY()+10,0);slider.mouseReleased(slider.getX()+slider.getWidth()*.7,slider.getY()+10,0);
            stage=9;ticks=0;
        }else if(stage==9&&++ticks>20){
            check(c(A).hoseLengthUnits()>100,"slider round trip updates physical hose length");shot("bp-hose-length-editor.png");mc.screen.onClose();
            server.execute(()->server.getPlayerList().getPlayer(mc.player.getUUID()).setItemInHand(InteractionHand.MAIN_HAND,new ItemStack(ModItems.CABLE_CUTTER.get())));stage=10;ticks=0;
        }else if(stage==10&&++ticks>15){aim(BpHoseHead.center(c(A),1));stage=11;ticks=0;}
        else if(stage==11&&++ticks>10){click();stage=12;ticks=0;}
        else if(stage==12&&++ticks>20){
            check(c(A).getLink(BpHose.face(c(A)))==null&&c(B).getLink(BpHose.face(c(B)))==null,"cutter disconnects both ends");
            check(mc.player.getMainHandItem().getDamageValue()==0,"creative cutter does not consume durability");
            var method=BpConnectorClientAudio.class.getDeclaredMethod("worldPosition",BpConnectorBlockEntity.class);method.setAccessible(true);
            var origin=(org.joml.Vector3d)method.invoke(null,c(A));var head=BpHose.head(c(A),1);
            check(origin.distance(head.x,head.y,head.z)<1e-8,"exhaust source follows current head");
            server.execute(()->server.getPlayerList().getPlayer(mc.player.getUUID()).teleportTo(1.5,99,4));stage=13;ticks=0;
        }else if(stage==13&&++ticks>10){aim(new Vec3(1.5,99.5,.5));stage=14;ticks=0;}
        else if(stage==14&&++ticks>10){shot("bp-hoses-cut.png");System.out.println("HOSE_197_CLIENT_PASS pick hold join editor slider sync cutter exhaust");return true;}
        return false;
    }
    static BpConnectorBlockEntity c(BlockPos p){return (BpConnectorBlockEntity)Minecraft.getInstance().level.getBlockEntity(p);}
    static void aimAtRailOverlap(){
        var mc=Minecraft.getInstance();var player=mc.player;var eye=player.getEyePosition();
        var center=BpHoseHead.center(c(A),1);
        // Pick a ray on the fitting's edge where vanilla selects the rail under the car.
        for(int x=-8;x<=8;x++)for(int y=-8;y<=8;y++){
            var point=center.add(x/32.,y/32.,0);
            var end=eye.add(point.subtract(eye).normalize().scale(player.blockInteractionRange()));
            var rail=mc.level.clip(new net.minecraft.world.level.ClipContext(eye,end,
                    net.minecraft.world.level.ClipContext.Block.OUTLINE,net.minecraft.world.level.ClipContext.Fluid.NONE,player));
            if(rail.getType()!=HitResult.Type.BLOCK || !BpHosePicking.isTrack(mc.level.getBlockState(rail.getBlockPos())))continue;
            if(BpHosePicking.nearest(mc.level,eye,end,eye.distanceToSqr(rail.getLocation()),1,player)!=null)continue;
            var head=BpHosePicking.select(player,eye,end,rail,1);
            if(head!=null&&head.connector()==c(A)){aim(point);return;}
        }
        throw new AssertionError("no rail-overlap ray near hanging hose "+center);
    }
    static void aim(Vec3 p){Interaction196Preview.aim(p);}
    static void click(){var mc=Minecraft.getInstance();mc.gameRenderer.pick(1);var event=new InputEvent.InteractionKeyMappingTriggered(1,mc.options.keyUse,InteractionHand.MAIN_HAND);NeoForge.EVENT_BUS.post(event);check(event.isCanceled(),"custom hose click dispatched");}
    static void check(boolean ok,String text){if(!ok)throw new AssertionError("hose stage="+stage+": "+text);System.out.println("HOSE_CLIENT_CHECK "+text);}
    static void shot(String name){var mc=Minecraft.getInstance();Screenshot.grab(mc.gameDirectory,name,mc.getMainRenderTarget(),m->System.out.println("HOSE_SCREENSHOT "+name));}
}

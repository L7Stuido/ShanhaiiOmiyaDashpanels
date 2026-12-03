package com.shanhaii.couplingsmoke;

import com.shanhaii.dashpanels.reverser.content.*;
import com.shanhaii.dashpanels.reverser.content.client.ModuleTransformGizmo;
import com.shanhaii.dashpanels.reverser.content.electronic.ElectronicDisplayScreen;
import com.shanhaii.dashpanels.reverser.index.ReverserModules;
import moth.boxxed.panels.api.panel.*;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.core.*;
import net.minecraft.network.chat.Component;
import net.minecraft.world.phys.Vec3;

/** Actual projected mouse drags, normal configure packet, and reopening all three displays. */
public final class Electronic197Preview {
    static int stage,ticks,variant;static volatile boolean setup,saved;
    static final BlockPos POS=new BlockPos(0,105,0);
    static ElectronicDisplayModule draft;static ElectronicDisplayScreen screen;
    static Vec3 expectedOffset,expectedRotation;
    static final String IMAGE="https://example.invalid/electronic-gizmo.png";
    static boolean tick() throws Exception {
        var mc=Minecraft.getInstance();var server=mc.getSingleplayerServer();
        if(stage==0){
            var cache=mc.gameDirectory.toPath().resolve("shanhaii_omiya_dashpanels/display-cache");java.nio.file.Files.createDirectories(cache);
            String key=java.util.HexFormat.of().formatHex(java.security.MessageDigest.getInstance("SHA-256").digest(IMAGE.getBytes(java.nio.charset.StandardCharsets.UTF_8)));
            var image=new java.awt.image.BufferedImage(64,64,java.awt.image.BufferedImage.TYPE_INT_ARGB);var graphics=image.createGraphics();
            graphics.setColor(new java.awt.Color(0x14384e));graphics.fillRect(0,0,64,64);graphics.setColor(new java.awt.Color(0x8de7ef));graphics.drawRect(2,2,59,59);graphics.drawString("DISPLAY",5,22);graphics.drawString("197",20,43);graphics.dispose();
            javax.imageio.ImageIO.write(image,"png",cache.resolve(key+".img").toFile());
            stage=1;ticks=0;setup=false;
            server.execute(()->{
                var level=server.overworld();
                level.setBlockAndUpdate(POS,moth.boxxed.panels.index.PanelBlocks.CONTROL_PANEL.get().defaultBlockState().setValue(AbstractPanelBlock.FACING,Direction.NORTH));
                var panel=(AbstractPanelBlockEntity)level.getBlockEntity(POS);panel.init();panel.clearModules();
                var type=switch(variant){case 0->ReverserModules.ELECTRONIC_DISPLAY_3X10.get();case 1->ReverserModules.ELECTRONIC_DISPLAY_4X3.get();default->ReverserModules.ELECTRONIC_DISPLAY_5X4.get();};
                var display=CouplingSmoke.module(panel,type,"display",5);display.setPos(5,3);display.imageUrlsConfig().set(IMAGE);panel.blockChanged();
                var player=server.getPlayerList().getPlayer(mc.player.getUUID());player.teleportTo(1.5,106.1,2.8);player.getAbilities().flying=true;player.onUpdateAbilities();setup=true;
            });
        }else if(stage==1&&setup&&++ticks>25){
            PanelPickingPreview.aim(panel(),"display");draft=display();
            screen=new ElectronicDisplayScreen(draft,POS);mc.setScreen(screen);
            // Keep an unsaved size edit while switching in and out of world editing.
            ((EditBox)field("widthBox")).setValue("6.00");
            ((Button)field("moveButton")).onPress();stage=2;ticks=0;
        }else if(stage==2&&++ticks>10){
            check(BpEditorPreview.frame()!=null,"world frame exists");
            invokeDrag("dragTranslation",0,.3);
            check(Math.abs(draft.offsetConfig().get().x-.3)<1e-6,"translation mouse drag changes display");
            ((Button)field("rotateButton")).onPress();stage=3;ticks=0;
        }else if(stage==3&&++ticks>10){
            invokeDrag("dragRotation",variant,20);
            check(Math.abs(draft.rotationConfig().get().get( net.minecraft.core.Direction.Axis.values()[variant] )-20)<1.1,"rotation mouse drag changes display axis "+variant);
            expectedOffset=draft.offsetConfig().get();expectedRotation=draft.rotationConfig().get();
            var actual=new com.mojang.blaze3d.vertex.PoseStack();actual.mulPose(PanelGeometry.mount(draft).mul(PanelGeometry.modelFlip(draft)));
            actual.translate(expectedOffset.x,expectedOffset.y,expectedOffset.z);
            float cx=(float)draft.widthConfig().get().doubleValue()/32,cz=(float)draft.heightConfig().get().doubleValue()/32;
            actual.rotateAround(com.mojang.math.Axis.YP.rotationDegrees(180),cx,0,cz);
            actual.rotateAround(com.mojang.math.Axis.XP.rotationDegrees((float)expectedRotation.x),cx,0,cz);
            actual.rotateAround(com.mojang.math.Axis.YP.rotationDegrees((float)expectedRotation.y),cx,0,cz);
            actual.rotateAround(com.mojang.math.Axis.ZP.rotationDegrees((float)expectedRotation.z),cx,0,cz);
            check(PanelGeometry.shape(draft).equals(actual.last().pose(),1e-5f),"white outline matches existing display renderer order");
            // Server replaces the client module while the draft is being edited.
            server.execute(()->((AbstractPanelBlockEntity)server.overworld().getBlockEntity(POS)).blockChanged());
            stage=4;ticks=0;
        }else if(stage==4&&++ticks>15){
            Hose197Preview.shot("electronic-transform-"+variant+".png");
            check(ModuleTransformGizmo.previewTransform(display())==draft,"draft survives incoming panel update");
            screen.onClose();check(mc.screen==screen,"Escape returns to image settings");
            check(((EditBox)field("widthBox")).getValue().equals("6.00"),"size draft survives transform mode");
            check(Double.parseDouble(((EditBox)field("offsetXBox")).getValue())==expectedOffset.x,"numeric field follows gizmo");
            screen.onClose();check(mc.screen==null,"Done sends configuration");
            stage=5;ticks=0;
        }else if(stage==5&&++ticks>20){
            check(display().offsetConfig().get().equals(expectedOffset)&&display().rotationConfig().get().equals(expectedRotation),"transform server round trip");
            check(display().widthConfig().get()==6.,"existing display dimensions still save");
            saved=false;server.execute(()->{
                var p=(AbstractPanelBlockEntity)server.overworld().getBlockEntity(POS);var tag=p.saveWithoutMetadata(server.registryAccess());p.loadWithComponents(tag,server.registryAccess());p.blockChanged();saved=true;
            });stage=6;ticks=0;
        }else if(stage==6&&saved&&++ticks>20){
            check(display().offsetConfig().get().equals(expectedOffset)&&display().rotationConfig().get().equals(expectedRotation),"transform survives NBT reload");
            screen=new ElectronicDisplayScreen(display(),POS);mc.setScreen(screen);
            check(Double.parseDouble(((EditBox)field("rotation"+"XYZ".charAt(variant)+"Box")).getValue())==expectedRotation.get(net.minecraft.core.Direction.Axis.values()[variant]),"reopened rotation value");stage=7;ticks=0;
        }else if(stage==7&&++ticks>5){
            Hose197Preview.shot("electronic-settings-"+variant+".png");screen.onClose();
            if(++variant<3){stage=0;}else{System.out.println("ELECTRONIC_197_CLIENT_PASS three_sizes translation rotation packet preview_replacement draft_fields reload reopen");return true;}
        }
        return false;
    }
    static AbstractPanelBlockEntity panel(){return (AbstractPanelBlockEntity)Minecraft.getInstance().level.getBlockEntity(POS);}
    static ElectronicDisplayModule display(){return (ElectronicDisplayModule)panel().getModule("display");}
    static Object field(String name)throws Exception{var f=ElectronicDisplayScreen.class.getDeclaredField(name);f.setAccessible(true);return f.get(screen);}
    static void invokeDrag(String name,int axis,double amount)throws Exception{var m=ModuleGizmoPreview.class.getDeclaredMethod(name,int.class,double.class);m.setAccessible(true);m.invoke(null,axis,amount);}
    static void check(boolean ok,String text){if(!ok)throw new AssertionError("display="+variant+" stage="+stage+": "+text);System.out.println("ELECTRONIC_197_CHECK "+text);}
}

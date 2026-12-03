package jp.omiyalab.omiyasignals.client;

import java.util.*;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import com.shanhaii.dashpanels.reverser.content.client.IncandescentLamps;
import jp.omiyalab.omiyasignals.block.*;
import moth.boxxed.panels.util.PreLoadedModel;
import net.minecraft.client.renderer.*;
import net.minecraft.client.renderer.blockentity.BlockEntityRenderer;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.phys.AABB;

public final class WaysideRenderer implements BlockEntityRenderer<OmiyaSignalBlockEntity> {
    private static final Map<String,PreLoadedModel> models=new HashMap<>();
    public static void init(){
        for(String key:"a b c d e f g h a_hanging b_hanging c_hanging d_hanging e_hanging f_hanging g_hanging h_hanging red yellow green white panel".split(" "))
            models.put(key,PreLoadedModel.create(ResourceLocation.fromNamespaceAndPath("omiyasignals","block/wayside/"+key)));
    }
    public AABB getRenderBoundingBox(OmiyaSignalBlockEntity be){return new AABB(be.getBlockPos()).inflate(3);}
    public void render(OmiyaSignalBlockEntity be,float partial,PoseStack pose,MultiBufferSource buffers,int light,int overlay){
        var cfg=SignalEditor.preview(be);
        pose.pushPose();pose.translate(.5+cfg.x()/16d,cfg.y()/16d,.5+cfg.z()/16d);
        var facing=be.getBlockState().getValue(OmiyaSignalBlock.FACING);
        pose.mulPose(Axis.YP.rotationDegrees(180-facing.toYRot()-cfg.yaw()));pose.translate(-.5,0,-.5);
        IncandescentLamps.draw(models.get(cfg.head()+(cfg.hanging()?"_hanging":"")),pose,buffers,light,1,1,false);
        int power=be.power();
        switch(cfg.head()){
            case "a" -> lamp(pose,buffers,8,power==9?15:power==0?19:11,colour(power));
            case "b" -> {lamp(pose,buffers,8,power==9?15:power==6?23:11,colour(power==3?0:power));if(power==3)lamp(pose,buffers,8,23,"yellow");}
            case "c" -> {lamp(pose,buffers,8,power==9?19:power==6?23:11,colour(power==3?0:power));if(power==3)lamp(pose,buffers,8,23,"yellow");}
            case "d" -> {lamp(pose,buffers,8,power>=6?21:13,power>=6?"yellow":"green");if(power==3)lamp(pose,buffers,8,21,"yellow");}
            case "e" -> {
                lamp(pose,buffers,8,18,"white");
                if(power==0){lamp(pose,buffers,8,22,"white");lamp(pose,buffers,8,14,"white");}
                else if(power==9){lamp(pose,buffers,4,18,"white");lamp(pose,buffers,12,18,"white");}
                else {lamp(pose,buffers,5.2,15.2,"white");lamp(pose,buffers,10.8,20.8,"white");}
            }
            case "g" -> {
                lamp(pose,buffers,10,7,"yellow");
                lamp(pose,buffers,6,power==9?7:11,power==9?"red":"yellow");
                lamp(pose,buffers,8,3.5,"white");
            }
            case "h" -> lamp(pose,buffers,8,power==9?8:12,power==9?"red":"green");
        }
        if(!cfg.number().isBlank()){
            pose.pushPose();
            var font=net.minecraft.client.Minecraft.getInstance().font;
            pose.translate(.5,cfg.head().matches("[gh]")?.27:.56,.26);
            pose.mulPose(Axis.YP.rotationDegrees(180));
            float scale=Math.min(.0125f,.58f/Math.max(1,font.width(cfg.number())));
            pose.scale(scale,-scale,scale);
            // Draw the face closer to the viewer than its backplate. Some pipelines
            // batch the font background after glyphs and obscure coplanar lettering.
            float left=-font.width(cfg.number())/2f;
            font.drawInBatch(cfg.number(),left,-4,0x0123292e,false,pose.last().pose(),buffers,
                    net.minecraft.client.gui.Font.DisplayMode.NORMAL,0xff23292e,light);
            pose.translate(0,0,1);
            font.drawInBatch(cfg.number(),left,-4,0xffffffff,false,pose.last().pose(),buffers,
                    net.minecraft.client.gui.Font.DisplayMode.NORMAL,0,LightTexture.FULL_BRIGHT);
            pose.popPose();
        }
        if(cfg.head().equals("f")||cfg.plate()){
            pose.pushPose();
            if(!cfg.head().equals("f")){pose.translate(0,-.52,-.06);IncandescentLamps.draw(models.get("panel"),pose,buffers,light,1,1,false);}
            if(power!=9) display(pose,buffers,be.destination());
            pose.popPose();
        }
        pose.popPose();
    }
    private static String colour(int power){return power==9?"red":power==0?"green":"yellow";}
    private static void lamp(PoseStack p,MultiBufferSource b,double x,double y,String colour){
        p.pushPose();p.translate(x/16,y/16,5.51/16);IncandescentLamps.draw(models.get(colour),p,b,LightTexture.FULL_BRIGHT,1,1,true);p.popPose();
    }
    private static final String[] DIGITS={"111101101101111","010110010010111","111001111100111","111001111001111","101101111001001","111100111001111","111100111101111","111001010010010","111101111101111","111101111001111"};
    private static void display(PoseStack p,MultiBufferSource b,String name){
        String value=name.replaceAll("[^0-9]","");
        if(value.isEmpty()||value.length()>4)return;
        double size=Math.min(1.35,8.0/(value.length()*4-1));
        for(int j=0;j<value.length();j++)for(int i=0;i<15;i++)if(DIGITS[value.charAt(j)-'0'].charAt(i)=='1'){
            p.pushPose();p.translate((8+((value.length()*4-2)/2d-j*4-i%3)*size)/16,(15.5+(2-i/3)*size)/16,5.4/16);
            float scale=(float)(size/3);p.scale(scale,scale,scale);
            IncandescentLamps.draw(models.get("green"),p,b,LightTexture.FULL_BRIGHT,1,1,true);p.popPose();
        }
    }
}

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
        for(String key:List.of("red","yellow","green","white"))load(key,"fittings/"+key);
        for(String part:"a b c d e f g h a_hanging b_hanging c_hanging d_hanging e_hanging f_hanging g_hanging h_hanging hanging_mount hanging_rod_1u hanging_rod_2u hanging_rod_4u hanging_rod_8u hanging_rod_16u foot rung panel number_mount number_face_4 number_face_7 number_face_11 indicator_arm indicator_rail_1 indicator_rail_2 indicator_rail_4 indicator_rail_8 indicator_rail_16".split(" ")){
            loadFinishes(part);
        }
        for(String stem:List.of("shaft","ladder")){
            for(int length=1;length<=16;length++)loadFinishes(segmentName(stem,length));
        }
    }
    private static String segmentName(String stem,int length){return length==16?stem:stem+"_"+length+"u";}
    private static void loadFinishes(String part){
        for(int rust=0;rust<=3;rust++){
            String key=part+(rust==0?"":rust);
            load(key,"fittings/"+key);
        }
    }
    private static void load(String key,String path){
        models.put(key,PreLoadedModel.create(ResourceLocation.fromNamespaceAndPath("omiyasignals","block/wayside/"+path)));
    }
    static final double PIVOT_Y=.85;
    // LevelRenderer already selects loaded, visible render sections at the effective view distance.
    // A second sphere around the block would cut off signals at chunk corners and on tall viaducts.
    @Override public boolean shouldRender(OmiyaSignalBlockEntity be,net.minecraft.world.phys.Vec3 camera){
        return true;
    }
    @Override public int getViewDistance(){
        return net.minecraft.client.Minecraft.getInstance().options.getEffectiveRenderDistance()*16;
    }
    public AABB getRenderBoundingBox(OmiyaSignalBlockEntity be){
        var cfg=SignalEditor.preview(be);
        double extraPlate=cfg.plate()?Math.abs(cfg.plateOffset())/16d:0;
        double extraNumber=cfg.number().isBlank()?0:Math.abs(cfg.numberOffset())/16d;
        return new AABB(be.getBlockPos()).inflate(3+Math.max(extraPlate,extraNumber)+(cfg.hanging()?cfg.hangingExtension():Math.max(0,cfg.poleOffset()))/16d);
    }
    public void render(OmiyaSignalBlockEntity be,float partial,PoseStack pose,MultiBufferSource buffers,int light,int overlay){
        var cfg=SignalEditor.preview(be);
        pose.pushPose();
        pose.translate(.5+cfg.x()/16d,PIVOT_Y+cfg.y()/16d,.5+cfg.z()/16d);
        pose.mulPose(Axis.XP.rotationDegrees(cfg.pitch()));
        pose.mulPose(Axis.YP.rotationDegrees(-cfg.yaw()));
        pose.mulPose(Axis.ZP.rotationDegrees(cfg.roll()));
        var facing=be.getBlockState().getValue(OmiyaSignalBlock.FACING);
        pose.mulPose(Axis.YP.rotationDegrees(180-facing.toYRot()));
        pose.translate(-.5,-PIVOT_Y,-.5);
        String skin=cfg.rust()==0?"":Integer.toString(cfg.rust());
        if(cfg.hanging()){
            drawHanger(cfg,skin,pose,buffers,light);
            pose.translate(0,-cfg.hangingExtension()/16d,0);
        }else{
            drawPole(cfg,skin,pose,buffers,light);
            pose.translate(0,cfg.poleOffset()/16d,0);
        }
        IncandescentLamps.draw(models.get(cfg.head()+(cfg.hanging()?"_hanging":"")+skin),pose,buffers,light,1,1,false);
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
            double stockY=(cfg.head().matches("[gh]")?.27:.56)*16;
            double numberY=stockY+cfg.numberOffset();
            // Extend the rear carrier only past the shaft end, or back to the suspended head.
            double anchor=cfg.hanging()?stockY+5.2:Math.clamp(numberY,1-cfg.poleOffset(),cfg.poleHeight()-cfg.poleOffset());
            drawCarrier(numberY,anchor,skin,pose,buffers,light);
            float scale=Math.min(.0125f,.58f/Math.max(1,font.width(cfg.number())));
            double width=font.width(cfg.number())*scale*16;
            int plateWidth=width<=3.3?4:width<=6.3?7:11;
            pose.translate(0,(numberY-9)/16d,0);
            IncandescentLamps.draw(models.get("number_mount"+skin),pose,buffers,light,1,1,false);
            IncandescentLamps.draw(models.get("number_face_"+plateWidth+skin),pose,buffers,light,1,1,false);
            pose.translate(.5,9/16d,4.15/16d);
            pose.mulPose(Axis.YP.rotationDegrees(180));
            pose.scale(scale,-scale,scale);
            float left=-font.width(cfg.number())/2f;
            font.drawInBatch(cfg.number(),left,-4,0xffffffff,false,pose.last().pose(),buffers,
                    net.minecraft.client.gui.Font.DisplayMode.NORMAL,0,LightTexture.FULL_BRIGHT);
            pose.popPose();
        }
        if(cfg.head().equals("f") && power!=9)display(pose,buffers,be.destination());
        if(cfg.plate() && !cfg.head().equals("f")){
            // The sliding carrier connects the back of the indicator to the signal head.
            double offset=cfg.plateOffset()-8.32;
            int anchor=cfg.head().charAt(0)<'g'?15:9;
            double socket=15+offset;
            drawCarrier(socket,anchor,skin,pose,buffers,light);
            pose.pushPose();
            pose.translate(0,offset/16,-.06);
            IncandescentLamps.draw(models.get("indicator_arm"+skin),pose,buffers,light,1,1,false);
            IncandescentLamps.draw(models.get("panel"+skin),pose,buffers,light,1,1,false);
            if(power!=9)display(pose,buffers,be.destination());
            pose.popPose();
        }
        pose.popPose();
    }
    private static void drawCarrier(double from,double to,String skin,PoseStack pose,MultiBufferSource buffers,int light){
        pose.pushPose();
        pose.translate(0,Math.min(from,to)/16d,0);
        int remaining=(int)Math.ceil(Math.abs(from-to));
        while(remaining>0){
            int size=Math.min(16,Integer.highestOneBit(remaining));
            IncandescentLamps.draw(models.get("indicator_rail_"+size+skin),pose,buffers,light,1,1,false);
            pose.translate(0,size/16d,0);
            remaining-=size;
        }
        pose.popPose();
    }
    // Bottom of the stock hanging bracket in each head model, in sixteenths.
    private static final double[] HANGER_SOCKET = {18.2,22.2,26.2,20.2,21.5,18.2,11,11.2};
    private static void drawHanger(SignalSettings cfg,String skin,PoseStack pose,MultiBufferSource buffers,int light){
        pose.pushPose();
        pose.translate(0,HANGER_SOCKET[cfg.head().charAt(0)-'a']/16d,0);
        IncandescentLamps.draw(models.get("hanging_mount"+skin),pose,buffers,light,1,1,false);
        int remaining=cfg.hangingExtension();
        while(remaining>0){
            int size=Math.min(16,Integer.highestOneBit(remaining));
            pose.translate(0,-size/16d,0);
            IncandescentLamps.draw(models.get("hanging_rod_"+size+"u"+skin),pose,buffers,light,1,1,false);
            remaining-=size;
        }
        pose.popPose();
    }
    private static void drawPole(SignalSettings cfg,String skin,PoseStack pose,MultiBufferSource buffers,int light){
        IncandescentLamps.draw(models.get("foot"+skin),pose,buffers,light,1,1,false);
        boolean ladder=cfg.head().charAt(0)<'g';
        String stem=ladder?"ladder":"shaft";
        for(int y=1;y<cfg.poleHeight();y+=16){
            pose.pushPose();
            pose.translate(0,y/16d,0);
            int length=Math.min(16,cfg.poleHeight()-y);
            var shaft=models.get(segmentName(stem,length)+(y==1?skin:""));
            IncandescentLamps.draw(shaft,pose,buffers,light,1,1,false);
            pose.popPose();
        }
        if(ladder)for(int y=2;y<cfg.poleHeight();y+=3){
            pose.pushPose();
            pose.translate(0,y/16d,0);
            IncandescentLamps.draw(models.get("rung"+skin),pose,buffers,light,1,1,false);
            pose.popPose();
        }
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

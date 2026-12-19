package com.shanhaii.omiyadashpanels.crew.client;

import com.mojang.blaze3d.platform.NativeImage;
import com.shanhaii.dashpanels.reverser.ReverserAddon;
import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.Minecraft;
import net.minecraft.client.model.PlayerModel;
import net.minecraft.client.model.geom.ModelLayers;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.resources.ResourceLocation;
import org.joml.Matrix4f;

import java.io.IOException;
import it.unimi.dsi.fastutil.ints.Int2IntLinkedOpenHashMap;
import java.util.ArrayList;
import java.util.List;

final class PassengerSkin {
    private static final List<ResourceLocation> textures = new ArrayList<>();
    private static final Int2IntLinkedOpenHashMap assigned = new Int2IntLinkedOpenHashMap();
    private static int builtins;
    private static PassengerWardrobe wardrobe;
    private static PlayerModel<?> model;
    private static PassengerSprites sprites;
    private static final PassengerIdle idle = new PassengerIdle();

    static void clear() {
        var manager = Minecraft.getInstance().getTextureManager();
        if (wardrobe!=null) wardrobe.close();
        wardrobe = null;
        textures.subList(builtins,textures.size()).forEach(manager::release);
        assigned.clear();
        builtins = 0;
        textures.clear();
        if (sprites!=null) sprites.close();
        sprites = null;
        model = null;
    }

    private static void load(Minecraft client) {
        model = new PlayerModel<>(client.getEntityModels().bakeLayer(ModelLayers.PLAYER), false);
        model.young = false;
        sprites = new PassengerSprites();
        for (int i=0; i<6 && textures.size()<PassengerSprites.MAX_SKINS; i++) {
            var id = ReverserAddon.path("textures/crew/commuter_"+i+".png");
            try (var stream = client.getResourceManager().open(id); var skin = NativeImage.read(stream)) {
                if (!accepted(skin)) continue;
                sprites.add(textures.size(),skin);
                textures.add(id);
            } catch (IOException ignored) {
                // A resource pack may omit or replace a skin.
            }
        }
        sprites.upload(textures.isEmpty());
        builtins = textures.size();
        wardrobe = new PassengerWardrobe(client.gameDirectory.toPath().resolve("omiya_crew"),
                PassengerSprites.MAX_SKINS-builtins);
    }

    private static boolean accepted(NativeImage skin) {
        return skin.getWidth()==64 && skin.getHeight()==64 && PassengerPalette.accepts(skin::getPixelRGBA);
    }

    static void tick() {
        var client = Minecraft.getInstance();
        if (client.level==null || client.player==null) return;
        if (model==null) load(client);
        // Upload small batches on the render thread. A full cache must not stall world entry.
        for (int i=0;i<6;i++) {
            int[] pixels = wardrobe.poll();
            if (pixels==null) break;
            var image = new NativeImage(64,64,false);
            for (int y=0;y<64;y++) {
                for (int x=0;x<64;x++) image.setPixelRGBA(x,y,pixels[y*64+x]);
            }
            sprites.add(textures.size(),image);
            textures.add(client.getTextureManager().register("omiya_guest",new DynamicTexture(image)));
        }
    }

    // The same walker keeps their face when the growing pool changes size or switches LOD.
    private static int index(int choice) {
        if (assigned.containsKey(choice)) return assigned.getAndMoveToLast(choice);
        int index = Math.floorMod(choice,textures.size());
        if (assigned.size()>=8192) assigned.removeFirstInt();
        assigned.put(choice,index);
        return index;
    }

    static void distant(Matrix4f pose, int choice, float sit) {
        if (model==null) load(Minecraft.getInstance());
        int row = textures.isEmpty() ? 0 : index(choice);
        sprites.draw(pose,row,sit);
    }

    static void flush() {
        if (sprites!=null) sprites.flush();
    }

    static void draw(Matrix4f matrix, int choice, float swing, float sit, boolean seated, double tick, float weight, boolean platform, boolean filming) {
        var mc = Minecraft.getInstance();
        if (model == null) load(mc);
        var source = CrewActors.ACTORS;
        if (textures.isEmpty()) {
            var layer = RenderType.debugQuads();
            CrewPreview.passenger(matrix,source.getBuffer(layer),swing,sit);
            source.endBatch(layer);
            return;
        }
        var skin = textures.get(index(choice));
        var layer = RenderType.entityCutoutNoCull(skin);
        var pose = new PoseStack();
        pose.mulPose(matrix);
        pose.translate(0,1.40625-.12*sit,0);
        pose.scale(.9375f,-.9375f,-.9375f);
        // A single player model is reused for riders, walkers and platform bystanders.
        model.head.resetPose();
        model.body.resetPose();
        model.leftArm.resetPose();
        model.rightArm.resetPose();
        model.leftLeg.xRot = -.5f*swing-1.41f*sit;
        model.rightLeg.xRot = .5f*swing-1.41f*sit;
        model.leftArm.xRot = .37f*swing-.56f*sit;
        model.rightArm.xRot = -.37f*swing-.56f*sit;
        if (weight > 0) {
            if (filming) idle.photograph(choice,tick,weight,!platform);
            else idle.sample(choice,seated,tick,weight);
            poseUpperBody();
        }
        model.hat.copyFrom(model.head);
        model.jacket.copyFrom(model.body);
        model.rightSleeve.copyFrom(model.rightArm);
        model.leftSleeve.copyFrom(model.leftArm);
        model.leftPants.copyFrom(model.leftLeg);
        model.rightPants.copyFrom(model.rightLeg);
        int light = ActorLight.sample(matrix);
        model.renderToBuffer(pose,source.getBuffer(layer),light,OverlayTexture.NO_OVERLAY);
        source.endBatch(layer);
        if (weight>0 && idle.activity!=PassengerIdle.Activity.REST) {
            PassengerProps.draw(pose,model,idle,weight,light);
        }
    }

    private static void poseUpperBody() {
        // Rotate the neck and shoulder origins with the torso around the hips at (0,12,0).
        float sin = (float)Math.sin(idle.tilt);
        float cos = (float)Math.cos(idle.tilt);
        float x = sin * (float)Math.cos(idle.lean);
        float y = -cos * (float)Math.cos(idle.lean);
        float z = -(float)Math.sin(idle.lean);
        model.body.setPos(12*x, 12+12*y, 12*z);
        model.body.setRotation(idle.lean, 0, idle.tilt);
        model.head.setPos(model.body.x, model.body.y, model.body.z);
        model.head.setRotation(idle.lean+idle.nod, idle.look, idle.tilt);
        model.leftArm.setPos(10*x+5*cos, 12+10*y+5*sin, 10*z);
        model.rightArm.setPos(10*x-5*cos, 12+10*y-5*sin, 10*z);
        model.leftArm.setRotation(model.leftArm.xRot+idle.left, 0, idle.tilt);
        model.rightArm.setRotation(model.rightArm.xRot+idle.right, -idle.inward, idle.tilt);
        model.leftArm.yRot = idle.activity==PassengerIdle.Activity.PHONE ? idle.phoneGrip : idle.inward;
    }
}

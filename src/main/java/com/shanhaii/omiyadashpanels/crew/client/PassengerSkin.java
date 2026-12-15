package com.shanhaii.omiyadashpanels.crew.client;

import com.mojang.blaze3d.platform.NativeImage;
import com.shanhaii.dashpanels.reverser.ReverserAddon;
import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.Minecraft;
import net.minecraft.client.model.PlayerModel;
import net.minecraft.client.model.geom.ModelLayers;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.resources.ResourceLocation;
import org.joml.Matrix4f;

import java.io.IOException;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;

final class PassengerSkin {
    private static final List<ResourceLocation> textures = new ArrayList<>();
    private static int localCount;
    private static PlayerModel<?> model;
    private static PassengerSprites sprites;

    static void clear() {
        var manager = Minecraft.getInstance().getTextureManager();
        textures.subList(0,localCount).forEach(manager::release);
        localCount = 0;
        textures.clear();
        if (sprites!=null) sprites.close();
        sprites = null;
        model = null;
    }

    private static void load(Minecraft client) {
        model = new PlayerModel<>(client.getEntityModels().bakeLayer(ModelLayers.PLAYER), false);
        model.young = false;
        sprites = new PassengerSprites();
        loadSkins(client);
        localCount = textures.size();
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
    }

    private static boolean accepted(NativeImage skin) {
        return skin.getWidth()==64 && skin.getHeight()==64 && PassengerPalette.accepts(skin::getPixelRGBA);
    }

    private static void loadSkins(Minecraft client) {
        var folder = client.gameDirectory.toPath().resolve("omiya_crew/skins");
        if (!Files.isDirectory(folder)) return;
        try (var files = Files.list(folder)) {
            var candidates = files.filter(p -> p.toString().toLowerCase(java.util.Locale.ROOT).endsWith(".png"))
                    .sorted().iterator();
            while (textures.size()<PassengerSprites.MAX_SKINS && candidates.hasNext()) {
                try (var stream = Files.newInputStream(candidates.next())) {
                    var image = NativeImage.read(stream);
                    if (!accepted(image)) {
                        image.close();
                        continue;
                    }
                    sprites.add(textures.size(),image);
                    textures.add(client.getTextureManager().register("omiya_guest",new DynamicTexture(image)));
                } catch (IOException ignored) {
                    // A broken user skin should not disable the remaining choices.
                }
            }
        } catch (IOException ignored) {
            // Built-in commuters remain available without a skin folder.
        }
    }

    static void distant(Matrix4f pose, int choice, float sit) {
        if (model==null) load(Minecraft.getInstance());
        int row = textures.isEmpty() ? 0 : Math.floorMod(choice,textures.size());
        sprites.draw(pose,row,sit);
    }

    static void flush() {
        if (sprites!=null) sprites.flush();
    }

    static void draw(Matrix4f matrix, int choice, float swing, float sit) {
        var mc = Minecraft.getInstance();
        if (model == null) load(mc);
        var source = mc.renderBuffers().bufferSource();
        if (textures.isEmpty()) {
            var layer = RenderType.debugQuads();
            CrewPreview.passenger(matrix,source.getBuffer(layer),swing,sit);
            source.endBatch(layer);
            return;
        }
        var skin = textures.get(Math.floorMod(choice,textures.size()));
        var layer = RenderType.entityCutoutNoCull(skin);
        var pose = new PoseStack();
        pose.mulPose(matrix);
        pose.translate(0,1.40625-.12*sit,0);
        pose.scale(.9375f,-.9375f,-.9375f);
        model.leftLeg.xRot = -.5f*swing-1.41f*sit;
        model.rightLeg.xRot = .5f*swing-1.41f*sit;
        model.leftArm.xRot = .37f*swing-.56f*sit;
        model.rightArm.xRot = -.37f*swing-.56f*sit;
        model.rightSleeve.copyFrom(model.rightArm);
        model.leftSleeve.copyFrom(model.leftArm);
        model.leftPants.copyFrom(model.leftLeg);
        model.rightPants.copyFrom(model.rightLeg);
        model.renderToBuffer(pose,source.getBuffer(layer),LightTexture.FULL_BRIGHT,OverlayTexture.NO_OVERLAY);
        source.endBatch(layer);
    }
}

package com.shanhaii.omiyadashpanels.crew.client;

import com.mojang.blaze3d.platform.NativeImage;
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
    private static PlayerModel<?> model;

    static void clear() {
        var manager = Minecraft.getInstance().getTextureManager();
        textures.forEach(manager::release);
        textures.clear();
        model = null;
    }

    private static void load(Minecraft client) {
        model = new PlayerModel<>(client.getEntityModels().bakeLayer(ModelLayers.PLAYER), false);
        model.young = false;
        var folder = client.gameDirectory.toPath().resolve("omiya_crew/skins");
        if (!Files.isDirectory(folder)) return;
        try (var files = Files.list(folder)) {
            for (var path : files.filter(p -> p.toString().endsWith(".png")).sorted().limit(64).toList()) {
                try (var stream = Files.newInputStream(path)) {
                    var image = NativeImage.read(stream);
                    if (image.getWidth()!=64 || image.getHeight()!=64) {
                        image.close();
                        continue;
                    }
                    textures.add(client.getTextureManager().register("omiya_guest",new DynamicTexture(image)));
                } catch (IOException ignored) {
                    // A broken user skin should not disable the remaining choices.
                }
            }
        } catch (IOException ignored) {
            // The uniform fallback remains available without a skin folder.
        }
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

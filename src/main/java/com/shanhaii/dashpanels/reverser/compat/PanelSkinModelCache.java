package com.shanhaii.dashpanels.reverser.compat;

import moth.boxxed.panels.api.panel.AbstractPanelBlock;
import moth.boxxed.panels.api.panel.skin.ClientSkin;
import moth.boxxed.panels.api.panel.skin.PanelSkinsClientManager;
import net.minecraft.client.resources.model.BakedModel;
import net.minecraft.client.resources.model.ModelResourceLocation;
import net.minecraft.resources.ResourceLocation;
import net.neoforged.neoforge.client.event.ModelEvent;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/** Keeps panel skin models alive when memory-leak mods clear ModelManager maps on world leave. */
public final class PanelSkinModelCache {
    private static final Map<ResourceLocation, BakedModel> MODELS = new ConcurrentHashMap<>();

    private PanelSkinModelCache() {
    }

    public static void capture(ModelEvent.BakingCompleted event) {
        MODELS.clear();
        Map<ModelResourceLocation, BakedModel> bakedModels = event.getModels();
        for (ClientSkin skin : PanelSkinsClientManager.MAP.values()) {
            captureModel(bakedModels, skin.single());
            captureModel(bakedModels, skin.left());
            captureModel(bakedModels, skin.center());
            captureModel(bakedModels, skin.right());
        }
    }

    private static void captureModel(Map<ModelResourceLocation, BakedModel> bakedModels,
                                     ResourceLocation location) {
        BakedModel model = bakedModels.get(ModelResourceLocation.standalone(location));
        if (model != null) {
            MODELS.put(location, model);
        }
    }

    public static BakedModel get(ClientSkin skin, AbstractPanelBlock.Shape shape) {
        if (skin == null) {
            return null;
        }
        ResourceLocation location = shape == null ? skin.single() : switch (shape) {
            case SINGLE -> skin.single();
            case LEFT -> skin.left();
            case CENTER -> skin.center();
            case RIGHT -> skin.right();
        };
        return MODELS.get(location);
    }
}

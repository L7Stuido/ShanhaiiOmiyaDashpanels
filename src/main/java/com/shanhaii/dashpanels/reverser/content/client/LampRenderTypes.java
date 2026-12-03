package com.shanhaii.dashpanels.reverser.content.client;

import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.VertexFormat;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.world.inventory.InventoryMenu;

/** Unlit lens with colour-only writes, so its stable off surface supplies depth. */
final class LampRenderTypes extends RenderType {
    static final RenderType BULB=create("sorr_lamp",DefaultVertexFormat.NEW_ENTITY,VertexFormat.Mode.QUADS,1536,false,true,
            CompositeState.builder().setShaderState(new ShaderStateShard(LampShaders::shader))
                    .setTextureState(new TextureStateShard(InventoryMenu.BLOCK_ATLAS,false,false))
                    .setTransparencyState(TRANSLUCENT_TRANSPARENCY).setWriteMaskState(COLOR_WRITE)
                    .setCullState(NO_CULL).createCompositeState(false));
    private LampRenderTypes(){super("sorr_lamp",DefaultVertexFormat.NEW_ENTITY,VertexFormat.Mode.QUADS,1536,false,true,()->{},()->{});}
}

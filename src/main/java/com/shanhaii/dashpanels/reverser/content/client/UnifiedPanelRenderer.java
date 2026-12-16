package com.shanhaii.dashpanels.reverser.content.client;

import com.mojang.blaze3d.vertex.PoseStack;
import com.shanhaii.dashpanels.reverser.content.*;
import dev.ryanhcode.sable.companion.SableCompanion;
import moth.boxxed.panels.api.module.Module;
import moth.boxxed.panels.api.module.ModuleHitResult;
import moth.boxxed.panels.api.module.PlacementManager;
import moth.boxxed.panels.api.panel.AbstractPanelBlockEntity;
import moth.boxxed.panels.network.packet.SelectedModulePacket;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.blockentity.BlockEntityRenderer;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.network.PacketDistributor;
import java.util.Optional;

public final class UnifiedPanelRenderer<T extends AbstractPanelBlockEntity> implements BlockEntityRenderer<T> {
    @Override public int getViewDistance(){return 128;}
    @Override public void render(T panel, float partial, PoseStack stack, MultiBufferSource buffers, int light, int overlay) {
        CouplingCableRenderer.renderPanel(panel,partial,stack,buffers,light);
        var mc = Minecraft.getInstance(); var player = mc.player;
        stack.pushPose(); stack.mulPose(PanelGeometry.body(panel));
        var model = mc.getBlockRenderer().getBlockModel(panel.getBlockState());
        var skin=moth.boxxed.panels.api.panel.skin.PanelSkinsClientManager.MAP.get(panel.skin);int color=-1;
        if(skin!=null&&skin.tintable().orElse(false)){float[] hsb=java.awt.Color.RGBtoHSB(panel.skinColor>>16&255,panel.skinColor>>8&255,panel.skinColor&255,null);color=java.awt.Color.HSBtoRGB(hsb[0],hsb[1]*.5F,.25F+hsb[2]*.75F);}
        for(var layer:model.getRenderTypes(panel.getBlockState(),net.minecraft.util.RandomSource.create(42),panel.getModelData()))
            mc.getBlockRenderer().getModelRenderer().renderModel(stack.last(),buffers.getBuffer(layer),panel.getBlockState(),model,(color>>16&255)/255F,(color>>8&255)/255F,(color&255)/255F,light,overlay,panel.getModelData(),layer);
        stack.popPose();
        boolean target = player != null && mc.hitResult instanceof BlockHitResult hit && hit.getBlockPos().equals(panel.getBlockPos());
        if(target&&!mc.options.hideGui&&!player.isSpectator()){
            stack.pushPose();stack.mulPose(PanelGeometry.body(panel));
            for(var box:panel.getBlockState().getShape(panel.getLevel(),panel.getBlockPos()).toAabbs())net.minecraft.client.renderer.LevelRenderer.renderLineBox(stack,buffers.getBuffer(RenderType.lines()),box,0,0,0,.4F);
            stack.popPose();
        }
        Module selected = null; Vec3 position = null; double nearest = Double.POSITIVE_INFINITY;
        if (target) for (Module m : panel.getModules().values()) {
            if (PlacementManager.isMovingModule(m)) continue;
            var hit = PanelPicking.module(m, SableCompanion.INSTANCE.getEyePositionInterpolated(player,partial), player.getViewVector(partial),partial);
            if (hit != null && hit.getA() < nearest) { selected=m; position=hit.getB(); nearest=hit.getA(); }
        }
        if (player != null) {
            String name = selected == null ? "" : selected.getName();
            if (!name.equals(panel.getSelectedModule(player)) || !java.util.Objects.equals(position,panel.getSelectedPosition(player))) {
                PacketDistributor.sendToServer(new SelectedModulePacket(name,Optional.ofNullable(position),panel.getBlockPos()));
                panel.setSelectedModule(player,position,name);
            }
        }
        for (Module m : panel.getModules().values()) {
            if (PlacementManager.isMovingModule(m)) continue;
            stack.pushPose();
            // ElectronicDisplay applies its own adjustment internally.
            stack.mulPose(m instanceof ElectronicDisplayModule ? PanelGeometry.mount(m).mul(PanelGeometry.modelFlip(m)) : PanelGeometry.model(m));
            m.render(panel,stack,partial,buffers,light,overlay); stack.popPose();
            if (target && !player.isSpectator() && !mc.options.hideGui) {
                stack.pushPose(); stack.mulPose(PanelGeometry.shape(m));
                // Socket's old override applies its own transform; draw its shape directly.
                if (m == selected && com.shanhaii.omiyadashpanels.controls.client.OperationHud.highlight(m)) {
                    for (var box : PanelPicking.target(m).toAabbs())
                        net.minecraft.client.renderer.LevelRenderer.renderLineBox(stack, buffers.getBuffer(RenderType.lines()),
                                box.inflate(.0006), 1F, .82F, .28F, .93F);
                } else if (m instanceof CouplingSocketModule) {
                    float c = m == selected ? 1 : 0;
                    for (var box : m.getVoxelShape().toAabbs()) net.minecraft.client.renderer.LevelRenderer.renderLineBox(stack,buffers.getBuffer(RenderType.lines()),box,c,c,c,.4F);
                } else m.renderOutline(m == selected ? new ModuleHitResult(position.subtract(m.getPos().x/16.0,0,m.getPos().y/16.0)) : null,
                        stack,buffers,partial,m == selected ? 0xffffff : 0);
                stack.popPose();
            }
        }
    }
}

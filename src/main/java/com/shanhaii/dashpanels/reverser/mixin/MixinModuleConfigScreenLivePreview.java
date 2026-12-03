package com.shanhaii.dashpanels.reverser.mixin;

import com.shanhaii.dashpanels.reverser.content.ModuleTransformAccess;
import com.shanhaii.dashpanels.reverser.content.ModuleIdentity;
import com.shanhaii.dashpanels.reverser.content.client.ModuleTransformGizmo;
import moth.boxxed.panels.api.module.Module;
import moth.boxxed.panels.api.module.config.ModuleConfigValue;
import moth.boxxed.panels.api.module.config.gui.ConfigFrameBuilder;
import moth.boxxed.panels.api.module.config.gui.ModuleConfigScreen;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Makes DashPanels' standard Vec3 editor preview Shanhaii instrument transforms locally. */
@Mixin(ModuleConfigScreen.class)
public abstract class MixinModuleConfigScreenLivePreview extends net.minecraft.client.gui.screens.Screen implements ModuleTransformGizmo.Editor, com.shanhaii.dashpanels.reverser.content.client.CableLengthEditor.Host {
    protected MixinModuleConfigScreenLivePreview(net.minecraft.network.chat.Component title) { super(title); }
    @Unique private int sorr$fieldsLeft, sorr$fieldsTop;
    @Unique private com.shanhaii.dashpanels.reverser.content.client.CableLengthEditor sorr$cables;
    @Override public com.shanhaii.dashpanels.reverser.content.client.CableLengthEditor sorr$cableEditor(){return sorr$cables;}
    @org.spongepowered.asm.mixin.injection.ModifyVariable(method="render",at=@At("STORE"),ordinal=2)
    private int sorr$reserveCableSpace(int height){return height-(sorr$cables==null?0:sorr$cables.height());}
    @Inject(method="render",at=@At("TAIL"))
    private void sorr$renderCables(net.minecraft.client.gui.GuiGraphics g,int x,int y,float partial,CallbackInfo ci){
        if(sorr$cables!=null)sorr$cables.render(g,left,top+160,x,y,partial);
    }
    @Inject(method="mouseClicked",at=@At("HEAD"),cancellable=true)
    private void sorr$clickCable(double x,double y,int button,org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable<Boolean> ci){
        if(sorr$cables!=null)for(var slider:sorr$cables.sliders())if(slider.mouseClicked(x,y,button)){
            setFocused(slider);if(button==0)setDragging(true);ci.setReturnValue(true);return;
        }
    }
    @Override protected void init() {
        ModuleTransformGizmo.clear();
        sorr$selectTransform(selectedValue);
        if(sorr$cables==null&&moduleToConfigure instanceof com.shanhaii.dashpanels.reverser.content.CouplingSocketModule socket)
            sorr$cables=new com.shanhaii.dashpanels.reverser.content.client.CableLengthEditor(socket);
        if(sorr$cables!=null)for(var slider:sorr$cables.sliders())addWidget(slider);
    }
    @Inject(method="render",at=@At("HEAD"))
    private void sorr$renderWorldHandles(net.minecraft.client.gui.GuiGraphics g,int x,int y,float partial,CallbackInfo ci) {
        ModuleTransformGizmo.render(g,x,y);
    }
    @Shadow @Final private Module moduleToConfigure;
    @Shadow private ConfigFrameBuilder frameBuilder;
    @Shadow private ModuleConfigValue<?, ?> selectedValue;
    @Shadow private int left;
    @Shadow private int top;

    @Inject(method="renderFieldsWindow",at=@At("HEAD"))
    private void sorr$rememberFieldsBounds(net.minecraft.client.gui.GuiGraphics g,int x,int y,int mouseX,int mouseY,float partial,CallbackInfo ci) {
        sorr$fieldsLeft=x;
        sorr$fieldsTop=y;
    }

    @Override public boolean sorr$gizmoOverGui(double x,double y) {
        if(x>=left && x<left+96 && y>=top && y<top+160+(sorr$cables==null?0:sorr$cables.height())) return true;
        if(frameBuilder!=null && selectedValue!=null && x>=sorr$fieldsLeft && x<sorr$fieldsLeft+16+frameBuilder.getColumnsWidth()
                && y>=sorr$fieldsTop && y<sorr$fieldsTop+20+frameBuilder.getRowsHeight()) return true;
        return false;
    }

    @Override public Module sorr$previewTransform(Module renderedModule) {
        if (renderedModule == moduleToConfigure) return renderedModule;
        var editedPanel = moduleToConfigure.parentBlockEntity;
        var renderedPanel = renderedModule.parentBlockEntity;
        // Never substitute the entire live module: signal/animation state must keep updating.
        // UUID + panel + level also avoids applying a draft to a same-named or newly placed module.
        if (editedPanel != null && renderedPanel != null && renderedModule.type == moduleToConfigure.type
                && editedPanel.getLevel() == renderedPanel.getLevel()
                && editedPanel.getBlockPos().equals(renderedPanel.getBlockPos())
                && moduleToConfigure instanceof ModuleIdentity edited && renderedModule instanceof ModuleIdentity live
                && edited.moduleId().equals(live.moduleId())) return moduleToConfigure;
        return renderedModule;
    }

    @Override public boolean sorr$previewLampSize(Module lamp) {
        return lamp == moduleToConfigure && lamp instanceof com.shanhaii.dashpanels.reverser.content.RoundLightModule light
                && light.isSizeSetting(selectedValue);
    }

    @Inject(method = "setSelectedValue", at = @At("TAIL"))
    private void shanhaii$enableTransformPreview(ModuleConfigValue<?, ?> selected, CallbackInfo ci) {
        sorr$selectTransform(selected);
    }

    @Unique private void sorr$selectTransform(ModuleConfigValue<?, ?> selected) {
        if (!(moduleToConfigure instanceof ModuleTransformAccess module)) {
            com.shanhaii.dashpanels.reverser.content.client.ModuleTransformGizmo.clear();
            return;
        }
        if (selected == module.offsetConfig()) {
            com.shanhaii.dashpanels.reverser.content.client.ModuleTransformGizmo.select(
                    (ModuleConfigScreen)(Object)this,
                    moduleToConfigure,
                    com.shanhaii.dashpanels.reverser.content.client.ModuleTransformGizmo.Mode.TRANSLATE);
            installPreview(module.offsetConfig());
        } else if (selected == module.rotationConfig()) {
            com.shanhaii.dashpanels.reverser.content.client.ModuleTransformGizmo.select(
                    (ModuleConfigScreen)(Object)this,
                    moduleToConfigure,
                    com.shanhaii.dashpanels.reverser.content.client.ModuleTransformGizmo.Mode.ROTATE);
            installPreview(module.rotationConfig());
        } else {
            com.shanhaii.dashpanels.reverser.content.client.ModuleTransformGizmo.clear();
        }
    }

    @Inject(method="onClose", at=@At("HEAD"))
    private void shanhaii$clearTransformGizmo(CallbackInfo ci) {
        if(sorr$cables!=null)sorr$cables.save();
        com.shanhaii.dashpanels.reverser.content.client.ModuleTransformGizmo.clear();
    }

    private void installPreview(ModuleConfigValue.Vec3Value config) {
        for (int axis = 0; axis < 3; axis++) {
            Object widget = frameBuilder.getWidgets().get(axis, 1);
            if (widget instanceof EditBox box) {
                int selectedAxis = axis;
                box.setResponder(text -> updateAxis(config, selectedAxis, text));
            }
        }
    }

    private static void updateAxis(ModuleConfigValue.Vec3Value config, int axis, String text) {
        final double value;
        try {
            value = Double.parseDouble(text);
        } catch (NumberFormatException ignored) {
            return;
        }
        if (!Double.isFinite(value)) {
            return;
        }

        Vec3 current = config.get();
        if (Double.compare(component(current, axis), value) == 0) {
            return;
        }
        config.set(axis == 0 ? new Vec3(value, current.y(), current.z())
                : axis == 1 ? new Vec3(current.x(), value, current.z())
                : new Vec3(current.x(), current.y(), value));
    }

    private static double component(Vec3 value, int axis) {
        return axis == 0 ? value.x() : axis == 1 ? value.y() : value.z();
    }
}

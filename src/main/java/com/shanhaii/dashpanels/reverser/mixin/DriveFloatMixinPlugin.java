package com.shanhaii.dashpanels.reverser.mixin;

import org.objectweb.asm.Opcodes;
import org.objectweb.asm.Type;
import org.objectweb.asm.tree.InsnList;
import org.objectweb.asm.tree.MethodInsnNode;
import org.objectweb.asm.tree.MethodNode;
import org.objectweb.asm.tree.VarInsnNode;
import org.spongepowered.asm.mixin.extensibility.IMixinConfigPlugin;
import org.spongepowered.asm.mixin.extensibility.IMixinInfo;
import org.objectweb.asm.tree.ClassNode;

import java.util.List;
import java.util.Set;

/** Adds Drive's optional public float entry point without changing the Drive jar. */
public final class DriveFloatMixinPlugin implements IMixinConfigPlugin {
    private static final String TARGET = "edn.lakeopossmc.drivebysable.cable.CableNetworkManager";
    private static final String NAME = "trySetAnalogAt";
    // Keep this plugin free of Minecraft class literals. It runs during mixin
    // preparation, before Level is allowed to be transformed by other mods.
    private static final String DESC =
            "(Lnet/minecraft/world/level/Level;Lnet/minecraft/core/BlockPos;Ljava/lang/String;DLjava/lang/String;D)V";
    private static final String BRIDGE =
            "com/shanhaii/omiyadashpanels/telemetry/drive/FloatCableNetwork";

    @Override public void onLoad(String mixinPackage) {}
    @Override public String getRefMapperConfig() { return null; }
    @Override public boolean shouldApplyMixin(String targetClassName, String mixinClassName) { return true; }
    @Override public void acceptTargets(Set<String> myTargets, Set<String> otherTargets) {}
    @Override public List<String> getMixins() { return List.of(); }
    @Override public void preApply(String targetClassName, ClassNode targetClass, String mixinClassName, IMixinInfo mixinInfo) {}

    @Override
    public void postApply(String targetClassName, ClassNode targetClass, String mixinClassName, IMixinInfo mixinInfo) {
        if (!TARGET.equals(targetClassName)) return;
        for (MethodNode method : targetClass.methods) {
            if (NAME.equals(method.name) && DESC.equals(method.desc)) return;
        }
        MethodNode method = new MethodNode(Opcodes.ACC_PUBLIC | Opcodes.ACC_STATIC, NAME, DESC, null, null);
        InsnList code = method.instructions;
        code.add(new VarInsnNode(Opcodes.ALOAD, 0));
        code.add(new VarInsnNode(Opcodes.ALOAD, 1));
        code.add(new VarInsnNode(Opcodes.ALOAD, 2));
        code.add(new VarInsnNode(Opcodes.DLOAD, 3));
        code.add(new VarInsnNode(Opcodes.ALOAD, 5));
        code.add(new VarInsnNode(Opcodes.DLOAD, 6));
        code.add(new MethodInsnNode(Opcodes.INVOKESTATIC,
                BRIDGE, NAME, DESC, false));
        code.add(new org.objectweb.asm.tree.InsnNode(Opcodes.RETURN));
        targetClass.methods.add(method);
    }
}

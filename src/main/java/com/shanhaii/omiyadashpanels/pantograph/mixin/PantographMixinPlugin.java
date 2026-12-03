package com.shanhaii.omiyadashpanels.pantograph.mixin;

import net.neoforged.fml.loading.LoadingModList;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.tree.*;
import org.spongepowered.asm.mixin.extensibility.*;
import java.util.*;

/** Optional provider gate; also adjusts P&W's already-merged contact pass without replacing its logic. */
public final class PantographMixinPlugin implements IMixinConfigPlugin {
    public void onLoad(String p){} public String getRefMapperConfig(){return null;}
    public boolean shouldApplyMixin(String t,String m){return LoadingModList.get().getModFileById("electroenergetics")!=null;}
    public void acceptTargets(Set<String>a,Set<String>b){} public List<String> getMixins(){return null;}
    public void preApply(String t,ClassNode n,String m,IMixinInfo i){}
    public void postApply(String t,ClassNode node,String mixin,IMixinInfo info){
        if(!mixin.endsWith(".PantographOffsetMixin"))return;
        final String helper="com/shanhaii/omiyadashpanels/pantograph/PantographOffsets";
        boolean found=false;
        for(MethodNode method:node.methods)if(method.name.contains("opw$followPawContactWire")&&method.desc.equals("(Lorg/spongepowered/asm/mixin/injection/callback/CallbackInfo;)V")){
            found=true;
            int positions=0,heights=0;
            for(AbstractInsnNode insn:method.instructions.toArray())if(insn instanceof MethodInsnNode call){
                if(call.owner.equals("net/minecraft/world/phys/Vec3")&&call.name.equals("add")&&call.desc.equals("(DDD)Lnet/minecraft/world/phys/Vec3;")){
                    var code=new InsnList();code.add(new VarInsnNode(Opcodes.ALOAD,0));code.add(new MethodInsnNode(Opcodes.INVOKESTATIC,helper,"shiftPoint","(Lnet/minecraft/world/phys/Vec3;Lnet/minecraft/world/level/block/entity/BlockEntity;)Lnet/minecraft/world/phys/Vec3;",false));method.instructions.insert(call,code);positions++;
                }
                if(call.name.contains("connectorY")&&call.desc.endsWith("Lnet/minecraft/core/BlockPos;)D")){
                    var code=new InsnList();code.add(new VarInsnNode(Opcodes.ALOAD,0));code.add(new MethodInsnNode(Opcodes.INVOKESTATIC,helper,"offsetY","(Lnet/minecraft/world/level/block/entity/BlockEntity;)D",false));code.add(new InsnNode(Opcodes.DADD));method.instructions.insert(call,code);heights++;
                }
            }
            if(positions!=1||heights!=2)throw new IllegalStateException("Unsupported P&W CEE pantograph contact pass: "+positions+" / "+heights);
            System.out.println("[Omiya] Pantograph offset applied to P&W contact origin and extension solver");
        }
        if(!found&&LoadingModList.get().getModFileById("omiyapwceecompact")!=null)
            throw new IllegalStateException("P&W pantograph contact hook is missing; refusing an incomplete offset integration");
    }
}

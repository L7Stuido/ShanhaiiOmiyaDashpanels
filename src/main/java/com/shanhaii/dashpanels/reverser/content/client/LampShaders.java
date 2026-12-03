package com.shanhaii.dashpanels.reverser.content.client;

import net.minecraft.client.renderer.GameRenderer;
import net.minecraft.client.renderer.ShaderInstance;
import java.lang.reflect.Method;

/** Optional Iris bridge. Its ordinary eyes getter substitutes the opaque BLOCK_ENTITY
 * program during panel rendering, which makes ITT write alpha=1 even for fading textures. */
final class LampShaders {
    private record IrisBridge(Method manager,Method pipeline,Class<?> shaderPipeline,
                              Method enabled,Method map,Method shader,Method shadow,Object translucentEyes) {
        ShaderInstance get() throws ReflectiveOperationException {
            Object active=pipeline.invoke(manager.invoke(null));
            if(!shaderPipeline.isInstance(active)||!(Boolean)enabled.invoke(active)||(Boolean)shadow.invoke(null))return null;
            return (ShaderInstance)shader.invoke(map.invoke(active),translucentEyes);
        }
    }
    private static IrisBridge iris=discover();
    private LampShaders(){}
    private static IrisBridge discover(){
        try {
            var irisClass=Class.forName("net.irisshaders.iris.Iris");
            var manager=irisClass.getMethod("getPipelineManager");
            var pipeline=Class.forName("net.irisshaders.iris.pipeline.ShaderRenderingPipeline");
            var map=pipeline.getMethod("getShaderMap");
            var key=Class.forName("net.irisshaders.iris.pipeline.programs.ShaderKey");
            return new IrisBridge(manager,manager.getReturnType().getMethod("getPipelineNullable"),pipeline,
                    pipeline.getMethod("shouldOverrideShaders"),map,map.getReturnType().getMethod("getShader",key),
                    Class.forName("net.irisshaders.iris.shadows.ShadowRenderingState").getMethod("areShadowsCurrentlyBeingRendered"),
                    key.getField("ENTITIES_EYES_TRANS").get(null));
        }catch(ReflectiveOperationException|LinkageError ignored){return null;}
    }
    static ShaderInstance irisShader(){
        if(iris!=null)try {
            return iris.get();
        }catch(ReflectiveOperationException|RuntimeException error){
            com.mojang.logging.LogUtils.getLogger().warn("Lamp Iris shader bridge unavailable; using standard eyes shader",error);
            iris=null;
        }
        return null;
    }
    static ShaderInstance shader(){
        var shader=irisShader();
        return shader!=null?shader:GameRenderer.getRendertypeEyesShader();
    }
}

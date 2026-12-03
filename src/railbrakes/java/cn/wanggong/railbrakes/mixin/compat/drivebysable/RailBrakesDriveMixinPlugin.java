package cn.wanggong.railbrakes.mixin.compat.drivebysable;

import org.objectweb.asm.tree.ClassNode;
import org.spongepowered.asm.mixin.extensibility.IMixinConfigPlugin;
import org.spongepowered.asm.mixin.extensibility.IMixinInfo;

import java.util.List;
import java.util.Set;

/** Disables optional Drive-By-Sable mixins when its API is not installed. */
public final class RailBrakesDriveMixinPlugin implements IMixinConfigPlugin {
    private static final String SOURCE_API =
            "edn.lakeopossmc.drivebysable.cable.MultiChannelCableSource";
    private static final String SINK_API =
            "edn.lakeopossmc.drivebysable.cable.ModuleSinkTarget";

    private boolean loaded;

    @Override
    public void onLoad(final String mixinPackage) {
        try {
            Class.forName(SOURCE_API, false, getClass().getClassLoader());
            Class.forName(SINK_API, false, getClass().getClassLoader());
            loaded = true;
        } catch (LinkageError | ClassNotFoundException ignored) {
            loaded = false;
        }
    }

    @Override
    public String getRefMapperConfig() { return null; }

    @Override
    public boolean shouldApplyMixin(final String targetClassName, final String mixinClassName) {
        return loaded;
    }

    @Override
    public void acceptTargets(final Set<String> myTargets, final Set<String> otherTargets) { }

    @Override
    public List<String> getMixins() {
        return loaded ? List.of("MixinAirBrakeBlock", "MixinPressureOutputBlock", "MixinEndOfTrainDetectorBlock") : List.of();
    }

    @Override
    public void preApply(final String targetClassName, final ClassNode targetClass,
                         final String mixinClassName, final IMixinInfo mixinInfo) { }

    @Override
    public void postApply(final String targetClassName, final ClassNode targetClass,
                          final String mixinClassName, final IMixinInfo mixinInfo) { }
}

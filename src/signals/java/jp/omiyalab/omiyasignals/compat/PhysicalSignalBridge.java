package jp.omiyalab.omiyasignals.compat;

import jp.omiyalab.omiyasignals.OmiyaSignals;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.neoforged.fml.ModList;

public final class PhysicalSignalBridge {
    private static Sampler sampler;
    private static boolean initialized;
    private PhysicalSignalBridge() {}
    public interface Sampler {
        PhysicalSignalSample sample(ServerLevel level, BlockPos pos);
        default String trainId(ServerLevel level,BlockPos pos){
            var observation=sample(level,pos);
            return observation==null?null:observation.trainId();
        }
        default String unavailable(ServerLevel level, BlockPos pos){return "车载信号定位未取得轨段";}
    }
    public static String unavailable(ServerLevel level,BlockPos pos){
        if(!ModList.get().isLoaded("simurail"))return "服务器未加载 Simurail，无法取得车载 ATS 轨道定位";
        if(!ModList.get().isLoaded("sable"))return "服务器未加载 Sable，无法识别本车物理体";
        return sampler==null?"车载信号接口未就绪，请检查服务端 Simurail 接入日志":sampler.unavailable(level,pos);
    }
    public static PhysicalSignalSample sample(ServerLevel level, BlockPos pos) {
        initialize();
        return sampler == null ? null : sampler.sample(level, pos);
    }
    public static String trainId(ServerLevel level,BlockPos pos){
        initialize();
        return sampler==null?null:sampler.trainId(level,pos);
    }
    private static void initialize(){
        if (!initialized) {
            initialized = true;
            if (ModList.get().isLoaded("simurail") && ModList.get().isLoaded("sable")) {
                try {
                    sampler = (Sampler) Class.forName("jp.omiyalab.omiyasignals.compat.simurail.SimurailAtsSampler").getConstructor().newInstance();
                } catch (ReflectiveOperationException | LinkageError error) { OmiyaSignals.LOGGER.error("Unable to initialize ATS-S physical train integration", error); }
            }
        }
    }
}

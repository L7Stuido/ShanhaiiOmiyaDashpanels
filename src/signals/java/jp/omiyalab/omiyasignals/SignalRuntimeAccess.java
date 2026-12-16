package jp.omiyalab.omiyasignals;

import net.minecraft.server.level.ServerLevel;
import net.minecraft.core.BlockPos;
import jp.omiyalab.omiyasignals.compat.PhysicalSignalBridge;
import jp.omiyalab.omiyasignals.compat.PhysicalSignalSample;

/** Runtime bridge used by signal blocks. The rail/section service installs an implementation at server start. */
public final class SignalRuntimeAccess {
    private SignalRuntimeAccess() {}

    public interface Provider {
        default String trainLabel(String id) { return id; }
        String bindTrack(ServerLevel level, BlockPos clicked);
        default String bindTrack(ServerLevel level, BlockPos clicked, net.minecraft.world.phys.Vec3 look) { return bindTrack(level, clicked); }
        default java.util.List<Source> sources(ServerLevel level, BlockPos pos, int radius) { return java.util.List.of(); }
        default Indication indication(String key) { return new Indication(aspectPower(key,"forward"),""); }
        default Indication indication(String key,BlockPos pos){return indication(key);}
        default jp.omiyalab.omiyasignals.model.SignalPoint locate(jp.omiyalab.omiyasignals.block.OmiyaSignalBlockEntity be){return null;}
        int aspectPower(String binding, String direction);
        default boolean dangerPresent(String binding) { return aspectPower(binding, "forward") >= 6; }
        default TrainSignal sampleTrain(ServerLevel level, BlockPos pos) {
            PhysicalSignalSample sample = PhysicalSignalBridge.sample(level, pos);
            return sample == null ? null : signalForTrain(sample);
        }
        default SignalProblem diagnose(PhysicalSignalSample sample) {
            if(sample==null || sample.edgeId()==null)
                return new SignalProblem("车辆信号采样未取得轨段。请检查 Simurail 与 Sable 的信号接入，以及本车转向架是否在轨。","","",true);
            return new SignalProblem("当前轨段未取得行车许可，请检查信号区间及其方向。",sample.edgeId(),"",false);
        }
        default boolean withinOneSection(java.util.List<com.simibubi.create.content.trains.graph.TrackEdge> path,
                                         double fromFraction, double toFraction) { return false; }
        default TrainSignal signalForTrain(PhysicalSignalSample sample) { return null; }
        default StopAhead firstStopAhead(PhysicalSignalSample train,
                java.util.List<com.simibubi.create.content.trains.graph.TrackEdge> path,
                double position, double horizon) { return null; }
        default boolean toggleEmergency(ServerLevel level, BlockPos pos) { return false; }
        /**
         * Removes the persisted emergency stop at this exact button position.
         * This operation is deliberately separate from {@link #toggleEmergency}
         * so block removal can never create a new stop as a side effect.
         */
        default void clearEmergency(ServerLevel level, BlockPos pos) {}
        /** Synchronizes a loaded button's block state with the persisted stop. */
        default void syncEmergencyButton(ServerLevel level, BlockPos pos) {}
    }

    public record SignalProblem(String message,String edge,String section,boolean vehicle,boolean missingSignalBypassAvailable) {
        public SignalProblem(String message,String edge,String section,boolean vehicle) {
            this(message,edge,section,vehicle,false);
        }
    }
    public record Source(String key,String label,java.util.List<Vec> line) {}
    public record Vec(double x,double y,double z) {}
    public record Indication(int power,String destination) {}
    public record StopAhead(double meters, String edge, String section, String name) {}
    public record TrainSignal(String sectionId, int power, String couplingTarget) {
        public static final double COUPLING_KMH = 5;
        public TrainSignal(String sectionId, int power) { this(sectionId, power, ""); }
        public boolean coupling() { return power == 6 && !couplingTarget.isEmpty(); }
        public boolean permitsMovement() { return power == 0 || power == 3 || power == 6; }
    }

    private static final Provider DEFAULT_PROVIDER = new Provider() {
        @Override public String bindTrack(ServerLevel level, BlockPos clicked) { return null; }
        @Override public int aspectPower(String binding, String direction) { return 9; }
        @Override public boolean dangerPresent(String binding) { return false; }
    };
    private static volatile Provider provider = DEFAULT_PROVIDER;

    public static void install(Provider value) { provider = value == null ? DEFAULT_PROVIDER : value; }
    public static void reset() { provider = DEFAULT_PROVIDER; }
    public static Provider provider() { return provider; }
}

package com.shanhaii.couplingsmoke;

import com.shanhaii.dashpanels.reverser.compat.KineticTolerance;
import com.shanhaii.omiyadashpanels.cab.CabConfig;
import com.simibubi.create.content.kinetics.RotationPropagator;
import com.simibubi.create.content.kinetics.base.KineticBlockEntity;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.*;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.neoforged.neoforge.gametest.*;

@GameTestHolder("cab_scope_smoke") @PrefixGameTestTemplate(false)
public class KineticToleranceSmoke {
    private record Pair(KineticBlockEntity source,KineticBlockEntity sink) {}
    private static void check(boolean ok,String message) { if(!ok)throw new GameTestAssertException(message); }
    private static Pair pair(GameTestHelper h,float first,float second,boolean sameNetwork) {
        var level=h.getLevel();var pos=h.absolutePos(new BlockPos(1,2,1));
        level.removeBlock(pos,false);level.removeBlock(pos.east(),false);
        var state=net.minecraft.core.registries.BuiltInRegistries.BLOCK.get(net.minecraft.resources.ResourceLocation.parse("create:shaft"))
                .defaultBlockState().setValue(BlockStateProperties.AXIS,Direction.Axis.X);
        level.setBlock(pos,state,2);level.setBlock(pos.east(),state,2);
        var a=(KineticBlockEntity)level.getBlockEntity(pos);var b=(KineticBlockEntity)level.getBlockEntity(pos.east());
        a.setNetwork(pos.asLong());b.setNetwork(sameNetwork?pos.asLong():null);a.setSpeed(first);b.setSpeed(second);
        return new Pair(a,b);
    }
    private static void propagate(Pair pair) {
        RotationPropagator.handleAdded(pair.source.getLevel(),pair.source.getBlockPos(),pair.source);
    }
    private static boolean present(Pair pair) { return !pair.source.isRemoved() && pair.source.getLevel().getBlockEntity(pair.source.getBlockPos())==pair.source; }
    private static void flicker(KineticBlockEntity be,int value) throws Exception {
        var field=KineticBlockEntity.class.getDeclaredField("flickerTally");field.setAccessible(true);field.setInt(be,value);
    }
    @GameTest(template="empty",timeoutTicks=100)
    public static void relaxed_thresholds_and_hard_failures(GameTestHelper h) throws Exception {
        CabConfig.RELAXED_KINETICS.set(true);
        boolean simulated=net.neoforged.fml.ModList.get().isLoaded("simulated");
        var p=pair(h,512,0,false);propagate(p);
        check(present(p)&&p.sink.getTheoreticalSpeed()==512,"512 rpm must propagate through actual shafts");
        p=pair(h,513,0,false);propagate(p);check(!present(p),"speed beyond 512 must still fail");
        p=pair(h,64,0,false);flicker(p.source,200);propagate(p);
        check(present(p)&&p.sink.getTheoreticalSpeed()==64,"flicker 200 must be tolerated");
        p=pair(h,64,0,false);flicker(p.source,257);propagate(p);
        check(present(p)==simulated,"flicker 257 fails unless Simulated has disabled flicker failures");
        p=pair(h,64.002F,64,true);propagate(p);check(present(p),"tiny loop speed rounding difference must be tolerated");
        p=pair(h,65,64,true);propagate(p);check(!present(p),"real loop ratio conflict must still fail");
        try {
            CabConfig.RELAXED_KINETICS.set(false);
            p=pair(h,300,0,false);propagate(p);check(!present(p),"disabled option restores Create speed limit");
            p=pair(h,64,0,false);flicker(p.source,129);propagate(p);check(present(p)==simulated,"disabled option preserves Simulated flicker suppression or restores Create limit");
            p=pair(h,64.002F,64,true);propagate(p);check(!present(p),"disabled option restores original rounding tolerance");
            p=pair(h,64,-64,true);propagate(p);check(!present(p),"disabled option restores immediate direction failure");
        } finally {CabConfig.RELAXED_KINETICS.set(true);}
        p=pair(h,64,0,false);propagate(p);p.source.updateFromNetwork(1,2,2);
        check(p.source.isOverStressed()&&p.source.getSpeed()==0&&present(p),"ordinary stress overload still stops without breaking");
        System.out.println("KINETIC_LIMITS_VERIFIED rpm rounding hard_failures disable_restore ordinary_stress simulated_flicker_suppression="+simulated);h.succeed();
    }
    @GameTest(template="empty",timeoutTicks=100)
    public static void direction_grace_uses_ticks_and_resets(GameTestHelper h) {
        var p=pair(h,64,-64,true);long start=h.getLevel().getGameTime();
        // Deliberately inconsistent closed loop. Bare, source-less shafts would
        // have their injected speed cleared by Create's first validation tick.
        p.source.setSource(p.sink.getBlockPos());p.sink.setSource(p.source.getBlockPos());
        for(int i=0;i<100;i++)propagate(p);
        check(present(p),"repeated propagation in the same tick cannot exhaust the grace period");
        h.runAfterDelay(4,()->{
            p.source.setSpeed(64);p.sink.setSpeed(64);propagate(p);
            RotationPropagator.handleAdded(p.sink.getLevel(),p.sink.getBlockPos(),p.sink);
            check(present(p),"resolved direction conflict must cancel its first timer");
            p.source.setSpeed(64);p.sink.setSpeed(-64);propagate(p);
            h.runAfterDelay(7,()->{
                check(present(p)&&!p.sink.isRemoved(),"new conflict gets its own grace period on both sides");
                p.source.setSpeed(64);p.sink.setSpeed(-64);propagate(p);
                h.runAfterDelay(4,()->{
                    check(!present(p)||p.sink.isRemoved(),"persistent direction conflict must break after grace");
                    System.out.println("KINETIC_GRACE_VERIFIED same_tick repeated resolved_reset sustained_failure elapsed="+(h.getLevel().getGameTime()-start));h.succeed();
                });
            });
        });
    }
    @GameTest(template="empty",timeoutTicks=100)
    public static void physical_body_direction_retry(GameTestHelper h) {
        var body=CouplingSmoke.body(h,2);var embedded=body.getPlot().getEmbeddedLevelAccessor();
        RailBrakesIntegrationSmoke.retain(body);
        for(int x=0;x<=4;x++)embedded.setBlock(new BlockPos(x,-1,0),net.minecraft.world.level.block.Blocks.STONE.defaultBlockState(),3);
        var state=net.minecraft.core.registries.BuiltInRegistries.BLOCK.get(net.minecraft.resources.ResourceLocation.parse("create:shaft"))
                .defaultBlockState().setValue(BlockStateProperties.AXIS,Direction.Axis.X);
        embedded.setBlock(new BlockPos(3,0,0),state,3);embedded.setBlock(new BlockPos(4,0,0),state,3);
        var a=(KineticBlockEntity)embedded.getBlockEntity(new BlockPos(3,0,0));
        var b=(KineticBlockEntity)embedded.getBlockEntity(new BlockPos(4,0,0));
        a.setNetwork(a.getBlockPos().asLong());b.setNetwork(a.network);
        a.setSource(b.getBlockPos());b.setSource(a.getBlockPos());a.setSpeed(64);b.setSpeed(-64);
        propagate(new Pair(a,b));check(!a.isRemoved()&&!b.isRemoved(),"physical shafts receive initial grace");
        h.runAfterDelay(7,()->check(!a.isRemoved()&&!b.isRemoved(),"physical shafts survive before grace expires"));
        h.runAfterDelay(12,()->{
            try {
                check(a.isRemoved()||b.isRemoved(),"physical body persistent conflict must be retried and broken");
                System.out.println("KINETIC_SABLE_VERIFIED plot_lookup deferred_retry persistent_failure");
            } finally {
                RailBrakesIntegrationSmoke.remove(h,java.util.List.of(body));
            }
            h.succeed();
        });
    }
    @GameTest(template="empty",timeoutTicks=100)
    public static void replaced_retry_never_targets_new_block(GameTestHelper h) {
        var p=pair(h,64,-64,true);propagate(p);var pos=p.source.getBlockPos();var level=h.getLevel();
        level.removeBlock(pos,false);level.setBlockAndUpdate(pos,net.minecraft.world.level.block.Blocks.STONE.defaultBlockState());
        KineticTolerance.tick(level);
        h.runAfterDelay(12,()->{check(level.getBlockState(pos).is(net.minecraft.world.level.block.Blocks.STONE),"stale retry must not destroy a replacement block");h.succeed();});
    }
}

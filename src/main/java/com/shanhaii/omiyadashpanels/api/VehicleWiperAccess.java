package com.shanhaii.omiyadashpanels.api;

import com.shanhaii.dashpanels.reverser.content.CouplingPanels;
import com.shanhaii.omiyadashpanels.instrument.Instruments;
import com.shanhaii.omiyadashpanels.instrument.WiperMotion;
import com.shanhaii.omiyadashpanels.instrument.WiperClock;
import com.shanhaii.omiyadashpanels.instrument.WiperPlayback;
import com.shanhaii.dashpanels.reverser.content.ModuleIdentity;
import net.minecraft.world.level.Level;
import dev.ryanhcode.sable.Sable;
import dev.ryanhcode.sable.sublevel.SubLevel;
import moth.boxxed.panels.api.panel.AbstractPanelBlock;
import net.minecraft.core.Direction;
import net.minecraft.world.level.block.entity.BlockEntity;

import java.util.Map;
import java.util.UUID;
import java.util.WeakHashMap;

/** Per-car lookup for workshop glass and the physical blade model. No client classes on the server. */
public final class VehicleWiperAccess {
    private VehicleWiperAccess() {}

    private static final Map<SubLevel,Ends> CARS=new WeakHashMap<>();
    private static final Map<SubLevel,Ends> CLIENT=new WeakHashMap<>();
    private static Level renderLevel;
    private static WiperClock clock=new WiperClock();
    private static double frameTime;
    private static long frame;

    public static void beginFrame(Level level,float partial,long nanos,boolean paused) {
        if (renderLevel!=level) {
            CLIENT.clear();
            renderLevel=level;
            clock=new WiperClock();
        }
        if(level==null)return;
        var rate=level.tickRateManager();
        frameTime=clock.advance(level.getGameTime(),partial,nanos,rate.tickrate(),paused || rate.isFrozen());
        frame++;
    }

    private static final class End {
        private UUID source;
        private WiperMotion motor;
        private WiperPlayback playback=new WiperPlayback();
        private long sampledFrame=-1;
        private float[] value;
        private long seen, conflict=Long.MIN_VALUE;

        void observe(Instruments.Control next,long now) {
            var id=((ModuleIdentity)(Object)next).moduleId();
            if(source!=null && !source.equals(id)) {
                if(seen==now)conflict=now;
                playback=new WiperPlayback();
            }
            source=id;
            // Block updates rebuild DashPanels modules. Keep only the immutable command, never
            // depend on the previous module object still being installed at render time.
            motor=next.instrument().wiper;
            seen=now;
        }

        float[] sample(long now,float partial,boolean rendering) {
            if(rendering && sampledFrame==frame)return value==null?null:value.clone();
            if(motor==null || conflict==now || Math.abs(now-seen)>20) return null;
            if(!rendering)return motor.sample(now,partial);
            sampledFrame=frame;
            value=playback.sample(motor,frameTime);
            return value.clone();
        }
    }

    private record Ends(End front,End rear) {
        End get(boolean reverse) { return reverse ? rear : front; }
    }

    public static boolean reverse(BlockEntity panel,String source) {
        if ("WIPER_A".equals(source)) return false;
        if ("WIPER_B".equals(source)) return true;
        var state=panel.getBlockState();
        return state.hasProperty(AbstractPanelBlock.FACING) && state.getValue(AbstractPanelBlock.FACING)==Direction.SOUTH;
    }

    public static void observe(Instruments.Control control) {
        var body=CouplingPanels.body(control);
        if (body==null || body.isRemoved()) return;
        var channel=control.instrument().definition.channels.getFirst();
        boolean reverse=reverse(control.parentBlockEntity,channel.source);
        var table=body.getLevel().isClientSide ? CLIENT : CARS;
        table.computeIfAbsent(body,ignored->new Ends(new End(),new End())).get(reverse)
                .observe(control,body.getLevel().getGameTime());
    }

    /** Returns [selector (0..4), stroke position (0..1), cycle phase (0..1)] or null without a unique source. */
    public static float[] sample(BlockEntity node,boolean reverse,float partialTick) {
        if (node==null || node.isRemoved() || node.getLevel()==null) return null;
        var body=Sable.HELPER.getContaining(node.getLevel(),node.getBlockPos());
        if (body==null || body.isRemoved()) return null;
        long now=body.getLevel().getGameTime();
        var pair=(body.getLevel().isClientSide ? CLIENT : CARS).get(body);
        if(pair==null)return null;
        return pair.get(reverse).sample(now,partialTick,body.getLevel()==renderLevel);
    }
}

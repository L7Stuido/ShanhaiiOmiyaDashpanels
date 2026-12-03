package com.shanhaii.omiyadashpanels.pantograph;

import com.simibubi.create.foundation.blockEntity.SmartBlockEntity;
import dev.ryanhcode.sable.companion.SableCompanion;
import net.minecraft.core.Direction;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.phys.*;
import java.util.*;

public final class PantographOffsets {
    public static final String NBT="OmiyaPantographOffset";
    public static final int LIMIT=192;
    private static final Map<Level,Set<BlockEntity>> CLIENTS=new WeakHashMap<>();
    private PantographOffsets(){}
    public static Vec3 read(CompoundTag tag){int[] a=tag.getIntArray(NBT);return a.length==3?new Vec3(clamp(a[0])/64.,clamp(a[1])/64.,clamp(a[2])/64.):Vec3.ZERO;}
    public static void write(CompoundTag tag,Vec3 local){tag.putIntArray(NBT,new int[]{(int)Math.round(local.x*64),(int)Math.round(local.y*64),(int)Math.round(local.z*64)});}
    private static int clamp(int n){return Math.clamp(n,-LIMIT,LIMIT);}
    public static Direction facing(BlockState state){return state.getValue(BlockStateProperties.HORIZONTAL_FACING);}
    public static Vec3 toFrame(Vec3 value,Direction facing){var right=facing.getClockWise();return new Vec3(value.x*right.getStepX()+value.z*right.getStepZ(),value.y,value.x*facing.getStepX()+value.z*facing.getStepZ());}
    public static Vec3 fromFrame(Vec3 value,Direction facing){var right=facing.getClockWise();return new Vec3(value.x*right.getStepX()+value.z*facing.getStepX(),value.y,value.x*right.getStepZ()+value.z*facing.getStepZ());}
    public static Vec3 offset(BlockEntity be){return be instanceof PantographOffsetAccess a?fromFrame(a.sorr$localOffset(),facing(be.getBlockState())):Vec3.ZERO;}
    public static Vec3 shiftPoint(Vec3 point,BlockEntity be){return point.add(offset(be));}
    public static double offsetY(BlockEntity be){return offset(be).y;}
    public static boolean doubled(BlockState state){var p=state.getBlock().getStateDefinition().getProperty("double");return p!=null&&Boolean.TRUE.equals(state.getValue(p));}
    public static BlockEntity partner(BlockEntity be){
        if(!(be instanceof PantographOffsetAccess)||be.getLevel()==null||!doubled(be.getBlockState()))return null;
        var pos=be.getBlockPos().relative(facing(be.getBlockState()).getOpposite());
        if(!be.getLevel().hasChunkAt(pos))return null;
        var other=be.getLevel().getBlockEntity(pos);
        if(other instanceof PantographOffsetAccess&&!other.isRemoved()&&other.getBlockState().getBlock()==be.getBlockState().getBlock()
                &&doubled(other.getBlockState())&&facing(other.getBlockState())==facing(be.getBlockState()).getOpposite()
                &&SableCompanion.INSTANCE.getContaining(be)==SableCompanion.INSTANCE.getContaining(other))return other;
        return null;
    }
    public static void setGroup(BlockEntity be,Vec3 value){setOne(be,value);var other=partner(be);if(other!=null)setOne(other,value);}
    private static void setOne(BlockEntity be,Vec3 value){
        Vec3 local=toFrame(value,facing(be.getBlockState()));var access=(PantographOffsetAccess)be;
        if(access.sorr$localOffset().equals(local))return;
        access.sorr$localOffset(local);be.setChanged();((SmartBlockEntity)be).sendData();
    }
    public static void tick(BlockEntity be){
        if(be.getLevel()==null)return;
        if(be.getLevel().isClientSide){synchronized(CLIENTS){CLIENTS.computeIfAbsent(be.getLevel(),l->Collections.newSetFromMap(new WeakHashMap<>())).add(be);}return;}
        var other=partner(be);if(other==null)return;
        Vec3 a=offset(be),b=offset(other);if(a.equals(b))return;
        // A newly added half inherits the existing offset. Conflicting saved halves use a stable owner.
        Vec3 chosen=a.equals(Vec3.ZERO)?b:b.equals(Vec3.ZERO)?a:be.getBlockPos().compareTo(other.getBlockPos())<0?a:b;
        setGroup(be,chosen);
    }
    public static List<BlockEntity> clientEntities(Level level){synchronized(CLIENTS){var set=CLIENTS.get(level);if(set==null)return List.of();set.removeIf(BlockEntity::isRemoved);return List.copyOf(set);}}
    public static void forget(Level level){synchronized(CLIENTS){CLIENTS.remove(level);}}
    public static boolean withinReach(Player player,BlockEntity be,double padding){
        Vec3 eye=player.getEyePosition();var body=SableCompanion.INSTANCE.getContaining(be);
        if(body!=null)eye=body.logicalPose().transformPositionInverse(eye);
        AABB box=be.getBlockState().getShape(be.getLevel(),be.getBlockPos()).bounds().move(be.getBlockPos());
        return eye.distanceToSqr(Math.clamp(eye.x,box.minX,box.maxX),Math.clamp(eye.y,box.minY,box.maxY),Math.clamp(eye.z,box.minZ,box.maxZ))<=Math.pow(player.blockInteractionRange()+padding,2);
    }
}

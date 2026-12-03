package com.shanhaii.omiyadashpanels.pantograph;

import net.minecraft.core.BlockPos;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.world.entity.player.*;
import net.minecraft.world.inventory.*;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.entity.BlockEntity;

/** Bound to the exact original pair; rebuilding a half closes the editing session. */
public final class PantographPositionMenu extends AbstractContainerMenu {
    private final BlockPos pos;
    private final BlockEntity target,partner;
    private final int[] offsets=new int[3];
    public PantographPositionMenu(int id,Inventory inventory,RegistryFriendlyByteBuf data){super(PantographPositionRegistration.MENU.get(),id);pos=data.readBlockPos();target=null;partner=null;slots();}
    public PantographPositionMenu(int id,Inventory inventory,BlockEntity target){super(PantographPositionRegistration.MENU.get(),id);this.pos=target.getBlockPos();this.target=target;this.partner=PantographOffsets.partner(target);slots();}
    private void slots(){for(int i=0;i<3;i++){int axis=i;addDataSlot(new DataSlot(){
        public int get(){if(target==null)return offsets[axis];var v=PantographOffsets.offset(target);return (int)Math.round((axis==0?v.x:axis==1?v.y:v.z)*64);}
        public void set(int value){offsets[axis]=value;}
    });}}
    public BlockPos blockPos(){return pos;}
    public int offset(int axis){return offsets[axis];}
    public boolean setOffset(Player player,int axis,int value){
        if(target==null||target.getLevel().isClientSide||!player.isAlive()||!player.mayBuild()||player.isSpectator()||!stillValid(player)||axis<0||axis>2||Math.abs((long)value)>PantographOffsets.LIMIT)return false;
        var v=PantographOffsets.offset(target);PantographOffsets.setGroup(target,new net.minecraft.world.phys.Vec3(axis==0?value/64.:v.x,axis==1?value/64.:v.y,axis==2?value/64.:v.z));broadcastChanges();return true;
    }
    @Override public boolean stillValid(Player player){
        if(target==null)return true;
        if(target.isRemoved()||target.getLevel()!=player.level()||target.getLevel().getBlockEntity(pos)!=target||PantographOffsets.partner(target)!=partner)return false;
        return PantographOffsets.withinReach(player,target,4);
    }
    @Override public ItemStack quickMoveStack(Player player,int slot){return ItemStack.EMPTY;}
}

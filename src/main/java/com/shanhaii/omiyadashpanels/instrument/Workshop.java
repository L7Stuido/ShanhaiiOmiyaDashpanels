package com.shanhaii.omiyadashpanels.instrument;

import com.shanhaii.dashpanels.reverser.index.*;
import com.shanhaii.omiyadashpanels.instrument.Instrument.Template;
import com.shanhaii.omiyadashpanels.instrument.client.WorkshopScreen;
import moth.boxxed.panels.api.module.Module;
import moth.boxxed.panels.api.module.ModuleType;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.*;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.*;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.BlockHitResult;
import net.neoforged.bus.api.IEventBus;
import java.util.*;
import java.util.function.Supplier;

public final class Workshop extends Block {
    private static final Map<Template, Supplier<? extends Item>> ITEMS=new EnumMap<>(Template.class);
    private static final Map<Template, Supplier<? extends ModuleType<?>>> TYPES=new EnumMap<>(Template.class);

    public static Supplier<Workshop> block;

    private Workshop() { super(Properties.of().strength(2).sound(SoundType.METAL)); }
    public static void register(IEventBus bus) {
        var registered=ReverserBlocks.BLOCKS.register("instrument_workbench",Workshop::new);
        block=registered;
        ReverserItems.ITEMS.registerSimpleBlockItem("instrument_workbench",registered);
        for(Template template:Template.values()){
            String name="instrument_"+template.name().toLowerCase(Locale.ROOT);
            ITEMS.put(template,ReverserItems.ITEMS.registerSimpleItem(name));
            TYPES.put(template,ReverserModules.MODULES.register(name,()->new ModuleType<Module>(
                    (x,y)->Instruments.create(template,x,y), item(template))));
        }
        WorkshopNetwork.register(bus);
    }
    public static Item item(Template kind){ return ITEMS.get(kind).get(); }
    public static ModuleType<?> type(Template kind){ return TYPES.get(kind).get(); }
    public static Module placement(Module module,ItemStack stack, int x,int y, net.minecraft.core.HolderLookup.Provider registries) {
        if(!(module instanceof Fitted))return module;
        var state=InstrumentState.data(stack);
        var pack=WorkshopNetwork.find(state.getString(InstrumentPack.KEY));
        if(pack==null || type(pack.definition().template)!=module.type)return null;
        Module placed=module.type.create(x,y);
        ((Fitted)placed).instrument().bind(pack);
        // Dashpanels sets the name on insertion and needs its config compiled first.
        var tag = new net.minecraft.nbt.CompoundTag();
        if (!placed.saveData(tag, registries)) return null;
        return placed;
    }
    @Override protected InteractionResult useWithoutItem(BlockState state,Level level,BlockPos pos,Player player,BlockHitResult hit) {
        if(level.isClientSide) WorkshopScreen.open(pos);
        return InteractionResult.sidedSuccess(level.isClientSide);
    }
}

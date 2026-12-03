package jp.omiyalab.omiyasignals.block;

import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.CreativeModeTabs;
import net.minecraft.world.item.component.CustomData;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.neoforged.neoforge.registries.DeferredRegister;
import net.neoforged.neoforge.registries.DeferredHolder;
import jp.omiyalab.omiyasignals.OmiyaSignals;

public final class OmiyaBlocks {
    public static final DeferredRegister.Blocks BLOCKS = DeferredRegister.createBlocks(OmiyaSignals.MOD_ID);
    public static final DeferredRegister.Items ITEMS = DeferredRegister.createItems(OmiyaSignals.MOD_ID);
    public static final DeferredRegister<BlockEntityType<?>> BLOCK_ENTITIES = DeferredRegister.create(Registries.BLOCK_ENTITY_TYPE, OmiyaSignals.MOD_ID);
    public static final DeferredHolder<Block, OmiyaSignalBlock> OMIYA_SIGNAL = BLOCKS.register("omiyasignal", () -> new OmiyaSignalBlock(BlockBehaviour.Properties.of().strength(1.5f).noOcclusion()));
    public static final DeferredHolder<Block, AtsSafetyBlock> ATS_SAFETY = BLOCKS.register("ats_safety_controller", () -> new AtsSafetyBlock(BlockBehaviour.Properties.of().strength(1.5f).noOcclusion()));
    public static final DeferredHolder<Block, EmergencyStopBlock> EMERGENCY_STOP = BLOCKS.register("emergency_stop", () -> new EmergencyStopBlock(BlockBehaviour.Properties.of().strength(1.5f).noOcclusion().lightLevel(s -> 5)));
    public static final DeferredHolder<Block, AtsResponderBlock> ATS_RESPONDER = BLOCKS.register("ats_s_responder", () -> new AtsResponderBlock(BlockBehaviour.Properties.of().strength(1.5f).noOcclusion()));
    public static final DeferredHolder<Item, OmiyaSignalItem> OMIYA_SIGNAL_ITEM = ITEMS.register("omiyasignal", () -> new OmiyaSignalItem(OMIYA_SIGNAL.get(), new Item.Properties()));
    public static final DeferredHolder<Item, BlockItem> ATS_SAFETY_ITEM = ITEMS.register("ats_safety_controller", () -> new BlockItem(ATS_SAFETY.get(), new Item.Properties()));
    public static final DeferredHolder<Item, BlockItem> EMERGENCY_STOP_ITEM = ITEMS.register("emergency_stop", () -> new BlockItem(EMERGENCY_STOP.get(), new Item.Properties()));
    public static final DeferredHolder<Item, BlockItem> ATS_RESPONDER_ITEM = ITEMS.register("ats_s_responder", () -> new BlockItem(ATS_RESPONDER.get(), new Item.Properties()));
    public static final DeferredHolder<BlockEntityType<?>, BlockEntityType<OmiyaSignalBlockEntity>> OMIYA_SIGNAL_BE = BLOCK_ENTITIES.register("omiyasignal", () -> BlockEntityType.Builder.of(OmiyaSignalBlockEntity::new, OMIYA_SIGNAL.get()).build(null));
    public static final DeferredHolder<BlockEntityType<?>, BlockEntityType<AtsSafetyBlockEntity>> ATS_SAFETY_BE = BLOCK_ENTITIES.register("ats_safety_controller", () -> BlockEntityType.Builder.of(AtsSafetyBlockEntity::new, ATS_SAFETY.get()).build(null));
    public static final DeferredHolder<BlockEntityType<?>, BlockEntityType<AtsResponderBlockEntity>> ATS_RESPONDER_BE = BLOCK_ENTITIES.register("ats_s_responder", () -> BlockEntityType.Builder.of(AtsResponderBlockEntity::new, ATS_RESPONDER.get()).build(null));
    public static final DeferredHolder<BlockEntityType<?>, BlockEntityType<EmergencyStopBlockEntity>> EMERGENCY_STOP_BE = BLOCK_ENTITIES.register("emergency_stop", () -> BlockEntityType.Builder.of(EmergencyStopBlockEntity::new, EMERGENCY_STOP.get()).build(null));
    private OmiyaBlocks() {}
    public static void register(net.neoforged.bus.api.IEventBus bus) {
        BLOCKS.register(bus);
        ITEMS.register(bus);
        BLOCK_ENTITIES.register(bus);
        bus.addListener(OmiyaBlocks::addCreativeItems);
    }
    private static void addCreativeItems(net.neoforged.neoforge.event.BuildCreativeModeTabContentsEvent event) {
        if (event.getTabKey().equals(CreativeModeTabs.REDSTONE_BLOCKS)) {
            event.accept(OMIYA_SIGNAL_ITEM.get());
            event.accept(ATS_SAFETY_ITEM.get());
            event.accept(EMERGENCY_STOP_ITEM.get());
            event.accept(ATS_RESPONDER_ITEM.get());
        }
    }
    public static void writeBinding(ItemStack stack, String binding) { CompoundTag tag = stack.getOrDefault(net.minecraft.core.component.DataComponents.CUSTOM_DATA, CustomData.EMPTY).copyTag(); tag.putString("OmiyaBinding", binding); stack.set(net.minecraft.core.component.DataComponents.CUSTOM_DATA, CustomData.of(tag)); }
    public static String readBinding(ItemStack stack) { CompoundTag tag = stack.getOrDefault(net.minecraft.core.component.DataComponents.CUSTOM_DATA, CustomData.EMPTY).copyTag(); String b = tag.getString("OmiyaBinding"); return b.isBlank() ? null : b; }
}

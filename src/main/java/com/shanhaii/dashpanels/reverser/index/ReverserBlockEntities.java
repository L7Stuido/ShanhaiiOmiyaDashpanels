package com.shanhaii.dashpanels.reverser.index;

import com.shanhaii.dashpanels.reverser.ReverserAddon;
import com.shanhaii.dashpanels.reverser.content.TransparentWallPanelBlockEntity;
import com.shanhaii.dashpanels.reverser.content.ELControllerBlockEntity;
import com.shanhaii.dashpanels.reverser.content.ReverserClutchBlockEntity;
import net.minecraft.core.registries.Registries;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.registries.DeferredRegister;

import java.util.function.Supplier;

public final class ReverserBlockEntities {
    public static final DeferredRegister<BlockEntityType<?>> BLOCK_ENTITY_TYPES =
            DeferredRegister.create(Registries.BLOCK_ENTITY_TYPE, ReverserAddon.MOD_ID);

    public static final Supplier<BlockEntityType<TransparentWallPanelBlockEntity>> TRANSPARENT_WALL_PANEL =
            BLOCK_ENTITY_TYPES.register("transparent_wall_panel_7x3", () -> BlockEntityType.Builder.of(
                    TransparentWallPanelBlockEntity::new,
                    ReverserBlocks.TRANSPARENT_WALL_PANEL.get()
            ).build(null));

    public static final Supplier<BlockEntityType<ELControllerBlockEntity>> ELCONTROLLER =
            BLOCK_ENTITY_TYPES.register("elcontroller", () -> BlockEntityType.Builder.of(
                    ELControllerBlockEntity::new,
                    ReverserBlocks.ELCONTROLLER.get()
            ).build(null));

    public static final Supplier<BlockEntityType<ReverserClutchBlockEntity>> REVERSER_CLUTCH =
            BLOCK_ENTITY_TYPES.register("reverser_clutch", () -> BlockEntityType.Builder.of(
                    ReverserClutchBlockEntity::new,
                    ReverserBlocks.REVERSER_CLUTCH.get()
            ).build(null));

    private ReverserBlockEntities() {
    }

    public static void register(IEventBus bus) {
        BLOCK_ENTITY_TYPES.register(bus);
    }
}

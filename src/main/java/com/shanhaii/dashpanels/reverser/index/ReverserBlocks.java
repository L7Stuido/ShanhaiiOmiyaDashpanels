package com.shanhaii.dashpanels.reverser.index;

import com.shanhaii.dashpanels.reverser.ReverserAddon;
import com.shanhaii.dashpanels.reverser.content.TransparentWallPanelBlock;
import com.shanhaii.dashpanels.reverser.content.ELControllerBlock;
import com.shanhaii.dashpanels.reverser.content.ReverserClutchBlock;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.SoundType;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.minecraft.world.level.material.MapColor;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.registries.DeferredBlock;
import net.neoforged.neoforge.registries.DeferredRegister;

public final class ReverserBlocks {
    public static final DeferredRegister.Blocks BLOCKS = DeferredRegister.createBlocks(ReverserAddon.MOD_ID);

    public static final DeferredBlock<TransparentWallPanelBlock> TRANSPARENT_WALL_PANEL = BLOCKS.register(
            "transparent_wall_panel_7x3",
            () -> new TransparentWallPanelBlock(BlockBehaviour.Properties.of()
                    .strength(1f, 20f)
                    .sound(SoundType.NETHERITE_BLOCK)
                    .mapColor(MapColor.NONE)
                    .noOcclusion())
    );

    public static final DeferredBlock<ELControllerBlock> ELCONTROLLER = BLOCKS.register(
            "elcontroller",
            () -> new ELControllerBlock(BlockBehaviour.Properties.of()
                    .strength(1f, 20f)
                    .sound(SoundType.METAL)
                    .mapColor(MapColor.NONE)
                    .noOcclusion())
    );

    public static final DeferredBlock<ReverserClutchBlock> REVERSER_CLUTCH = BLOCKS.register(
            "reverser_clutch",
            () -> new ReverserClutchBlock(BlockBehaviour.Properties.of()
                    .strength(3.0F, 6.0F)
                    .sound(SoundType.METAL)
                    .mapColor(MapColor.METAL))
    );

    private ReverserBlocks() {
    }

    public static void register(IEventBus bus) {
        BLOCKS.register(bus);
    }
}

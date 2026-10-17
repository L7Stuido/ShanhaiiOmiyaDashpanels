package com.shanhaii.dashpanels.reverser.content;

import com.shanhaii.omiyadashpanels.api.InstrumentDataSource;
import com.shanhaii.omiyadashpanels.api.InstrumentDataSources;
import com.shanhaii.omiyadashpanels.api.TelemetryNetworkSavedData;
import net.minecraft.core.BlockPos;
import net.minecraft.core.component.DataComponents;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.CustomData;
import net.minecraft.world.item.context.UseOnContext;

/** Binds a continuous instrument provider to a Dashpanels receiver. */
public class TelemetryCableItem extends Item {
    private static final String SOURCE_TYPE = "source_type";
    private static final String SOURCE_POS = "source_pos";
    private static final String SOURCE_DIMENSION = "source_dimension";

    public TelemetryCableItem(Properties properties) {
        super(properties.stacksTo(1));
    }

    @Override
    public InteractionResult useOn(UseOnContext context) {
        if (!(context.getLevel() instanceof ServerLevel level)) {
            return InteractionResult.SUCCESS;
        }
        ItemStack stack = context.getItemInHand();
        if (stack.has(DataComponents.CUSTOM_DATA)) {
            return InteractionResult.PASS;
        }

        BlockPos sourcePos = context.getClickedPos();
        InstrumentDataSource.InstrumentDataTarget target = new InstrumentDataSource.InstrumentDataTarget(null, sourcePos);
        for (InstrumentDataSource source : InstrumentDataSources.all()) {
            if (!source.supportsTelemetryCable()) {
                continue;
            }
            InstrumentDataSource.InstrumentReading reading = source.read(level,
                    new InstrumentDataSource.InstrumentDataTarget(source.id(), sourcePos));
            if (reading.available()) {
                CompoundTag tag = new CompoundTag();
                tag.putString(SOURCE_TYPE, source.id().toString());
                tag.putLong(SOURCE_POS, sourcePos.asLong());
                tag.putString(SOURCE_DIMENSION, level.dimension().location().toString());
                stack.set(DataComponents.CUSTOM_DATA, CustomData.of(tag));
                return InteractionResult.SUCCESS;
            }
        }
        return InteractionResult.PASS;
    }

    public static boolean connectFromStack(ServerLevel panelLevel, ItemStack stack, BlockPos panelPos, String moduleName) {
        CustomData customData = stack.get(DataComponents.CUSTOM_DATA);
        if (customData == null || !customData.contains(SOURCE_TYPE)
                || !customData.contains(SOURCE_POS) || !customData.contains(SOURCE_DIMENSION)) {
            return false;
        }
        CompoundTag tag = customData.copyTag();
        ResourceLocation sourceType;
        try {
            sourceType = ResourceLocation.parse(tag.getString(SOURCE_TYPE));
        } catch (IllegalArgumentException ignored) {
            return false;
        }
        ServerLevel sourceLevel = findLevel(panelLevel, tag.getString(SOURCE_DIMENSION));
        if (sourceLevel == null || InstrumentDataSources.get(sourceType).isEmpty()) {
            return false;
        }
        TelemetryNetworkSavedData.connect(panelLevel, sourceType, sourceLevel,
                BlockPos.of(tag.getLong(SOURCE_POS)), panelPos, moduleName);
        return true;
    }

    private static ServerLevel findLevel(ServerLevel level, String dimension) {
        if (level.getServer() == null) {
            return null;
        }
        for (ServerLevel candidate : level.getServer().getAllLevels()) {
            if (candidate.dimension().location().toString().equals(dimension)) {
                return candidate;
            }
        }
        return null;
    }
}

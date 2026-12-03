package jp.omiyalab.omiyasignals.network;

import jp.omiyalab.omiyasignals.OmiyaSignals;
import jp.omiyalab.omiyasignals.block.AtsResponderBlockEntity;
import jp.omiyalab.omiyasignals.block.OmiyaBlocks;
import jp.omiyalab.omiyasignals.data.DispatchLog;
import jp.omiyalab.omiyasignals.data.DispatchSavedData;
import jp.omiyalab.omiyasignals.rail.TrainNumbers;
import net.minecraft.core.BlockPos;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.chat.Component;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.neoforge.network.handling.IPayloadContext;

public record AtsResponderEditPayload(
    BlockPos pos,
    String trainName,
    String driverName,
    boolean active,
    String trainNumber,
    String color
) implements CustomPacketPayload {
    private static final int MAX_NAME_LENGTH = 48;
    public static final Type<AtsResponderEditPayload> TYPE = new Type<>(
        ResourceLocation.fromNamespaceAndPath(OmiyaSignals.MOD_ID, "ats_responder_edit"));
    public static final StreamCodec<RegistryFriendlyByteBuf, AtsResponderEditPayload> CODEC =
        StreamCodec.composite(
            BlockPos.STREAM_CODEC, AtsResponderEditPayload::pos,
            ByteBufCodecs.stringUtf8(MAX_NAME_LENGTH), AtsResponderEditPayload::trainName,
            ByteBufCodecs.stringUtf8(MAX_NAME_LENGTH), AtsResponderEditPayload::driverName,
            ByteBufCodecs.BOOL, AtsResponderEditPayload::active,
            ByteBufCodecs.stringUtf8(8), AtsResponderEditPayload::trainNumber,
            ByteBufCodecs.stringUtf8(8), AtsResponderEditPayload::color,
            AtsResponderEditPayload::new);

    public static void handle(AtsResponderEditPayload payload, IPayloadContext context) {
        if (!(context.player() instanceof ServerPlayer player)) return;

        BlockPos target = payload.pos();
        if (!player.mayInteract(player.level(), target)
            || !player.canInteractWithBlock(target, 1.0D)
            || !player.level().getBlockState(target).is(OmiyaBlocks.ATS_RESPONDER.get())
            || !(player.level().getBlockEntity(target) instanceof AtsResponderBlockEntity responder)) {
            player.displayClientMessage(Component.translatable("message.omiyasignals.responder_unavailable"), true);
            return;
        }

        String number = AtsResponderBlockEntity.normalizeNumber(payload.trainNumber());
        if (payload.active() && number.isEmpty()) {
            number = TrainNumbers.allocate(
                AtsResponderBlockEntity.LOADED.stream()
                    .filter(candidate -> candidate != responder)
                    .map(AtsResponderBlockEntity::trainNumber)
                    .toList()
            );
        }
        String color = AtsResponderBlockEntity.normalizeColor(payload.color());
        if (payload.active() && color.isEmpty()) {
            color = TrainNumbers.colorFor(number);
        }
        boolean wasActive = responder.active();
        responder.setSettings(payload.trainName(), payload.driverName(), payload.active(), number, color);
        if (player.getServer() != null) {
            DispatchSavedData data = DispatchSavedData.get(player.getServer());
            String action = payload.active() && !wasActive ? "ats.start"
                : !payload.active() && wasActive ? "ats.stop"
                : "ats.update";
            String detail = (payload.active() ? "启动 " : "关闭 ")
                + (number.isEmpty() ? "无车次" : "车次 " + number)
                + (payload.trainName().isBlank() ? "" : " / " + DispatchLog.clip(payload.trainName(), 48));
            DispatchLog.record(data, player, action, posKey(target), detail);
        }
        player.displayClientMessage(Component.translatable(
            payload.active() ? "message.omiyasignals.responder_started" : "message.omiyasignals.responder_saved"
        ), true);
    }

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }

    private static String posKey(BlockPos pos) {
        return pos.getX() + "," + pos.getY() + "," + pos.getZ();
    }
}

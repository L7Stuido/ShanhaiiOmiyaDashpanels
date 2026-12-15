package cn.wanggong.railbrakes.client;

import cn.wanggong.railbrakes.RailBrakes;
import cn.wanggong.railbrakes.AirBrakeNetwork;
import cn.wanggong.railbrakes.AirControlNetwork;
import cn.wanggong.railbrakes.block.PneumaticEndpointBlock;
import cn.wanggong.railbrakes.block.BrakePipeBlock;
import cn.wanggong.railbrakes.blockentity.AirBrakeBlockEntity;
import cn.wanggong.railbrakes.blockentity.BpConnectorBlockEntity;
import cn.wanggong.railbrakes.blockentity.PneumaticEndpointBlockEntity;
import cn.wanggong.railbrakes.blockentity.PressureOutputBlockEntity;
import cn.wanggong.railbrakes.blockentity.AirControlBlockEntity;
import cn.wanggong.railbrakes.blockentity.AutomaticNotchControllerBlockEntity;
import cn.wanggong.railbrakes.blockentity.HbBlockEntity;
import cn.wanggong.railbrakes.blockentity.AtsSBlockEntity;
import cn.wanggong.railbrakes.blockentity.WhistleBlockEntity;

import cn.wanggong.railbrakes.registry.ModBlockEntities;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.renderer.blockentity.BlockEntityRenderers;
import net.minecraft.client.renderer.ItemBlockRenderTypes;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.phys.BlockHitResult;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.fml.event.lifecycle.FMLClientSetupEvent;
import net.neoforged.neoforge.client.event.EntityRenderersEvent;
import net.neoforged.neoforge.client.event.RenderGuiEvent;
import net.neoforged.neoforge.client.event.RegisterMenuScreensEvent;

@EventBusSubscriber(modid = RailBrakes.MOD_ID, value = Dist.CLIENT)
public final class RailBrakesClientEvents {
    private RailBrakesClientEvents() { }

    @SubscribeEvent
    public static void renderPressureOverlay(final RenderGuiEvent.Post event) {
        final Minecraft minecraft = Minecraft.getInstance();
        if (minecraft.level == null || minecraft.options.hideGui || !(minecraft.hitResult instanceof BlockHitResult hit)) return;
        final var blockEntity = minecraft.level.getBlockEntity(hit.getBlockPos());
        if (blockEntity instanceof AirBrakeBlockEntity air) renderAirOverlay(event.getGuiGraphics(), minecraft, air);
        else if (blockEntity instanceof AirControlBlockEntity control) renderControlOverlay(event.getGuiGraphics(), minecraft, control);
        else if (blockEntity instanceof PressureOutputBlockEntity output) renderOutputOverlay(event.getGuiGraphics(), minecraft, output);
        else if (blockEntity instanceof AutomaticNotchControllerBlockEntity controller) renderNotchControllerOverlay(event.getGuiGraphics(), minecraft, controller);
        else if (blockEntity instanceof HbBlockEntity hb) renderHbOverlay(event.getGuiGraphics(), minecraft, hb);
    }

    private static void renderAirOverlay(final GuiGraphics graphics, final Minecraft minecraft, final AirBrakeBlockEntity air) {
        final int x = graphics.guiWidth() / 2 + 12;
        final int y = graphics.guiHeight() / 2 + 12;
        if (air.isSingleValveOnly()) {
            renderSmallLocomotiveOverlay(graphics, minecraft, air, x, y);
            return;
        }
        if (!air.isLocomotive()) {
            graphics.fill(x - 4, y - 4, x + 330, y + 84, 0xc0101010);
            graphics.drawString(minecraft.font, "C_AIR_CI  BP: %.0f BC: %.0f".formatted(
                    air.getBpPressure(), air.getBcPressure()), x, y, 0xffffff, true);
            final String[] status = effectiveStatusLines(air);
            graphics.drawString(minecraft.font, status[0], x, y + 14, 0xfff0d080, true);
            graphics.drawString(minecraft.font, status[1], x, y + 28, 0xfff0d080, true);
            final Direction front = PneumaticEndpointBlock.getFront(air.getBlockState());
            final Direction back = front.getOpposite();
            graphics.drawString(minecraft.font, "front BP: " + portState(air, front), x, y + 44, 0xffb8d8ff, false);
            graphics.drawString(minecraft.font, "back BP: " + portState(air, back), x, y + 56, 0xffb8d8ff, false);
            graphics.drawString(minecraft.font, "BC: " + air.getBcRedstoneSignal() + "/15", x, y + 70, 0xffd8d8d8, false);
            return;
        }
        graphics.fill(x - 4, y - 4, x + 392, y + 111, 0xc0101010);
        final String host = air.isSteppedAutomatic() ? "L_AUTO_MV" : "L_AIR_MV";
        graphics.drawString(minecraft.font, host + "  MR: %.0f BP: %.0f BC: %.0f AUX: %.0f".formatted(
                air.getMrPressure(), air.getBpPressure(), air.getBcPressure(), air.getAuxiliaryPressure()), x, y, 0xffffff, true);
        final String[] status = effectiveStatusLines(air);
        graphics.drawString(minecraft.font, status[0], x, y + 12, 0xfff0d080, true);
        graphics.drawString(minecraft.font, status[1], x, y + 24, 0xfff0d080, true);
        graphics.drawString(minecraft.font, "commands SV:%d MV:%d CP:%d SG:%d".formatted(
                AirBrakeNetwork.independentCommand(air), AirBrakeNetwork.autoCommand(air),
                AirBrakeNetwork.compressorSignal(air), AirBrakeNetwork.roleSignal(air)), x, y + 40, 0xb8e0e0e0, false);
        final Direction front = PneumaticEndpointBlock.getFront(air.getBlockState());
        final Direction back = front.getOpposite();
        graphics.drawString(minecraft.font, "front BP: " + portState(air, front), x, y + 56, 0xffb8d8ff, false);
        graphics.drawString(minecraft.font, "back BP: " + portState(air, back), x, y + 68, 0xffb8d8ff, false);
        if (air.isSteppedAutomatic()) {
            graphics.drawString(minecraft.font, "BC: " + air.getBcRedstoneSignal() + "/15  SV: disabled", x, y + 80, 0xffd8d8d8, false);
        } else {
            graphics.drawString(minecraft.font, "BC: " + air.getBcRedstoneSignal() + "/15  IBC: " + Math.round(air.getIndependentPressure()) + "/400", x, y + 80, 0xffd8d8d8, false);
        }
        graphics.drawString(minecraft.font, "compressor: " + (air.isCompressorRunning() ? "running" : "stopped"), x, y + 92, 0xffd8d8d8, false);
    }

    private static void renderSmallLocomotiveOverlay(final GuiGraphics graphics, final Minecraft minecraft,
                                                     final AirBrakeBlockEntity air, final int x, final int y) {
        graphics.fill(x - 4, y - 4, x + 392, y + 78, 0xc0101010);
        graphics.drawString(minecraft.font, "SMALL_L_AIR  MR: %.0f BC: %.0f".formatted(
                air.getMrPressure(), air.getBcPressure()), x, y, 0xffffff, true);
        graphics.drawString(minecraft.font, "单阀 Single valve: " + singleValveName(air),
                x, y + 14, 0xfff0d080, true);
        int role = AirBrakeNetwork.roleSignal(air);
        int compressor = AirBrakeNetwork.compressorSignal(air);
        graphics.drawString(minecraft.font, "SG %d  %s    CP %d  %s".formatted(
                role, role >= 8 ? "本务 Lead" : "重联 MU",
                compressor, compressor >= 8 ? "允许 On" : "禁用 Off"),
                x, y + 28, 0xffb8e0e0, false);
        graphics.drawString(minecraft.font,
                "compressor: " + (air.isCompressorRunning() ? "running" : "stopped"),
                x, y + 42, 0xffd8d8d8, false);
        graphics.drawString(minecraft.font, "redstone MR: %d/15  BC: %d/15".formatted(
                air.getMrRedstoneSignal(), air.getBcRedstoneSignal()), x, y + 56, 0xffd8d8d8, false);
    }

    private static void renderControlOverlay(final GuiGraphics graphics, final Minecraft minecraft,
                                              final AirControlBlockEntity control) {
        final int x = graphics.guiWidth() / 2 + 12;
        final int y = graphics.guiHeight() / 2 + 12;
        graphics.fill(x - 4, y - 4, x + 310, y + 62, 0xc0101010);
        final String name = switch (control.channel()) {
            case INDEPENDENT -> "L_AIR_SV 单阀 / Single valve";
            case AUTO -> "L_AIR_MV 自阀 / Multi valve";
            case ROLE -> "L_AIR_SG 本务重联 / Lead-MU";
            case COMPRESSOR -> "L_AIR_CP 压缩机 / Compressor";
            case EMERGENCY -> "C_AIR_EV 非常 / Emergency";
            default -> "Air control";
        };
        graphics.drawString(minecraft.font, name, x, y, 0xffffff, true);
        graphics.drawString(minecraft.font, "input redstone: " + control.inputSignal() + "/15", x, y + 14, 0xfff0d080, true);
        if (control.channel() == AirControlNetwork.ControlChannel.INDEPENDENT) {
            graphics.drawString(minecraft.font,
                    control.isSingleValveCutOut() ? "single valve: 切除 / Cut-out" : "single valve: 投入 / Cut-in",
                    x, y + 28, 0xffffd080, false);
        }
        final Direction front = PneumaticEndpointBlock.getFront(control.getBlockState());
        final int portY = control.channel() == AirControlNetwork.ControlChannel.INDEPENDENT ? y + 42 : y + 28;
        graphics.drawString(minecraft.font, "front: " + portState(control, front) + "  back: " + portState(control, front.getOpposite()), x, portY, 0xffb8d8ff, false);
        graphics.drawString(minecraft.font, "same Sable physical body: controller assigned", x, portY + 16, 0xffb8e0e0, false);
    }

    private static void renderOutputOverlay(final GuiGraphics graphics, final Minecraft minecraft, final PressureOutputBlockEntity output) {
        final int x = graphics.guiWidth() / 2 + 12;
        final int y = graphics.guiHeight() / 2 + 12;
        graphics.fill(x - 4, y - 4, x + 342, y + 90, 0xc0101010);
        final String source = switch (output.getSourceType()) {
            case 1 -> "L_AIR_MV";
            case 2 -> "C_AIR_CI";
            case 3 -> "SMALL_L_AIR";
            default -> "none";
        };
        graphics.drawString(minecraft.font, output.getChannelName() + "_OUTPUT  pressure: %.1f".formatted(output.getPressure()), x, y, 0xffffff, true);
        graphics.drawString(minecraft.font, "redstone base: " + output.signalFor(output.getBlockState()) + "/15", x, y + 14, 0xfff0d080, true);
        graphics.drawString(minecraft.font, "detected node: " + source + "  same physical body lookup", x, y + 28, 0xffb8e0e0, false);
        final Direction front = PneumaticEndpointBlock.getFront(output.getBlockState());
        graphics.drawString(minecraft.font, "front: " + portState(output, front) + "  back: " + portState(output, front.getOpposite()), x, y + 44, 0xffb8d8ff, false);
        graphics.drawString(minecraft.font, "redstone faces: UP:%s DOWN:%s".formatted(
                outputFaceState(output, Direction.UP), outputFaceState(output, Direction.DOWN)), x, y + 58, 0xffd8d8d8, false);
        graphics.drawString(minecraft.font, "LEFT:%s RIGHT:%s  (cutter toggles clicked face)".formatted(
                outputFaceState(output, PneumaticEndpointBlock.getLeft(output.getBlockState())),
                outputFaceState(output, PneumaticEndpointBlock.getRight(output.getBlockState()))), x, y + 72, 0xffd8d8d8, false);
    }

    private static void renderNotchControllerOverlay(final GuiGraphics graphics, final Minecraft minecraft,
                                                     final AutomaticNotchControllerBlockEntity controller) {
        final int x = graphics.guiWidth() / 2 + 12;
        final int y = graphics.guiHeight() / 2 + 12;
        graphics.fill(x - 4, y - 4, x + 330, y + 48, 0xc0101010);
        graphics.drawString(minecraft.font, "AUTOMATIC_NOTCH_CONTROLLER", x, y, 0xffffff, true);
        graphics.drawString(minecraft.font, "input: %d/15  confirmed: %d (%s)".formatted(
                controller.inputSignal(), controller.confirmedSignal(),
                AutomaticNotchControllerBlockEntity.groupName(
                        AutomaticNotchControllerBlockEntity.groupForSignal(controller.confirmedSignal()))),
                x, y + 14, 0xfff0d080, true);
        graphics.drawString(minecraft.font, "pending: %d (%s)  %d/20 ticks".formatted(
                controller.candidateSignal(),
                AutomaticNotchControllerBlockEntity.groupName(
                        AutomaticNotchControllerBlockEntity.groupForSignal(controller.candidateSignal())),
                controller.candidateTicks()), x, y + 28, 0xffb8e0e0, false);
    }

    private static void renderHbOverlay(final GuiGraphics graphics, final Minecraft minecraft,
                                         final HbBlockEntity hb) {
        final int x = graphics.guiWidth() / 2 + 12;
        final int y = graphics.guiHeight() / 2 + 12;
        graphics.fill(x - 4, y - 4, x + 260, y + 34, 0xc0101010);
        graphics.drawString(minecraft.font, "HB / ABB AUDIO", x, y, 0xffffff, true);
        graphics.drawString(minecraft.font, "state: " + (hb.isActive() ? "active" : "idle"),
                x, y + 14, 0xfff0d080, true);
    }

    private static String outputFaceState(final PressureOutputBlockEntity output, final Direction face) {
        return output.isRedstoneOutputEnabled(face) ? "on" : "off";
    }

    private static String[] effectiveStatusLines(final AirBrakeBlockEntity air) {
        if (!air.isLocomotive()) return new String[]{
                "制动系统 Brake: BP -> BC",
                "非常制动 Emergency: " + (air.isEmergency() ? "投入 On" : "解除 Off")};
        if (air.isSteppedAutomatic()) {
            final int signal = AirBrakeNetwork.autoCommand(air);
            final int notch = AirBrakeNetwork.steppedNotch(signal);
            final String notchName = switch (notch) {
                case 0 -> "运转 Running";
                case 8 -> "非常 Emergency";
                default -> "B" + notch;
            };
            final boolean lead = AirBrakeNetwork.roleSignal(air) >= 8;
            return new String[]{
                    (lead ? "本务 Lead" : "重联 MU")
                            + "  挡位 Notch: " + notchName + "  target BP: %.0f".formatted(AirBrakeNetwork.steppedTargetBp(signal)),
                    "单阀 SV: 无效  压缩机 Compressor: "
                            + (AirBrakeNetwork.compressorSignal(air) >= 8 ? "开 On" : "关 Off")
                            + (lead ? "" : "  ⚠ SG 未接通：本地自阀指令不会执行")};
        }
        final String singleName = singleValveName(air);
        final int multi = AirBrakeNetwork.autoCommand(air);
        final String multiName = switch (multi) {
            case 2 -> "缓解 Release";
            case 5 -> "运转 Running";
            case 8 -> "保压 Lap";
            case 11 -> "取柄位 Handle-in";
            case 13 -> "常用制动 Service";
            case 15 -> "紧急制动 Emergency";
            case 0 -> AirBrakeNetwork.isMultiValveCutOut(air) ? "切除 Cut-out" : "无信号 Idle";
            default -> "无效 Invalid";
        };
        return new String[]{
                (AirBrakeNetwork.roleSignal(air) >= 8 ? "本务 Lead" : "重联 MU") + "  自阀 Multi valve: " + multiName,
                "单阀 Single valve: " + singleName + "  压缩机 Compressor: "
                        + (AirBrakeNetwork.compressorSignal(air) >= 8 ? "开 On" : "关 Off")};
    }

    private static String singleValveName(final AirBrakeBlockEntity air) {
        return switch (AirBrakeNetwork.independentCommand(air)) {
            case 3 -> "缓解 Release";
            case 6 -> "运转/插入 Running / Handle-in";
            case 8 -> "保压 Lap";
            case 11 -> "制动 Brake";
            case 15 -> "非常制动 Full brake";
            case 0 -> AirBrakeNetwork.isSingleValveCutOut(air) ? "切除 Cut-out" : "无信号 Idle";
            default -> "无效 Invalid";
        };
    }

    private static String portState(final PneumaticEndpointBlockEntity endpoint, final Direction face) {
        if (endpoint.getLink(face) != null) return "cable";
        if (endpoint.getLevel() != null) {
            final BlockPos neighbourPos = PneumaticEndpointBlock.connectedNeighbourPos(endpoint, face);
            if (endpoint.getLevel().getBlockState(neighbourPos).getBlock() instanceof BrakePipeBlock) return "pipe";
            if (endpoint.getLevel().getBlockEntity(neighbourPos) instanceof PneumaticEndpointBlockEntity) return "direct";
        }
        return "open";
    }

    @EventBusSubscriber(modid = RailBrakes.MOD_ID, value = Dist.CLIENT, bus = EventBusSubscriber.Bus.MOD)
    public static final class ModBusEvents {
        private ModBusEvents() { }

        @SubscribeEvent
        public static void configureClientAudio(final FMLClientSetupEvent event) {
            ItemBlockRenderTypes.setRenderLayer(cn.wanggong.railbrakes.registry.ModBlocks.S_WHISLE.get(), RenderType.cutout());
            ItemBlockRenderTypes.setRenderLayer(cn.wanggong.railbrakes.registry.ModBlocks.L_WHISLE.get(), RenderType.cutout());
            ItemBlockRenderTypes.setRenderLayer(cn.wanggong.railbrakes.registry.ModBlocks.HORN.get(), RenderType.cutout());
            ItemBlockRenderTypes.setRenderLayer(cn.wanggong.railbrakes.registry.ModBlocks.STEAMHORN.get(), RenderType.cutout());
            ItemBlockRenderTypes.setRenderLayer(cn.wanggong.railbrakes.registry.ModBlocks.EOT_DETECTOR.get(), RenderType.cutout());
            event.enqueueWork(() -> {
                AirBrakeBlockEntity.installClientAudioHooks(AirBrakeClientAudio::tick, AirBrakeClientAudio::remove);
                BpConnectorBlockEntity.installClientAudioHooks(BpConnectorClientAudio::tick, BpConnectorClientAudio::remove);
                HbBlockEntity.installClientAudioHooks(HbClientAudio::tick, HbClientAudio::remove);
                com.shanhaii.dashpanels.reverser.content.CabAtsAudio.receive=AtsSClientAudio::cab;
                AtsSBlockEntity.installClientAudioHooks(AtsSClientAudio::tick, AtsSClientAudio::remove);
                WhistleBlockEntity.installClientAudioHooks(WhistleClientAudio::tick, WhistleClientAudio::remove);
            });
        }

        @SubscribeEvent
        public static void registerMenuScreens(final RegisterMenuScreensEvent event) {
            BpConnectorBlockEntity.installOffsetPreview(BpConnectorScreen::preview);
            event.register(cn.wanggong.railbrakes.registry.ModMenuTypes.BP_CONNECTOR_CONFIG.get(), BpConnectorScreen::new);
            event.register(cn.wanggong.railbrakes.registry.ModMenuTypes.AIR_BRAKE_CONFIG.get(), AirBrakeConfigScreen::new);
            event.register(cn.wanggong.railbrakes.registry.ModMenuTypes.EOT_DETECTOR_CONFIG.get(), EotDetectorScreen::new);
            event.register(cn.wanggong.railbrakes.registry.ModMenuTypes.WHISTLE_PITCH.get(), WhistlePitchScreen::new);
        }

        @SubscribeEvent
        public static void registerRenderers(final EntityRenderersEvent.RegisterRenderers event) {
            event.registerBlockEntityRenderer(ModBlockEntities.L_AIR_MV.get(), PneumaticCableRenderer::new);
            event.registerBlockEntityRenderer(ModBlockEntities.L_AUTO_MV.get(), PneumaticCableRenderer::new);
            event.registerBlockEntityRenderer(ModBlockEntities.C_AIR_CI.get(), PneumaticCableRenderer::new);
            event.registerBlockEntityRenderer(ModBlockEntities.AIR_CONTROL.get(), PneumaticCableRenderer::new);
            event.registerBlockEntityRenderer(ModBlockEntities.PRESSURE_OUTPUT.get(), PneumaticCableRenderer::new);
            event.registerBlockEntityRenderer(ModBlockEntities.BP_CONNECTOR.get(), PneumaticCableRenderer::new);
            event.registerBlockEntityRenderer(ModBlockEntities.EOT_DETECTOR.get(), EndOfTrainDetectorRenderer::new);
        }
    }
}

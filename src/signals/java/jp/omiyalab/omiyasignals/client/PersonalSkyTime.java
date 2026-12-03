package jp.omiyalab.omiyasignals.client;

import com.mojang.brigadier.arguments.IntegerArgumentType;
import jp.omiyalab.omiyasignals.OmiyaSignals;
import net.minecraft.commands.Commands;
import net.minecraft.network.chat.Component;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent;
import net.neoforged.neoforge.client.event.RegisterClientCommandsEvent;

@EventBusSubscriber(value = Dist.CLIENT, modid = OmiyaSignals.MOD_ID)
public final class PersonalSkyTime {
    private static int fixedTick = -1;

    private PersonalSkyTime() {}

    public static boolean active() { return fixedTick >= 0; }
    public static int tick() { return fixedTick; }

    @SubscribeEvent
    public static void register(RegisterClientCommandsEvent event) {
        event.getDispatcher().register(Commands.literal("ptime")
            .executes(context -> {
                String status = active() ? "个人天空已固定在 " + fixedTick + " tick" : "个人天空跟随服务器";
                context.getSource().sendSystemMessage(Component.literal(status + "。用 /ptime <0–23999> 设置，/ptime reset 恢复。"));
                return 1;
            })
            .then(Commands.argument("tick", IntegerArgumentType.integer(0, 23999)).executes(context -> {
                fixedTick = IntegerArgumentType.getInteger(context, "tick");
                context.getSource().sendSystemMessage(Component.literal("个人天空已固定在 " + fixedTick + " tick"));
                return 1;
            }))
            .then(Commands.literal("reset").executes(context -> {
                fixedTick = -1;
                context.getSource().sendSystemMessage(Component.literal("个人天空已跟随服务器"));
                return 1;
            })));
    }

    @SubscribeEvent
    public static void logout(ClientPlayerNetworkEvent.LoggingOut event) { fixedTick = -1; }
}

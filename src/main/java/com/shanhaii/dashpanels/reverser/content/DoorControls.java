package com.shanhaii.dashpanels.reverser.content;

import moth.boxxed.panels.api.module.Module;
import moth.boxxed.panels.content.modules.PushButtonModule;
import moth.boxxed.panels.content.modules.SwitchModule;
import moth.boxxed.panels.content.modules.key_switch.KeySwitchModule;
import moth.boxxed.panels.content.modules.momentary_switch.MomentarySwitchModule;
import org.joml.Vector3d;

import java.util.regex.Pattern;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import dev.ryanhcode.sable.Sable;
import edn.lakeopossmc.drivebysable.cable.graph.CableNetworkNode.CableNetworkSink;

public final class DoorControls {
    private static final Pattern SIDE = Pattern.compile("[左右](?=[侧側]?(?:[开開][关關]|[开開][启啟]|[关關][闭閉]|[开開关關])?[车車]?[门門])");
    private record NamedSide(String name, int index) {}

    private DoorControls() {}

    static String key(Module module) {
        NamedSide side = namedSide(module);
        if (side == null) return null;
        return (side.name().charAt(side.index()) == '左' ? "door:L" : "door:R")
                + side.name().substring(0, side.index()) + "|" + side.name().substring(side.index() + 1);
    }

    public enum DoorHandle { LEFT_OPEN, LEFT_CLOSE, RIGHT_OPEN, RIGHT_CLOSE }

    /** One timetable command for the MU line. Each receiver uses its own latch or pulse wiring. */
    public record AutomaticCommand(long tick, boolean reverse, boolean left, boolean right, boolean closing,
                                   boolean openPulse, boolean closePulse) {
        boolean pressed(DoorHandle handle, int alignment, boolean split) {
            boolean localLeft=handle==DoorHandle.LEFT_OPEN || handle==DoorHandle.LEFT_CLOSE;
            boolean selected=localLeft==(alignment>0) ? left : right;
            if (alignment==0 || !selected) return false;
            return switch(handle) {
                case LEFT_CLOSE, RIGHT_CLOSE -> closing && closePulse;
                case LEFT_OPEN, RIGHT_OPEN -> !closing && (!split || openPulse);
            };
        }
    }

    /** Timetable door controls use the same side keywords as trainline forwarding. */
    public static DoorHandle handle(Module module) {
        NamedSide side=namedSide(module);
        if(side==null)return null;
        String name=side.name();
        boolean left=name.charAt(side.index())=='左';
        String function=(name.substring(0,side.index())+name.substring(side.index()+1).replaceFirst("^[侧側]",""))
                .replace('開','开').replace('關','关').replace('閉','闭').replace('門','门').replace('車','车');
        if(function.contains("隔离") || function.contains("隔離") || function.contains("旁路")
                || function.contains("联锁") || function.contains("聯鎖") || function.contains("电源"))return null;
        boolean close=!function.contains("开关门") && !function.contains("开关车门") &&
                (function.contains("关门") || function.contains("关车门") || function.contains("关闭门")
                || function.contains("关闭车门") || function.contains("门关闭"));
        return left ? (close?DoorHandle.LEFT_CLOSE:DoorHandle.LEFT_OPEN)
                    : (close?DoorHandle.RIGHT_CLOSE:DoorHandle.RIGHT_OPEN);
    }

    public static boolean hasReverseOutput(Module handle, java.util.List<Module> cab) {
        return reversePeer(handle,cab)!=null;
    }

    static Module reversePeer(Module target,java.util.List<Module> cab) {
        String opposite=sourceKey(key(target),-1);
        var exact=cab.stream().filter(m->opposite.equals(key(m))).toList();
        if(!exact.isEmpty())return CouplingControls.agreedSource(exact.stream().filter(m->CouplingControls.compatible(target,m)).toList());
        var function=handle(target);
        if(function==null)return null;
        var other=switch(function){
            case LEFT_OPEN -> DoorHandle.RIGHT_OPEN;
            case RIGHT_OPEN -> DoorHandle.LEFT_OPEN;
            case LEFT_CLOSE -> DoorHandle.RIGHT_CLOSE;
            case RIGHT_CLOSE -> DoorHandle.LEFT_CLOSE;
        };
        return CouplingControls.agreedSource(cab.stream().filter(m->handle(m)==other && CouplingControls.compatible(target,m)).toList());
    }

    public static boolean setPressed(Module module, boolean active) {
        if(module instanceof PushButtonModule)return CouplingControls.command(module,active?0:-1);
        return CouplingControls.command(module,active);
    }

    static boolean sameFunction(Module first, Module second) {
        NamedSide firstSide = namedSide(first);
        NamedSide secondSide = namedSide(second);
        return firstSide != null && secondSide != null
                && withoutSide(firstSide).equals(withoutSide(secondSide));
    }

    private static String withoutSide(NamedSide side) {
        return side.name().substring(0, side.index()) + side.name().substring(side.index() + 1);
    }

    private static NamedSide namedSide(Module module) {
        if (!(module instanceof SwitchModule || module instanceof MomentarySwitchModule
                || module instanceof KeySwitchModule || module instanceof PushButtonModule
                || module instanceof ATSButtonModule || module instanceof BlackSwitchModule)) return null;
        String name = module.getName();
        if (name == null) return null;
        var match = SIDE.matcher(name);
        if (!match.find()) return null;
        int index = match.start();
        if (match.find()) return null;
        // “左右车门” is a combined door command and remains name-addressed.
        if (index > 0 && "左右".indexOf(name.charAt(index - 1)) >= 0) return null;
        return new NamedSide(name, index);
    }

    // VehicleDoorCable.INPUT is a Drive module channel on the workshop door port.
    private static final String WORKSHOP_DOOR_INPUT = "omiya.door.open/";
    private static final ResourceLocation DOOR_BLOCK=ResourceLocation.fromNamespaceAndPath("omiyadoors","configurable_door");

    /** Recover local left/right from the two physical door banks on a side-mounted desk. */
    static Vector3d wiredForward(ServerLevel level,Module desk,List<Module> scope,
                                 Map<Long,Map<String,Set<CableNetworkSink>>> cables,Set<Module> selectors) {
        var body=CouplingPanels.body(desk);
        if(body==null)return null;
        Set<BlockPos> left=new HashSet<>(),right=new HashSet<>();
        for(var module:scope){
            var handle=handle(module);
            if(handle==null || selectors.contains(module))continue;
            var side=handle==DoorHandle.LEFT_OPEN || handle==DoorHandle.LEFT_CLOSE?left:right;
            var channels=cables.getOrDefault(module.getParentPos().asLong(),Map.of());
            for(var channel:channels.entrySet()){
                String name=channel.getKey();
                if(!name.equals(module.getName()) && !name.startsWith(module.getName()+" - "))continue;
                for(var sink:channel.getValue()){
                    if (sink.isModule() && !sink.sinkChannel().startsWith(WORKSHOP_DOOR_INPUT)) continue;
                    var pos=BlockPos.of(sink.position());
                    if(Sable.HELPER.getContaining(level,pos)!=body || !level.hasChunkAt(pos))continue;
                    if (sink.isModule() || DOOR_BLOCK.equals(BuiltInRegistries.BLOCK.getKey(level.getBlockState(pos).getBlock())))
                        side.add(pos);
                }
            }
        }
        Direction forward=bankDirection(left,right);
        if(forward==null)return null;
        var axis=body.logicalPose().transformNormal(new Vector3d(forward.getStepX(),0,forward.getStepZ()));
        axis.y=0;
        return axis.lengthSquared()<1e-8?null:axis.normalize();
    }

    /** Only accept opposite banks sharing a longitudinal station, with all doors on consistent sides. */
    static Direction bankDirection(Set<BlockPos> left,Set<BlockPos> right){
        if(left.isEmpty() || right.isEmpty())return null;
        var lx=left.stream().mapToInt(BlockPos::getX).summaryStatistics();
        var rx=right.stream().mapToInt(BlockPos::getX).summaryStatistics();
        var lz=left.stream().mapToInt(BlockPos::getZ).summaryStatistics();
        var rz=right.stream().mapToInt(BlockPos::getZ).summaryStatistics();
        boolean acrossX=left.stream().anyMatch(l->right.stream().anyMatch(r->l.getZ()==r.getZ()));
        boolean acrossZ=left.stream().anyMatch(l->right.stream().anyMatch(r->l.getX()==r.getX()));
        if(acrossX && lx.getMax()<rx.getMin())return Direction.NORTH;
        if(acrossX && rx.getMax()<lx.getMin())return Direction.SOUTH;
        if(acrossZ && lz.getMax()<rz.getMin())return Direction.EAST;
        if(acrossZ && rz.getMax()<lz.getMin())return Direction.WEST;
        return null;
    }

    /** Zero is an unresolved heading. An empty key cannot match an indexed control. */
    static String sourceKey(String key, int alignment) {
        if (!key.startsWith("door:") || alignment > 0) return key;
        if (alignment == 0) return "";
        return (key.startsWith("door:L") ? "door:R" : "door:L") + key.substring(6);
    }

    static int alignment(Vector3d travel, Vector3d cab) {
        if (travel == null || cab == null) return 0;
        double dot = travel.dot(cab);
        return Math.abs(dot) < 1e-4 ? 0 : dot > 0 ? 1 : -1;
    }

    static void release(Module module) {
        if (module instanceof PushButtonModule) CouplingControls.command(module, -1);
        else CouplingControls.command(module, false);
    }

    /** Evaluate a physical door output with the opposite handle's command, without moving either handle. */
    static int output(Module target, String extension, int raw, Module command) {
        if (command == null) return 0;
        if (target instanceof PushButtonModule)
            return CabOutputAuthority.rawSignal(command,
                    edn.lakeopossmc.drivebysable.compat.dashpanels.DashPanelCableBridge.channelName(command.getName(), extension));
        boolean pressed = Boolean.TRUE.equals(CouplingControls.read(command));
        if (target instanceof KeySwitchModule && "in slot".equals(extension)) return raw;
        if (pressed == Boolean.TRUE.equals(CouplingControls.read(target))) return raw;
        if (target instanceof SwitchModule || target instanceof MomentarySwitchModule) {
            int strength = 15;
            boolean inverted = false;
            for (var option : target.getConfig().getValues()) {
                if ("output".equals(option.getId()) && option.get() instanceof Number n) strength = n.intValue();
                if ("inverted".equals(option.getId())) inverted = Boolean.TRUE.equals(option.get());
            }
            return pressed != inverted ? strength : 0;
        }
        return pressed ? 15 : 0;
    }
}

package com.shanhaii.couplingsmoke;

import com.shanhaii.omiyadashpanels.cab.*;
import com.shanhaii.omiyadashpanels.telemetry.*;
import com.shanhaii.dashpanels.reverser.content.*;
import com.shanhaii.dashpanels.reverser.index.ReverserModules;
import net.minecraft.gametest.framework.*;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.chat.*;
import net.neoforged.neoforge.gametest.*;
import io.netty.buffer.Unpooled;
import java.util.*;
import static com.shanhaii.couplingsmoke.CouplingExtensionsSmoke.check;

@GameTestHolder("coupling_smoke")
@PrefixGameTestTemplate(false)
public class CabHudSmoke {
    @GameTest(template = "empty", timeoutTicks = 100)
    public static void instrument_state_and_packet(GameTestHelper helper) {
        var level = helper.getLevel();
        var meter = ReverserModules.MR_AUI_PRESSURE_METER.get().create(0, 0);
        meter.setNormalizedValue("MR", .8);
        meter.setNormalizedValue("AUI", .3);
        var row = CabTelemetry.sample("renamed", meter);
        check(row.appearance().type().getPath().equals("mr_aui_pressure_meter"), "type is independent of name");
        check(Math.abs(row.appearance().first() - .8) < .001 && Math.abs(row.appearance().second() - .3) < .001,
                "red MR and black AUI stay in model order");
        check(row.readings().get(0).channel().equals("MR") && row.readings().get(1).channel().equals("AUI"), "numeric lines follow needle order");
        var indicator = ReverserModules.VA_INDICATOR.get().create(0, 0);
        indicator.setNormalizedValue("Vping", .7); indicator.setNormalizedValue("Aping", .2);
        var va = CabTelemetry.sample("va", indicator);
        check(va.readings().get(0).channel().equals("V") && va.readings().get(1).channel().equals("A"), "VA is not sorted alphabetically");
        var mappings = ((InstrumentMappings) (Object) meter).mappings$channels();
        // The defaults for these channels are legacy; verify unconverted analog is explicitly labelled RS.
        check(row.readings().getFirst().unit().equals("RS"), "legacy redstone is not fabricated as physical pressure");
        var dual = ReverserModules.DUAL_SPEEDMETER.get().create(0, 0);
        dual.loadData(new net.minecraft.nbt.CompoundTag(), level.registryAccess());
        dual.setNormalizedValue("lead_bp", .4); dual.setNormalizedValue("eot_bp", .7);
        ((FloatReadingStore) (Object) dual).readings$values().put("lead_bp", new FloatReadingStore.Reading(.2, "MPa", .5, "BP"));
        var precise = CabTelemetry.sample("pressure", dual);
        check(precise.readings().getFirst().value() == 200 && precise.readings().getFirst().unit().equals("kPa")
                && precise.readings().getFirst().max() == 500, "raw MPa converts to configured kPa range");
        check(precise.readings().size() == 2 && precise.readings().get(1).unit().equals("RS")
                && Math.abs(precise.appearance().second() - .7) < .001, "partial float wiring retains the other needle and legacy reading");
        var config = ((InstrumentMappings) (Object) dual).mappings$channels().get("lead_bp");
        ((moth.boxxed.panels.api.module.config.ModuleConfigValue.DoubleValue) config.values().get(2)).set(100.0);
        check(CabTelemetry.sample("pressure", dual).readings().getFirst().min() == 100, "nonzero configured minimum survives telemetry");
        var valve = ReverserModules.MULTIVALVE.get().create(0, 0);
        var absent = CabTelemetry.sample("valve", valve);
        check(!absent.appearance().present() && !absent.appearance().ready(), "removed handles remain removed in HUD");
        var lamp = ReverserModules.ROUND_RED_LIGHT.get().create(0, 0);
        lamp.loadData(new net.minecraft.nbt.CompoundTag(), level.registryAccess());
        var diameter = (moth.boxxed.panels.api.module.config.ModuleConfigValue.DoubleValue) lamp.getConfig().getValues().stream()
                .filter(v -> v.getId().equals("diameter")).findFirst().orElseThrow();
        diameter.set(2.5D);
        check(Math.abs(lamp.diameter() - 2.5D) < .001D, "round lamp diameter config is writable");
        var lampTag = new net.minecraft.nbt.CompoundTag();
        lamp.saveData(lampTag, level.registryAccess());
        var restoredLamp = ReverserModules.ROUND_RED_LIGHT.get().create(0, 0);
        restoredLamp.loadData(lampTag, level.registryAccess());
        check(Math.abs(restoredLamp.diameter() - 2.5D) < .001D, "round lamp diameter survives module save/load");
        check(lamp.getVoxelShape().bounds().maxX > .1D && lamp.getShape().getBounds().sizeX() == 3D,
                "round lamp hit shape follows the configured diameter");
        var lampRow = CabTelemetry.sample("lamp", lamp);
        check(Math.abs(lampRow.appearance().diameter() - 2.5F) < .001F, "lamp diameter reaches cab telemetry");
        String[] automatic = {"emergency", "service", "handle_in", "lap", "running", "release"};
        String[] independent = {"independent_emergency", "brake", "lap", "running_insert", "release"};
        for (int i = 0; i < automatic.length; i++) check(key(CabTelemetry.controlLabel("multivalve", i, true, true, Component.empty())).endsWith(automatic[i]), "automatic notch " + i);
        for (int i = 0; i < independent.length; i++) check(key(CabTelemetry.controlLabel("singlevalve", i, true, true, Component.empty())).endsWith(independent[i]), "independent notch " + i);
        check(key(CabTelemetry.controlLabel("m_brake_controller", 0, true, true, Component.empty())).endsWith("independent_emergency"), "M position zero is emergency");
        check(key(CabTelemetry.controlLabel("m_brake_controller", 8, true, true, Component.empty())).endsWith("running"), "M position eight is running");
        var style = new CabBindings.Widget(-.4, -.2, .35, false, 7, "gauges", 8, .45, 3, "{value} {unit}");
        check(CabBindings.Widget.load(style.save()).equals(style), "all HUD properties survive NBT roundtrip");
        var legacy = new net.minecraft.nbt.CompoundTag();legacy.putDouble("x", .3);legacy.putDouble("y", .8);legacy.putDouble("scale", .75);
        check(CabBindings.Widget.load(legacy).equals(new CabBindings.Widget(.3,.8,.75,false)), "old shared layout migrates with original coordinates and opaque appearance");
        check(style.position(.2,.3).scaled(1.2).visibility(true).group().equals("gauges"), "drag scale and hide retain all properties");
        var image = new CabTelemetry.Row("screen","display",Component.literal("image"),List.of(new CabTelemetry.Reading("V",750,"V",0,1500,false,100)),CabTelemetry.Appearance.UNKNOWN,"https://example.invalid/display.png",Map.of("increase",65));
        var data = new CabPackets.Data(UUID.randomUUID(), List.of(row, va, absent, precise, lampRow, image), Map.of("renamed", style));
        var buf = new RegistryFriendlyByteBuf(Unpooled.buffer(), level.registryAccess());
        try {
            CabPackets.Data.CODEC.encode(buf, data);
            var decoded = CabPackets.Data.CODEC.decode(buf);
        check(data.equals(decoded) && !buf.isReadable(), "cab_7 round trip preserves model state, lamp diameter, readings, labels and existing layout");
        } finally { buf.release(); }
        var next=new CabPackets.Data(data.cab(),List.of(row,va,image),data.layout());
        var delta=CabPackets.Delta.between(data,next);
        check(delta.changed().rows().isEmpty()&&delta.removed().size()==3&&!delta.layoutChanged(),"unchanged models/layout omitted from delta");
        check(delta.apply(data).rows().equals(next.rows()),"delta removes vanished modules without losing surviving state");
        var changed=new CabPackets.Data(data.cab(),next.rows(),Map.of("renamed",style.visibility(true)));
        check(CabPackets.Delta.between(next,changed).apply(next).equals(changed),"layout changes arrive with deltas");
        var dbuf=new RegistryFriendlyByteBuf(Unpooled.buffer(),level.registryAccess());try{CabPackets.Delta.CODEC.encode(dbuf,delta);check(CabPackets.Delta.CODEC.decode(dbuf).equals(delta),"delta wire roundtrip");}finally{dbuf.release();}
        helper.succeed();
    }
    private static String key(Component c) { return ((net.minecraft.network.chat.contents.TranslatableContents) c.getContents()).getKey(); }
}

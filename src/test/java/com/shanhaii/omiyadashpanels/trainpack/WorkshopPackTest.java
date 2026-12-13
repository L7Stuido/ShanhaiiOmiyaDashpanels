package com.shanhaii.omiyadashpanels.trainpack;

import com.google.gson.JsonParser;
import com.shanhaii.omiyadashpanels.instrument.*;
import net.minecraft.nbt.*;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import java.io.IOException;
import java.nio.file.*;
import java.util.*;
import static java.nio.charset.StandardCharsets.UTF_8;
import static org.junit.jupiter.api.Assertions.*;

class WorkshopPackTest {
    @TempDir Path dir;

    private List<InstrumentPack> samples() throws IOException {
        try (var in = getClass().getResourceAsStream("/instruments.zip")) {
            return InstrumentPack.decode(Objects.requireNonNull(in).readAllBytes());
        }
    }

    @Test void templatesAndAnimationBindingsRoundTrip() throws Exception {
        var packs = samples();
        assertEquals(List.of(Instrument.Template.GAUGE, Instrument.Template.POWER, Instrument.Template.ROTOR),
                packs.stream().map(p -> p.definition().template).toList());
        for (var p : packs) {
            var root = JsonParser.parseString(new String(p.model(), UTF_8)).getAsJsonObject();
            var clip = BbAnimation.read(root).getFirst();
            assertEquals(p.definition().channels.getFirst().clip, clip.id());
            assertNotEquals(clip.sample("pivot",0).rotation().z, clip.sample("pivot",1).rotation().z);
            var spec = p.definition().copy();
            spec.channels.getFirst().clip = "unknown";
            assertThrows(IOException.class, () -> InstrumentPack.create(spec, p.model()));
        }
        var archive = InstrumentPack.encode("驾驶台",packs);
        assertEquals(3,InstrumentPack.decode(archive).size());
        var files = VehiclePack.unzip(archive);
        files.get(packs.getFirst().hash()+"/model.bbmodel")[0] ^= 1;
        assertThrows(IOException.class, () -> InstrumentPack.decode(VehiclePack.zip(files)));
    }

    @Test void multipleVersionsStayAddressableAndMissingResourcesFailClosed() throws Exception {
        var first = samples().getFirst();
        var spec = first.definition().copy();
        spec.channels.getFirst().max = 240;
        var updated = InstrumentPack.create(spec,first.model());
        assertNotEquals(first.hash(),updated.hash());
        InstrumentPack.install(dir,List.of(first,updated));
        InstrumentPack.install(dir,List.of(first));
        assertEquals(160,InstrumentPack.load(dir,first.hash()).definition().channels.getFirst().max);
        assertEquals(240,InstrumentPack.load(dir,updated.hash()).definition().channels.getFirst().max);
        Files.delete(InstrumentPack.directory(dir,first.hash()).resolve(InstrumentPack.MODEL));
        assertThrows(IOException.class, () -> InstrumentPack.load(dir,first.hash()));
        assertThrows(IOException.class, () -> InstrumentPack.directory(dir,"../objects"));
    }

    @Test void localAndRemoteExportsDeduplicateAndInstallTheReferencedVersion() throws Exception {
        var pack = samples().getFirst();
        var block = new CompoundTag();
        block.putString(InstrumentPack.KEY,pack.hash());
        block.putString(InstrumentPack.ID,pack.definition().id);
        var body = new CompoundTag();
        var blocks = new ListTag();
        blocks.add(block);
        blocks.add(block.copy());
        body.put("block_entities",blocks);
        var levels = new ListTag();
        levels.add(body);
        var root = new CompoundTag();
        root.putInt("version",1);
        root.put("sub_levels",levels);
        var file = Files.write(dir.resolve("train.nbt"),VehiclePack.writeBlueprint(root));
        assertThrows(IOException.class, () -> VehiclePack.collect(file,dir,null));
        var world = dir.resolve("save");
        InstrumentPack.install(world,List.of(pack));
        var local = VehiclePack.collect(file,dir,world);
        assertEquals(1,local.assets().size());
        var draft = VehiclePack.collect(file,dir,null,true);
        assertEquals(0,draft.assets().size());
        var complete = VehiclePack.completeExport(VehiclePack.decode(VehiclePack.encode(draft,true),true),world);
        var decoded = VehiclePack.decode(VehiclePack.encode(complete));
        assertEquals(pack.hash(),decoded.assets().getFirst().id());
        assertArrayEquals(local.blueprint(),decoded.blueprint());
        var target = dir.resolve("dest");
        VehiclePackInstaller.installFiles(decoded,target,null);
        assertArrayEquals(pack.model(),InstrumentPack.load(target,pack.hash()).model());
    }
}

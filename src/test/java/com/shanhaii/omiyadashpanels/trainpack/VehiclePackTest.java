package com.shanhaii.omiyadashpanels.trainpack;

import net.minecraft.nbt.*;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import java.nio.file.*;
import java.util.*;
import java.io.*;
import java.util.zip.*;
import static org.junit.jupiter.api.Assertions.*;

class VehiclePackTest {
    @TempDir Path dir;
    private static CompoundTag blueprint(CompoundTag block){
        var root=new CompoundTag();root.putInt("version",1);var body=new CompoundTag();var blocks=new ListTag();blocks.add(block);body.put("block_entities",blocks);
        var bodies=new ListTag();bodies.add(body);root.put("sub_levels",bodies);return root;
    }
    private Path write(String path,byte[] data)throws IOException{Path p=dir.resolve(path);Files.createDirectories(p.getParent());Files.write(p,data);return p;}
    @Test void portableRoundTripRetainsStructureAndAllDoorDependencies()throws Exception {
        byte[] mesh={1,2,3},sound={4,5};String meshHash=VehiclePack.hash(mesh),soundHash=VehiclePack.hash(sound);
        var block=new CompoundTag();block.putDouble("OffsetY",2.875);var door=new CompoundTag();door.putString("ModelHash",meshHash);
        var soundTag=new CompoundTag();soundTag.putString("Hash",soundHash);var key=new CompoundTag();key.put("Sound",soundTag);var keys=new ListTag();keys.add(key);
        var part=new CompoundTag();part.putString("AttachedHash",meshHash);part.put("Keys",keys);var parts=new ListTag();parts.add(part);door.put("Parts",parts);block.put("DoorDefinition",door);
        var skin=new CompoundTag();skin.putString("Identifier","db:skinA");block.put("Skin",skin);
        var original=blueprint(block);var file=write("Sable-Schematics/train.nbt",VehiclePack.writeBlueprint(original));
        write("omiyadoors/cache/"+meshHash+".bin",mesh);write("omiyadoors/cache/"+soundHash+".bin",sound);write("saves/source/skin-database/objects/skinA/1",new byte[]{9,8});
        var pack=VehiclePack.collect(file,dir,null);assertEquals(3,pack.assets().size());
        var decoded=VehiclePack.decode(VehiclePack.encode(pack));assertArrayEquals(pack.blueprint(),decoded.blueprint());
        Path target=dir.resolve("other");VehiclePackInstaller.installFiles(decoded,target,null);
        Path placed=VehiclePackInstaller.saveBlueprint(decoded,Map.of("db:skinA","db:newA"),target);
        var changed=VehiclePack.readBlueprint(Files.readAllBytes(placed));var changedBlock=changed.getList("sub_levels",10).getCompound(0).getList("block_entities",10).getCompound(0);
        assertEquals("db:newA",changedBlock.getCompound("Skin").getString("Identifier"));assertEquals(2.875,changedBlock.getDouble("OffsetY"));
        assertArrayEquals(mesh,Files.readAllBytes(target.resolve("omiyadoors/cache/"+meshHash+".bin")));
        assertArrayEquals(pack.blueprint(),Files.readAllBytes(file));
    }
    @Test void resolvesEmbeddedBogeyAndKeepsRelativeTextures()throws Exception {
        var block=new CompoundTag();block.putString("bbmodel_id","bogey-123");var root=blueprint(block);
        var archive=new CompoundTag();archive.putByteArray("bogey-123",VehiclePack.zip(Map.of("model.bbmodel","{}".getBytes(),"textures/a.png",new byte[]{1})));
        var event=new CompoundTag();event.put("models",archive);var global=new CompoundTag();global.put("simurail:blueprint",event);root.put("global_extra_data",global);
        Path file=write("Sable-Schematics/embedded.nbt",VehiclePack.writeBlueprint(root));var pack=VehiclePack.collect(file,dir,null);
        assertEquals(2,pack.assets().getFirst().files().size());VehiclePackInstaller.installFiles(pack,dir.resolve("dest"),null);
        assertTrue(Files.exists(dir.resolve("dest/config/omiya_simurail/models/bogey-123/textures/a.png")));
    }
    @Test void ambiguousDatabaseIdsRequireSourceWorld()throws Exception {
        var block=new CompoundTag();var skin=new CompoundTag();skin.putString("Identifier","db:collision");block.put("Skin",skin);
        var file=write("Sable-Schematics/test.nbt",VehiclePack.writeBlueprint(blueprint(block)));
        write("saves/a/skin-database/objects/collision/1",new byte[]{1});write("saves/b/skin-database/objects/collision/1",new byte[]{2});
        assertThrows(IOException.class,()->VehiclePack.collect(file,dir,null));
        assertArrayEquals(new byte[]{2},VehiclePack.collect(file,dir,dir.resolve("saves/b")).assets().getFirst().files().get("skin.armour"));
    }
    @Test void remoteDraftUsesOnlySourceServerSkinAndCannotBeImported() throws Exception {
        var block=new CompoundTag();
        var skin=new CompoundTag();skin.putString("Identifier","db:skinA");block.put("Skin",skin);
        var file=write("client/Sable-Schematics/train.nbt",VehiclePack.writeBlueprint(blueprint(block)));
        write("client/saves/local/skin-database/objects/skinA/1",new byte[]{2});
        var draft=VehiclePack.collect(file,dir.resolve("client"),null,true);
        assertTrue(draft.assets().isEmpty());
        byte[] sent=VehiclePack.encode(draft,true);
        assertThrows(IOException.class,()->VehiclePack.decode(sent));
        assertThrows(IOException.class,()->VehiclePack.completeExport(draft,dir.resolve("server")));
        byte[] source={4,5,6};write("server/skin-database/objects/skinA/1",source);
        var complete=VehiclePack.completeExport(VehiclePack.decode(sent,true),dir.resolve("server"));
        assertArrayEquals(source,VehiclePack.decode(VehiclePack.encode(complete)).assets().getFirst().files().get("skin.armour"));
        assertThrows(IOException.class,()->VehiclePack.encode(complete,true));
    }
    @Test void passwordRecordsAndExemptionsSurviveRestartAndAreScopedPerExport() throws Exception {
        Path config=dir.resolve("source/config/omiya-vehicle-packs");UUID player=UUID.randomUUID();
        var policy=new VehiclePackPolicy(config);
        byte[] plain=VehiclePack.encode(new VehiclePack.Contents("客车",VehiclePack.writeBlueprint(blueprint(new CompoundTag())),List.of()));
        var locked=policy.protect(plain,player,"Driver","客车");var id=LockedVehiclePack.id(locked);assertNotNull(id);
        var reloaded=new VehiclePackPolicy(config);var record=reloaded.lookup(id);
        assertEquals("客车",record.getProperty("name"));assertEquals("Driver",record.getProperty("player"));
        char[] password=record.getProperty("password").toCharArray();
        assertFalse(new String(locked,java.nio.charset.StandardCharsets.ISO_8859_1).contains(record.getProperty("password")));
        try(var in=new ZipInputStream(new ByteArrayInputStream(locked))){
            assertEquals("omiya-locked-v1/"+id,in.getNextEntry().getName());assertNull(in.getNextEntry());
        }
        assertThrows(IOException.class,()->VehiclePack.decode(locked));
        assertThrows(IOException.class,()->LockedVehiclePack.unlock(locked,new char[0]));
        assertThrows(IOException.class,()->LockedVehiclePack.unlock(locked,"wrong".toCharArray()));
        policy.grant(player,"Driver");assertArrayEquals(plain,reloaded.protect(plain,player,"Driver","客车"));
        assertFalse(reloaded.plain(UUID.randomUUID()));
        policy.revoke(player);var second=policy.protect(plain,player,"Driver","客车");
        assertNotEquals(id,LockedVehiclePack.id(second));
        assertNotEquals(record.getProperty("password"),policy.lookup(LockedVehiclePack.id(second)).getProperty("password"));
        assertThrows(IOException.class,()->LockedVehiclePack.unlock(second,password));
        byte[] restored=LockedVehiclePack.unlock(locked,password);
        assertArrayEquals(plain,restored);
        var imported=VehiclePack.decode(restored);
        assertTrue(Files.exists(VehiclePackInstaller.saveBlueprint(imported,Map.of(),dir.resolve("destination"))));
    }
    @Test void ciphertextAndPackIdAreAuthenticatedEvenWithCorrectZipChecksum() throws Exception {
        UUID id=UUID.randomUUID();char[] password=LockedVehiclePack.password().toCharArray();
        byte[] locked=LockedVehiclePack.lock(new byte[]{1,2,3},id,password);
        byte[] payload;
        try(var in=new ZipInputStream(new ByteArrayInputStream(locked))){in.getNextEntry();payload=in.readAllBytes();}
        for(boolean changeId:List.of(false,true)){
            byte[] data=payload.clone();
            if(!changeId)data[data.length-1]^=1;
            var crc=new CRC32();crc.update(data);var out=new ByteArrayOutputStream();
            try(var zip=new ZipOutputStream(out)){
                var e=new ZipEntry("omiya-locked-v1/"+(changeId?UUID.randomUUID():id));e.setMethod(ZipEntry.STORED);
                e.setSize(data.length);e.setCrc(crc.getValue());zip.putNextEntry(e);zip.write(data);zip.closeEntry();
            }
            assertThrows(IOException.class,()->LockedVehiclePack.unlock(out.toByteArray(),password));
        }
    }
    @Test void missingResourcePreventsCompletePack()throws Exception {
        var block=new CompoundTag();block.putString("bbmodel_id","missing");var file=write("Sable-Schematics/a.nbt",VehiclePack.writeBlueprint(blueprint(block)));
        assertThrows(IOException.class,()->VehiclePack.collect(file,dir,null));
        assertThrows(IOException.class,()->VehiclePack.encode(new VehiclePack.Contents("a",Files.readAllBytes(file),List.of())));
    }
    @Test void missingExternalTextureAndUnrelatedIdentifiers()throws Exception {
        var block=new CompoundTag();block.putString("Identifier","another_mod:machine");block.putString("bbmodel_id","bogey");
        var file=write("Sable-Schematics/texture.nbt",VehiclePack.writeBlueprint(blueprint(block)));
        write("config/omiya_simurail/models/bogey/model.bbmodel","{\"textures\":[{\"relative_path\":\"textures/body.png\"}]}".getBytes());
        assertThrows(IOException.class,()->VehiclePack.collect(file,dir,null));
        write("config/omiya_simurail/models/bogey/textures/body.png",new byte[]{1});
        assertEquals(1,VehiclePack.collect(file,dir,null).assets().size());
    }
    @Test void tamperingAndExtraFilesAreRejected()throws Exception {
        var pack=new VehiclePack.Contents("test",VehiclePack.writeBlueprint(blueprint(new CompoundTag())),List.of());
        var entries=VehiclePack.unzip(VehiclePack.encode(pack));entries.put("blueprint/vehicle.nbt",new byte[]{9});
        final var tampered=entries;assertThrows(IOException.class,()->VehiclePack.decode(VehiclePack.zip(tampered)));
        entries=VehiclePack.unzip(VehiclePack.encode(pack));entries.put("extra.txt",new byte[]{1});final var extra=entries;
        assertThrows(IOException.class,()->VehiclePack.decode(VehiclePack.zip(extra)));
    }
    @Test void zipSlipDuplicateAndExpansionAreRejected()throws Exception {
        for(String name:List.of("../outside","C:/outside","a/../../outside","a\\b","CON.txt"))assertThrows(IOException.class,()->VehiclePack.checkPath(name));
        var out=new ByteArrayOutputStream();try(var zip=new ZipOutputStream(out)){zip.putNextEntry(new ZipEntry("../outside"));zip.write(1);zip.closeEntry();}
        byte[] traversal=out.toByteArray();assertThrows(IOException.class,()->VehiclePack.unzip(traversal));
        out=new ByteArrayOutputStream();try(var zip=new ZipOutputStream(out)){zip.putNextEntry(new ZipEntry("large"));byte[] chunk=new byte[1024*1024];for(int i=0;i<33;i++)zip.write(chunk);zip.closeEntry();}
        byte[] bomb=out.toByteArray();assertThrows(IOException.class,()->VehiclePack.unzip(bomb));
    }
    @Test void conflictingModelDoesNotOverwriteOrPartiallyInstall()throws Exception {
        var block=new CompoundTag();block.putString("bbmodel_id","bogey");var pack=new VehiclePack.Contents("test",VehiclePack.writeBlueprint(blueprint(block)),List.of(new VehiclePack.Asset(VehiclePack.Kind.BOGEY,"bogey",Map.of("a.bbmodel","{}".getBytes()))));
        Path old=write("config/omiya_simurail/shared/bogey/a.bbmodel",new byte[]{7});
        assertThrows(IOException.class,()->VehiclePackInstaller.installFiles(pack,dir,null));assertArrayEquals(new byte[]{7},Files.readAllBytes(old));
        assertFalse(Files.exists(dir.resolve("config/omiya_simurail/models/bogey/a.bbmodel")));
    }
    @Test void realHxdBlueprintCollectsThreeProvidersWithoutChangingSource()throws Exception {
        Path game=Path.of("C:/Minecraft/.minecraft/versions/1.21.1SS43");Path file=game.resolve("Sable-Schematics/sorr-hxd1b-1113-done.nbt");
        org.junit.jupiter.api.Assumptions.assumeTrue(Files.exists(file));byte[] before=Files.readAllBytes(file);
        var pack=VehiclePack.collect(file,game,game.resolve("saves/新的世界 (2)"));
        assertEquals(1,pack.assets().stream().filter(a->a.kind()==VehiclePack.Kind.BOGEY).count());
        assertEquals(3,pack.assets().stream().filter(a->a.kind()==VehiclePack.Kind.DOOR).count());
        assertEquals(1,pack.assets().stream().filter(a->a.kind()==VehiclePack.Kind.SKIN).count());
        byte[] zip=VehiclePack.encode(pack);var decoded=VehiclePack.decode(zip);VehiclePackInstaller.installFiles(decoded,dir,null);
        assertArrayEquals(before,Files.readAllBytes(file));System.out.println("REAL_HXD_PACK_VERIFIED bytes="+zip.length+" "+pack.summary());
    }
}

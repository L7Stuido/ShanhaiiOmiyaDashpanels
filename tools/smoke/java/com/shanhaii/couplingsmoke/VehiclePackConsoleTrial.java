package com.shanhaii.couplingsmoke;

import java.nio.file.Files;
import java.util.Properties;
import net.neoforged.fml.loading.FMLPaths;
import java.util.UUID;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.rcon.RconConsoleSource;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

@GameTestHolder("vehicle_pack_console") @PrefixGameTestTemplate(false)
public final class VehiclePackConsoleTrial {
    @GameTest(template="empty")
    public static void console_password_lookup_and_grant(GameTestHelper helper) throws Exception {
        var server=helper.getLevel().getServer();
        var console=server.createCommandSourceStack();
        var rcon=new RconConsoleSource(server);
        var root=FMLPaths.CONFIGDIR.get().resolve("omiya-vehicle-packs");
        UUID user=UUID.randomUUID(), id=UUID.randomUUID();
        var record=root.resolve("passwords").resolve(id+".properties");
        var props=new Properties();
        String password=UUID.randomUUID().toString();
        props.setProperty("name","Fixture");props.setProperty("player","Driver");props.setProperty("password",password);
        Files.createDirectories(record.getParent());
        try(var out=Files.newBufferedWriter(record)){props.store(out,null);}
        try{
            server.getCommands().performPrefixedCommand(rcon.createCommandSourceStack(),"awpack password "+id);
            helper.assertTrue(rcon.getCommandResponse().contains(password),"RCON returns the stored password");
            server.getCommands().performPrefixedCommand(console,"awop "+user);
            var grant=root.resolve("awop").resolve(user+".properties");
            helper.assertTrue(Files.isRegularFile(grant),"dedicated console granted the exemption");
            server.getCommands().performPrefixedCommand(console,"awpack revoke "+user);
            helper.assertTrue(!Files.exists(grant),"dedicated console revoked the exemption");
        }finally{Files.deleteIfExists(record);}
        helper.succeed();
    }
}

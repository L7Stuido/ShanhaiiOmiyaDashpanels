package com.shanhaii.couplingsmoke;

import com.google.gson.JsonObject;
import com.mojang.authlib.GameProfile;
import jp.omiyalab.omiyasignals.config.OmiyaConfig;
import jp.omiyalab.omiyasignals.data.WebAccessSavedData;
import jp.omiyalab.omiyasignals.web.OmiyaWebServer;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.level.ClientInformation;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

import java.lang.reflect.InvocationTargetException;
import java.util.UUID;

import static com.shanhaii.couplingsmoke.CouplingExtensionsSmoke.check;

@GameTestHolder("coupling_smoke")
@PrefixGameTestTemplate(false)
public class WebOwnerSmoke {
    @GameTest(template = "empty", timeoutTicks = 100)
    public static void singleplayer_owner_admin(GameTestHelper helper) throws Exception {
        var level = helper.getLevel();
        var server = level.getServer();
        var previousOwner = server.getSingleplayerProfile();
        var ownerId = UUID.randomUUID();
        var ownerProfile = new GameProfile(ownerId, "LocalOwner");
        var owner = new ServerPlayer(server, level, ownerProfile, ClientInformation.createDefault());
        var guest = new ServerPlayer(server, level, new GameProfile(UUID.randomUUID(), "LocalOwner"), ClientInformation.createDefault());
        var access = WebAccessSavedData.get(server);
        access.bind(owner);
        access.bind(guest);
        var web = new OmiyaWebServer(server, new OmiyaConfig(), null, null, null);
        var principalFor = OmiyaWebServer.class.getDeclaredMethod("principalFor", ServerPlayer.class);
        principalFor.setAccessible(true);
        var principalType = principalFor.getReturnType();
        var snapshot = OmiyaWebServer.class.getDeclaredMethod("sessionSnapshot", principalType);
        snapshot.setAccessible(true);
        var requireAdmin = OmiyaWebServer.class.getDeclaredMethod("requireAdmin", principalType);
        requireAdmin.setAccessible(true);
        var accessSnapshot = OmiyaWebServer.class.getDeclaredMethod("accessSnapshot");
        accessSnapshot.setAccessible(true);
        try {
            server.setSingleplayerProfile(ownerProfile);
            check(access.role(owner) == WebAccessSavedData.Role.VISITOR, "old saved visitor fixture");
            var principal = principalFor.invoke(web, owner);
            var session = (JsonObject) snapshot.invoke(web, principal);
            check(session.get("admin").getAsBoolean() && session.get("role").getAsString().equals("admin")
                && !session.get("readOnly").getAsBoolean(), "local owner gets full admin despite saved visitor role");
            requireAdmin.invoke(web, principal);
            var players = ((JsonObject) accessSnapshot.invoke(web)).getAsJsonArray("players");
            var listedOwner = java.util.stream.StreamSupport.stream(players.spliterator(), false)
                .map(e -> e.getAsJsonObject()).filter(e -> e.get("id").getAsString().equals(ownerId.toString())).findFirst().orElseThrow();
            check(listedOwner.get("admin").getAsBoolean() && listedOwner.get("role").getAsString().equals("admin"), "permission list reports effective owner role");

            var guestPrincipal = principalFor.invoke(web, guest);
            var guestSession = (JsonObject) snapshot.invoke(web, guestPrincipal);
            check(!guestSession.get("admin").getAsBoolean() && guestSession.get("readOnly").getAsBoolean(), "LAN guest with same name is not the UUID owner");
            try {
                requireAdmin.invoke(web, guestPrincipal);
                throw new AssertionError("guest gained permission-management access");
            } catch (InvocationTargetException rejected) {
                check(rejected.getCause().getMessage().contains("管理员"), "guest rejected by admin gate");
            }
            access.put(guest.getUUID(), "LocalOwner", WebAccessSavedData.Role.DISPATCHER);
            var dispatcher = (JsonObject) snapshot.invoke(web, principalFor.invoke(web, guest));
            check(!dispatcher.get("admin").getAsBoolean() && !dispatcher.get("readOnly").getAsBoolean()
                && dispatcher.get("role").getAsString().equals("dispatcher"), "LAN dispatcher retains assigned role without admin");

            var renamed = new ServerPlayer(server, level, new GameProfile(ownerId, "RenamedOwner"), ClientInformation.createDefault());
            check(((JsonObject) snapshot.invoke(web, principalFor.invoke(web, renamed))).get("admin").getAsBoolean(), "owner identified by UUID, not display name");
            server.setSingleplayerProfile(null);
            var hosted = (JsonObject) snapshot.invoke(web, principalFor.invoke(web, owner));
            check(!hosted.get("admin").getAsBoolean() && hosted.get("readOnly").getAsBoolean(), "no local owner means original saved role; admin is not persisted into hosted worlds");
            check(access.role(owner) == WebAccessSavedData.Role.VISITOR, "owner override does not rewrite UUID permissions");
        } finally {
            server.setSingleplayerProfile(previousOwner);
        }
        helper.succeed();
    }
}

package com.shanhaii.omiyadashpanels.api;

import com.shanhaii.omiyadashpanels.audio.AudioServer;
import com.shanhaii.omiyadashpanels.audio.client.AudioClient;
import net.minecraft.server.level.ServerPlayer;

import java.util.Collection;
import java.util.Map;

/** Reflection bridge for the audio renderer, workshop and native blueprint tool. */
public final class VehicleAudioAssets {
    private VehicleAudioAssets() {}

    public static void request(String sha256) {
        AudioClient.request(sha256);
    }

    public static void offer(String blueprintSha256, Collection<String> hashes) {
        AudioClient.offer(blueprintSha256, hashes);
    }

    public static void upload(String blueprintSha256, Map<String, byte[]> files) {
        AudioClient.upload(blueprintSha256, files);
    }

    public static void offerBlueprint(byte[] compressedNbt) {
        AudioClient.offerBlueprint(compressedNbt);
    }

    public static void register(ServerPlayer player, byte[] compressedNbt) {
        AudioServer.register(player, compressedNbt);
    }
}

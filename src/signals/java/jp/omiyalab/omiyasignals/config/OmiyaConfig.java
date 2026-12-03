package jp.omiyalab.omiyasignals.config;

import java.io.IOException;
import java.io.Reader;
import java.io.Writer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.SecureRandom;
import java.util.Base64;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;

import jp.omiyalab.omiyasignals.OmiyaSignals;
import net.neoforged.fml.loading.FMLPaths;

public class OmiyaConfig {
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().disableHtmlEscaping().create();
    private static final SecureRandom RANDOM = new SecureRandom();

    public String bindAddress = "0.0.0.0";
    public int port = 3876;
    /** Optional externally reachable WebUI origin, e.g. http://railway.example:3876. */
    public String publicAddress = "";
    public String accessToken = "";
    public String allowedOrigin = "*";
    public int stateUpdateTicks = 10;
    public int topologyUpdateTicks = 100;
    public boolean keepPhysicalTrainsLoaded = true;
    public int physicalTrainChunkRadius = 2;

    public static OmiyaConfig load() {
        Path path = FMLPaths.CONFIGDIR.get().resolve("omiyasignals.json");
        OmiyaConfig config = null;
        if (Files.isRegularFile(path)) {
            try (Reader reader = Files.newBufferedReader(path, StandardCharsets.UTF_8)) {
                config = GSON.fromJson(reader, OmiyaConfig.class);
            } catch (IOException | RuntimeException error) {
                OmiyaSignals.LOGGER.error("Unable to read {}, using defaults", path, error);
            }
        }
        if (config == null) {
            config = new OmiyaConfig();
        }
        if (config.accessToken == null || config.accessToken.isBlank()) {
            byte[] token = new byte[32];
            RANDOM.nextBytes(token);
            config.accessToken = Base64.getUrlEncoder().withoutPadding().encodeToString(token);
        }
        config.validate();
        try {
            Files.createDirectories(path.getParent());
            try (Writer writer = Files.newBufferedWriter(path, StandardCharsets.UTF_8)) {
                GSON.toJson(config, writer);
            }
        } catch (IOException error) {
            OmiyaSignals.LOGGER.error("Unable to write {}", path, error);
        }
        return config;
    }

    private void validate() {
        if (bindAddress == null || bindAddress.isBlank()) {
            bindAddress = "0.0.0.0";
        }
        if (port < 1 || port > 65535) {
            port = 3876;
        }
        if (allowedOrigin == null || allowedOrigin.isBlank()) {
            allowedOrigin = "*";
        }
        if (publicAddress == null) {
            publicAddress = "";
        }
        publicAddress = publicAddress.trim();
        if (publicAddress.endsWith("/")) {
            publicAddress = publicAddress.substring(0, publicAddress.length() - 1);
        }
        stateUpdateTicks = Math.clamp(stateUpdateTicks, 2, 200);
        topologyUpdateTicks = Math.clamp(topologyUpdateTicks, 20, 1200);
        physicalTrainChunkRadius = Math.clamp(physicalTrainChunkRadius, 0, 8);
    }
}

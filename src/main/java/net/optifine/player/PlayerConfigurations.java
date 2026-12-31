package net.optifine.player;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.regex.Pattern;

import net.minecraft.client.network.AbstractClientPlayerEntity;
import net.minecraft.client.render.entity.model.PlayerEntityModel;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

public final class PlayerConfigurations {
    private static final Logger LOGGER = LogManager.getLogger("Client/PlayerItems");
    private static final Pattern VALID_NAME = Pattern.compile("[A-Za-z0-9_]{1,16}");
    private static final ConcurrentHashMap<String, PlayerConfiguration> CONFIGS = new ConcurrentHashMap<>();
    private static final Set<String> REQUESTED = ConcurrentHashMap.newKeySet();
    private static final ExecutorService DOWNLOADS = Executors.newFixedThreadPool(2, runnable -> {
        Thread thread = new Thread(runnable, "PlayerItems-Download");
        thread.setDaemon(true);
        return thread;
    });

    private static volatile String baseUrl = "https://s.optifine.net";
    private static volatile Path localDirectory;

    private PlayerConfigurations() {}

    public static void initialize() {
        String configuredUrl = System.getProperty("player.models.url");
        baseUrl = configuredUrl == null || configuredUrl.isBlank()
                ? "https://s.optifine.net"
                : configuredUrl.replaceAll("/+$", "");

        if (Boolean.getBoolean("player.models.local")) {
            localDirectory = new File("playermodels").toPath().toAbsolutePath().normalize();
            LOGGER.info("Player Items local mode enabled: {}", localDirectory);
        } else {
            localDirectory = null;
        }
        LOGGER.info("OptiFine Player Items compatibility initialized ({})",
                localDirectory == null ? baseUrl : localDirectory);
    }

    public static void reload() {
        CONFIGS.clear();
        REQUESTED.clear();
    }

    public static void renderPlayerItems(PlayerEntityModel model,
                                         AbstractClientPlayerEntity player,
                                         float scale) {
        String playerName = player.getGameProfile().getName();
        if (playerName == null || !VALID_NAME.matcher(playerName).matches()) return;

        PlayerConfiguration configuration = CONFIGS.computeIfAbsent(playerName, ignored -> new PlayerConfiguration());
        if (!configuration.isInitialized() && REQUESTED.add(playerName)) {
            DOWNLOADS.execute(() -> loadConfiguration(playerName, configuration));
        }
        configuration.render(model, player, scale);
    }

    private static void loadConfiguration(String playerName, PlayerConfiguration target) {
        try {
            byte[] data = download("users/" + playerName + ".cfg");
            PlayerConfiguration parsed = PlayerConfigurationParser.parse(playerName, new String(data, StandardCharsets.UTF_8));
            target.setModels(PlayerConfigurationParser.models(parsed));
            LOGGER.debug("Loaded Player Items for {}", playerName);
        } catch (Exception exception) {
            target.setModels(java.util.List.of());
            LOGGER.debug("No Player Items configuration for {}: {}", playerName, exception.toString());
        }
    }

    static byte[] download(String relativePath) throws IOException {
        String normalized = relativePath.replace('\\', '/');
        if (normalized.startsWith("/") || normalized.contains("../") || normalized.equals("..")) {
            throw new IOException("Invalid Player Items path: " + relativePath);
        }

        Path local = localDirectory;
        if (local != null) {
            Path file = local.resolve(normalized).normalize();
            if (!file.startsWith(local)) throw new IOException("Path escapes Player Items directory");
            return Files.readAllBytes(file);
        }

        URL url = new URL(baseUrl + "/" + normalized);
        HttpURLConnection connection = (HttpURLConnection) url.openConnection();
        connection.setConnectTimeout(5000);
        connection.setReadTimeout(7000);
        connection.setUseCaches(false);
        connection.setRequestProperty("User-Agent", "Client/PlayerItems (Minecraft 1.8.9)");
        try {
            int status = connection.getResponseCode();
            if (status < 200 || status >= 300) throw new IOException("HTTP " + status + " for " + normalized);
            try (InputStream input = connection.getInputStream();
                 ByteArrayOutputStream output = new ByteArrayOutputStream()) {
                byte[] buffer = new byte[8192];
                int read;
                int total = 0;
                while ((read = input.read(buffer)) != -1) {
                    total += read;
                    if (total > 8 * 1024 * 1024) throw new IOException("Player Items file exceeds 8 MiB");
                    output.write(buffer, 0, read);
                }
                return output.toByteArray();
            }
        } finally {
            connection.disconnect();
        }
    }
}

package net.optifine.player;

import net.minecraft.client.network.AbstractClientPlayerEntity;
import net.minecraft.client.render.entity.model.PlayerEntityModel;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URI;
import java.net.URL;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.regex.Pattern;

public final class PlayerConfigurations {
    private static final Logger LOGGER = LogManager.getLogger("Client/PlayerItems");
    private static final Pattern VALID_NAME = Pattern.compile("[A-Za-z0-9_]{1,16}");
    private static final int MAX_FILE_SIZE = 8 * 1024 * 1024;
    private static final long LOCAL_RELOAD_INTERVAL_MS = 5000L;

    private static final ConcurrentMap<String, PlayerConfiguration> CONFIGS = new ConcurrentHashMap<>();
    private static final ConcurrentMap<String, Boolean> REQUESTED = new ConcurrentHashMap<>();
    private static final ExecutorService DOWNLOADS = Executors.newFixedThreadPool(2, runnable -> {
        Thread thread = new Thread(runnable, "PlayerItems-Download");
        thread.setDaemon(true);
        return thread;
    });

    private static final Object RELOAD_LOCK = new Object();

    // OptiFine 1.8.x uses this URL as the online base.
    private static volatile String baseUrl = "http://s.optifine.net";
    private static volatile Path localDirectory;
    private static volatile long nextLocalReloadAt = Long.MAX_VALUE;

    private PlayerConfigurations() {
    }

    public static void initialize() {
        clearConfigurationCache();
        String configuredUrl = System.getProperty("player.models.url");
        if (configuredUrl == null || configuredUrl.isBlank()) {
            baseUrl = "http://s.optifine.net";
        } else {
            baseUrl = normalizeBaseUrl(configuredUrl);
        }

        if (Boolean.getBoolean("player.models.local")) {
            String configuredDirectory = System.getProperty("player.models.dir");
            Path directory = configuredDirectory == null || configuredDirectory.isBlank()
                    ? new File("playermodels").toPath()
                    : new File(configuredDirectory).toPath();
            localDirectory = directory.toAbsolutePath().normalize();
            LOGGER.info("Local Player Items enabled: {}", localDirectory);
        } else {
            localDirectory = null;
        }

        nextLocalReloadAt = System.currentTimeMillis() + LOCAL_RELOAD_INTERVAL_MS;

        LOGGER.info("OptiFine 1.8.x Player Items compatibility initialized ({})",
                localDirectory == null ? baseUrl : localDirectory);
        PlayerCapeManager.reload();
    }

    private static String normalizeBaseUrl(String configuredUrl) {
        String value = configuredUrl.trim().replaceAll("/+$", "");
        try {
            URI uri = URI.create(value);
            String scheme = uri.getScheme();
            if (uri.getHost() == null || scheme == null
                    || (!"http".equalsIgnoreCase(scheme) && !"https".equalsIgnoreCase(scheme))) {
                throw new IllegalArgumentException("Only absolute HTTP(S) Player Items URLs are supported");
            }
            return value;
        } catch (RuntimeException exception) {
            LOGGER.error("Invalid player.models.url '{}'; using http://s.optifine.net", configuredUrl, exception);
            return "http://s.optifine.net";
        }
    }

    public static void reload() {
        clearConfigurationCache();
        nextLocalReloadAt = System.currentTimeMillis() + LOCAL_RELOAD_INTERVAL_MS;
        PlayerCapeManager.reload();
    }

    private static void reloadLocalModelsIfRequested() {
        if (localDirectory == null || !Boolean.getBoolean("player.models.reload")) {
            return;
        }

        long now = System.currentTimeMillis();
        if (now < nextLocalReloadAt) {
            return;
        }

        synchronized (RELOAD_LOCK) {
            now = System.currentTimeMillis();
            if (now >= nextLocalReloadAt) {
                clearConfigurationCache();
                nextLocalReloadAt = now + LOCAL_RELOAD_INTERVAL_MS;
                PlayerCapeManager.reload();
                LOGGER.debug("Reloaded local Player Items cache");
            }
        }
    }

    private static void clearConfigurationCache() {
        for (PlayerConfiguration configuration : CONFIGS.values()) {
            configuration.dispose();
        }
        CONFIGS.clear();
        REQUESTED.clear();
    }

    public static void renderPlayerItems(PlayerEntityModel model,
                                         AbstractClientPlayerEntity player,
                                         float scale) {
        PlayerItemModel.deletePendingTextures();
        if (model == null || player == null || player.getGameProfile() == null) {
            return;
        }

        reloadLocalModelsIfRequested();

        String playerName = player.getGameProfile().getName();
        if (playerName == null || !VALID_NAME.matcher(playerName).matches()) {
            return;
        }

        PlayerConfiguration configuration = CONFIGS.computeIfAbsent(
                playerName, ignored -> new PlayerConfiguration());

        if (!configuration.isInitialized() && REQUESTED.putIfAbsent(playerName, Boolean.TRUE) == null) {
            DOWNLOADS.execute(() -> loadConfiguration(playerName, configuration));
        }

        configuration.render(model, player, scale);
    }

    private static void loadConfiguration(String playerName, PlayerConfiguration target) {
        try {
            byte[] data = download("users/" + playerName + ".cfg");
            PlayerConfiguration parsed = PlayerConfigurationParser.parse(
                    playerName, new String(data, java.nio.charset.StandardCharsets.UTF_8));
            target.setModels(PlayerConfigurationParser.models(parsed));
            LOGGER.debug("Loaded {} Player Items model(s) for {}", target.getModels().size(), playerName);
        } catch (Exception exception) {
            target.setModels(java.util.List.of());
            LOGGER.debug("No Player Items configuration for {}: {}", playerName, exception.toString());
        }
    }

    static void submitDownload(Runnable task) {
        DOWNLOADS.execute(task);
    }

    static boolean isValidRelativePath(String relativePath) {
        if (relativePath == null || relativePath.isBlank()) {
            return false;
        }

        String normalized = relativePath.replace('\\', '/');
        if (normalized.startsWith("/") || normalized.indexOf(':') >= 0
                || normalized.indexOf('?') >= 0 || normalized.indexOf('#') >= 0
                || normalized.indexOf('%') >= 0 || normalized.indexOf('\0') >= 0) {
            return false;
        }

        String[] segments = normalized.split("/", -1);
        for (String segment : segments) {
            if (segment.isEmpty() || ".".equals(segment) || "..".equals(segment)) {
                return false;
            }
            for (int i = 0; i < segment.length(); i++) {
                char c = segment.charAt(i);
                if (!(Character.isLetterOrDigit(c) || c == '_' || c == '-' || c == '.')) {
                    return false;
                }
            }
        }
        return true;
    }

    static byte[] download(String relativePath) throws IOException {
        if (!isValidRelativePath(relativePath)) {
            throw new IOException("Invalid Player Items path: " + relativePath);
        }

        String normalized = relativePath.replace('\\', '/');
        Path local = localDirectory;
        if (local != null) {
            Path root = local;
            Path file = root.resolve(normalized).normalize();
            if (!file.startsWith(root)) {
                throw new IOException("Player Items path escapes local directory");
            }

            Path realRoot = root.toRealPath();
            Path realFile = file.toRealPath();
            if (!realFile.startsWith(realRoot) || !Files.isRegularFile(realFile)) {
                throw new IOException("Player Items file is outside the local directory or is not a file");
            }

            long size = Files.size(realFile);
            if (size > MAX_FILE_SIZE) {
                throw new IOException("Player Items file exceeds 8 MiB: " + normalized);
            }
            return Files.readAllBytes(realFile);
        }

        URL url = new URL(baseUrl + "/" + normalized);
        HttpURLConnection connection = (HttpURLConnection) url.openConnection();
        connection.setConnectTimeout(5000);
        connection.setReadTimeout(7000);
        connection.setUseCaches(false);
        connection.setInstanceFollowRedirects(true);
        connection.setRequestProperty("User-Agent", "Client/PlayerItems (Minecraft 1.8.9)");
        connection.setRequestProperty("Accept", "application/json, image/png, */*");

        try {
            int status = connection.getResponseCode();
            if (status < 200 || status >= 300) {
                throw new IOException("HTTP " + status + " for " + normalized);
            }

            int contentLength = connection.getContentLength();
            if (contentLength > MAX_FILE_SIZE) {
                throw new IOException("Player Items file exceeds 8 MiB: " + normalized);
            }

            try (InputStream input = connection.getInputStream();
                 ByteArrayOutputStream output = new ByteArrayOutputStream(
                         contentLength > 0 ? contentLength : 8192)) {
                byte[] buffer = new byte[8192];
                int read;
                int total = 0;

                while ((read = input.read(buffer)) != -1) {
                    total += read;
                    if (total > MAX_FILE_SIZE) {
                        throw new IOException("Player Items file exceeds 8 MiB: " + normalized);
                    }
                    output.write(buffer, 0, read);
                }
                return output.toByteArray();
            }
        } finally {
            connection.disconnect();
        }
    }
}
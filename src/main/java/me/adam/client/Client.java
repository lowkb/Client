package me.adam.client;

import net.minecraft.client.MinecraftClient;
import net.optifine.player.PlayerConfigurations;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.lwjgl.opengl.Display;

public final class Client {
    public static final Logger LOGGER = LogManager.getLogger("Client");

    private Client() {}

    public static void start(MinecraftClient mc) {
        Display.setTitle("Client");
        PlayerConfigurations.initialize();
    }
}

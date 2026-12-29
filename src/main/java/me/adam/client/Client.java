package me.adam.client;


import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.lwjgl.opengl.Display;

import net.minecraft.client.MinecraftClient;

public final class Client {
	public static final Logger LOGGER = LogManager.getLogger("Client");

	private Client() {
	}

	public static void start(MinecraftClient mc) {
		Display.setTitle("Client");
	}
}
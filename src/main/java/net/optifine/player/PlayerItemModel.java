package net.optifine.player;

import net.minecraft.client.MinecraftClient;
import net.minecraft.client.network.AbstractClientPlayerEntity;
import net.minecraft.client.render.entity.model.PlayerEntityModel;
import net.minecraft.util.Identifier;

import org.lwjgl.BufferUtils;
import org.lwjgl.opengl.GL11;

import java.awt.image.BufferedImage;
import java.nio.ByteBuffer;
import java.util.List;

public final class PlayerItemModel {
    private final int textureWidth;
    private final int textureHeight;
    private final boolean usePlayerTexture;
    private final List<PlayerItemParser.ModelNode> roots;
    private volatile BufferedImage textureImage;
    private volatile int glTexture;

    PlayerItemModel(int textureWidth, int textureHeight, boolean usePlayerTexture,
                    List<PlayerItemParser.ModelNode> roots) {
        this.textureWidth = textureWidth;
        this.textureHeight = textureHeight;
        this.usePlayerTexture = usePlayerTexture;
        this.roots = List.copyOf(roots);
    }

    boolean isUsePlayerTexture() {
        return usePlayerTexture;
    }

    void setTextureImage(BufferedImage image) {
        this.textureImage = image;
    }

    void render(PlayerEntityModel model, AbstractClientPlayerEntity player, float scale) {
        if (!usePlayerTexture && textureImage == null && glTexture == 0) return;
        PlayerItemRenderer.setTextureSize(textureWidth, textureHeight);

        if (usePlayerTexture) {
            Identifier skinTexture = player.getSkinTexture();
            if (skinTexture == null) {
                return;
            }
            MinecraftClient.getInstance().getTextureManager().bindTexture(skinTexture);
        } else {
            bindCustomTexture();
        }

        for (PlayerItemParser.ModelNode root : roots) {
            PlayerItemRenderer.render(root, model, player, scale);
        }
    }

    private void bindCustomTexture() {
        if (glTexture == 0) {
            synchronized (this) {
                if (glTexture == 0) {
                    BufferedImage image = textureImage;
                    if (image == null) return;
                    int width = image.getWidth();
                    int height = image.getHeight();
                    ByteBuffer pixels = BufferUtils.createByteBuffer(width * height * 4);
                    for (int y = height - 1; y >= 0; y--) {
                        for (int x = 0; x < width; x++) {
                            int argb = image.getRGB(x, y);
                            pixels.put((byte) ((argb >> 16) & 255));
                            pixels.put((byte) ((argb >> 8) & 255));
                            pixels.put((byte) (argb & 255));
                            pixels.put((byte) ((argb >> 24) & 255));
                        }
                    }
                    pixels.flip();

                    int texture = GL11.glGenTextures();
                    GL11.glBindTexture(GL11.GL_TEXTURE_2D, texture);
                    GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_MIN_FILTER, GL11.GL_NEAREST);
                    GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_MAG_FILTER, GL11.GL_NEAREST);
                    GL11.glTexImage2D(GL11.GL_TEXTURE_2D, 0, GL11.GL_RGBA, width, height, 0,
                            GL11.GL_RGBA, GL11.GL_UNSIGNED_BYTE, pixels);
                    glTexture = texture;
                    textureImage = null;
                }
            }
        }
        if (glTexture != 0) GL11.glBindTexture(GL11.GL_TEXTURE_2D, glTexture);
    }
}

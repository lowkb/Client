package net.optifine.player;

import net.minecraft.client.MinecraftClient;
import net.minecraft.client.network.AbstractClientPlayerEntity;
import net.minecraft.client.render.entity.model.PlayerEntityModel;
import net.minecraft.util.Identifier;
import org.lwjgl.BufferUtils;
import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL12;

import java.awt.image.BufferedImage;
import java.nio.ByteBuffer;
import java.util.List;
import java.util.concurrent.ConcurrentLinkedQueue;

public final class PlayerItemModel {
    private static final Identifier MISSING_TEXTURE =
            new Identifier("textures/blocks/wool_colored_red.png");
    private static final long MAX_TEXTURE_PIXELS = 16_777_216L;
    private static final ConcurrentLinkedQueue<Integer> TEXTURES_TO_DELETE =
            new ConcurrentLinkedQueue<>();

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

    synchronized void dispose() {
        int texture = glTexture;
        glTexture = 0;
        if (texture != 0) {
            // GL calls must happen on the render thread; the next render drains this queue.
            TEXTURES_TO_DELETE.add(texture);
        }
    }

    private static void deletePendingTextures() {
        Integer texture;
        while ((texture = TEXTURES_TO_DELETE.poll()) != null) {
            GL11.glDeleteTextures(texture);
        }
    }

    void render(PlayerEntityModel model, AbstractClientPlayerEntity player, float scale) {
        if (roots.isEmpty()) {
            return;
        }

        deletePendingTextures();

        // Do not leak texture bindings or current color into the next feature layer.
        GL11.glPushAttrib(GL11.GL_TEXTURE_BIT | GL11.GL_CURRENT_BIT);
        try {
            PlayerItemRenderer.setTextureSize(textureWidth, textureHeight);
            bindTexture(player);

            for (PlayerItemParser.ModelNode root : roots) {
                PlayerItemRenderer.render(root, model, player, scale);
            }
        } finally {
            GL11.glPopAttrib();
        }
    }

    private void bindTexture(AbstractClientPlayerEntity player) {
        if (usePlayerTexture) {
            Identifier skinTexture = player.getSkinId();
            if (skinTexture != null) {
                MinecraftClient.getInstance().getTextureManager().bindTexture(skinTexture);
                return;
            }
            bindMissingTexture();
            return;
        }

        if (textureImage == null && glTexture == 0) {
            bindMissingTexture();
            return;
        }

        bindCustomTexture();
    }

    private void bindMissingTexture() {
        MinecraftClient.getInstance().getTextureManager().bindTexture(MISSING_TEXTURE);
    }

    private void bindCustomTexture() {
        if (glTexture == 0) {
            synchronized (this) {
                if (glTexture == 0) {
                    BufferedImage image = textureImage;
                    if (image == null) {
                        bindMissingTexture();
                        return;
                    }

                    int width = image.getWidth();
                    int height = image.getHeight();
                    long pixelCount = (long) width * (long) height;
                    if (width <= 0 || height <= 0 || pixelCount > MAX_TEXTURE_PIXELS) {
                        textureImage = null;
                        bindMissingTexture();
                        return;
                    }

                    ByteBuffer pixels = BufferUtils.createByteBuffer((int) (pixelCount * 4L));
                    // Match Minecraft's texture upload convention (bottom row first).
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
                    if (texture == 0) {
                        bindMissingTexture();
                        return;
                    }

                    int oldUnpackAlignment = GL11.glGetInteger(GL11.GL_UNPACK_ALIGNMENT);
                    try {
                        GL11.glBindTexture(GL11.GL_TEXTURE_2D, texture);
                        GL11.glPixelStorei(GL11.GL_UNPACK_ALIGNMENT, 1);
                        GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_MIN_FILTER, GL11.GL_NEAREST);
                        GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_MAG_FILTER, GL11.GL_NEAREST);
                        GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_WRAP_S, GL12.GL_CLAMP_TO_EDGE);
                        GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_WRAP_T, GL12.GL_CLAMP_TO_EDGE);
                        GL11.glTexImage2D(GL11.GL_TEXTURE_2D, 0, GL11.GL_RGBA, width, height, 0,
                                GL11.GL_RGBA, GL11.GL_UNSIGNED_BYTE, pixels);
                    } finally {
                        GL11.glPixelStorei(GL11.GL_UNPACK_ALIGNMENT, oldUnpackAlignment);
                    }

                    glTexture = texture;
                    textureImage = null;
                }
            }
        }

        GL11.glBindTexture(GL11.GL_TEXTURE_2D, glTexture);
    }
}
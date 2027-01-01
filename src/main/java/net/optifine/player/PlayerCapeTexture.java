package net.optifine.player;

import org.lwjgl.BufferUtils;
import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL12;
import org.w3c.dom.NamedNodeMap;
import org.w3c.dom.Node;

import javax.imageio.ImageIO;
import javax.imageio.ImageReader;
import javax.imageio.metadata.IIOMetadata;
import javax.imageio.stream.ImageInputStream;
import java.awt.AlphaComposite;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;
import java.util.concurrent.ConcurrentLinkedQueue;

final class PlayerCapeTexture {
    private static final int MAX_DIMENSION = 2048;
    private static final int MAX_FRAMES = 256;
    private static final long MAX_TOTAL_FRAME_PIXELS = 32_000_000L;
    private static final ConcurrentLinkedQueue<Integer> DELETE_QUEUE = new ConcurrentLinkedQueue<>();

    private final BufferedImage[] frames;
    private final int[] delays;
    private final int width;
    private final int height;
    private final long totalDuration;
    private final long startedAt = System.nanoTime();

    private int glTexture;
    private int uploadedFrame = -1;

    private PlayerCapeTexture(List<BufferedImage> frames, List<Integer> delays) {
        this.frames = frames.toArray(new BufferedImage[0]);
        this.delays = new int[delays.size()];
        long duration = 0L;

        for (int i = 0; i < delays.size(); i++) {
            this.delays[i] = Math.max(20, delays.get(i));
            duration += this.delays[i];
        }

        this.totalDuration = Math.max(1L, duration);
        this.width = this.frames[0].getWidth();
        this.height = this.frames[0].getHeight();
    }

    static PlayerCapeTexture fromPng(byte[] bytes) throws IOException {
        BufferedImage source = ImageIO.read(new ByteArrayInputStream(bytes));
        if (source == null) {
            throw new IOException("Unsupported cape PNG");
        }

        BufferedImage frame = makeCanvas(source, 64, 32);
        return new PlayerCapeTexture(List.of(frame), List.of(1000));
    }

    static PlayerCapeTexture fromGif(byte[] bytes) throws IOException {
        try (ImageInputStream stream =
                     ImageIO.createImageInputStream(new ByteArrayInputStream(bytes))) {
            if (stream == null) {
                throw new IOException("Invalid GIF stream");
            }

            Iterator<ImageReader> readers = ImageIO.getImageReaders(stream);
            if (!readers.hasNext()) {
                throw new IOException("No GIF ImageIO reader is installed");
            }

            ImageReader reader = readers.next();
            try {
                reader.setInput(stream, false, false);
                int count = reader.getNumImages(true);
                if (count < 1 || count > MAX_FRAMES) {
                    throw new IOException("Unsupported cape GIF frame count: " + count);
                }

                // Keep the GIF's logical dimensions. Do not round the source
                // image to a power of two: doing so changes the texture scale
                // while the cape model still uses its 64x32 UV layout.
                int canvasWidth = 64;
                int canvasHeight = 32;
                IIOMetadata streamMetadata = reader.getStreamMetadata();
                if (streamMetadata != null) {
                    Node screen = findNode(
                            streamMetadata.getAsTree("javax_imageio_gif_stream_1.0"),
                            "LogicalScreenDescriptor");
                    canvasWidth = Math.max(1,
                            intAttribute(screen, "logicalScreenWidth", 64));
                    canvasHeight = Math.max(1,
                            intAttribute(screen, "logicalScreenHeight", 32));
                }

                List<FrameInfo> info = new ArrayList<>(count);
                for (int i = 0; i < count; i++) {
                    Node root = reader.getImageMetadata(i)
                            .getAsTree("javax_imageio_gif_image_1.0");
                    Node descriptor = findNode(root, "ImageDescriptor");
                    Node control = findNode(root, "GraphicControlExtension");

                    int left = intAttribute(descriptor, "imageLeftPosition", 0);
                    int top = intAttribute(descriptor, "imageTopPosition", 0);
                    int frameWidth = intAttribute(descriptor, "imageWidth", reader.getWidth(i));
                    int frameHeight = intAttribute(descriptor, "imageHeight", reader.getHeight(i));

                    canvasWidth = Math.max(canvasWidth, left + frameWidth);
                    canvasHeight = Math.max(canvasHeight, top + frameHeight);

                    int delay = intAttribute(control, "delayTime", 10) * 10;
                    if (delay <= 0) {
                        delay = 100;
                    }

                    info.add(new FrameInfo(left, top, frameWidth, frameHeight, delay,
                            attribute(control, "disposalMethod", "none")));
                }

                validateDimensions(canvasWidth, canvasHeight);
                int atlasScale = getAtlasScale(count);
                int atlasWidth = 64 * atlasScale;
                int atlasHeight = 32 * atlasScale;

                boolean isCapeAtlas = isCapeAtlas(canvasWidth, canvasHeight);
                BufferedImage canvas = new BufferedImage(
                        canvasWidth, canvasHeight, BufferedImage.TYPE_INT_ARGB);
                BufferedImage restoreSnapshot = null;
                FrameInfo previousInfo = null;
                List<BufferedImage> frames = new ArrayList<>(count);
                List<Integer> delays = new ArrayList<>(count);

                for (int i = 0; i < count; i++) {
                    if (previousInfo != null) {
                        if ("restoreToBackgroundColor".equals(previousInfo.disposal)) {
                            clearRect(canvas, previousInfo.left, previousInfo.top,
                                    previousInfo.width, previousInfo.height);
                        } else if ("restoreToPrevious".equals(previousInfo.disposal)
                                && restoreSnapshot != null) {
                            canvas = copy(restoreSnapshot);
                        }
                    }

                    FrameInfo current = info.get(i);
                    BufferedImage beforeFrame =
                            "restoreToPrevious".equals(current.disposal) ? copy(canvas) : null;

                    BufferedImage image = reader.read(i);
                    int left = current.left;
                    int top = current.top;
                    if (image.getWidth() > current.width || image.getHeight() > current.height) {
                        // Some ImageIO providers return a full logical-screen frame.
                        left = 0;
                        top = 0;
                    }

                    Graphics2D graphics = canvas.createGraphics();
                    try {
                        graphics.setComposite(AlphaComposite.SrcOver);
                        graphics.drawImage(image, left, top, null);
                    } finally {
                        graphics.dispose();
                    }

                    // GIFs may be supplied either as a standard 2:1 OptiFine
                    // cape atlas or as a regular animated picture. Convert both
                    // to the same 64x32 UV layout used by the cape model.
                    frames.add(normalizeGifFrame(
                            canvas, atlasWidth, atlasHeight, atlasScale, isCapeAtlas));
                    delays.add(current.delayMillis);
                    previousInfo = current;
                    restoreSnapshot = beforeFrame;
                }

                return new PlayerCapeTexture(frames, delays);
            } finally {
                reader.dispose();
            }
        }
    }

    private static int getAtlasScale(int frameCount) {
        int scale = 32;
        while (scale > 1
                && 64L * 32L * scale * scale * frameCount > MAX_TOTAL_FRAME_PIXELS) {
            scale >>= 1;
        }
        return scale;
    }

    private static boolean isCapeAtlas(int width, int height) {
        double aspect = width / (double) height;
        return Math.abs(aspect - 2.0D) <= 0.05D;
    }

    private static BufferedImage normalizeGifFrame(BufferedImage source,
                                                   int atlasWidth,
                                                   int atlasHeight,
                                                   int scale,
                                                   boolean capeAtlas) {
        BufferedImage result = new BufferedImage(
                atlasWidth, atlasHeight, BufferedImage.TYPE_INT_ARGB);
        Graphics2D graphics = result.createGraphics();
        try {
            graphics.setComposite(AlphaComposite.Src);
            graphics.setRenderingHint(
                    RenderingHints.KEY_INTERPOLATION,
                    source.getWidth() > atlasWidth || source.getHeight() > atlasHeight
                            ? RenderingHints.VALUE_INTERPOLATION_BILINEAR
                            : RenderingHints.VALUE_INTERPOLATION_NEAREST_NEIGHBOR);

            if (capeAtlas) {
                // A standard cape texture is a 2:1 atlas. Resample the whole
                // atlas uniformly so the model's 64x32 UV coordinates remain valid.
                graphics.drawImage(source, 0, 0, atlasWidth, atlasHeight, null);
            } else {
                // A non-2:1 GIF is treated as artwork, not as a pre-arranged
                // Minecraft texture atlas. Fit it into each 10x16 cape face
                // without changing its aspect ratio.
                int faceWidth = 10 * scale;
                int faceHeight = 16 * scale;
                BufferedImage face = createContainedImage(source, faceWidth, faceHeight);

                graphics.drawImage(face, scale, scale, null);
                graphics.drawImage(face, 12 * scale, scale, null);

                // Rebuild the narrow edge UV regions from the artwork edges.
                for (int x = 0; x < faceWidth; x++) {
                    int top = face.getRGB(x, 0);
                    int bottom = face.getRGB(x, faceHeight - 1);
                    for (int y = 0; y < scale; y++) {
                        result.setRGB((scale + x), y, top);
                        result.setRGB((11 * scale + x), y, bottom);
                    }
                }

                for (int y = 0; y < faceHeight; y++) {
                    int left = face.getRGB(0, y);
                    int right = face.getRGB(faceWidth - 1, y);
                    for (int x = 0; x < scale; x++) {
                        result.setRGB(x, scale + y, left);
                        result.setRGB(11 * scale + x, scale + y, right);
                    }
                }
            }
        } finally {
            graphics.dispose();
        }
        return result;
    }

    private static BufferedImage createContainedImage(BufferedImage source,
                                                      int targetWidth,
                                                      int targetHeight) {
        BufferedImage result = new BufferedImage(
                targetWidth, targetHeight, BufferedImage.TYPE_INT_ARGB);

        double factor = Math.min(
                targetWidth / (double) source.getWidth(),
                targetHeight / (double) source.getHeight());
        int drawWidth = Math.max(1, (int) Math.round(source.getWidth() * factor));
        int drawHeight = Math.max(1, (int) Math.round(source.getHeight() * factor));
        int x = (targetWidth - drawWidth) / 2;
        int y = (targetHeight - drawHeight) / 2;

        Graphics2D graphics = result.createGraphics();
        try {
            graphics.setComposite(AlphaComposite.SrcOver);
            graphics.setRenderingHint(
                    RenderingHints.KEY_INTERPOLATION,
                    factor < 1.0D
                            ? RenderingHints.VALUE_INTERPOLATION_BILINEAR
                            : RenderingHints.VALUE_INTERPOLATION_NEAREST_NEIGHBOR);
            graphics.drawImage(source, x, y, drawWidth, drawHeight, null);
        } finally {
            graphics.dispose();
        }

        return result;
    }

    int getFrameCount() {
        return frames.length;
    }

    synchronized void dispose() {
        if (glTexture != 0) {
            DELETE_QUEUE.add(glTexture);
            glTexture = 0;
            uploadedFrame = -1;
        }
    }

    synchronized void bind() {
        int frameIndex = getCurrentFrame();
        BufferedImage frame = frames[frameIndex];
        ByteBuffer pixels = toRgba(frame);
        int oldAlignment = GL11.glGetInteger(GL11.GL_UNPACK_ALIGNMENT);

        try {
            GL11.glPixelStorei(GL11.GL_UNPACK_ALIGNMENT, 1);

            if (glTexture == 0) {
                glTexture = GL11.glGenTextures();
                if (glTexture == 0) {
                    throw new IllegalStateException("Could not allocate cape texture");
                }

                GL11.glBindTexture(GL11.GL_TEXTURE_2D, glTexture);
                GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_MIN_FILTER, GL11.GL_NEAREST);
                GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_MAG_FILTER, GL11.GL_NEAREST);
                GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_WRAP_S, GL12.GL_CLAMP_TO_EDGE);
                GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_WRAP_T, GL12.GL_CLAMP_TO_EDGE);
                GL11.glTexImage2D(GL11.GL_TEXTURE_2D, 0, GL11.GL_RGBA, width, height, 0,
                        GL11.GL_RGBA, GL11.GL_UNSIGNED_BYTE, pixels);
                uploadedFrame = frameIndex;
            } else {
                GL11.glBindTexture(GL11.GL_TEXTURE_2D, glTexture);
                if (uploadedFrame != frameIndex) {
                    GL11.glTexSubImage2D(GL11.GL_TEXTURE_2D, 0, 0, 0, width, height,
                            GL11.GL_RGBA, GL11.GL_UNSIGNED_BYTE, pixels);
                    uploadedFrame = frameIndex;
                }
            }
        } finally {
            GL11.glPixelStorei(GL11.GL_UNPACK_ALIGNMENT, oldAlignment);
        }
    }

    static void drainDeletedTextures() {
        Integer texture;
        while ((texture = DELETE_QUEUE.poll()) != null) {
            GL11.glDeleteTextures(texture);
        }
    }

    private int getCurrentFrame() {
        if (frames.length <= 1) {
            return 0;
        }

        long elapsed = Math.max(0L, (System.nanoTime() - startedAt) / 1_000_000L);
        long time = elapsed % totalDuration;
        for (int i = 0; i < delays.length; i++) {
            if (time < delays[i]) {
                return i;
            }
            time -= delays[i];
        }
        return 0;
    }

    private static BufferedImage makeCanvas(BufferedImage source, int minWidth, int minHeight)
            throws IOException {
        int width = nextPowerOfTwo(Math.max(minWidth, source.getWidth()));
        int height = nextPowerOfTwo(Math.max(minHeight, source.getHeight()));
        validateDimensions(width, height);

        BufferedImage canvas = new BufferedImage(width, height, BufferedImage.TYPE_INT_ARGB);
        Graphics2D graphics = canvas.createGraphics();
        try {
            graphics.setComposite(AlphaComposite.Src);
            graphics.drawImage(source, 0, 0, null);
        } finally {
            graphics.dispose();
        }
        return canvas;
    }

    private static BufferedImage copy(BufferedImage source) {
        BufferedImage result = new BufferedImage(
                source.getWidth(), source.getHeight(), BufferedImage.TYPE_INT_ARGB);
        Graphics2D graphics = result.createGraphics();
        try {
            graphics.setComposite(AlphaComposite.Src);
            graphics.drawImage(source, 0, 0, null);
        } finally {
            graphics.dispose();
        }
        return result;
    }

    private static void clearRect(BufferedImage image, int x, int y, int width, int height) {
        Graphics2D graphics = image.createGraphics();
        try {
            graphics.setComposite(AlphaComposite.Clear);
            graphics.fillRect(Math.max(0, x), Math.max(0, y),
                    Math.max(0, width), Math.max(0, height));
        } finally {
            graphics.dispose();
        }
    }

    private static ByteBuffer toRgba(BufferedImage image) {
        int width = image.getWidth();
        int height = image.getHeight();
        ByteBuffer buffer = BufferUtils.createByteBuffer(width * height * 4);

        for (int y = height - 1; y >= 0; y--) {
            for (int x = 0; x < width; x++) {
                int argb = image.getRGB(x, y);
                buffer.put((byte) ((argb >>> 16) & 255));
                buffer.put((byte) ((argb >>> 8) & 255));
                buffer.put((byte) (argb & 255));
                buffer.put((byte) ((argb >>> 24) & 255));
            }
        }
        buffer.flip();
        return buffer;
    }

    private static int nextPowerOfTwo(int value) throws IOException {
        if (value <= 0 || value > MAX_DIMENSION) {
            throw new IOException("Invalid cape texture dimension: " + value);
        }
        int result = 1;
        while (result < value) {
            result <<= 1;
        }
        return result;
    }

    private static void validateDimensions(int width, int height) throws IOException {
        if (width <= 0 || height <= 0 || width > MAX_DIMENSION || height > MAX_DIMENSION
                || (long) width * height > 4_194_304L) {
            throw new IOException("Cape texture is too large: " + width + "x" + height);
        }
    }

    private static Node findNode(Node root, String name) {
        if (root == null) {
            return null;
        }
        if (name.equals(root.getNodeName())) {
            return root;
        }
        for (Node child = root.getFirstChild(); child != null; child = child.getNextSibling()) {
            Node result = findNode(child, name);
            if (result != null) {
                return result;
            }
        }
        return null;
    }

    private static String attribute(Node node, String name, String fallback) {
        if (node == null) {
            return fallback;
        }
        NamedNodeMap attributes = node.getAttributes();
        if (attributes == null) {
            return fallback;
        }
        Node value = attributes.getNamedItem(name);
        return value == null ? fallback : value.getNodeValue();
    }

    private static int intAttribute(Node node, String name, int fallback) {
        try {
            return Integer.parseInt(attribute(node, name, Integer.toString(fallback)));
        } catch (NumberFormatException ignored) {
            return fallback;
        }
    }

    private static final class FrameInfo {
        final int left;
        final int top;
        final int width;
        final int height;
        final int delayMillis;
        final String disposal;

        private FrameInfo(int left, int top, int width, int height,
                          int delayMillis, String disposal) {
            this.left = left;
            this.top = top;
            this.width = width;
            this.height = height;
            this.delayMillis = delayMillis;
            this.disposal = disposal;
        }
    }
}
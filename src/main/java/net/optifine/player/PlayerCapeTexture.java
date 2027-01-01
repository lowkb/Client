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

                // The cape model uses the standard 64x32 OptiFine atlas UV
                // layout. High-resolution GIFs must be resampled as one
                // complete atlas to the same 2:1 aspect ratio. Padding a
                // 1100x850 image to POT dimensions or copying it into each
                // cape face breaks the UV layout and visibly misplaces art.
                int requiredAtlasWidth = Math.min(MAX_DIMENSION,
                        Math.max(64, Math.max(canvasWidth, canvasHeight * 2)));
                int atlasWidth = nextPowerOfTwo(requiredAtlasWidth);
                int atlasScale = atlasWidth / 64;

                // Bound total decoded pixels across all animation frames.
                while (atlasScale > 1
                        && 64L * atlasScale * 32L * atlasScale * count
                        > MAX_TOTAL_FRAME_PIXELS) {
                    atlasScale >>= 1;
                }

                atlasWidth = 64 * atlasScale;
                int atlasHeight = 32 * atlasScale;

                BufferedImage canvas = new BufferedImage(
                        canvasWidth, canvasHeight, BufferedImage.TYPE_INT_ARGB);
                BufferedImage restoreSnapshot = null;
                FrameInfo previousInfo = null;
                List<BufferedImage> decodedFrames = new ArrayList<>(count);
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

                    // Keep the composited source frames until a common content
                    // crop has been calculated for the complete animation.
                    decodedFrames.add(copy(canvas));
                    delays.add(current.delayMillis);
                    previousInfo = current;
                    restoreSnapshot = beforeFrame;
                }

                List<BufferedImage> frames = new ArrayList<>(count);
                if (isStandardCapeAtlas(canvasWidth, canvasHeight)) {
                    // A real OptiFine cape atlas already contains all six faces
                    // in the expected 2:1 layout. Preserve that layout.
                    for (BufferedImage frame : decodedFrames) {
                        frames.add(resampleAtlas(frame, atlasWidth, atlasHeight));
                    }
                } else {
                    // A normal picture/GIF is artwork for the cape's two broad
                    // faces, not a pre-arranged OptiFine atlas. Find its actual
                    // artwork bounds relative to the background, then use one
                    // fixed crop for every frame so the animation cannot jitter.
                    ImageBounds artworkBounds = findArtworkBounds(decodedFrames);
                    artworkBounds = fitBoundsToAspect(
                            artworkBounds, 10.0D / 16.0D, canvasWidth, canvasHeight);

                    for (BufferedImage frame : decodedFrames) {
                        frames.add(createArtworkAtlas(
                                frame, artworkBounds, atlasWidth, atlasHeight, atlasScale));
                    }
                }

                return new PlayerCapeTexture(frames, delays);
            } finally {
                reader.dispose();
            }
        }
    }

    private static boolean isStandardCapeAtlas(int width, int height) {
        return Math.abs(width / (double) height - 2.0D) <= 0.02D;
    }

    private static ImageBounds findArtworkBounds(List<BufferedImage> frames) {
        BufferedImage first = frames.get(0);
        int background = first.getRGB(0, 0);
        int backgroundRed = (background >>> 16) & 255;
        int backgroundGreen = (background >>> 8) & 255;
        int backgroundBlue = background & 255;

        int minX = first.getWidth();
        int minY = first.getHeight();
        int maxX = -1;
        int maxY = -1;

        // A small color-distance threshold ignores compression/antialiasing
        // noise around a solid background while retaining grey and white art.
        final int threshold = 16;

        for (BufferedImage frame : frames) {
            for (int y = 0; y < frame.getHeight(); y++) {
                for (int x = 0; x < frame.getWidth(); x++) {
                    int argb = frame.getRGB(x, y);
                    int alpha = (argb >>> 24) & 255;
                    if (alpha == 0) {
                        continue;
                    }

                    int red = (argb >>> 16) & 255;
                    int green = (argb >>> 8) & 255;
                    int blue = argb & 255;

                    int distance = Math.max(
                            Math.abs(red - backgroundRed),
                            Math.max(Math.abs(green - backgroundGreen),
                                    Math.abs(blue - backgroundBlue)));

                    if (distance > threshold) {
                        minX = Math.min(minX, x);
                        minY = Math.min(minY, y);
                        maxX = Math.max(maxX, x);
                        maxY = Math.max(maxY, y);
                    }
                }
            }
        }

        // Completely uniform images have no detectable foreground. In that
        // case, use the whole image rather than returning an invalid crop.
        if (maxX < minX || maxY < minY) {
            return new ImageBounds(0, 0, first.getWidth(), first.getHeight());
        }

        return new ImageBounds(minX, minY, maxX + 1, maxY + 1);
    }

    private static ImageBounds fitBoundsToAspect(ImageBounds bounds,
                                                 double targetAspect,
                                                 int sourceWidth,
                                                 int sourceHeight) {
        int left = bounds.left;
        int top = bounds.top;
        int right = bounds.right;
        int bottom = bounds.bottom;

        int width = right - left;
        int height = bottom - top;
        double aspect = width / (double) height;

        if (aspect > targetAspect) {
            int targetWidth = Math.max(1, (int) Math.round(height * targetAspect));
            int crop = width - targetWidth;
            left += crop / 2;
            right = left + targetWidth;
        } else if (aspect < targetAspect) {
            int targetHeight = Math.max(1, (int) Math.round(width / targetAspect));
            int crop = height - targetHeight;
            top += crop / 2;
            bottom = top + targetHeight;
        }

        left = Math.max(0, Math.min(sourceWidth - 1, left));
        top = Math.max(0, Math.min(sourceHeight - 1, top));
        right = Math.max(left + 1, Math.min(sourceWidth, right));
        bottom = Math.max(top + 1, Math.min(sourceHeight, bottom));

        return new ImageBounds(left, top, right, bottom);
    }

    private static BufferedImage createArtworkAtlas(BufferedImage source,
                                                    ImageBounds bounds,
                                                    int atlasWidth,
                                                    int atlasHeight,
                                                    int scale) {
        BufferedImage result = new BufferedImage(
                atlasWidth, atlasHeight, BufferedImage.TYPE_INT_ARGB);

        int faceWidth = 10 * scale;
        int faceHeight = 16 * scale;
        BufferedImage artwork = source.getSubimage(
                bounds.left, bounds.top,
                bounds.right - bounds.left,
                bounds.bottom - bounds.top);

        Graphics2D graphics = result.createGraphics();
        try {
            graphics.setComposite(AlphaComposite.Src);
            graphics.setRenderingHint(
                    RenderingHints.KEY_INTERPOLATION,
                    artwork.getWidth() > faceWidth || artwork.getHeight() > faceHeight
                            ? RenderingHints.VALUE_INTERPOLATION_BILINEAR
                            : RenderingHints.VALUE_INTERPOLATION_NEAREST_NEIGHBOR);

            // ModelBox UVs for the front and back faces are [1,1]-[11,17]
            // and [12,1]-[22,17] in the standard 64x32 cape atlas.
            graphics.drawImage(artwork, scale, scale, faceWidth, faceHeight, null);
            graphics.drawImage(artwork, 12 * scale, scale, faceWidth, faceHeight, null);
        } finally {
            graphics.dispose();
        }

        return result;
    }

    private static BufferedImage resampleAtlas(BufferedImage source,
                                               int targetWidth,
                                               int targetHeight) {
        BufferedImage result = new BufferedImage(
                targetWidth, targetHeight, BufferedImage.TYPE_INT_ARGB);
        Graphics2D graphics = result.createGraphics();
        try {
            graphics.setComposite(AlphaComposite.Src);
            graphics.setRenderingHint(
                    RenderingHints.KEY_INTERPOLATION,
                    source.getWidth() > targetWidth || source.getHeight() > targetHeight
                            ? RenderingHints.VALUE_INTERPOLATION_BILINEAR
                            : RenderingHints.VALUE_INTERPOLATION_NEAREST_NEIGHBOR);
            graphics.drawImage(source, 0, 0, targetWidth, targetHeight, null);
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

    private static final class ImageBounds {
        final int left;
        final int top;
        final int right;
        final int bottom;

        private ImageBounds(int left, int top, int right, int bottom) {
            this.left = left;
            this.top = top;
            this.right = right;
            this.bottom = bottom;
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
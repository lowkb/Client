package net.optifine.player;

import net.minecraft.client.network.AbstractClientPlayerEntity;
import net.minecraft.client.render.entity.PlayerModelPart;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.lwjgl.opengl.GL11;

import java.lang.reflect.Field;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

public final class PlayerCapeManager {
    private static final Logger LOGGER = LogManager.getLogger("Client/PlayerItems");
    private static volatile PlayerCapeTexture texture;

    private PlayerCapeManager() {
    }

    static void reload() {
        PlayerCapeTexture previous = texture;
        texture = null;
        if (previous != null) {
            previous.dispose();
        }

        PlayerConfigurations.submitDownload(PlayerCapeManager::load);
    }

    private static void load() {
        PlayerCapeTexture loaded = null;
        try {
            loaded = PlayerCapeTexture.fromGif(
                    PlayerConfigurations.download("capes/animated/cape.gif"));
            LOGGER.info("Loaded animated cape with {} frames", loaded.getFrameCount());
        } catch (Exception exception) {
            LOGGER.debug("Animated cape unavailable; trying capes/cape.png: {}", exception.toString());
        }

        if (loaded == null) {
            try {
                loaded = PlayerCapeTexture.fromPng(
                        PlayerConfigurations.download("capes/cape.png"));
                LOGGER.info("Loaded static cape");
            } catch (Exception exception) {
                LOGGER.debug("No custom cape found: {}", exception.toString());
            }
        }

        texture = loaded;
    }

    public static boolean hasCape() {
        return texture != null;
    }

    public static boolean shouldOverrideVanilla(AbstractClientPlayerEntity player) {
        return texture != null && player != null
                && !player.isInvisible()
                && player.isPartVisible(PlayerModelPart.CAPE);
    }

    public static void render(AbstractClientPlayerEntity player, float tickDelta, float modelScale) {
        PlayerCapeTexture.drainDeletedTextures();

        PlayerCapeTexture currentTexture = texture;
        if (currentTexture == null || player == null || player.isInvisible()
                || !player.isPartVisible(PlayerModelPart.CAPE)) {
            return;
        }

        GL11.glPushAttrib(GL11.GL_TEXTURE_BIT | GL11.GL_CURRENT_BIT | GL11.GL_ENABLE_BIT);
        GL11.glPushMatrix();
        try {
            GL11.glEnable(GL11.GL_TEXTURE_2D);
            GL11.glColor4f(1.0F, 1.0F, 1.0F, 1.0F);
            currentTexture.bind();

            CapeMotion motion = CapeMotion.calculate(player, tickDelta);

            // Equivalent to the cape transform in Minecraft/OptiFine 1.8.x LayerCape.
            GL11.glTranslatef(0.0F, 0.0F, 0.125F);
            GL11.glRotatef(6.0F + motion.forwardSwing / 2.0F + motion.verticalSwing,
                    1.0F, 0.0F, 0.0F);
            GL11.glRotatef(motion.sideSwing / 2.0F, 0.0F, 0.0F, 1.0F);
            GL11.glRotatef(-motion.sideSwing / 2.0F, 0.0F, 1.0F, 0.0F);
            GL11.glRotatef(180.0F, 0.0F, 1.0F, 0.0F);

            renderCapeModel(player.isSneaking());
        } finally {
            GL11.glPopMatrix();
            GL11.glPopAttrib();
        }
    }

    private static void renderCapeModel(boolean sneaking) {
        // ModelPlayer.bipedCape: ModelBox(-5, 0, -1, 10, 16, 1), texture 64x32.
        // ModelPlayer.setRotationAngles moves the cape pivot down by 2 model units when sneaking.
        float scale = 0.0625F;
        float x1 = -5.0F * scale;
        float x2 = 5.0F * scale;
        float y1 = (sneaking ? 2.0F : 0.0F) * scale;
        float y2 = (16.0F + (sneaking ? 2.0F : 0.0F)) * scale;
        float z1 = -1.0F * scale;
        float z2 = 0.0F;

        float[][] uv = {
                {1, 0, 11, 1},
                {11, 1, 21, 0},
                {1, 1, 11, 17},
                {12, 1, 22, 17},
                {0, 1, 1, 17},
                {11, 1, 12, 17}
        };

        drawFace(new float[][]{
                {x2, y1, z2}, {x1, y1, z2}, {x1, y1, z1}, {x2, y1, z1}
        }, uv[0], 0.0F, -1.0F, 0.0F);
        drawFace(new float[][]{
                {x2, y2, z1}, {x1, y2, z1}, {x1, y2, z2}, {x2, y2, z2}
        }, uv[1], 0.0F, 1.0F, 0.0F);
        drawFace(new float[][]{
                {x2, y1, z1}, {x1, y1, z1}, {x1, y2, z1}, {x2, y2, z1}
        }, uv[2], 0.0F, 0.0F, -1.0F);
        drawFace(new float[][]{
                {x1, y1, z2}, {x2, y1, z2}, {x2, y2, z2}, {x1, y2, z2}
        }, uv[3], 0.0F, 0.0F, 1.0F);
        drawFace(new float[][]{
                {x1, y1, z1}, {x1, y1, z2}, {x1, y2, z2}, {x1, y2, z1}
        }, uv[4], -1.0F, 0.0F, 0.0F);
        drawFace(new float[][]{
                {x2, y1, z2}, {x2, y1, z1}, {x2, y2, z1}, {x2, y2, z2}
        }, uv[5], 1.0F, 0.0F, 0.0F);
    }

    private static void drawFace(float[][] vertices, float[] uv,
                                 float nx, float ny, float nz) {
        // ImageIO uses a top-left origin, while OpenGL treats the first
        // uploaded row as the bottom row. PlayerCapeTexture.toRgba() flips
        // the image vertically, so convert Minecraft's top-origin cape UVs
        // to OpenGL coordinates here.
        float vTop = 1.0F - uv[1] / 32.0F;
        float vBottom = 1.0F - uv[3] / 32.0F;

        float[][] tex = {
                {uv[2] / 64.0F, vTop},
                {uv[0] / 64.0F, vTop},
                {uv[0] / 64.0F, vBottom},
                {uv[2] / 64.0F, vBottom}
        };

        GL11.glBegin(GL11.GL_QUADS);
        GL11.glNormal3f(nx, ny, nz);
        for (int i = 0; i < 4; i++) {
            GL11.glTexCoord2f(tex[i][0], tex[i][1]);
            GL11.glVertex3f(vertices[i][0], vertices[i][1], vertices[i][2]);
        }
        GL11.glEnd();
    }

    private static final class CapeMotion {
        private static final Map<Integer, CapeMotionState> FALLBACK_STATES = new ConcurrentHashMap<>();

        final float verticalSwing;
        final float forwardSwing;
        final float sideSwing;

        private CapeMotion(float verticalSwing, float forwardSwing, float sideSwing) {
            this.verticalSwing = verticalSwing;
            this.forwardSwing = forwardSwing;
            this.sideSwing = sideSwing;
        }

        static CapeMotion calculate(AbstractClientPlayerEntity player, float tickDelta) {
            PlayerFields fields = PlayerFields.forClass(player.getClass());

            double previousChasingX;
            double previousChasingY;
            double previousChasingZ;
            double chasingX;
            double chasingY;
            double chasingZ;
            double previousX;
            double previousY;
            double previousZ;
            double x;
            double y;
            double z;
            float previousBodyYaw;
            float bodyYaw;

            if (fields.hasVanillaCapeFields()) {
                // Use the same values read by Minecraft 1.8.9 LayerCape.
                chasingX = fields.readDouble(fields.chasingX, player, 0.0D);
                chasingY = fields.readDouble(fields.chasingY, player, 0.0D);
                chasingZ = fields.readDouble(fields.chasingZ, player, 0.0D);
                previousChasingX = fields.readDouble(fields.previousChasingX, player, chasingX);
                previousChasingY = fields.readDouble(fields.previousChasingY, player, chasingY);
                previousChasingZ = fields.readDouble(fields.previousChasingZ, player, chasingZ);

                x = fields.readDouble(fields.x, player, 0.0D);
                y = fields.readDouble(fields.y, player, 0.0D);
                z = fields.readDouble(fields.z, player, 0.0D);
                previousX = fields.readDouble(fields.previousX, player, x);
                previousY = fields.readDouble(fields.previousY, player, y);
                previousZ = fields.readDouble(fields.previousZ, player, z);

                bodyYaw = fields.readFloat(fields.bodyYaw, player,
                        fields.readFloat(fields.yaw, player, 0.0F));
                previousBodyYaw = fields.readFloat(fields.previousBodyYaw, player, bodyYaw);
            } else {
                // Some Legacy Fabric/Yarn builds leave the old cape fields unmapped.
                // Keep the original 1.8.x smoothing (25% toward the player each tick)
                // rather than rendering a custom cape that remains permanently rigid.
                double[] position = fields.getPosition(player);
                float currentYaw = fields.readFloat(fields.bodyYaw, player,
                        fields.readFloat(fields.yaw, player, 0.0F));
                CapeMotionState state = FALLBACK_STATES.computeIfAbsent(
                        System.identityHashCode(player), ignored -> new CapeMotionState());
                state.update(position[0], position[1], position[2], currentYaw, System.nanoTime());

                previousChasingX = state.previousChasingX;
                previousChasingY = state.previousChasingY;
                previousChasingZ = state.previousChasingZ;
                chasingX = state.chasingX;
                chasingY = state.chasingY;
                chasingZ = state.chasingZ;
                previousX = state.previousX;
                previousY = state.previousY;
                previousZ = state.previousZ;
                x = state.x;
                y = state.y;
                z = state.z;
                previousBodyYaw = state.previousYaw;
                bodyYaw = state.yaw;
            }

            double relativeX = previousChasingX + (chasingX - previousChasingX) * tickDelta
                    - (previousX + (x - previousX) * tickDelta);
            double relativeY = previousChasingY + (chasingY - previousChasingY) * tickDelta
                    - (previousY + (y - previousY) * tickDelta);
            double relativeZ = previousChasingZ + (chasingZ - previousChasingZ) * tickDelta
                    - (previousZ + (z - previousZ) * tickDelta);

            float interpolatedBodyYaw = previousBodyYaw + (bodyYaw - previousBodyYaw) * tickDelta;
            double sinYaw = Math.sin(interpolatedBodyYaw * 0.017453292F);
            double minusCosYaw = -Math.cos(interpolatedBodyYaw * 0.017453292F);

            float vertical = clamp((float) relativeY * 10.0F, -6.0F, 32.0F);
            float forward = (float) (relativeX * sinYaw + relativeZ * minusCosYaw) * 100.0F;
            float side = (float) (relativeX * minusCosYaw - relativeZ * sinYaw) * 100.0F;
            if (forward < 0.0F) {
                forward = 0.0F;
            }

            float previousCameraYaw = fields.readFloat(fields.previousCameraYaw, player, 0.0F);
            float cameraYaw = fields.readFloat(fields.cameraYaw, player, previousCameraYaw);
            float cameraBob = previousCameraYaw + (cameraYaw - previousCameraYaw) * tickDelta;

            float previousWalk = fields.readFloat(fields.previousWalkDistance, player, 0.0F);
            float walk = fields.readFloat(fields.walkDistance, player, previousWalk);
            float walkDistance = previousWalk + (walk - previousWalk) * tickDelta;
            vertical += (float) Math.sin(walkDistance * 6.0F) * 32.0F * cameraBob;

            if (player.isSneaking()) {
                vertical += 25.0F;
            }

            return new CapeMotion(vertical, forward, side);
        }

        private static float clamp(float value, float min, float max) {
            return Math.max(min, Math.min(max, value));
        }
    }

    private static final class CapeMotionState {
        double previousX;
        double previousY;
        double previousZ;
        double x;
        double y;
        double z;
        double previousChasingX;
        double previousChasingY;
        double previousChasingZ;
        double chasingX;
        double chasingY;
        double chasingZ;
        float previousYaw;
        float yaw;
        long lastUpdateNanos;
        boolean initialized;

        synchronized void update(double x, double y, double z, float yaw, long now) {
            if (!initialized) {
                this.previousX = this.x = x;
                this.previousY = this.y = y;
                this.previousZ = this.z = z;
                this.previousChasingX = this.chasingX = x;
                this.previousChasingY = this.chasingY = y;
                this.previousChasingZ = this.chasingZ = z;
                this.previousYaw = this.yaw = yaw;
                this.lastUpdateNanos = now;
                this.initialized = true;
                return;
            }

            long elapsedTicks = (now - lastUpdateNanos) / 50_000_000L;
            if (elapsedTicks <= 0L) {
                return;
            }

            int steps = (int) Math.min(elapsedTicks, 20L);
            for (int i = 0; i < steps; i++) {
                previousX = this.x;
                previousY = this.y;
                previousZ = this.z;
                this.x = x;
                this.y = y;
                this.z = z;

                previousChasingX = chasingX;
                previousChasingY = chasingY;
                previousChasingZ = chasingZ;
                chasingX += (this.x - chasingX) * 0.25D;
                chasingY += (this.y - chasingY) * 0.25D;
                chasingZ += (this.z - chasingZ) * 0.25D;

                previousYaw = this.yaw;
                this.yaw = yaw;
            }
            lastUpdateNanos = now;
        }
    }

    /**
     * The old 1.8.x mappings do not consistently expose the cape interpolation
     * fields as named members. Resolve both named and SRG-era field names once,
     * while keeping the cape renderer compatible with Legacy Fabric mappings.
     */
    private static final class PlayerFields {
        private static final Map<Class<?>, PlayerFields> CACHE = new ConcurrentHashMap<>();
        private static volatile boolean warned;

        final Field previousChasingX;
        final Field previousChasingY;
        final Field previousChasingZ;
        final Field chasingX;
        final Field chasingY;
        final Field chasingZ;
        final Field previousX;
        final Field previousY;
        final Field previousZ;
        final Field x;
        final Field y;
        final Field z;
        final Field previousBodyYaw;
        final Field bodyYaw;
        final Field yaw;
        final Field previousCameraYaw;
        final Field cameraYaw;
        final Field previousWalkDistance;
        final Field walkDistance;

        private PlayerFields(Class<?> type) {
            previousChasingX = findField(type, "prevChasingPosX", "field_71091_bM");
            previousChasingY = findField(type, "prevChasingPosY", "field_71096_bN");
            previousChasingZ = findField(type, "prevChasingPosZ", "field_71097_bO");
            chasingX = findField(type, "chasingPosX", "field_71094_bP");
            chasingY = findField(type, "chasingPosY", "field_71095_bQ");
            chasingZ = findField(type, "chasingPosZ", "field_71085_bR");

            previousX = findField(type, "prevPosX", "field_70169_q", "prevX");
            previousY = findField(type, "prevPosY", "field_70167_r", "prevY");
            previousZ = findField(type, "prevPosZ", "field_70166_s", "prevZ");
            x = findField(type, "posX", "field_70165_t", "x");
            y = findField(type, "posY", "field_70163_u", "y");
            z = findField(type, "posZ", "field_70161_v", "z");

            previousBodyYaw = findField(type,
                    "prevRenderYawOffset", "field_70760_ar", "prevBodyYaw",
                    "prevRotationYaw", "prevYaw", "lastRenderYaw", "lastYaw");
            bodyYaw = findField(type, "renderYawOffset", "field_70761_aq", "bodyYaw", "renderYaw");
            yaw = findField(type, "rotationYaw", "field_70177_z", "yaw");
            previousCameraYaw = findField(type, "prevCameraYaw", "field_71107_bF");
            cameraYaw = findField(type, "cameraYaw", "field_71109_bG");
            previousWalkDistance = findField(type,
                    "prevDistanceWalkedModified", "field_70141_P", "prevStrideDistance");
            walkDistance = findField(type,
                    "distanceWalkedModified", "field_70140_Q", "strideDistance");

            if (!warned && (previousChasingX == null || previousChasingY == null
                    || previousChasingZ == null || chasingX == null || chasingY == null
                    || chasingZ == null)) {
                warned = true;
                LOGGER.warn("Some legacy cape motion fields could not be resolved on {}; cape swing may be reduced",
                        type.getName());
            }
        }

        static PlayerFields forClass(Class<?> type) {
            return CACHE.computeIfAbsent(type, PlayerFields::new);
        }

        boolean hasVanillaCapeFields() {
            return previousChasingX != null && previousChasingY != null && previousChasingZ != null
                    && chasingX != null && chasingY != null && chasingZ != null
                    && previousX != null && previousY != null && previousZ != null
                    && x != null && y != null && z != null
                    && previousBodyYaw != null && bodyYaw != null;
        }

        double[] getPosition(AbstractClientPlayerEntity player) {
            double currentX = readDouble(x, player, Double.NaN);
            double currentY = readDouble(y, player, Double.NaN);
            double currentZ = readDouble(z, player, Double.NaN);
            if (Double.isFinite(currentX) && Double.isFinite(currentY) && Double.isFinite(currentZ)) {
                return new double[]{currentX, currentY, currentZ};
            }

            Object box = player.getBoundingBox();
            if (box != null) {
                double minX = readDouble(findField(box.getClass(), "x1", "minX"), box, Double.NaN);
                double minY = readDouble(findField(box.getClass(), "y1", "minY"), box, Double.NaN);
                double minZ = readDouble(findField(box.getClass(), "z1", "minZ"), box, Double.NaN);
                double maxX = readDouble(findField(box.getClass(), "x2", "maxX"), box, Double.NaN);
                double maxZ = readDouble(findField(box.getClass(), "z2", "maxZ"), box, Double.NaN);
                if (Double.isFinite(minX) && Double.isFinite(minY) && Double.isFinite(minZ)
                        && Double.isFinite(maxX) && Double.isFinite(maxZ)) {
                    return new double[]{(minX + maxX) * 0.5D, minY, (minZ + maxZ) * 0.5D};
                }
            }

            return new double[]{0.0D, 0.0D, 0.0D};
        }

        double readDouble(Field field, Object instance, double fallback) {
            Object value = read(field, instance);
            return value instanceof Number number ? number.doubleValue() : fallback;
        }

        float readFloat(Field field, Object instance, float fallback) {
            Object value = read(field, instance);
            return value instanceof Number number ? number.floatValue() : fallback;
        }

        private static Object read(Field field, Object instance) {
            if (field == null) {
                return null;
            }
            try {
                return field.get(instance);
            } catch (IllegalAccessException ignored) {
                return null;
            }
        }

        private static Field findField(Class<?> type, String... names) {
            for (Class<?> current = type; current != null; current = current.getSuperclass()) {
                for (String name : names) {
                    try {
                        Field field = current.getDeclaredField(name);
                        if (field.trySetAccessible()) {
                            return field;
                        }
                    } catch (NoSuchFieldException ignored) {
                        // Try the next candidate in this class hierarchy.
                    }
                }
            }
            return null;
        }
    }
}
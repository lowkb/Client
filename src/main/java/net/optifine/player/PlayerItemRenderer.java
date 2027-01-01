package net.optifine.player;

import net.minecraft.client.network.AbstractClientPlayerEntity;
import net.minecraft.client.render.entity.model.PlayerEntityModel;
import net.minecraft.client.render.model.ModelPart;
import org.lwjgl.opengl.GL11;

final class PlayerItemRenderer {
    private static float textureWidth = 64.0F;
    private static float textureHeight = 32.0F;

    private PlayerItemRenderer() {
    }

    static void setTextureSize(int width, int height) {
        textureWidth = Math.max(1, width);
        textureHeight = Math.max(1, height);
    }

    static void render(PlayerItemParser.ModelNode root, PlayerEntityModel model,
                       AbstractClientPlayerEntity player, float scale) {
        GL11.glPushMatrix();
        try {
            if (player.isSneaking()) {
                GL11.glTranslatef(0.0F, 0.2F, 0.0F);
            }

            ModelPart anchor = getAnchor(model, root.attachTo);
            if (anchor != null) {
                // Equivalent to ModelRenderer.postRender(scale) in OptiFine 1.8.x.
                anchor.preRender(scale);
            }

            // In OptiFine, scale belongs to PlayerItemRenderer and is passed to the
            // complete root ModelRenderer. Child nodes inherit the resulting scale.
            renderNode(root, scale * root.scaleFactor);
        } finally {
            GL11.glPopMatrix();
        }
    }

    private static ModelPart getAnchor(PlayerEntityModel model, int attachTo) {
        return switch (attachTo) {
            case 0 -> model.body;
            case 1 -> model.head;
            case 2 -> model.leftArm;
            case 3 -> model.rightArm;
            case 4 -> model.leftLeg;
            case 5 -> model.rightLeg;
            // OptiFine's 1.8.x getAttachModel() returns null for cape.
            case 6 -> null;
            default -> null;
        };
    }

    private static void renderNode(PlayerItemParser.ModelNode node, float scale) {
        GL11.glPushMatrix();
        try {
            GL11.glTranslatef(node.pivot[0] * scale, node.pivot[1] * scale, node.pivot[2] * scale);
            rotate(node.rotation[2], node.rotation[1], node.rotation[0]);

            for (PlayerItemParser.ModelBox box : node.boxes) {
                renderBox(box, node, scale);
            }
            for (PlayerItemParser.ModelSprite sprite : node.sprites) {
                renderSprite(sprite, node, scale);
            }
            for (PlayerItemParser.ModelNode child : node.children) {
                renderNode(child, scale);
            }
        } finally {
            GL11.glPopMatrix();
        }
    }

    private static void rotate(float roll, float yaw, float pitch) {
        if (roll != 0.0F) {
            GL11.glRotatef((float) Math.toDegrees(roll), 0.0F, 0.0F, 1.0F);
        }
        if (yaw != 0.0F) {
            GL11.glRotatef((float) Math.toDegrees(yaw), 0.0F, 1.0F, 0.0F);
        }
        if (pitch != 0.0F) {
            GL11.glRotatef((float) Math.toDegrees(pitch), 1.0F, 0.0F, 0.0F);
        }
    }

    private static void renderBox(PlayerItemParser.ModelBox box, PlayerItemParser.ModelNode node, float scale) {
        // ModelBox mirrors its X bounds and reverses every TexturedQuad
        // when ModelRenderer.mirror is enabled by mirrorTexture="u".
        float x1 = (node.mirrorU
                ? box.x + box.width + box.sizeAddX
                : box.x - box.sizeAddX) * scale;
        float y1 = (box.y - box.sizeAddY) * scale;
        float z1 = (box.z - box.sizeAddZ) * scale;
        float x2 = (node.mirrorU
                ? box.x - box.sizeAddX
                : box.x + box.width + box.sizeAddX) * scale;
        float y2 = (box.y + box.height + box.sizeAddY) * scale;
        float z2 = (box.z + box.depth + box.sizeAddZ) * scale;

        float u = box.u;
        float v = box.v;
        float w = box.width;
        float h = box.height;
        float d = box.depth;

        // Same six atlas rectangles used by Minecraft 1.8.x ModelBox.
        float[][] uv = {
                {u + d, v, u + d + w, v + d},
                {u + d + w, v + d, u + d + w + w, v},
                {u + d, v + d, u + d + w, v + d + h},
                {u + d + w + d, v + d, u + d + w + d + w, v + d + h},
                {u, v + d, u + d + d, v + d + h},
                {u + d + w + d, v + d, u + d + w + d + d, v + d + h}
        };

        drawFace(box, node, 0,
                new float[][]{{x2, y1, z2}, {x1, y1, z2}, {x1, y1, z1}, {x2, y1, z1}},
                uv[0], 0.0F, -1.0F, 0.0F);
        drawFace(box, node, 1,
                new float[][]{{x2, y2, z1}, {x1, y2, z1}, {x1, y2, z2}, {x2, y2, z2}},
                uv[1], 0.0F, 1.0F, 0.0F);
        drawFace(box, node, 2,
                new float[][]{{x2, y1, z1}, {x1, y1, z1}, {x1, y2, z1}, {x2, y2, z1}},
                uv[2], 0.0F, 0.0F, -1.0F);
        drawFace(box, node, 3,
                new float[][]{{x1, y1, z2}, {x2, y1, z2}, {x2, y2, z2}, {x1, y2, z2}},
                uv[3], 0.0F, 0.0F, 1.0F);
        drawFace(box, node, 4,
                new float[][]{{x1, y1, z1}, {x1, y1, z2}, {x1, y2, z2}, {x1, y2, z1}},
                uv[4], -1.0F, 0.0F, 0.0F);
        drawFace(box, node, 5,
                new float[][]{{x2, y1, z2}, {x2, y1, z1}, {x2, y2, z1}, {x2, y2, z2}},
                uv[5], 1.0F, 0.0F, 0.0F);
    }

    private static void drawFace(PlayerItemParser.ModelBox box, PlayerItemParser.ModelNode node,
                                 int face, float[][] vertices, float[] uv,
                                 float nx, float ny, float nz) {
        float u0 = uv[0];
        float v0 = uv[1];
        float u1 = uv[2];
        float v1 = uv[3];

        if (box.faceUv[face] != null) {
            int[] faceUv = box.faceUv[face];
            u0 = faceUv[0];
            v0 = faceUv[1];
            u1 = faceUv[2];
            v1 = faceUv[3];
        }
        float texV0 = node.mirrorV ? v1 : v0;
        float texV1 = node.mirrorV ? v0 : v1;
        float[][] tex = {
                {u1 / textureWidth, texV0 / textureHeight},
                {u0 / textureWidth, texV0 / textureHeight},
                {u0 / textureWidth, texV1 / textureHeight},
                {u1 / textureWidth, texV1 / textureHeight}
        };

        // ModelBox.flipFace() reverses both vertex/UV pairs and therefore
        // reverses the computed face normal. mirrorV is only used by ModelSprite.
        if (node.mirrorU) {
            float[][] reversedVertices = {
                    vertices[3], vertices[2], vertices[1], vertices[0]
            };
            float[][] reversedTex = {
                    tex[3], tex[2], tex[1], tex[0]
            };
            drawQuad(reversedVertices, reversedTex, -nx, ny, nz);
        } else {
            drawQuad(vertices, tex, nx, ny, nz);
        }
    }

    /**
     * Port of OptiFine 1.8.x ModelSprite/ModelRenderer.addSprite.
     * The front, back and four extruded sides are emitted separately so that
     * the side UVs do not bleed across neighboring pixels.
     */
    private static void renderSprite(PlayerItemParser.ModelSprite sprite,
                                     PlayerItemParser.ModelNode node, float scale) {
        if (sprite.width <= 0 || sprite.height <= 0) {
            return;
        }

        float minU = sprite.u / textureWidth;
        float minV = sprite.v / textureHeight;
        float maxU = (sprite.u + sprite.width) / textureWidth;
        float maxV = (sprite.v + sprite.height) / textureHeight;

        if (node.mirrorU) {
            float swap = minU;
            minU = maxU;
            maxU = swap;
        }
        if (node.mirrorV) {
            float swap = minV;
            minV = maxV;
            maxV = swap;
        }

        float deltaU = maxU - minU;
        float deltaV = maxV - minV;
        float dimX = Math.abs(deltaU) * (textureWidth / 16.0F);
        float dimY = Math.abs(deltaV) * (textureHeight / 16.0F);
        float depth = Math.max(6.25E-4F, scale * sprite.depth);
        float halfU = 0.5F * deltaU / sprite.width;
        float halfV = 0.5F * deltaV / sprite.height;

        GL11.glPushMatrix();
        try {
            GL11.glTranslatef(sprite.x * scale, sprite.y * scale, sprite.z * scale);

            // Front face.
            drawQuad(
                    new float[][]{
                            {0.0F, 0.0F, 0.0F},
                            {dimX, 0.0F, 0.0F},
                            {dimX, dimY, 0.0F},
                            {0.0F, dimY, 0.0F}
                    },
                    new float[][]{
                            {minU, minV}, {maxU, minV}, {maxU, maxV}, {minU, maxV}
                    },
                    0.0F, 0.0F, -1.0F
            );

            // Back face.
            drawQuad(
                    new float[][]{
                            {0.0F, dimY, depth},
                            {dimX, dimY, depth},
                            {dimX, 0.0F, depth},
                            {0.0F, 0.0F, depth}
                    },
                    new float[][]{
                            {minU, maxV}, {maxU, maxV}, {maxU, minV}, {minU, minV}
                    },
                    0.0F, 0.0F, 1.0F
            );

            // Left and right sides. One quad per source texture column.
            for (int i = 0; i < sprite.width; i++) {
                float fraction = i / (float) sprite.width;
                float x = fraction * dimX;
                float nextX = (fraction + 1.0F / sprite.width) * dimX;
                float u = minU + deltaU * fraction + halfU;

                drawQuad(
                        new float[][]{
                                {x, 0.0F, depth}, {x, 0.0F, 0.0F},
                                {x, dimY, 0.0F}, {x, dimY, depth}
                        },
                        new float[][]{
                                {u, minV}, {u, minV}, {u, maxV}, {u, maxV}
                        },
                        -1.0F, 0.0F, 0.0F
                );

                drawQuad(
                        new float[][]{
                                {nextX, dimY, depth}, {nextX, dimY, 0.0F},
                                {nextX, 0.0F, 0.0F}, {nextX, 0.0F, depth}
                        },
                        new float[][]{
                                {u, maxV}, {u, maxV}, {u, minV}, {u, minV}
                        },
                        1.0F, 0.0F, 0.0F
                );
            }

            // Top and bottom sides. One quad per source texture row.
            for (int i = 0; i < sprite.height; i++) {
                float fraction = i / (float) sprite.height;
                float nextY = (fraction + 1.0F / sprite.height) * dimY;
                float y = fraction * dimY;
                float v = minV + deltaV * fraction + halfV;

                drawQuad(
                        new float[][]{
                                {0.0F, nextY, 0.0F}, {dimX, nextY, 0.0F},
                                {dimX, nextY, depth}, {0.0F, nextY, depth}
                        },
                        new float[][]{
                                {minU, v}, {maxU, v}, {maxU, v}, {minU, v}
                        },
                        0.0F, 1.0F, 0.0F
                );

                drawQuad(
                        new float[][]{
                                {dimX, y, 0.0F}, {0.0F, y, 0.0F},
                                {0.0F, y, depth}, {dimX, y, depth}
                        },
                        new float[][]{
                                {maxU, v}, {minU, v}, {minU, v}, {maxU, v}
                        },
                        0.0F, -1.0F, 0.0F
                );
            }
        } finally {
            GL11.glPopMatrix();
        }
    }

    private static void drawQuad(float[][] vertices, float[][] tex, float nx, float ny, float nz) {
        GL11.glBegin(GL11.GL_QUADS);
        GL11.glNormal3f(nx, ny, nz);
        for (int i = 0; i < 4; i++) {
            GL11.glTexCoord2f(tex[i][0], tex[i][1]);
            GL11.glVertex3f(vertices[i][0], vertices[i][1], vertices[i][2]);
        }
        GL11.glEnd();
    }
}
package net.optifine.player;

import me.adam.client.mixins.BipedModelAccessor;
import me.adam.client.mixins.ModelPartAccessor;

import net.minecraft.client.model.ModelPart;
import net.minecraft.client.render.entity.model.PlayerEntityModel;
import net.minecraft.client.network.AbstractClientPlayerEntity;

import org.lwjgl.opengl.GL11;

final class PlayerItemRenderer {
    private static float textureWidth = 64.0F;
    private static float textureHeight = 32.0F;

    private PlayerItemRenderer() {}

    static void setTextureSize(int width, int height) {
        textureWidth = Math.max(1, width);
        textureHeight = Math.max(1, height);
    }

    static void render(PlayerItemParser.ModelNode root, PlayerEntityModel model,
                       AbstractClientPlayerEntity player, float scale) {
        GL11.glPushMatrix();
        try {
            if (player.isSneaking()) GL11.glTranslatef(0.0F, 0.2F, 0.0F);
            ModelPart anchor = getAnchor(model, root.attachTo);
            if (anchor != null) applyPartTransform(anchor, scale);
            renderNode(root, scale);
        } finally {
            GL11.glPopMatrix();
        }
    }

    private static ModelPart getAnchor(PlayerEntityModel model, int attachTo) {
        if (attachTo == 6) return null;
        BipedModelAccessor access = (BipedModelAccessor) (Object) model;
        return switch (attachTo) {
            case 0 -> access.client$getBody();
            case 1 -> access.client$getHead();
            case 2 -> access.client$getLeftArm();
            case 3 -> access.client$getRightArm();
            case 4 -> access.client$getLeftLeg();
            case 5 -> access.client$getRightLeg();
            default -> null;
        };
    }

    private static void applyPartTransform(ModelPart part, float scale) {
        ModelPartAccessor access = (ModelPartAccessor) (Object) part;
        GL11.glTranslatef(access.client$getPivotX() * scale,
                access.client$getPivotY() * scale,
                access.client$getPivotZ() * scale);
        rotate(access.client$getRoll(), access.client$getYaw(), access.client$getPitch());
    }

    private static void renderNode(PlayerItemParser.ModelNode node, float scale) {
        GL11.glPushMatrix();
        try {
            GL11.glTranslatef(node.pivot[0] * scale, node.pivot[1] * scale, node.pivot[2] * scale);
            rotate(node.rotation[2], node.rotation[1], node.rotation[0]);
            GL11.glScalef(node.scale[0], node.scale[1], node.scale[2]);
            for (PlayerItemParser.ModelBox box : node.boxes) renderBox(box, node, scale);
            for (PlayerItemParser.ModelNode child : node.children) renderNode(child, scale);
        } finally {
            GL11.glPopMatrix();
        }
    }

    private static void rotate(float roll, float yaw, float pitch) {
        if (roll != 0.0F) GL11.glRotatef((float) Math.toDegrees(roll), 0.0F, 0.0F, 1.0F);
        if (yaw != 0.0F) GL11.glRotatef((float) Math.toDegrees(yaw), 0.0F, 1.0F, 0.0F);
        if (pitch != 0.0F) GL11.glRotatef((float) Math.toDegrees(pitch), 1.0F, 0.0F, 0.0F);
    }

    private static void renderBox(PlayerItemParser.ModelBox box, PlayerItemParser.ModelNode node, float scale) {
        float x1 = (box.x - box.sizeAdd) * scale;
        float y1 = (box.y - box.sizeAdd) * scale;
        float z1 = (box.z - box.sizeAdd) * scale;
        float x2 = (box.x + box.width + box.sizeAdd) * scale;
        float y2 = (box.y + box.height + box.sizeAdd) * scale;
        float z2 = (box.z + box.depth + box.sizeAdd) * scale;

        float u = box.u, v = box.v;
        float w = box.width, h = box.height, d = box.depth;
        // UV rectangles in the same order as ModelBox's down/up/north/south/west/east quads.
        float[][] uv = {
                {u + d, v, u + d + w, v + d},
                {u + d + w, v + d, u + d + w + w, v},
                {u + d, v + d, u + d + w, v + d + h},
                {u + d + w + d, v + d, u + d + w + d + w, v + d + h},
                {u, v + d, u + d + d, v + d + h},
                {u + d + w + d, v + d, u + d + w + d + d, v + d + h}
        };

        // Keep the vertex order used by ModelBox/TexturedQuad in vanilla 1.8.9.
        drawFace(box, node, 0, new float[][]{{x2,y1,z2},{x1,y1,z2},{x1,y1,z1},{x2,y1,z1}}, uv[0], 0,-1,0);
        drawFace(box, node, 1, new float[][]{{x2,y2,z1},{x1,y2,z1},{x1,y2,z2},{x2,y2,z2}}, uv[1], 0,1,0);
        drawFace(box, node, 2, new float[][]{{x2,y1,z1},{x1,y1,z1},{x1,y2,z1},{x2,y2,z1}}, uv[2], 0,0,-1);
        drawFace(box, node, 3, new float[][]{{x1,y1,z2},{x2,y1,z2},{x2,y2,z2},{x1,y2,z2}}, uv[3], 0,0,1);
        drawFace(box, node, 4, new float[][]{{x1,y1,z1},{x1,y1,z2},{x1,y2,z2},{x1,y2,z1}}, uv[4], -1,0,0);
        drawFace(box, node, 5, new float[][]{{x2,y1,z2},{x2,y1,z1},{x2,y2,z1},{x2,y2,z2}}, uv[5], 1,0,0);
    }

    private static void drawFace(PlayerItemParser.ModelBox box, PlayerItemParser.ModelNode node,
                                 int face, float[][] vertices, float[] uv, float nx, float ny, float nz) {
        float u0 = uv[0], v0 = uv[1], u1 = uv[2], v1 = uv[3];
        if (box.faceUv[face] != null) {
            int[] faceUv = box.faceUv[face];
            u0 = faceUv[0]; v0 = faceUv[1]; u1 = faceUv[2]; v1 = faceUv[3];
        }
        if (node.mirrorU) { float swap = u0; u0 = u1; u1 = swap; }
        if (node.mirrorV) { float swap = v0; v0 = v1; v1 = swap; }

        // TexturedQuad assigns (U2,V1), (U1,V1), (U1,V2), (U2,V2).
        float[][] tex = {
                {u1 / textureWidth, v0 / textureHeight},
                {u0 / textureWidth, v0 / textureHeight},
                {u0 / textureWidth, v1 / textureHeight},
                {u1 / textureWidth, v1 / textureHeight}
        };
        GL11.glBegin(GL11.GL_QUADS);
        GL11.glNormal3f(nx, ny, nz);
        for (int i = 0; i < 4; i++) {
            GL11.glTexCoord2f(tex[i][0], tex[i][1]);
            GL11.glVertex3f(vertices[i][0], vertices[i][1], vertices[i][2]);
        }
        GL11.glEnd();
    }
}

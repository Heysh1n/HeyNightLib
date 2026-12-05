package com.hs1n.heynightlib.client;

import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;

public final class HudDrawHelper {
    private HudDrawHelper() {}

    public static void drawTexture(GuiGraphics graphics, ResourceLocation texture, int x, int y, int width, int height) {
        drawTexture(graphics, texture, x, y, 0.0f, 0.0f, width, height, width, height);
    }

    public static void drawTexture(GuiGraphics graphics, ResourceLocation texture, int x, int y,
                                   float u, float v, int width, int height, int textureWidth, int textureHeight) {
        graphics.blit(texture, x, y, u, v, width, height, textureWidth, textureHeight);
    }

    public static void drawTextureTinted(GuiGraphics graphics, ResourceLocation texture, int x, int y,
                                         float u, float v, int width, int height, int textureWidth, int textureHeight, int argbColor) {
        float a = ((argbColor >>> 24) & 0xFF) / 255.0f;
        float r = ((argbColor >>> 16) & 0xFF) / 255.0f;
        float g = ((argbColor >>> 8) & 0xFF) / 255.0f;
        float b = (argbColor & 0xFF) / 255.0f;
        graphics.setColor(r, g, b, a);
        graphics.blit(texture, x, y, u, v, width, height, textureWidth, textureHeight);
        graphics.setColor(1.0f, 1.0f, 1.0f, 1.0f);
    }

    public static void drawProgressBar(GuiGraphics graphics, int x, int y, int width, int height,
                                       float progress, int backgroundColor, int fillColor) {
        float clamped = Mth.clamp(progress, 0.0f, 1.0f);
        graphics.fill(x, y, x + width, y + height, backgroundColor);
        int filledWidth = Math.round(width * clamped);
        if (filledWidth > 0) {
            graphics.fill(x, y, x + filledWidth, y + height, fillColor);
        }
    }

    public static void drawProgressBar(GuiGraphics graphics, int x, int y, int width, int height,
                                       float progress, int backgroundColor, int fillColor, int borderColor) {
        graphics.fill(x - 1, y - 1, x + width + 1, y + height + 1, borderColor);
        drawProgressBar(graphics, x, y, width, height, progress, backgroundColor, fillColor);
    }

    public static void drawTexturedProgressBar(GuiGraphics graphics, ResourceLocation backgroundTexture,
                                               ResourceLocation fillTexture, int x, int y, int width, int height, float progress) {
        float clamped = Mth.clamp(progress, 0.0f, 1.0f);
        drawTexture(graphics, backgroundTexture, x, y, width, height);
        int filledWidth = Math.round(width * clamped);
        if (filledWidth > 0) {
            drawTexture(graphics, fillTexture, x, y, 0.0f, 0.0f, filledWidth, height, width, height);
        }
    }

    public static void drawPanel(GuiGraphics graphics, int x, int y, int width, int height,
                                 int backgroundColor, int borderColor) {
        graphics.fill(x, y, x + width, y + height, backgroundColor);
        graphics.renderOutline(x, y, width, height, borderColor);
    }

    public static void fillCircle(GuiGraphics graphics, int cx, int cy, int radius, int color) {
        if (radius <= 0 || ((color >>> 24) & 0xFF) == 0) return;
        double r2 = (radius + 0.25) * (radius + 0.25);
        for (int dy = -radius; dy <= radius; dy++) {
            double rem = r2 - dy * dy;
            if (rem < 0.0) continue;
            int dx = (int) Math.floor(Math.sqrt(rem));
            graphics.fill(cx - dx, cy + dy, cx + dx + 1, cy + dy + 1, color);
        }
    }

    public static void drawCircleOutline(GuiGraphics graphics, int cx, int cy, int radius, int thickness, int color) {
        if (radius <= 0 || thickness <= 0 || ((color >>> 24) & 0xFF) == 0) return;
        int rIn = Math.max(0, radius - thickness);
        if (rIn == 0) {
            fillCircle(graphics, cx, cy, radius, color);
            return;
        }
        double rOut2 = (radius + 0.25) * (radius + 0.25);
        double rIn2 = (rIn - 0.15) * (rIn - 0.15);
        for (int dy = -radius; dy <= radius; dy++) {
            double remOut = rOut2 - dy * dy;
            if (remOut < 0.0) continue;
            int outDx = (int) Math.floor(Math.sqrt(remOut));
            double remIn = rIn2 - dy * dy;
            if (remIn <= 0.0) {
                graphics.fill(cx - outDx, cy + dy, cx + outDx + 1, cy + dy + 1, color);
            } else {
                int inDx = (int) Math.floor(Math.sqrt(remIn));
                if (outDx >= inDx) {
                    graphics.fill(cx - outDx, cy + dy, cx - inDx, cy + dy + 1, color);
                    graphics.fill(cx + inDx + 1, cy + dy, cx + outDx + 1, cy + dy + 1, color);
                }
            }
        }
    }

    public static int withAlpha(int argb, float alpha01) {
        int a = Math.max(0, Math.min(255, Math.round(alpha01 * 255.0f)));
        return (a << 24) | (argb & 0x00FFFFFF);
    }
}

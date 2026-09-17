package com.vctmedia.render;

import com.vctmedia.util.TextOrchestrator;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.font.TextRenderer;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gl.RenderPipelines; // NUEVO IMPORT (igual que en viciontguis)
import net.minecraft.client.render.RenderTickCounter;
import net.minecraft.client.util.Window;
import net.minecraft.text.MutableText;
import net.minecraft.text.Style;
import net.minecraft.text.Text;

public class TextOverlayRenderer {
    private static final float TEXT_SCALE = 2.4f;

    public static int calculatePulsateColor(int baseColor, long now, int charIndex) {
        long offset = charIndex * 80L;
        long time = Math.max(0, now - offset);

        float cycle = (time % 1500L) / 1500.0f;

        float wave = (float) Math.sin(cycle * Math.PI);
        float intensity = (float) Math.pow(wave, 6);

        int r1 = (baseColor >> 16) & 0xFF;
        int g1 = (baseColor >> 8) & 0xFF;
        int b1 = baseColor & 0xFF;

        int r2 = 230;
        int g2 = 230;
        int b2 = 230;

        int r = (int) (r1 + (r2 - r1) * intensity);
        int g = (int) (g1 + (g2 - g1) * intensity);
        int b = (int) (b1 + (b2 - b1) * intensity);

        return (r << 16) | (g << 8) | b;
    }

    private static boolean isSlide(String animation) {
        return animation.equals("izquierda") || animation.equals("derecha")
                || animation.equals("arriba") || animation.equals("abajo");
    }

    private static float clamp01(float v) {
        return Math.max(0.0f, Math.min(1.0f, v));
    }

    public static void render(DrawContext context, RenderTickCounter tickCounter) {
        var texts = TextOrchestrator.getActiveTexts();
        if (texts.isEmpty()) return;

        long now = System.currentTimeMillis();
        for (TextOrchestrator.TextData data : texts) {
            renderData(context, data, now, -1, -1);
        }
    }

    public static void renderData(DrawContext context, TextOrchestrator.TextData data, long now, float overrideX, float overrideY) {
        MinecraftClient client = MinecraftClient.getInstance();
        Window window = client.getWindow();
        TextRenderer textRenderer = client.textRenderer;

        float guiScale = (float) window.getScaleFactor();
        int screenWidthPx = window.getFramebufferWidth();
        int screenHeightPx = window.getFramebufferHeight();

        long elapsed = now - data.startTime;
        long timeLeft = data.endTime - now;

        boolean isPreview = overrideX != -1 && overrideY != -1;
        if (isPreview) {
            elapsed = 5000;
            timeLeft = 5000;
        }

        if (timeLeft <= 0 || elapsed < 0) return;

        float alphaFactor = 1.0f;
        float slideProgress = 1.0f;

        // entryLocked = el texto fue editado despues de entrar: su animacion de entrada
        // ya no se vuelve a reproducir, solo cuenta la de salida.
        boolean entryDone = data.entryLocked || isPreview;

        if (data.animation.equals("default")) {
            alphaFactor = clamp01(timeLeft / 500.0f);
        } else if (data.animation.equals("fade")) {
            float animIn = entryDone ? 1.0f : clamp01(elapsed / 1000.0f);
            float animOut = clamp01(timeLeft / 1000.0f);
            alphaFactor = Math.min(animIn, animOut);
        } else if (isSlide(data.animation)) {
            float animIn = entryDone ? 1.0f : clamp01(elapsed / 600.0f);
            float animOut = clamp01(timeLeft / 500.0f);

            if (animIn < 1.0f) {
                float t = animIn;
                slideProgress = 1.0f + 1.8f * (float) Math.pow(t - 1.0f, 3) + 1.2f * (float) Math.pow(t - 1.0f, 2);
            } else if (animOut < 1.0f) {
                float t = animOut;
                slideProgress = t * t * t;
            }
            alphaFactor = Math.min(animIn * 4.0f, animOut * 4.0f);
        }

        alphaFactor = clamp01(alphaFactor);
        if (alphaFactor <= 0.01f) return;

        context.getMatrices().pushMatrix();
        context.getMatrices().scale(1.0f / guiScale, 1.0f / guiScale);

        float renderScale = screenHeightPx / 1080.0f;
        float baseScale = TEXT_SCALE;
        if (data.globalSize != 0) {
            baseScale += data.globalSize * 0.15f;
        }
        float finalScale = renderScale * Math.max(0.1f, baseScale);
        context.getMatrices().scale(finalScale, finalScale);

        float virtualScreenWidth = screenWidthPx / finalScale;
        float virtualScreenHeight = screenHeightPx / finalScale;

        float maxLineWidth = 0;
        float totalHeight = 0;
        int padding = 12;
        int lineSpacing = 4;
        float spaceWidth = textRenderer.getWidth(" ");

        for (TextOrchestrator.TextLine line : data.lines) {
            float lineWidth = 0;
            float lineMaxHeight = textRenderer.fontHeight;

            for (int i = 0; i < line.segments.size(); i++) {
                TextOrchestrator.TextSegment seg = line.segments.get(i);
                float segScale = 1.0f + (seg.scale * 0.01f);

                lineWidth += seg.spacesBefore * spaceWidth * segScale;
                lineWidth += textRenderer.getWidth(seg.baseText) * segScale;
                if (textRenderer.fontHeight * segScale > lineMaxHeight) {
                    lineMaxHeight = textRenderer.fontHeight * segScale;
                }
            }
            line.width = lineWidth;
            line.height = lineMaxHeight;
            if (lineWidth > maxLineWidth) maxLineWidth = lineWidth;
            totalHeight += lineMaxHeight + lineSpacing;
        }
        totalHeight -= lineSpacing;

        float boxWidth = maxLineWidth + (padding * 2);
        float boxHeight = totalHeight + (padding * 2);

        float x, y;
        int margin = 5;

        if (isPreview) {
            x = overrideX;
            y = overrideY;
        } else {
            // Los 9 puntos cardinales. TextOrchestrator.normalizePos() ya resolvio los alias.
            float centerX = (virtualScreenWidth - boxWidth) / 2.0f;
            float centerY = (virtualScreenHeight - boxHeight) / 2.0f;
            float rightX = virtualScreenWidth - boxWidth - margin;
            float bottomY = virtualScreenHeight - boxHeight - margin;

            switch (data.pos) {
                case "topleft":      x = margin;  y = margin;  break;
                case "topcenter":    x = centerX; y = margin;  break;
                case "topright":     x = rightX;  y = margin;  break;
                case "left":         x = margin;  y = centerY; break;
                case "center":       x = centerX; y = centerY; break;
                case "right":        x = rightX;  y = centerY; break;
                case "bottomleft":   x = margin;  y = bottomY; break;
                case "bottomcenter": x = centerX; y = bottomY; break;
                case "bottomright":  x = rightX;  y = bottomY; break;
                default:
                    // Porcentaje libre "x,y" respecto al centro de la caja.
                    x = centerX;
                    y = centerY;
                    if (data.pos.contains(",")) {
                        String[] parts = data.pos.split(",");
                        try {
                            float percentX = Float.parseFloat(parts[0].trim());
                            float percentY = Float.parseFloat(parts[1].trim());
                            x = virtualScreenWidth * (percentX / 100.0f) - (boxWidth / 2.0f);
                            y = virtualScreenHeight * (percentY / 100.0f) - (boxHeight / 2.0f);
                        } catch (NumberFormatException ignored) {}
                    }
                    break;
            }
        }

        float offsetX = 0;
        float offsetY = 0;

        if (data.animation.equals("izquierda")) {
            offsetX = -(x + boxWidth + 50) * (1.0f - slideProgress);
        } else if (data.animation.equals("derecha")) {
            offsetX = (virtualScreenWidth - x + 50) * (1.0f - slideProgress);
        } else if (data.animation.equals("arriba")) {
            offsetY = -(y + boxHeight + 50) * (1.0f - slideProgress);
        } else if (data.animation.equals("abajo")) {
            offsetY = (virtualScreenHeight - y + 50) * (1.0f - slideProgress);
        }

        context.getMatrices().translate(x + offsetX, y + offsetY);

        // LÓGICA CORREGIDA PARA 1.21.1+ (RenderPipelines + Opacidad ARGB)
        if (data.bgTexture != null) {
            // Empaquetamos el alpha con color blanco para pasarlo como último argumento
            int textureAlpha = (int)(255 * alphaFactor);
            int textureColor = (textureAlpha << 24) | 0xFFFFFF;

            // Usamos RenderPipelines.GUI_TEXTURED y el color al final, tal cual funciona en tu ViciontGuis
            context.drawTexture(RenderPipelines.GUI_TEXTURED, data.bgTexture, 0, 0, 0.0f, 0.0f, (int)boxWidth, (int)boxHeight, (int)boxWidth, (int)boxHeight, textureColor);
        } else if (!data.isTransparent) {
            int bgAlpha = (int)(140 * alphaFactor);
            int bgColorFinal = (bgAlpha << 24) | (data.bgColor & 0xFFFFFF);
            context.fill(0, 0, (int)boxWidth, (int)boxHeight, bgColorFinal);
        }

        int textAlpha = (int)(255 * alphaFactor);
        int textColorBase = (textAlpha << 24) | 0xFFFFFF;

        float currentY = padding;
        for (TextOrchestrator.TextLine line : data.lines) {
            float startX = padding;
            float extraGap = 0;

            if (line.alignment.equals("center")) {
                startX = padding + (maxLineWidth - line.width) / 2.0f;
            } else if (line.alignment.equals("right")) {
                startX = padding + (maxLineWidth - line.width);
            } else if (line.alignment.equals("justify") && line.segments.size() > 1) {
                extraGap = (maxLineWidth - line.width) / (line.segments.size() - 1);
            }

            float currentX = startX;
            for (int i = 0; i < line.segments.size(); i++) {
                TextOrchestrator.TextSegment seg = line.segments.get(i);
                float segScale = 1.0f + (seg.scale * 0.01f);

                currentX += seg.spacesBefore * spaceWidth * segScale;

                context.getMatrices().pushMatrix();
                float yOffset = currentY + (line.height - (textRenderer.fontHeight * segScale)) / 2.0f;
                context.getMatrices().translate(currentX, yOffset);
                context.getMatrices().scale(segScale, segScale);

                MutableText frameText = Text.empty();
                int charIndex = 0;

                for (TextOrchestrator.AtomicText atom : seg.atoms) {
                    if (atom.pulsate) {
                        for (int c = 0; c < atom.text.length(); c++) {
                            int renderColor = calculatePulsateColor(atom.color, now, charIndex);
                            Style style = Style.EMPTY.withColor(renderColor)
                                    .withBold(atom.bold).withItalic(atom.italic)
                                    .withUnderline(atom.underline).withStrikethrough(atom.strike)
                                    .withObfuscated(atom.obfuscated);
                            frameText.append(Text.literal(String.valueOf(atom.text.charAt(c))).setStyle(style));
                            charIndex++;
                        }
                    } else {
                        Style style = Style.EMPTY.withColor(atom.color)
                                .withBold(atom.bold).withItalic(atom.italic)
                                .withUnderline(atom.underline).withStrikethrough(atom.strike)
                                .withObfuscated(atom.obfuscated);
                        frameText.append(Text.literal(atom.text).setStyle(style));
                        charIndex += atom.text.length();
                    }
                }

                context.drawTextWithShadow(textRenderer, frameText, 0, 0, textColorBase);
                context.getMatrices().popMatrix();

                currentX += textRenderer.getWidth(seg.baseText) * segScale;
                if (i < line.segments.size() - 1) {
                    currentX += extraGap;
                }
            }
            currentY += line.height + lineSpacing;
        }
        context.getMatrices().popMatrix();
    }
}
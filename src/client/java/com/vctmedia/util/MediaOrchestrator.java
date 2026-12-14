package com.vctmedia.util;

import com.vctmedia.render.AbstractMedia;
import com.vctmedia.render.ImageMedia;
import com.vctmedia.render.VideoMedia;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.MinecraftClient;
import net.minecraft.text.Text;

import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

public class MediaOrchestrator {
    private static final List<AbstractMedia> activeMedias = new CopyOnWriteArrayList<>();

    public static void process(String url, String soundId, long duration, int size, String pos, int opacity, boolean isOverlay, boolean useFade) {
        process(url, soundId, duration, size, pos, opacity, isOverlay, useFade, 0, 0);
    }

    /**
     * @param fadeInTicks  ticks que tarda en aparecer (20 = 1 s). 0 = aparece de golpe.
     * @param fadeOutTicks ticks que tarda en desaparecer al final. 0 = desaparece de golpe.
     */
    public static void process(String url, String soundId, long duration, int size, String pos, int opacity, boolean isOverlay, boolean useFade, int fadeInTicks, int fadeOutTicks) {
        String lower = url.toLowerCase();

        boolean isImage = lower.endsWith(".png") || lower.endsWith(".jpg") || lower.endsWith(".jpeg") || lower.endsWith(".gif");

        boolean hasVideoActive = activeMedias.stream().anyMatch(m -> m instanceof VideoMedia);
        if (!hasVideoActive && isImage) {
            VolumeManager.setVolume(70);
        }

        if (!isOverlay) {
            for (AbstractMedia m : activeMedias) {
                if (!m.isOverlay) {
                    m.stopGracefully();
                }
            }
        }

        if (useFade && size <= 0) {
            FadeManager.startFade(duration);
        }

        AbstractMedia media;
        if (isImage) {
            media = new ImageMedia(url, soundId, duration, size, pos, opacity, isOverlay, useFade);
        } else {
            media = new VideoMedia(url, soundId, duration, size, pos, opacity, isOverlay, useFade);
        }

        // Los GIF no usan el fundido por ticks: se quedan con su logica de siempre.
        if (!lower.endsWith(".gif")) {
            media.setTickFade(fadeInTicks, fadeOutTicks);
        }

        activeMedias.add(media);
        media.loadAsync();
    }

    public static void edit(String name, long duration, int size, String pos, int opacity, boolean overlay) {
        for (AbstractMedia m : activeMedias) {
            if (m.url.contains(name)) {
                m.size = size; m.pos = pos; m.opacity = opacity; m.isOverlay = overlay;
                m.updateLoopLogic(duration);
            }
        }
    }

    public static void stopAll() {
        for (AbstractMedia m : activeMedias) {
            m.stopGracefully();
        }
    }

    public static void stopSpecific(String name) {
        for (AbstractMedia m : activeMedias) {
            if (m.url.contains(name)) {
                m.stopGracefully();
            }
        }
    }

    public static List<AbstractMedia> getActiveList() {
        activeMedias.removeIf(m -> {
            if (m.isExpired()) {
                m.release();
                return true;
            }
            return false;
        });
        return activeMedias;
    }
}
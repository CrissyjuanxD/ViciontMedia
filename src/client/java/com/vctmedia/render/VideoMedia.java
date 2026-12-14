package com.vctmedia.render;

import com.vctmedia.ViciontMediaClient;
import com.vctmedia.util.FadeManager;
import com.vctmedia.util.VolumeManager;
import net.minecraft.client.MinecraftClient;
import net.minecraft.text.Text;
import org.watermedia.api.player.PlayerAPI;
import org.watermedia.api.player.MRL;
import org.watermedia.api.player.MediaPlayer;

import java.net.URI;

public class VideoMedia extends AbstractMedia {
    public MediaPlayer player;
    private int lastVolume = -1;

    private boolean loadFailed = false;
    private static final long LOAD_TIMEOUT_MS = 20000;

    public VideoMedia(String url, String soundId, long duration, int size, String pos, int opacity, boolean isOverlay, boolean useFade) {
        super(url, soundId, duration, size, pos, opacity, isOverlay, useFade);
    }

    @Override
    public void loadAsync() {
        if (loading || released) return;
        loading = true;
        startTime = System.currentTimeMillis();
        if (duration >= 1000) endTime = startTime + duration;

        try {
            URI uri = url.startsWith("http")
                    ? URI.create(url)
                    : ViciontMediaClient.MEDIA_DIR.resolve(url).toUri();
            // PlayerAPI resuelve el URI en segundo plano. OpenGL necesita el hilo del cliente.
            MinecraftClient mc = MinecraftClient.getInstance();
            PlayerAPI.mrl(uri).subscribe(mrl -> mc.execute(() -> createPlayer(mrl)));
        } catch (Exception e) {
            loadFailed = true;
            notifyError("Error al cargar el medio: " + e.getMessage());
        }
    }

    private void createPlayer(MRL mrl) {
        if (released || loadFailed || player != null) return;
        MRL.Status status = mrl.status();
        if (!status.loaded()) {
            loadFailed = true;
            notifyError("WaterMedia no pudo cargar el medio (" + status + "): " + url);
            return;
        }

        try {
            Thread renderThread = Thread.currentThread();
            MinecraftClient mc = MinecraftClient.getInstance();
            player = PlayerAPI.player(mrl,
                    () -> PlayerAPI.glEngine(renderThread, mc::execute),
                    PlayerAPI::alEngine);

            if (player != null) {
                player.volume(VolumeManager.getVolume());
                lastVolume = VolumeManager.getVolume();
                if (!player.start()) {
                    loadFailed = true;
                    notifyError("WaterMedia no pudo iniciar la reproducción: " + url);
                    return;
                }
                playMcSound();
            } else {
                loadFailed = true;
                notifyError("MediaPlayer no pudo ser creado: " + url);
            }
        } catch (Exception e) {
            loadFailed = true;
            notifyError("Error al crear player de video: " + e.getMessage());
            e.printStackTrace();
        }
    }

    private void notifyError(String msg) {
        MinecraftClient.getInstance().execute(() -> {
            if (MinecraftClient.getInstance().player != null) {
                MinecraftClient.getInstance().player.sendMessage(Text.literal("§c[ViciontMedia] §f" + msg), false);
            }
            System.err.println("[ViciontMedia] " + msg);
        });
    }

    @Override
    public int getGlId(float partialTick) {
        if (released) return -1;
        if (loadFailed) return -1;

        if (useFade && size <= 0 && !triggeredEndFade) {
            long remaining = -1;
            if (maxLoops == -1 && player != null) {
                long durationMs = player.duration();
                if (durationMs > 0) remaining = durationMs - player.time();
            } else if (endTime != -1) {
                remaining = endTime - System.currentTimeMillis();
            }

            if (remaining != -1 && remaining <= FadeManager.END_FADE_IN + (FadeManager.END_FADE_STAY / 2)) {
                FadeManager.triggerEndFadeNow();
                triggeredEndFade = true;
            }
        }

        if (player != null && player.video()) {
            int currentVol = VolumeManager.getVolume();
            if (currentVol != lastVolume) {
                player.volume(currentVol);
                lastVolume = currentVol;
            }

            // WaterMedia puede reasignar la textura al cambiar la resolución.
            long tex = player.texture();
            if (tex <= 0) return -1;
            if (useFade && size <= 0) FadeManager.notifyVideoReady();
            return (int) tex;
        }
        return -1;
    }

    @Override
    public int getWidth() {
        return player == null ? 1 : Math.max(1, player.width());
    }

    @Override
    public int getHeight() {
        return player == null ? 1 : Math.max(1, player.height());
    }

    @Override
    protected long getRemainingMs() {
        long base = super.getRemainingMs();
        if (base >= 0) return base;

        // Sin duracion fija: el video acaba cuando acaba el archivo.
        if (player != null && maxLoops == -1) {
            long durationMs = player.duration();
            if (durationMs > 0) return Math.max(0, durationMs - player.time());
        }
        return -1;
    }

    @Override
    protected boolean checkSpecificExpired() {
        if (loadFailed) return true;
        if (player == null && System.currentTimeMillis() - startTime > LOAD_TIMEOUT_MS) {
            loadFailed = true;
            notifyError("Tiempo de carga agotado: " + url);
            return true;
        }
        if (player != null && player.error()) {
            loadFailed = true;
            notifyError("WaterMedia no pudo reproducir el medio: " + url);
            return true;
        }
        return player != null && player.ended();
    }

    @Override
    public void release() {
        this.released = true;
        if (this.player != null) {
            try {
                this.player.release();
            } catch (Exception ignored) {}
            this.player = null;
        }
    }
}
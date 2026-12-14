package com.vctmedia;

import com.mojang.brigadier.arguments.*;
import com.mojang.brigadier.suggestion.SuggestionProvider;
import com.vctmedia.network.ViciontPayload;
import com.vctmedia.ViciontMedia;
import com.vctmedia.util.*;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.command.v2.ClientCommandManager;
import net.fabricmc.fabric.api.client.command.v2.ClientCommandRegistrationCallback;
import net.fabricmc.fabric.api.client.command.v2.FabricClientCommandSource;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.keybinding.v1.KeyBindingHelper;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.fabricmc.fabric.api.networking.v1.PayloadTypeRegistry;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.option.KeyBinding;
import net.minecraft.client.util.InputUtil;
import net.minecraft.command.CommandSource;
import net.minecraft.text.Text;
import net.minecraft.util.Identifier;
import org.lwjgl.glfw.GLFW;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.List;

public class ViciontMediaClient implements ClientModInitializer {
    public static final Path MEDIA_DIR = FabricLoader.getInstance().getConfigDir().resolve("vctmedia_playback");
    private static KeyBinding volumeUp;
    private static KeyBinding volumeDown;

    public static KeyBinding cycleShaderKey;
    public static KeyBinding toggleShaderKey;

    /** Los 9 puntos cardinales validos para textos y para media. */
    public static final List<String> POSITIONS = Arrays.asList(
            "topleft", "topcenter", "topright",
            "left", "center", "right",
            "bottomleft", "bottomcenter", "bottomright"
    );

    public static final List<String> TEXT_ANIMATIONS = Arrays.asList(
            "default", "fade", "izquierda", "derecha", "arriba", "abajo"
    );

    /** Sugerencias de fondo: color, sin fondo, o textura .png de textures/hudtext/. */
    public static final List<String> BG_SUGGESTIONS = Arrays.asList(
            "none", "transparent", "#000000", "#FFFFFF"
    );

    /** En /vctextedit, "-" significa "conserva el valor actual". */
    private static int parseKeepInt(String raw) {
        if (raw == null || raw.isEmpty() || raw.equals(TextOrchestrator.KEEP)) return TextOrchestrator.KEEP_INT;
        try { return Integer.parseInt(raw); } catch (NumberFormatException e) { return TextOrchestrator.KEEP_INT; }
    }

    private static long parseKeepLong(String raw) {
        if (raw == null || raw.isEmpty() || raw.equals(TextOrchestrator.KEEP)) return TextOrchestrator.KEEP_DURATION;
        try { return Long.parseLong(raw); } catch (NumberFormatException e) { return TextOrchestrator.KEEP_DURATION; }
    }

    @Override
    public void onInitializeClient() {
        if (!Files.exists(MEDIA_DIR)) {
            try { Files.createDirectories(MEDIA_DIR); } catch (Exception e) { e.printStackTrace(); }
        }

        KeyBinding.Category vctCategory = KeyBinding.Category.create(Identifier.of(ViciontMedia.MOD_ID, "category"));

        volumeUp = KeyBindingHelper.registerKeyBinding(new KeyBinding("Subir Volumen", InputUtil.Type.KEYSYM, GLFW.GLFW_KEY_UP, vctCategory));
        volumeDown = KeyBindingHelper.registerKeyBinding(new KeyBinding("Bajar Volumen", InputUtil.Type.KEYSYM, GLFW.GLFW_KEY_DOWN, vctCategory));

        ClientTickEvents.END_CLIENT_TICK.register(client -> {
            while (volumeUp.wasPressed()) VolumeManager.changeVolume(5);
            while (volumeDown.wasPressed()) VolumeManager.changeVolume(-5);
        });

        GifPreCache.init();

        PayloadTypeRegistry.playS2C().register(ViciontPayload.ID, ViciontPayload.CODEC);

        ClientPlayNetworking.registerGlobalReceiver(ViciontPayload.ID, (payload, context) -> {
            context.client().execute(() -> {
                switch (payload.action()) {
                    case 0:
                        MediaOrchestrator.stopAll();
                        break;
                    case 1: {
                        FadeSpec ticks = FadeSpec.parseTicks(payload.bgColor());
                        MediaOrchestrator.process(payload.pathOrUrl(), payload.soundId(), payload.duration(), payload.size(), payload.pos(), payload.opacity(), payload.isOverlay(), payload.useFade(), ticks.inTicks(), ticks.outTicks());
                        break;
                    }
                    case 2:
                        MediaOrchestrator.edit(payload.pathOrUrl(), payload.duration(), payload.size(), payload.pos(), payload.opacity(), payload.isOverlay());
                        break;
                    case 3:
                        MediaOrchestrator.stopSpecific(payload.pathOrUrl());
                        break;
                    case 4:
                        TextOrchestrator.addText(
                                payload.soundId(),
                                payload.pathOrUrl(),
                                payload.bgColor(),
                                payload.duration(),
                                payload.pos(),
                                payload.size(),
                                payload.text());
                        break;
                    case 5:
                        TextOrchestrator.removeText(payload.text());
                        break;
                    case 6:
                        ShaderManager.loadShader(payload.pathOrUrl());
                        break;
                    case 7:
                        ShaderManager.removeShader(payload.pathOrUrl());
                        break;
                    case 8:
                        TextOrchestrator.editText(
                                payload.soundId(),
                                payload.pathOrUrl(),
                                payload.bgColor(),
                                payload.duration(),
                                payload.pos(),
                                payload.size(),
                                payload.text());
                        break;
                    case 9:
                        TextOrchestrator.clearAll();
                        break;
                }
            });
        });

        ClientPlayConnectionEvents.DISCONNECT.register((handler, client) -> {
            TextOrchestrator.clearAll();
            ShaderManager.loadShader("none");
            GifPreCache.evictAll();
        });

        SuggestionProvider<FabricClientCommandSource> SOUND_SUGGESTIONS = (context, builder) -> {
            return CommandSource.suggestIdentifiers(MinecraftClient.getInstance().getSoundManager().getKeys(), builder);
        };

        SuggestionProvider<FabricClientCommandSource> POS_SUGGESTIONS = (context, builder) -> {
            return CommandSource.suggestMatching(POSITIONS, builder);
        };

        SuggestionProvider<FabricClientCommandSource> FADE_SUGGESTIONS = (context, builder) -> {
            return CommandSource.suggestMatching(Arrays.asList("fadeon", "fadeoff", "20_20"), builder);
        };

        SuggestionProvider<FabricClientCommandSource> ANIM_SUGGESTIONS = (context, builder) -> {
            return CommandSource.suggestMatching(TEXT_ANIMATIONS, builder);
        };

        SuggestionProvider<FabricClientCommandSource> BG_SUGGESTIONS_PROVIDER = (context, builder) -> {
            return CommandSource.suggestMatching(BG_SUGGESTIONS, builder);
        };

        SuggestionProvider<FabricClientCommandSource> ACTIVE_TEXT_IDS_SUGGESTIONS = (context, builder) -> {
            return CommandSource.suggestMatching(TextOrchestrator.getActiveTextIds(), builder);
        };

        SuggestionProvider<FabricClientCommandSource> SHADER_SUGGESTIONS = (context, builder) -> {
            return CommandSource.suggestMatching(ShaderManager.SHADERS, builder);
        };

        ClientCommandRegistrationCallback.EVENT.register((dispatcher, registryAccess) -> {

            // VCTVIDEOFC
            dispatcher.register(ClientCommandManager.literal("vctvideofc")
                    .then(ClientCommandManager.argument("opacity", IntegerArgumentType.integer(0, 100))
                            .then(ClientCommandManager.argument("overlay", BoolArgumentType.bool())
                                    .then(ClientCommandManager.argument("fade", StringArgumentType.string()).suggests(FADE_SUGGESTIONS)
                                            .then(ClientCommandManager.argument("url", StringArgumentType.greedyString())
                                                    .executes(context -> {
                                                        String url = StringArgumentType.getString(context, "url");
                                                        int opacity = IntegerArgumentType.getInteger(context, "opacity");
                                                        boolean overlay = BoolArgumentType.getBool(context, "overlay");
                                                        FadeSpec fade = FadeSpec.parse(StringArgumentType.getString(context, "fade"));

                                                        MediaOrchestrator.process(url, null, -1, 0, "center", opacity, overlay, fade.blackFade(), fade.inTicks(), fade.outTicks());
                                                        context.getSource().sendFeedback(Text.literal("§a[ViciontMedia] §fIniciando pantalla completa..."));
                                                        return 1;
                                                    })
                                            )
                                    )
                            )
                    )
            );

            // VCTMEDIA
            dispatcher.register(ClientCommandManager.literal("vctmedia")
                    .then(ClientCommandManager.argument("duracion", LongArgumentType.longArg())
                            .then(ClientCommandManager.argument("size", IntegerArgumentType.integer())
                                    .then(ClientCommandManager.argument("pos", StringArgumentType.word()).suggests(POS_SUGGESTIONS)
                                            .then(ClientCommandManager.argument("opacity", IntegerArgumentType.integer(0, 100))
                                                    .then(ClientCommandManager.argument("overlay", BoolArgumentType.bool())
                                                            .then(ClientCommandManager.argument("fade", StringArgumentType.string()).suggests(FADE_SUGGESTIONS)
                                                                    .then(ClientCommandManager.argument("args", StringArgumentType.greedyString())
                                                                            .suggests(SOUND_SUGGESTIONS)
                                                                            .executes(context -> {
                                                                                String rawArgs = StringArgumentType.getString(context, "args").trim();
                                                                                String soundId = null;
                                                                                String url = rawArgs;
                                                                                if (rawArgs.contains(" ")) {
                                                                                    String[] parts = rawArgs.split(" ", 2);
                                                                                    String firstPart = parts[0];
                                                                                    boolean looksLikeUrlOrFile = firstPart.startsWith("http") || firstPart.endsWith(".png") || firstPart.endsWith(".jpg") || firstPart.endsWith(".jpeg") || firstPart.endsWith(".gif") || firstPart.endsWith(".mp4");
                                                                                    if (!looksLikeUrlOrFile) { soundId = firstPart; url = parts[1].trim(); }
                                                                                }
                                                                                FadeSpec fade = FadeSpec.parse(StringArgumentType.getString(context, "fade"));
                                                                                MediaOrchestrator.process(url, soundId, LongArgumentType.getLong(context, "duracion"), IntegerArgumentType.getInteger(context, "size"), StringArgumentType.getString(context, "pos"), IntegerArgumentType.getInteger(context, "opacity"), BoolArgumentType.getBool(context, "overlay"), fade.blackFade(), fade.inTicks(), fade.outTicks());
                                                                                context.getSource().sendFeedback(Text.literal("§6[ViciontMedia] §fProcesando: §7" + url));
                                                                                return 1;
                                                                            }))))))
                                    .then(ClientCommandManager.argument("x", IntegerArgumentType.integer())
                                            .then(ClientCommandManager.argument("y", IntegerArgumentType.integer())
                                                    .then(ClientCommandManager.argument("opacity", IntegerArgumentType.integer(0, 100))
                                                            .then(ClientCommandManager.argument("overlay", BoolArgumentType.bool())
                                                                    .then(ClientCommandManager.argument("fade", StringArgumentType.string()).suggests(FADE_SUGGESTIONS)
                                                                            .then(ClientCommandManager.argument("args", StringArgumentType.greedyString())
                                                                                    .suggests(SOUND_SUGGESTIONS)
                                                                                    .executes(context -> {
                                                                                        String rawArgs = StringArgumentType.getString(context, "args").trim();
                                                                                        String soundId = null;
                                                                                        String url = rawArgs;
                                                                                        if (rawArgs.contains(" ")) {
                                                                                            String[] parts = rawArgs.split(" ", 2);
                                                                                            String firstPart = parts[0];
                                                                                            boolean looksLikeUrlOrFile = firstPart.startsWith("http") || firstPart.endsWith(".png") || firstPart.endsWith(".jpg") || firstPart.endsWith(".jpeg") || firstPart.endsWith(".gif") || firstPart.endsWith(".mp4");
                                                                                            if (!looksLikeUrlOrFile) { soundId = firstPart; url = parts[1].trim(); }
                                                                                        }
                                                                                        String posCustom = IntegerArgumentType.getInteger(context, "x") + "," + IntegerArgumentType.getInteger(context, "y");
                                                                                        FadeSpec fade = FadeSpec.parse(StringArgumentType.getString(context, "fade"));
                                                                                        MediaOrchestrator.process(url, soundId, LongArgumentType.getLong(context, "duracion"), IntegerArgumentType.getInteger(context, "size"), posCustom, IntegerArgumentType.getInteger(context, "opacity"), BoolArgumentType.getBool(context, "overlay"), fade.blackFade(), fade.inTicks(), fade.outTicks());
                                                                                        context.getSource().sendFeedback(Text.literal("§6[ViciontMedia] §fProcesando: §7" + url));
                                                                                        return 1;
                                                                                    }))))))))));

            // VCTEDIT
            dispatcher.register(ClientCommandManager.literal("vctedit")
                    .then(ClientCommandManager.argument("nombre", StringArgumentType.string())
                            .then(ClientCommandManager.argument("duracion", LongArgumentType.longArg())
                                    .then(ClientCommandManager.argument("size", IntegerArgumentType.integer())
                                            .then(ClientCommandManager.argument("pos", StringArgumentType.word()).suggests(POS_SUGGESTIONS)
                                                    .then(ClientCommandManager.argument("opacity", IntegerArgumentType.integer(0, 100))
                                                            .then(ClientCommandManager.argument("overlay", BoolArgumentType.bool())
                                                                    .executes(context -> {
                                                                        MediaOrchestrator.edit(StringArgumentType.getString(context, "nombre"), LongArgumentType.getLong(context, "duracion"), IntegerArgumentType.getInteger(context, "size"), StringArgumentType.getString(context, "pos"), IntegerArgumentType.getInteger(context, "opacity"), BoolArgumentType.getBool(context, "overlay"));
                                                                        context.getSource().sendFeedback(Text.literal("§6[ViciontMedia] §fEditado: §7" + StringArgumentType.getString(context, "nombre")));
                                                                        return 1;
                                                                    }))))
                                            .then(ClientCommandManager.argument("x", IntegerArgumentType.integer())
                                                    .then(ClientCommandManager.argument("y", IntegerArgumentType.integer())
                                                            .then(ClientCommandManager.argument("opacity", IntegerArgumentType.integer(0, 100))
                                                                    .then(ClientCommandManager.argument("overlay", BoolArgumentType.bool())
                                                                            .executes(context -> {
                                                                                String posCustom = IntegerArgumentType.getInteger(context, "x") + "," + IntegerArgumentType.getInteger(context, "y");
                                                                                MediaOrchestrator.edit(StringArgumentType.getString(context, "nombre"), LongArgumentType.getLong(context, "duracion"), IntegerArgumentType.getInteger(context, "size"), posCustom, IntegerArgumentType.getInteger(context, "opacity"), BoolArgumentType.getBool(context, "overlay"));
                                                                                context.getSource().sendFeedback(Text.literal("§6[ViciontMedia] §fEditado: §7" + StringArgumentType.getString(context, "nombre")));
                                                                                return 1;
                                                                            })))))))));

            // VCTSTOP
            dispatcher.register(ClientCommandManager.literal("vctstop")
                    .executes(context -> {
                        var list = MediaOrchestrator.getActiveList();
                        context.getSource().sendFeedback(Text.literal("§6[ViciontMedia] §fActivos:"));
                        for(var m : list) context.getSource().sendFeedback(Text.literal("§7- " + m.url));
                        return 1;
                    })
                    .then(ClientCommandManager.literal("all").executes(context -> {
                        MediaOrchestrator.stopAll();
                        return 1;
                    }))
                    .then(ClientCommandManager.argument("nombre", StringArgumentType.string()).executes(context -> {
                        MediaOrchestrator.stopSpecific(StringArgumentType.getString(context, "nombre"));
                        return 1;
                    })));

            // VCTEXT — crea un texto con id. Ya no existe el argumento "sync":
            // para actualizarlo sin reiniciar su animacion se usa /vctextedit.
            // bgcolor acepta hex, none/transparent, o un "archivo.png" de textures/hudtext/.
            dispatcher.register(ClientCommandManager.literal("vctext")
                    .then(ClientCommandManager.argument("id", StringArgumentType.string())
                            .then(ClientCommandManager.argument("size", IntegerArgumentType.integer())
                                    .then(ClientCommandManager.argument("animacion", StringArgumentType.string()).suggests(ANIM_SUGGESTIONS)
                                            .then(ClientCommandManager.argument("bgcolor", StringArgumentType.string()).suggests(BG_SUGGESTIONS_PROVIDER)
                                                    .then(ClientCommandManager.argument("tiempo", IntegerArgumentType.integer(1))
                                                            .then(ClientCommandManager.argument("pos", StringArgumentType.string()).suggests(POS_SUGGESTIONS)
                                                                    .then(ClientCommandManager.argument("texto", StringArgumentType.greedyString())
                                                                            .executes(context -> {
                                                                                String id = StringArgumentType.getString(context, "id");
                                                                                int size = IntegerArgumentType.getInteger(context, "size");
                                                                                String anim = StringArgumentType.getString(context, "animacion");
                                                                                String bgColor = StringArgumentType.getString(context, "bgcolor");
                                                                                int duration = IntegerArgumentType.getInteger(context, "tiempo");
                                                                                String pos = StringArgumentType.getString(context, "pos");
                                                                                String text = StringArgumentType.getString(context, "texto");

                                                                                TextOrchestrator.addText(id, anim, bgColor, duration, pos, size, text);
                                                                                context.getSource().sendFeedback(Text.literal("§a[ViciontMedia] §fTexto §e" + id + " §fmostrado en " + pos));
                                                                                return 1;
                                                                            })))))))));

            // VCTEXTEDIT — edita un texto YA visible sin recrearlo. "-" = no cambiar.
            dispatcher.register(ClientCommandManager.literal("vctextedit")
                    .then(ClientCommandManager.argument("id", StringArgumentType.string()).suggests(ACTIVE_TEXT_IDS_SUGGESTIONS)
                            .then(ClientCommandManager.argument("size", StringArgumentType.string())
                                    .then(ClientCommandManager.argument("animacion", StringArgumentType.string()).suggests(ANIM_SUGGESTIONS)
                                            .then(ClientCommandManager.argument("bgcolor", StringArgumentType.string()).suggests(BG_SUGGESTIONS_PROVIDER)
                                                    .then(ClientCommandManager.argument("tiempo", StringArgumentType.string())
                                                            .then(ClientCommandManager.argument("pos", StringArgumentType.string()).suggests(POS_SUGGESTIONS)
                                                                    .executes(context -> runEdit(context, TextOrchestrator.KEEP))
                                                                    .then(ClientCommandManager.argument("texto", StringArgumentType.greedyString())
                                                                            .executes(context -> runEdit(context, StringArgumentType.getString(context, "texto")))))))))));

            // VCTEXTDEL
            dispatcher.register(ClientCommandManager.literal("vctextdel")
                    .then(ClientCommandManager.argument("idOtexto", StringArgumentType.greedyString())
                            .suggests((context, builder) -> {
                                var ids = TextOrchestrator.getActiveTextIds();
                                ids.addAll(TextOrchestrator.getActiveTextStrings());
                                return CommandSource.suggestMatching(ids, builder);
                            })
                            .executes(context -> {
                                String target = StringArgumentType.getString(context, "idOtexto");
                                TextOrchestrator.removeText(target);
                                context.getSource().sendFeedback(Text.literal("§c[ViciontMedia] §fTexto eliminado: " + target));
                                return 1;
                            })));

            // VCTEXTCLEAR
            dispatcher.register(ClientCommandManager.literal("vctextclear")
                    .executes(context -> {
                        TextOrchestrator.clearAll();
                        context.getSource().sendFeedback(Text.literal("§c[ViciontMedia] §fTodos los textos han sido eliminados."));
                        return 1;
                    }));

            // VCTEXTLIST — util para saber que ids hay vivos.
            dispatcher.register(ClientCommandManager.literal("vctextlist")
                    .executes(context -> {
                        var texts = TextOrchestrator.getActiveTexts();
                        if (texts.isEmpty()) {
                            context.getSource().sendFeedback(Text.literal("§6[ViciontMedia] §fNo hay textos activos."));
                            return 1;
                        }
                        context.getSource().sendFeedback(Text.literal("§6[ViciontMedia] §fTextos activos:"));
                        for (var t : texts) {
                            String fondo = t.bgTexture != null ? t.bgRaw : (t.isTransparent ? "none" : "#" + String.format("%06X", t.bgColor));
                            context.getSource().sendFeedback(Text.literal("§7- §e" + t.id + " §7[" + t.pos + ", " + t.animation + ", bg=" + fondo + "] §f" + t.originalText));
                        }
                        return 1;
                    }));

            // VCTSS Y VCTSSRM
            dispatcher.register(ClientCommandManager.literal("vctss")
                    .then(ClientCommandManager.argument("shader", StringArgumentType.word())
                            .suggests(SHADER_SUGGESTIONS)
                            .executes(context -> {
                                String shaderName = StringArgumentType.getString(context, "shader");
                                ShaderManager.loadShader(shaderName);
                                context.getSource().sendFeedback(Text.literal("§d[ViciontMedia] §fAplicando Super Secret Setting: §e" + shaderName));
                                return 1;
                            })));

            dispatcher.register(ClientCommandManager.literal("vctssrm")
                    .then(ClientCommandManager.argument("shader", StringArgumentType.word())
                            .suggests(SHADER_SUGGESTIONS)
                            .executes(context -> {
                                String shaderName = StringArgumentType.getString(context, "shader");
                                ShaderManager.removeShader(shaderName);
                                context.getSource().sendFeedback(Text.literal("§c[ViciontMedia] §fEliminando shader: §e" + shaderName));
                                return 1;
                            })));

        });
    }

    private static int runEdit(com.mojang.brigadier.context.CommandContext<FabricClientCommandSource> context, String text) {
        String id = StringArgumentType.getString(context, "id");
        int size = parseKeepInt(StringArgumentType.getString(context, "size"));
        String anim = StringArgumentType.getString(context, "animacion");
        String bgColor = StringArgumentType.getString(context, "bgcolor");
        long duration = parseKeepLong(StringArgumentType.getString(context, "tiempo"));
        String pos = StringArgumentType.getString(context, "pos");

        boolean edited = TextOrchestrator.editText(id, anim, bgColor, duration, pos, size, text);
        if (edited) {
            context.getSource().sendFeedback(Text.literal("§a[ViciontMedia] §fTexto §e" + id + " §factualizado sin reiniciar su animación."));
        } else {
            context.getSource().sendFeedback(Text.literal("§c[ViciontMedia] §fNo hay ningún texto activo con el id §e" + id + "§f."));
        }
        return 1;
    }
}
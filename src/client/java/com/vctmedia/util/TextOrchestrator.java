package com.vctmedia.util;

import net.minecraft.text.MutableText;
import net.minecraft.text.Style;
import net.minecraft.text.Text;
import net.minecraft.util.Identifier;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Registro de los textos en pantalla.
 *
 * <p>Cada texto se guarda bajo un <b>id</b>. Mientras el id siga vivo se puede
 * {@link #editText editar} sin recrearlo: el elemento conserva su linea de tiempo, asi
 * que la animacion de entrada NO se vuelve a reproducir aunque se actualice su contenido
 * 20 veces por segundo. Esto sustituye por completo al antiguo booleano {@code sync}.
 */
public class TextOrchestrator {

    /** Centinela de "no cambies este campo" en {@link #editText}. */
    public static final String KEEP = "-";
    public static final int KEEP_INT = Integer.MIN_VALUE;
    public static final long KEEP_DURATION = -1L;

    private static final Map<String, TextData> activeTexts =
            Collections.synchronizedMap(new LinkedHashMap<>());

    private static final Pattern COLOR_PATTERN = Pattern.compile("&#([A-Fa-f0-9]{6})|&([0-9a-fk-orA-FK-OR+\\-])");
    private static final Pattern SIZE_PATTERN = Pattern.compile("^(-?\\d+)%(.*)");
    private static final Pattern MULTI_SPACE_PATTERN = Pattern.compile("\\*(s+)\\*");

    public static class FormatState {
        public int color = 0xFFFFFF;
        public boolean bold, italic, underline, strike, obfuscated, pulsate;

        public FormatState copy() {
            FormatState s = new FormatState();
            s.color = this.color;
            s.bold = this.bold;
            s.italic = this.italic;
            s.underline = this.underline;
            s.strike = this.strike;
            s.obfuscated = this.obfuscated;
            s.pulsate = this.pulsate;
            return s;
        }

        public void reset() {
            color = 0xFFFFFF;
            bold = false; italic = false;
            underline = false; strike = false;
            obfuscated = false; pulsate = false;
        }
    }

    public static class AtomicText {
        public final String text;
        public final int color;
        public final boolean bold, italic, underline, strike, obfuscated, pulsate;

        public AtomicText(String text, FormatState state) {
            this.text = text;
            this.color = state.color;
            this.bold = state.bold;
            this.italic = state.italic;
            this.underline = state.underline;
            this.strike = state.strike;
            this.obfuscated = state.obfuscated;
            this.pulsate = state.pulsate;
        }
    }

    public static class TextSegment {
        public final List<AtomicText> atoms;
        public final int scale;
        public final Text baseText;
        public int spacesBefore = 0;

        public TextSegment(List<AtomicText> atoms, int scale) {
            this.atoms = atoms;
            this.scale = scale;

            MutableText mText = Text.empty();
            for (AtomicText atom : atoms) {
                Style style = Style.EMPTY.withColor(atom.color)
                        .withBold(atom.bold).withItalic(atom.italic)
                        .withUnderline(atom.underline).withStrikethrough(atom.strike)
                        .withObfuscated(atom.obfuscated);
                mText.append(Text.literal(atom.text).setStyle(style));
            }
            this.baseText = mText;
        }
    }

    public static class TextLine {
        public final List<TextSegment> segments = new ArrayList<>();
        public String alignment = "center";
        public float width;
        public float height;
    }

    public static class ParseResult {
        public final List<AtomicText> atoms;
        public final FormatState state;
        public ParseResult(List<AtomicText> atoms, FormatState state) {
            this.atoms = atoms;
            this.state = state;
        }
    }

    // ==================================================================
    //  DATOS DE UN TEXTO
    // ==================================================================

    public static class TextData {
        /** Identidad del elemento. Es lo que permite editarlo sin recrearlo. */
        public final String id;

        /** Texto tal cual llego (con los tokens {lang:...} todavia sin resolver). */
        public String rawText;
        /** Texto ya traducido al idioma de ESTE cliente. */
        public String originalText;

        public List<TextLine> lines = new ArrayList<>();

        /** Fondo: color solido, textura .png de assets/viciontmedia/textures/hudtext/, o nada. */
        public String bgRaw;
        public int bgColor;
        public boolean isTransparent;
        public Identifier bgTexture;

        public String pos;
        public int globalSize;
        public String animation;

        public long startTime;
        public long endTime;

        /**
         * Cuando vale true la animacion de entrada ya no se reproduce: el texto se queda
         * quieto donde esta. Se activa al cambiar la animacion desde {@link #editText},
         * para que el cambio solo se note cuando el texto salga.
         */
        public boolean entryLocked;

        public TextData(String id, String text, String bgColorStr, long durationSec, String pos, int globalSize, String animation) {
            this.id = id;
            this.pos = normalizePos(pos);
            this.startTime = System.currentTimeMillis();
            this.endTime = this.startTime + Math.max(0L, durationSec) * 1000L;
            this.globalSize = globalSize;
            this.animation = animation != null && !animation.isEmpty() ? animation.toLowerCase() : "default";

            applyBackground(bgColorStr);
            setText(text);
        }

        /** Reemplaza el contenido y vuelve a resolver traducciones + formato. */
        public void setText(String text) {
            this.rawText = text != null ? text : "";
            this.originalText = TextTranslator.resolve(this.rawText);
            this.lines = parseLines(this.originalText);
        }

        /** Acepta un hex ("#RRGGBB"), "none"/"transparent", o un "archivo.png" de hudtext. */
        public void applyBackground(String bgColorStr) {
            this.bgRaw = bgColorStr != null ? bgColorStr : "";

            Identifier parsedTexture = null;
            int parsedColor = 0;
            boolean transparent = false;

            try {
                String cleanBg = this.bgRaw.trim();

                if (cleanBg.equalsIgnoreCase("none") || cleanBg.equalsIgnoreCase("transparent")) {
                    transparent = true;
                } else if (cleanBg.toLowerCase().endsWith(".png")) {
                    parsedTexture = Identifier.of("viciontmedia", "textures/hudtext/" + cleanBg);
                } else {
                    String cleanHex = cleanBg.startsWith("#") ? cleanBg.substring(1) : cleanBg;
                    if (!cleanHex.isEmpty()) {
                        parsedColor = Integer.parseInt(cleanHex, 16);
                    }
                }
            } catch (Exception ignored) {}

            this.bgColor = parsedColor;
            this.bgTexture = parsedTexture;
            this.isTransparent = transparent && this.bgTexture == null;
        }

        /**
         * Aplica una edicion en caliente. Los campos con centinela KEEP se dejan intactos.
         * startTime NUNCA se toca: por eso la animacion de entrada no se repite.
         */
        public void applyEdit(String animation, String bgColorStr, long durationSec, String pos, int size, String text) {
            if (text != null && !text.equals(KEEP)) {
                setText(text);
            }
            if (bgColorStr != null && !bgColorStr.equals(KEEP) && !bgColorStr.isEmpty()) {
                applyBackground(bgColorStr);
            }
            if (pos != null && !pos.equals(KEEP) && !pos.isEmpty()) {
                this.pos = normalizePos(pos);
            }
            if (size != KEEP_INT) {
                this.globalSize = size;
            }
            if (durationSec != KEEP_DURATION && durationSec >= 0) {
                // El contador arranca de nuevo, pero la entrada ya quedo hecha.
                this.endTime = System.currentTimeMillis() + durationSec * 1000L;
                this.entryLocked = true;
            }
            if (animation != null && !animation.equals(KEEP) && !animation.isEmpty()) {
                String newAnim = animation.toLowerCase();
                if (!newAnim.equals(this.animation)) {
                    this.animation = newAnim;
                    // El texto se queda donde esta: la animacion nueva solo se vera al salir.
                    this.entryLocked = true;
                }
            }
        }

        public boolean isExpired() {
            return System.currentTimeMillis() > endTime;
        }
    }

    // ==================================================================
    //  PARSEO
    // ==================================================================

    private static List<TextLine> parseLines(String resolvedText) {
        List<TextLine> lines = new ArrayList<>();

        String unescapedText = unescapeUnicode(resolvedText);
        unescapedText = expandMultiSpaces(unescapedText);
        String[] rawLines = unescapedText.replace("\\n", "\n").split("\n");

        FormatState currentState = new FormatState();
        int currentScale = 0;

        for (String rawLine : rawLines) {
            currentState.reset();

            TextLine line = new TextLine();
            rawLine = rawLine.trim();

            if (rawLine.startsWith("[left]")) { line.alignment = "left"; rawLine = rawLine.substring(6).trim(); }
            else if (rawLine.startsWith("[center]")) { line.alignment = "center"; rawLine = rawLine.substring(8).trim(); }
            else if (rawLine.startsWith("[right]")) { line.alignment = "right"; rawLine = rawLine.substring(7).trim(); }
            else if (rawLine.startsWith("[justify]")) { line.alignment = "justify"; rawLine = rawLine.substring(9).trim(); }

            int pendingSpaces = 0;
            StringBuilder tokenBuilder = new StringBuilder();

            for (int i = 0; i <= rawLine.length(); i++) {
                char c = i < rawLine.length() ? rawLine.charAt(i) : '\0';

                if (i == rawLine.length() || c == ' ') {
                    if (tokenBuilder.length() > 0) {
                        String token = tokenBuilder.toString();
                        tokenBuilder.setLength(0);

                        Matcher m = SIZE_PATTERN.matcher(token);
                        if (m.matches()) {
                            currentScale = Integer.parseInt(m.group(1));
                            token = m.group(2);
                        }

                        if (!token.isEmpty()) {
                            ParseResult pr = parseColors(token, currentState);
                            currentState = pr.state;
                            TextSegment seg = new TextSegment(pr.atoms, currentScale);
                            seg.spacesBefore = pendingSpaces;
                            line.segments.add(seg);
                            pendingSpaces = 0;
                        }
                    }
                    if (i < rawLine.length() && c == ' ') {
                        pendingSpaces++;
                    }
                } else {
                    tokenBuilder.append(c);
                }
            }
            lines.add(line);
        }
        return lines;
    }

    private static String expandMultiSpaces(String text) {
        Matcher matcher = MULTI_SPACE_PATTERN.matcher(text);
        StringBuilder sb = new StringBuilder();
        while (matcher.find()) {
            matcher.appendReplacement(sb, " ".repeat(matcher.group(1).length()));
        }
        matcher.appendTail(sb);
        return sb.toString();
    }

    private static String unescapeUnicode(String text) {
        StringBuilder sb = new StringBuilder();
        int i = 0;
        while (i < text.length()) {
            if (text.charAt(i) == '\\' && i + 1 < text.length() && text.charAt(i + 1) == 'u' && i + 5 < text.length()) {
                try {
                    int code = Integer.parseInt(text.substring(i + 2, i + 6), 16);
                    sb.append((char) code);
                    i += 6;
                    continue;
                } catch (NumberFormatException ignored) {}
            }
            sb.append(text.charAt(i));
            i++;
        }
        return sb.toString();
    }

    private static ParseResult parseColors(String input, FormatState startState) {
        List<AtomicText> atoms = new ArrayList<>();
        FormatState state = startState.copy();

        Matcher matcher = COLOR_PATTERN.matcher(input);
        int lastEnd = 0;

        while (matcher.find()) {
            if (matcher.start() > lastEnd) {
                atoms.add(new AtomicText(input.substring(lastEnd, matcher.start()), state));
            }

            if (matcher.group(1) != null) {
                state.color = Integer.parseInt(matcher.group(1), 16);
            } else if (matcher.group(2) != null) {
                char code = matcher.group(2).toLowerCase().charAt(0);
                switch (code) {
                    case '+': state.pulsate = true; break;
                    case '-': state.pulsate = false; break;
                    case '0': state.color = 0x000000; break;
                    case '1': state.color = 0x0000AA; break;
                    case '2': state.color = 0x00AA00; break;
                    case '3': state.color = 0x00AAAA; break;
                    case '4': state.color = 0xAA0000; break;
                    case '5': state.color = 0xAA00AA; break;
                    case '6': state.color = 0xFFAA00; break;
                    case '7': state.color = 0xAAAAAA; break;
                    case '8': state.color = 0x555555; break;
                    case '9': state.color = 0x5555FF; break;
                    case 'a': state.color = 0x55FF55; break;
                    case 'b': state.color = 0x55FFFF; break;
                    case 'c': state.color = 0xFF5555; break;
                    case 'd': state.color = 0xFF55FF; break;
                    case 'e': state.color = 0xFFFF55; break;
                    case 'f': state.color = 0xFFFFFF; break;
                    case 'k': state.obfuscated = true; break;
                    case 'l': state.bold = true; break;
                    case 'm': state.strike = true; break;
                    case 'n': state.underline = true; break;
                    case 'o': state.italic = true; break;
                    case 'r': state.reset(); break;
                }
            }
            lastEnd = matcher.end();
        }

        if (lastEnd < input.length()) {
            atoms.add(new AtomicText(input.substring(lastEnd), state));
        }

        return new ParseResult(atoms, state);
    }

    /** Acepta los alias historicos y los reduce a uno de los 9 puntos cardinales. */
    public static String normalizePos(String pos) {
        if (pos == null || pos.isEmpty()) return "center";
        String p = pos.toLowerCase().trim();
        if (p.contains(",")) return p;

        switch (p) {
            case "top": case "topcenter": case "topmiddle": return "topcenter";
            case "bottom": case "bottomcenter": case "bottommiddle": return "bottomcenter";
            case "left": case "centerleft": case "middleleft": return "left";
            case "right": case "centerright": case "middleright": return "right";
            case "middle": case "centercenter": return "center";
            default: return p;
        }
    }

    // ==================================================================
    //  API DEL REGISTRO
    // ==================================================================

    /**
     * Crea (o reemplaza por completo) un texto. Siempre arranca su linea de tiempo desde
     * cero, asi que la animacion de entrada se reproduce.
     *
     * @param id identidad del elemento. Si va vacio se usa la posicion como id.
     */
    public static void addText(String id, String animation, String bgColor, long durationSec, String pos, int size, String text) {
        String key = resolveKey(id, pos);
        activeTexts.put(key, new TextData(key, text, bgColor, durationSec, pos, size, animation));
    }

    /**
     * Actualiza un texto ya existente SIN recrearlo: no reinicia la animacion de entrada,
     * no parpadea y no se mueve de sitio salvo que se lo pidas.
     *
     * <p>Pasa {@link #KEEP} / {@link #KEEP_INT} / {@link #KEEP_DURATION} en los campos que
     * no quieras tocar.
     *
     * @return true si existia un texto con ese id (o con ese contenido) y se edito.
     */
    public static boolean editText(String id, String animation, String bgColor, long durationSec, String pos, int size, String text) {
        if (id == null || id.isEmpty()) return false;

        TextData data = find(id);
        if (data == null) return false;

        data.applyEdit(animation, bgColor, durationSec, pos, size, text);
        return true;
    }

    /**
     * Comodidad para el flujo mas comun (contadores, marcadores): si el id existe lo
     * edita, y si no existe lo crea con los parametros dados.
     */
    public static void upsertText(String id, String animation, String bgColor, long durationSec, String pos, int size, String text) {
        String key = resolveKey(id, pos);
        if (!editText(key, animation, bgColor, durationSec, pos, size, text)) {
            addText(key, animation, bgColor, durationSec, pos, size, text);
        }
    }

    /** Busca por id y, si no hay coincidencia, por el contenido exacto del texto. */
    public static TextData find(String idOrText) {
        if (idOrText == null) return null;

        TextData direct = activeTexts.get(idOrText.toLowerCase());
        if (direct != null) return direct;

        synchronized (activeTexts) {
            for (TextData data : activeTexts.values()) {
                if (data.rawText.equalsIgnoreCase(idOrText) || data.originalText.equalsIgnoreCase(idOrText)) {
                    return data;
                }
            }
        }
        return null;
    }

    /** Elimina por id o, si no coincide, por el contenido exacto del texto. */
    public static void removeText(String idOrText) {
        if (idOrText == null) return;

        if (activeTexts.remove(idOrText.toLowerCase()) != null) return;

        activeTexts.values().removeIf(data ->
                data.rawText.equalsIgnoreCase(idOrText) || data.originalText.equalsIgnoreCase(idOrText));
    }

    /** @deprecated usa {@link #removeText(String)}, que ademas acepta ids. */
    @Deprecated
    public static void removeTextByContent(String textToRemove) {
        removeText(textToRemove);
    }

    public static List<TextData> getActiveTexts() {
        synchronized (activeTexts) {
            activeTexts.entrySet().removeIf(entry -> entry.getValue().isExpired());
            return new ArrayList<>(activeTexts.values());
        }
    }

    public static List<String> getActiveTextIds() {
        List<String> list = new ArrayList<>();
        for (TextData data : getActiveTexts()) list.add(data.id);
        return list;
    }

    public static List<String> getActiveTextStrings() {
        List<String> list = new ArrayList<>();
        for (TextData data : getActiveTexts()) list.add(data.originalText);
        return list;
    }

    public static void clearAll() {
        activeTexts.clear();
    }

    private static String resolveKey(String id, String pos) {
        String base = (id == null || id.isEmpty() || id.equals(KEEP))
                ? (pos != null && !pos.isEmpty() ? pos : "center")
                : id;
        return base.toLowerCase();
    }
}
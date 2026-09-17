package com.vctmedia.util;

import net.minecraft.text.Text;
import net.minecraft.util.Language;

import java.util.ArrayList;
import java.util.List;

/**
 * Resuelve los tokens de traduccion incrustados dentro de un texto de ViciontMedia.
 *
 * <p>Gramatica:
 * <pre>
 *   {lang:clave}
 *   {lang:clave|arg1|arg2}
 *   {lang:clave~texto de reserva %s|arg1}
 * </pre>
 *
 * <p>La resolucion ocurre <b>en el cliente</b>, asi que cada jugador ve el mensaje en SU
 * idioma. El resultado se inserta como texto plano y despues pasa por el parser de formato
 * normal (&amp;c, &amp;#RRGGBB, &amp;+, 50%palabra...), por lo que un argumento puede traer
 * sus propios colores.
 *
 * <p>Los argumentos admiten tokens anidados. Para escribir un caracter especial de forma
 * literal se escapa con barra invertida: {@literal \{ \} \| \~ \\}.
 */
public final class TextTranslator {

    private static final String TOKEN = "{lang:";
    private static final int MAX_DEPTH = 8;
    private static final char ESCAPE = '\\';

    private TextTranslator() {}

    /** Devuelve true si el texto contiene al menos un token de traduccion. */
    public static boolean hasTokens(String raw) {
        return raw != null && raw.contains(TOKEN);
    }

    /**
     * Sustituye todos los tokens por su traduccion en el idioma del cliente y desescapa
     * los caracteres especiales.
     */
    public static String resolve(String raw) {
        if (raw == null || raw.isEmpty()) return "";
        if (raw.indexOf('{') < 0 && raw.indexOf(ESCAPE) < 0) return raw;

        StringBuilder out = new StringBuilder(raw.length() + 32);
        parseInto(raw, 0, raw.length(), out, 0);
        return out.toString();
    }

    // ------------------------------------------------------------------
    //  Parser
    // ------------------------------------------------------------------

    private static void parseInto(String s, int start, int end, StringBuilder out, int depth) {
        int i = start;
        while (i < end) {
            char c = s.charAt(i);

            if (c == ESCAPE && i + 1 < end) {
                char next = s.charAt(i + 1);
                if (next == '{' || next == '}' || next == '|' || next == '~' || next == ESCAPE) {
                    out.append(next);
                    i += 2;
                    continue;
                }
                // Los escapes de salto de linea y de unicode los sigue tratando
                // TextOrchestrator mas adelante, aqui pasan intactos.
                out.append(c);
                i++;
                continue;
            }

            if (c == '{' && depth < MAX_DEPTH && s.startsWith(TOKEN, i)) {
                int bodyStart = i + TOKEN.length();
                int close = findClosingBrace(s, bodyStart, end);
                if (close != -1) {
                    out.append(resolveToken(s, bodyStart, close, depth));
                    i = close + 1;
                    continue;
                }
            }

            out.append(c);
            i++;
        }
    }

    /** Busca la '}' que cierra el token, respetando anidamiento y escapes. */
    private static int findClosingBrace(String s, int from, int end) {
        int level = 0;
        for (int i = from; i < end; i++) {
            char c = s.charAt(i);
            if (c == ESCAPE) { i++; continue; }
            if (c == '{') level++;
            else if (c == '}') {
                if (level == 0) return i;
                level--;
            }
        }
        return -1;
    }

    private static String resolveToken(String s, int bodyStart, int bodyEnd, int depth) {
        List<int[]> parts = splitTopLevel(s, bodyStart, bodyEnd, '|');

        int[] head = parts.get(0);
        int tilde = indexOfTopLevel(s, head[0], head[1], '~');

        String key;
        String fallback = null;
        if (tilde != -1) {
            key = flatten(s, head[0], tilde, depth + 1).trim();
            fallback = flatten(s, tilde + 1, head[1], depth + 1);
        } else {
            key = flatten(s, head[0], head[1], depth + 1).trim();
        }

        if (key.isEmpty()) return "";

        Object[] args = new Object[parts.size() - 1];
        for (int i = 1; i < parts.size(); i++) {
            int[] p = parts.get(i);
            args[i - 1] = flatten(s, p[0], p[1], depth + 1);
        }

        return translate(key, fallback, args);
    }

    private static String translate(String key, String fallback, Object[] args) {
        try {
            Text text = (fallback != null)
                    ? Text.translatableWithFallback(key, fallback, args)
                    : Text.translatable(key, args);
            return text.getString();
        } catch (Exception e) {
            // Patron invalido en el .json de idioma: devolvemos algo utilizable.
            if (fallback != null) return fallback;
            if (!Language.getInstance().hasTranslation(key) && args.length > 0) {
                StringBuilder sb = new StringBuilder();
                for (Object a : args) {
                    if (sb.length() > 0) sb.append(' ');
                    sb.append(a);
                }
                return sb.toString();
            }
            return key;
        }
    }

    /** Resuelve un fragmento (tokens anidados incluidos) a texto plano. */
    private static String flatten(String s, int start, int end, int depth) {
        StringBuilder sb = new StringBuilder(Math.max(8, end - start));
        parseInto(s, start, end, sb, depth);
        return sb.toString();
    }

    /** Corta el cuerpo del token por el separador, ignorando escapes y llaves anidadas. */
    private static List<int[]> splitTopLevel(String s, int start, int end, char separator) {
        List<int[]> parts = new ArrayList<>();
        int level = 0;
        int segStart = start;

        for (int i = start; i < end; i++) {
            char c = s.charAt(i);
            if (c == ESCAPE) { i++; continue; }
            if (c == '{') level++;
            else if (c == '}') level--;
            else if (c == separator && level == 0) {
                parts.add(new int[]{segStart, i});
                segStart = i + 1;
            }
        }
        parts.add(new int[]{segStart, end});
        return parts;
    }

    private static int indexOfTopLevel(String s, int start, int end, char target) {
        int level = 0;
        for (int i = start; i < end; i++) {
            char c = s.charAt(i);
            if (c == ESCAPE) { i++; continue; }
            if (c == '{') level++;
            else if (c == '}') level--;
            else if (c == target && level == 0) return i;
        }
        return -1;
    }
}
package com.vctmedia.util;

/**
 * Valor del argumento "fade" de los medias.
 *
 * <ul>
 *   <li>{@code fadeon}  - fundido a negro de pantalla completa (el de siempre).</li>
 *   <li>{@code fadeoff} - sin fundido.</li>
 *   <li>{@code 20,50}   - aparece en 20 ticks y desaparece en 50, como los tiempos de /title.
 *       Es un fundido de opacidad del propio media, no a negro.</li>
 * </ul>
 *
 * <p>Para los ticks se acepta {@code ,} o {@code _} como separador: en los comandos de
 * cliente de Brigadier la coma solo vale entre comillas ({@code "20,50"}), asi que
 * {@code 20_50} sirve sin ellas.
 */
public record FadeSpec(boolean blackFade, int inTicks, int outTicks) {

    public static final FadeSpec NONE = new FadeSpec(false, 0, 0);

    public static FadeSpec parse(String raw) {
        if (raw == null) return NONE;
        String value = raw.trim();
        if (value.equalsIgnoreCase("fadeon")) return new FadeSpec(true, 0, 0);
        return new FadeSpec(false, 0, 0).withTicks(value);
    }

    /** Solo lee la parte de ticks ("20,50"). Cualquier otra cosa se ignora. */
    public static FadeSpec parseTicks(String raw) {
        return NONE.withTicks(raw);
    }

    private FadeSpec withTicks(String raw) {
        if (raw == null || raw.isEmpty()) return this;
        String[] parts = raw.trim().split("[,_]");
        if (parts.length != 2) return this;
        try {
            int in = Math.max(0, Integer.parseInt(parts[0].trim()));
            int out = Math.max(0, Integer.parseInt(parts[1].trim()));
            return new FadeSpec(blackFade, in, out);
        } catch (NumberFormatException e) {
            return this;
        }
    }
}
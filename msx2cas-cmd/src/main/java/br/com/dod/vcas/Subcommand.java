package br.com.dod.vcas;

import java.util.Locale;

enum Subcommand {
    PLAY,
    CONVERT,
    RECORD;

    static Subcommand fromToken(String token) {
        if (token == null) {
            return null;
        }
        return switch (token.toLowerCase(Locale.ROOT)) {
            case "play" -> PLAY;
            case "convert" -> CONVERT;
            case "record" -> RECORD;
            default -> null;
        };
    }
}

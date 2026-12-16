package lem.config;

import java.util.Locale;

/** Named experiment presets: a short run and the full run. */
public enum ExperimentPreset {
    SMOKE,
    LEAN_MAIN;

    public static ExperimentPreset fromToken(String token) {
        return valueOf(token.trim().toUpperCase(Locale.ROOT).replace('-', '_').replace(' ', '_'));
    }
}

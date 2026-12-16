package lem.random;

import lem.model.Season;

/**
 * Random numbers as pure functions of (seed, purpose, season, slot, participant number), not drawn from a running
 * stream. A truthful and a manipulated run with the same seed therefore get the same draws, whatever the bids are.
 * Fixed SplitMix64 mixing, so the draws do not depend on the JDK version.
 */
public final class RandomDraws {
    /** One identifier per purpose, so draws for different purposes are not linked. Codes must never change. */
    public enum Purpose {
        TIE(1),
        /** Common PV forecast error: only (seed, season, slot); participant number fixed to 0. */
        PV_COMMON(2),
        PV_INDIVIDUAL(3),
        LOAD(4);

        private final long code;

        Purpose(long code) { this.code = code; }
    }

    private RandomDraws() { }

    /** 64 random bits for one participant (fixed community number) in one slot of one season week. */
    public static long bits(long seed, Purpose purpose, Season season, int slot, int participantNumber) {
        long h = mix(seed);
        h = mix(h ^ purpose.code);
        h = mix(h ^ season.ordinal());
        h = mix(h ^ slot);
        return mix(h ^ participantNumber);
    }

    /**
     * Standard normal draw (mean 0, sd 1) from the same pure derivation, via Box-Muller from two uniforms
     * derived from {@link #bits}; fixed arithmetic, independent of the JDK's nextGaussian.
     */
    public static double standardNormal(long seed, Purpose purpose, Season season, int slot, int participantNumber) {
        long first = bits(seed, purpose, season, slot, participantNumber);
        long second = mix(first ^ 0x632BE59BD9B4E019L);
        double u1 = ((first >>> 11) + 1L) * 0x1.0p-53; // (0, 1]: log never sees 0
        double u2 = (second >>> 11) * 0x1.0p-53;       // [0, 1)
        // StrictMath: bit-identical on every platform (reproducibility across machines).
        return StrictMath.sqrt(-2.0 * StrictMath.log(u1)) * StrictMath.cos(2.0 * Math.PI * u2);
    }

    private static long mix(long value) {
        long z = value + 0x9E3779B97F4A7C15L;
        z = (z ^ (z >>> 30)) * 0xBF58476D1CE4E5B9L;
        z = (z ^ (z >>> 27)) * 0x94D049BB133111EBL;
        return z ^ (z >>> 31);
    }
}

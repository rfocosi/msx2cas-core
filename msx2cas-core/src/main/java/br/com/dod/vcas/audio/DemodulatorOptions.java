package br.com.dod.vcas.audio;

import br.com.dod.vcas.model.TapeSpeed;

/**
 * Configuration options for {@link TapeDemodulator}.
 *
 * @param sampleRate Input PCM sample rate in Hz
 * @param speedHint Optional KCS speed hint ({@code null} auto-detects 1200/2400/3000 bps per block)
 * @param inverted Whether to invert input sample polarity
 * @param allowDirectRecordingFallback {@code true} to emit {@code #15} Direct Recording blocks for non-KCS or noisy blocks (TSX); {@code false} for CAS best-effort mode
 * @param signalThreshold Normalized amplitude threshold distinguishing active signal from silence
 * @param minSilenceMs Minimum consecutive silence in ms required to split segments
 * @param directRecordingMaxSampleRate Maximum sample rate in Hz used when quantizing {@code #15} Direct Recording blocks
 */
public record DemodulatorOptions(
        int sampleRate,
        TapeSpeed speedHint,
        boolean inverted,
        boolean allowDirectRecordingFallback,
        float signalThreshold,
        int minSilenceMs,
        int directRecordingMaxSampleRate) {

    public static final float DEFAULT_SIGNAL_THRESHOLD = 0.04f;
    public static final int DEFAULT_MIN_SILENCE_MS = 150;
    public static final int DEFAULT_DIRECT_RECORDING_MAX_SR = 22050;

    public DemodulatorOptions {
        if (sampleRate <= 0) {
            throw new IllegalArgumentException("sampleRate must be positive");
        }
        if (signalThreshold <= 0.0f) {
            signalThreshold = DEFAULT_SIGNAL_THRESHOLD;
        }
        if (minSilenceMs <= 0) {
            minSilenceMs = DEFAULT_MIN_SILENCE_MS;
        }
        if (directRecordingMaxSampleRate <= 0) {
            directRecordingMaxSampleRate = DEFAULT_DIRECT_RECORDING_MAX_SR;
        }
    }

    /**
     * Default options targeting TSX output (auto-speed, {@code #15} fallback enabled).
     *
     * @param sampleRate Input PCM sample rate in Hz
     * @return TSX-targeted {@link DemodulatorOptions}
     */
    public static DemodulatorOptions forTsx(int sampleRate) {
        return new DemodulatorOptions(
                sampleRate,
                null,
                false,
                true,
                DEFAULT_SIGNAL_THRESHOLD,
                DEFAULT_MIN_SILENCE_MS,
                DEFAULT_DIRECT_RECORDING_MAX_SR);
    }

    /**
     * Default options targeting CAS output (auto-speed, {@code #15} fallback disabled, best-effort KCS).
     *
     * @param sampleRate Input PCM sample rate in Hz
     * @return CAS-targeted {@link DemodulatorOptions}
     */
    public static DemodulatorOptions forCas(int sampleRate) {
        return new DemodulatorOptions(
                sampleRate,
                null,
                false,
                false,
                DEFAULT_SIGNAL_THRESHOLD,
                DEFAULT_MIN_SILENCE_MS,
                DEFAULT_DIRECT_RECORDING_MAX_SR);
    }
}

package br.com.dod.vcas;

import br.com.dod.vcas.model.SampleRate;
import br.com.dod.vcas.model.TapeSpeed;

/**
 * Configuration for the {@code msx2cas record} live audio capture subcommand.
 *
 * @param listDevices Whether to list available audio input devices and exit
 * @param deviceSelector Optional 0-based device index or name substring ({@code null} for system default)
 * @param outputMode Target output format ({@link OutputMode#TSX} or {@link OutputMode#CAS})
 * @param outputName Target output file path
 * @param saveWavPath Optional raw WAV capture output path ({@code null} when disabled)
 * @param sampleRate Capture sample rate in Hz
 * @param speedHint Optional KCS speed hint ({@code null} for auto-detection)
 * @param inverted Whether to invert captured waveform polarity
 * @param silenceTimeoutSeconds Consecutive silence timeout in seconds after first signal ({@code 0} when disabled)
 */
record RecordConfig(
        boolean listDevices,
        String deviceSelector,
        OutputMode outputMode,
        String outputName,
        String saveWavPath,
        SampleRate sampleRate,
        TapeSpeed speedHint,
        boolean inverted,
        int silenceTimeoutSeconds) {

    static final int DEFAULT_SILENCE_TIMEOUT_SECONDS = 10;
}

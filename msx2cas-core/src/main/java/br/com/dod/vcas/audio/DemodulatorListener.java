package br.com.dod.vcas.audio;

import br.com.dod.vcas.tape.TapeBlock;

/**
 * Callback interface for real-time monitoring of {@link TapeDemodulator} progress.
 */
public interface DemodulatorListener {

    /**
     * Called periodically (~20 Hz) with normalized signal level metrics.
     *
     * @param peak Peak absolute amplitude in {@code [0.0f, 1.0f]}
     * @param rms Root-mean-square amplitude in {@code [0.0f, 1.0f]}
     * @param signalActive {@code true} when a tape signal segment is currently active
     */
    default void onSignalLevel(float peak, float rms, boolean signalActive) {}

    /**
     * Called whenever a tape block is decoded from an active audio segment.
     *
     * @param blockIndex Zero-based index of the decoded block
     * @param block Decoded {@link TapeBlock}
     * @param summary Human-readable description of the block
     */
    default void onBlockDecoded(int blockIndex, TapeBlock block, String summary) {}

    /**
     * Called when a non-fatal warning occurs (e.g., framing error, non-KCS fallback to {@code #15}).
     *
     * @param message Warning description
     */
    default void onWarning(String message) {}
}

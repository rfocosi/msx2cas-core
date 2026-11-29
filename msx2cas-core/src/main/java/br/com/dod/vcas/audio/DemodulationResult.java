package br.com.dod.vcas.audio;

import java.util.List;

import br.com.dod.vcas.tape.TapeImage;

/**
 * Result produced by {@link TapeDemodulator#finish(String)}.
 *
 * @param tapeImage Assembled {@link TapeImage}
 * @param warnings Non-fatal warnings collected during demodulation
 * @param kcsBlockCount Number of decoded {@code #4B} KCS blocks
 * @param directRecordingBlockCount Number of {@code #15} Direct Recording fallback blocks
 * @param framingErrorCount Total framing errors encountered across all blocks
 */
public record DemodulationResult(
        TapeImage tapeImage,
        List<String> warnings,
        int kcsBlockCount,
        int directRecordingBlockCount,
        int framingErrorCount) {

    public DemodulationResult {
        warnings = warnings != null ? List.copyOf(warnings) : List.of();
    }
}

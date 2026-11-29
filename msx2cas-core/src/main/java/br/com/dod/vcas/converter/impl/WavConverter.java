package br.com.dod.vcas.converter.impl;

import br.com.dod.vcas.audio.DemodulationResult;
import br.com.dod.vcas.audio.DemodulatorListener;
import br.com.dod.vcas.audio.DemodulatorOptions;
import br.com.dod.vcas.audio.PcmAudioData;
import br.com.dod.vcas.audio.TapeDemodulator;
import br.com.dod.vcas.audio.WavReader;
import br.com.dod.vcas.converter.AbstractFileConverter;
import br.com.dod.vcas.exception.FlowException;
import br.com.dod.vcas.model.TapeSpeed;
import br.com.dod.vcas.tape.TapeImage;

/**
 * Converter for RIFF/WAVE PCM audio files into {@link TapeImage} using {@link TapeDemodulator}.
 */
public class WavConverter extends AbstractFileConverter {

    private static final int MIN_WAV_SIZE = 44;

    private final boolean inverted;
    private final boolean allowDirectRecordingFallback;

    /**
     * Create a {@link WavConverter} from a file path with TSX-compatible fallback enabled.
     *
     * @param inputFileName Path to the {@code .wav} file
     * @param speedHint Optional KCS speed hint ({@code null} auto-detects)
     * @throws FlowException If reading or validating the file fails
     */
    public WavConverter(String inputFileName, TapeSpeed speedHint) throws FlowException {
        this(inputFileName, speedHint, false, true);
    }

    /**
     * Create a {@link WavConverter} from a file path with full demodulation options.
     *
     * @param inputFileName Path to the {@code .wav} file
     * @param speedHint Optional KCS speed hint ({@code null} auto-detects)
     * @param inverted Whether input waveform polarity is inverted
     * @param allowDirectRecordingFallback Whether to emit {@code #15} Direct Recording blocks on non-KCS/noisy segments
     * @throws FlowException If reading or validating the file fails
     */
    public WavConverter(
            String inputFileName,
            TapeSpeed speedHint,
            boolean inverted,
            boolean allowDirectRecordingFallback) throws FlowException {
        super(inputFileName, speedHint);
        this.inverted = inverted;
        this.allowDirectRecordingFallback = allowDirectRecordingFallback;
    }

    /**
     * Create a {@link WavConverter} from in-memory WAV bytes with TSX-compatible fallback enabled.
     *
     * @param inputFileName Original file name (optional)
     * @param inputData Raw WAV bytes
     * @param speedHint Optional KCS speed hint ({@code null} auto-detects)
     * @throws FlowException If validating the input fails
     */
    public WavConverter(String inputFileName, byte[] inputData, TapeSpeed speedHint) throws FlowException {
        this(inputFileName, inputData, speedHint, false, true);
    }

    /**
     * Create a {@link WavConverter} from in-memory WAV bytes with full demodulation options.
     *
     * @param inputFileName Original file name (optional)
     * @param inputData Raw WAV bytes
     * @param speedHint Optional KCS speed hint ({@code null} auto-detects)
     * @param inverted Whether input waveform polarity is inverted
     * @param allowDirectRecordingFallback Whether to emit {@code #15} Direct Recording blocks on non-KCS/noisy segments
     * @throws FlowException If validating the input fails
     */
    public WavConverter(
            String inputFileName,
            byte[] inputData,
            TapeSpeed speedHint,
            boolean inverted,
            boolean allowDirectRecordingFallback) throws FlowException {
        super(inputFileName, inputData, speedHint);
        this.inverted = inverted;
        this.allowDirectRecordingFallback = allowDirectRecordingFallback;
    }

    @Override
    protected void validateMinFileSize() throws FlowException {
        if (inputMemPointer == null || inputMemPointer.length < MIN_WAV_SIZE) {
            throw FlowException.error("wav_invalid_format");
        }
    }

    /**
     * Demodulate the WAV input and return the full {@link DemodulationResult} including warnings and counts.
     *
     * @param listener Optional callback listener
     * @return Consolidated {@link DemodulationResult}
     * @throws FlowException If the WAV is invalid or yields no decodable tape blocks
     */
    public DemodulationResult demodulate(DemodulatorListener listener) throws FlowException {
        PcmAudioData pcm = WavReader.read(inputMemPointer);
        DemodulatorOptions options = new DemodulatorOptions(
                pcm.sampleRate(),
                speed,
                inverted,
                allowDirectRecordingFallback,
                DemodulatorOptions.DEFAULT_SIGNAL_THRESHOLD,
                DemodulatorOptions.DEFAULT_MIN_SILENCE_MS,
                DemodulatorOptions.DEFAULT_DIRECT_RECORDING_MAX_SR);
        TapeDemodulator demodulator = new TapeDemodulator(options, listener);
        float[] samples = pcm.samples();
        demodulator.feed(samples, 0, samples.length);
        DemodulationResult result = demodulator.finish(inputFileName);
        if (result.tapeImage().getBlocks().isEmpty()) {
            throw FlowException.error("tape_empty");
        }
        return result;
    }

    @Override
    public TapeImage convertToTape() throws FlowException {
        return demodulate(null).tapeImage();
    }
}

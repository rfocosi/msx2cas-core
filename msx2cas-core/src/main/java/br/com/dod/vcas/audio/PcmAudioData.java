package br.com.dod.vcas.audio;

/**
 * Immutable container for mono floating-point PCM audio normalized to {@code [-1.0f, 1.0f]}.
 *
 * @param sampleRate Audio sample rate in Hz
 * @param samples Mono PCM samples in {@code [-1.0f, 1.0f]}
 */
public record PcmAudioData(int sampleRate, float[] samples) {

    public PcmAudioData {
        samples = samples != null ? samples.clone() : new float[0];
    }

    @Override
    public float[] samples() {
        return samples.clone();
    }
}

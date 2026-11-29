package br.com.dod.vcas;

import java.nio.charset.StandardCharsets;
import java.util.List;

import org.junit.Test;

import br.com.dod.vcas.audio.DemodulationResult;
import br.com.dod.vcas.audio.DemodulatorListener;
import br.com.dod.vcas.audio.DemodulatorOptions;
import br.com.dod.vcas.audio.PcmAudioData;
import br.com.dod.vcas.audio.TapeDemodulator;
import br.com.dod.vcas.audio.WavReader;
import br.com.dod.vcas.model.SampleRate;
import br.com.dod.vcas.model.TapeSpeed;
import br.com.dod.vcas.tape.TapeBlock;
import br.com.dod.vcas.tape.TapeBlock.DirectRecordingBlock;
import br.com.dod.vcas.tape.TapeBlock.KcsBlock;
import br.com.dod.vcas.tape.TapeImage;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

public class TapeDemodulatorTest {

    private static final byte[] SAMPLE_ASCII = "10 PRINT \"MSX2CAS\"\n20 GOTO 10\n".getBytes(StandardCharsets.US_ASCII);

    @Test
    public void roundTrip1200_2400_3000Bps() throws Throwable {
        for (TapeSpeed speed : new TapeSpeed[] { TapeSpeed.BPS_1200, TapeSpeed.BPS_2400, TapeSpeed.BPS_3000 }) {
            VirtualCas encoder = new VirtualCas(speed, SampleRate.sr44100);
            TapeImage originalTape = encoder.convertToTape("hello.bas", SAMPLE_ASCII);
            byte[] wavBytes = encoder.convertToWav(originalTape).toBytes();

            PcmAudioData pcm = WavReader.read(wavBytes);
            TapeDemodulator demod = new TapeDemodulator(DemodulatorOptions.forTsx(pcm.sampleRate()), null);
            float[] samples = pcm.samples();
            demod.feed(samples, 0, samples.length);
            DemodulationResult result = demod.finish("hello.bas");

            assertEquals("Expected 0 framing errors at " + speed.bps(), 0, result.framingErrorCount());
            assertEquals("Expected 0 #15 blocks at " + speed.bps(), 0, result.directRecordingBlockCount());
            assertBlocksMatch(originalTape.getBlocks(), result.tapeImage().getBlocks());
        }
    }

    @Test
    public void toleratesInvertedPolarityDcOffsetAndLowAmplitude() throws Throwable {
        VirtualCas encoder = new VirtualCas(TapeSpeed.BPS_2400, SampleRate.sr44100).invertWaveform(true);
        TapeImage originalTape = encoder.convertToTape("inv.bas", SAMPLE_ASCII);
        byte[] wavBytes = encoder.convertToWav(originalTape).toBytes();

        PcmAudioData pcm = WavReader.read(wavBytes);
        float[] modified = pcm.samples();
        for (int i = 0; i < modified.length; i++) {
            modified[i] = modified[i] * 0.25f + 0.35f; // Low amplitude + strong DC offset
        }

        TapeDemodulator demod = new TapeDemodulator(DemodulatorOptions.forTsx(pcm.sampleRate()), null);
        // Feed in small streaming chunks to exercise chunked streaming
        int chunk = 512;
        for (int off = 0; off < modified.length; off += chunk) {
            demod.feed(modified, off, Math.min(chunk, modified.length - off));
        }
        DemodulationResult result = demod.finish("inv.bas");

        assertEquals(0, result.framingErrorCount());
        assertBlocksMatch(originalTape.getBlocks(), result.tapeImage().getBlocks());
    }

    @Test
    public void toleratesTapeSpeedDriftPlusMinusFivePercent() throws Throwable {
        VirtualCas encoder = new VirtualCas(TapeSpeed.BPS_2400, SampleRate.sr44100);
        TapeImage originalTape = encoder.convertToTape("drift.bas", SAMPLE_ASCII);
        byte[] wavBytes = encoder.convertToWav(originalTape).toBytes();
        PcmAudioData pcm = WavReader.read(wavBytes);

        for (double ratio : new double[] { 0.95, 1.05 }) {
            float[] drifted = resampleLinear(pcm.samples(), ratio);
            TapeDemodulator demod = new TapeDemodulator(DemodulatorOptions.forTsx(pcm.sampleRate()), null);
            demod.feed(drifted, 0, drifted.length);
            DemodulationResult result = demod.finish("drift.bas");

            assertEquals("Expected 0 framing errors at drift " + ratio, 0, result.framingErrorCount());
            assertBlocksMatch(originalTape.getBlocks(), result.tapeImage().getBlocks());
        }
    }

    @Test
    public void framingErrorFallsBackToDirectRecordingInTsxAndBestEffortInCas() throws Throwable {
        VirtualCas encoder = new VirtualCas(TapeSpeed.BPS_2400, SampleRate.sr44100);
        TapeImage originalTape = encoder.convertToTape("noisy.bas", SAMPLE_ASCII);
        byte[] wavBytes = encoder.convertToWav(originalTape).toBytes();
        PcmAudioData pcm = WavReader.read(wavBytes);

        // Corrupt a small region inside the data payload of the second block to induce a framing error
        float[] corrupted = pcm.samples();
        int corruptPos = (int) (corrupted.length * 0.75);
        for (int i = corruptPos; i < Math.min(corrupted.length, corruptPos + 60); i++) {
            corrupted[i] = 0.8f; // stretch pulse abnormally
        }

        // TSX mode: noisy block falls back to #15 DirectRecordingBlock
        TapeDemodulator tsxDemod = new TapeDemodulator(DemodulatorOptions.forTsx(pcm.sampleRate()), null);
        tsxDemod.feed(corrupted, 0, corrupted.length);
        DemodulationResult tsxResult = tsxDemod.finish("noisy.bas");
        assertTrue(tsxResult.framingErrorCount() > 0);
        assertTrue(tsxResult.directRecordingBlockCount() > 0);
        assertTrue(!tsxResult.warnings().isEmpty());
        assertTrue(tsxResult.tapeImage().getBlocks().stream().anyMatch(b -> b instanceof DirectRecordingBlock));

        // CAS mode: emits best-effort KcsBlock with warning
        TapeDemodulator casDemod = new TapeDemodulator(DemodulatorOptions.forCas(pcm.sampleRate()), null);
        casDemod.feed(corrupted, 0, corrupted.length);
        DemodulationResult casResult = casDemod.finish("noisy.bas");
        assertTrue(casResult.framingErrorCount() > 0);
        assertEquals(0, casResult.directRecordingBlockCount());
        assertTrue(casResult.kcsBlockCount() >= 1);
        assertTrue(!casResult.warnings().isEmpty());
    }

    @Test
    public void nonKcsTurboSignalFallsBackToDirectRecordingInTsx() throws Throwable {
        byte[] dummyBin = new byte[512];
        for (int i = 0; i < dummyBin.length; i++) {
            dummyBin[i] = (byte) i;
        }
        // Prepend MSX BIN header (0xFE + start + end + exec)
        byte[] binFile = new byte[7 + dummyBin.length];
        binFile[0] = (byte) 0xFE;
        binFile[1] = 0x00;
        binFile[2] = (byte) 0x90;
        binFile[3] = (byte) 0xFF;
        binFile[4] = (byte) 0x91;
        binFile[5] = 0x00;
        binFile[6] = (byte) 0x90;
        System.arraycopy(dummyBin, 0, binFile, 7, dummyBin.length);

        VirtualCas turboEncoder = new VirtualCas(TapeSpeed.BPS_2400, SampleRate.sr44100).turbo(true);
        byte[] wavBytes = turboEncoder.convertToWav("game.bin", binFile).toBytes();
        PcmAudioData pcm = WavReader.read(wavBytes);

        final int[] levelCallbacks = {0};
        DemodulatorListener listener = new DemodulatorListener() {
            @Override
            public void onSignalLevel(float peak, float rms, boolean signalActive) {
                levelCallbacks[0]++;
            }
        };

        TapeDemodulator demod = new TapeDemodulator(DemodulatorOptions.forTsx(pcm.sampleRate()), listener);
        demod.feed(pcm.samples(), 0, pcm.samples().length);
        DemodulationResult result = demod.finish("game.bin");

        assertTrue(levelCallbacks[0] > 0);
        assertTrue("Expected Stage-1 KCS blocks", result.kcsBlockCount() >= 1);
        assertTrue("Expected Stage-2 turbo block as #15 Direct Recording", result.directRecordingBlockCount() >= 1);
    }

    private static void assertBlocksMatch(List<TapeBlock> expected, List<TapeBlock> actual) {
        List<KcsBlock> expKcs = expected.stream()
                .filter(b -> b instanceof KcsBlock)
                .map(b -> (KcsBlock) b)
                .toList();
        List<KcsBlock> actKcs = actual.stream()
                .filter(b -> b instanceof KcsBlock)
                .map(b -> (KcsBlock) b)
                .toList();
        assertEquals("KCS block count mismatch", expKcs.size(), actKcs.size());
        for (int i = 0; i < expKcs.size(); i++) {
            assertArrayEquals("Payload mismatch at block " + i, expKcs.get(i).data(), actKcs.get(i).data());
        }
    }

    private static float[] resampleLinear(float[] input, double rateRatio) {
        int outLen = (int) Math.floor(input.length / rateRatio);
        float[] out = new float[outLen];
        for (int i = 0; i < outLen; i++) {
            double srcPos = i * rateRatio;
            int idx = (int) srcPos;
            double frac = srcPos - idx;
            float a = input[Math.min(idx, input.length - 1)];
            float b = input[Math.min(idx + 1, input.length - 1)];
            out[i] = (float) (a + (b - a) * frac);
        }
        return out;
    }
}

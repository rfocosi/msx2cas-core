package br.com.dod.vcas;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;

import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import br.com.dod.vcas.audio.Pcm16WavFileWriter;
import br.com.dod.vcas.audio.PcmAudioData;
import br.com.dod.vcas.audio.WavReader;
import br.com.dod.vcas.exception.FlowException;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.fail;

public class WavReaderTest {

    @Rule
    public TemporaryFolder tempFolder = new TemporaryFolder();

    @Test
    public void reads8BitUnsignedMonoWav() throws Throwable {
        byte[] pcm = new byte[] { (byte) 0x80, (byte) 0xFF, 0x00 };
        byte[] wav = buildWav(44100, 1, 8, 1, pcm, false);

        PcmAudioData data = WavReader.read(wav);
        assertEquals(44100, data.sampleRate());
        assertEquals(3, data.samples().length);
        assertEquals(0.0f, data.samples()[0], 1e-4f);
        assertEquals(127.0f / 128.0f, data.samples()[1], 1e-4f);
        assertEquals(-1.0f, data.samples()[2], 1e-4f);
    }

    @Test
    public void reads16BitStereoAndDownmixesToMonoWithExtraChunk() throws Throwable {
        ByteBuffer payload = ByteBuffer.allocate(8).order(ByteOrder.LITTLE_ENDIAN);
        // Frame 0: L=+16384 (0.5), R=-16384 (-0.5) => mono 0.0
        payload.putShort((short) 16384);
        payload.putShort((short) -16384);
        // Frame 1: L=+32767 (~1.0), R=+16384 (0.5) => mono ~0.75
        payload.putShort((short) 32767);
        payload.putShort((short) 16384);

        byte[] wav = buildWav(22050, 2, 16, 1, payload.array(), true);
        PcmAudioData data = WavReader.read(wav);

        assertEquals(22050, data.sampleRate());
        assertEquals(2, data.samples().length);
        assertEquals(0.0f, data.samples()[0], 1e-4f);
        assertEquals(0.75f, data.samples()[1], 1e-3f);
    }

    @Test
    public void rejectsNonPcmAndInvalidWav() {
        byte[] adpcm = buildWav(44100, 1, 16, 2, new byte[] { 0, 0, 0, 0 }, false);
        try {
            WavReader.read(adpcm);
            fail("Expected FlowException for non-PCM format");
        } catch (FlowException expected) {
            assertEquals("wav_unsupported_format", expected.getMessage());
        }

        try {
            WavReader.read("RIFF\u0000\u0000\u0000\u0000AVI ".getBytes(StandardCharsets.US_ASCII));
            fail("Expected FlowException for RIFF non-WAVE");
        } catch (FlowException expected) {
            assertEquals("wav_invalid_format", expected.getMessage());
        }
    }

    @Test
    public void streamingPcm16WavFileWriterProducesReadableWav() throws Throwable {
        File wavFile = tempFolder.newFile("recorded.wav");
        ByteBuffer samples = ByteBuffer.allocate(6).order(ByteOrder.LITTLE_ENDIAN);
        samples.putShort((short) 0);
        samples.putShort((short) 16384);
        samples.putShort((short) -16384);

        try (Pcm16WavFileWriter writer = new Pcm16WavFileWriter(wavFile, 48000)) {
            writer.writePcm16Le(samples.array(), 0, 6);
            assertEquals(6L, writer.getDataBytesWritten());
        }

        PcmAudioData readBack = WavReader.read(wavFile);
        assertEquals(48000, readBack.sampleRate());
        assertEquals(3, readBack.samples().length);
        assertEquals(0.0f, readBack.samples()[0], 1e-4f);
        assertEquals(0.5f, readBack.samples()[1], 1e-4f);
        assertEquals(-0.5f, readBack.samples()[2], 1e-4f);
    }

    private static byte[] buildWav(
            int sampleRate,
            int channels,
            int bitsPerSample,
            int formatTag,
            byte[] pcmData,
            boolean includeJunkChunk) {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        try {
            if (includeJunkChunk) {
                byte[] junkHeader = ByteBuffer.allocate(8).order(ByteOrder.LITTLE_ENDIAN)
                        .put("JUNK".getBytes(StandardCharsets.US_ASCII))
                        .putInt(3) // odd size to test RIFF word-alignment padding
                        .array();
                out.write(junkHeader);
                out.write(new byte[] { 1, 2, 3, 0 });
            }

            short blockAlign = (short) ((bitsPerSample * channels) / 8);
            int byteRate = sampleRate * blockAlign;
            byte[] fmt = ByteBuffer.allocate(24).order(ByteOrder.LITTLE_ENDIAN)
                    .put("fmt ".getBytes(StandardCharsets.US_ASCII))
                    .putInt(16)
                    .putShort((short) formatTag)
                    .putShort((short) channels)
                    .putInt(sampleRate)
                    .putInt(byteRate)
                    .putShort(blockAlign)
                    .putShort((short) bitsPerSample)
                    .array();
            out.write(fmt);

            byte[] dataHdr = ByteBuffer.allocate(8).order(ByteOrder.LITTLE_ENDIAN)
                    .put("data".getBytes(StandardCharsets.US_ASCII))
                    .putInt(pcmData.length)
                    .array();
            out.write(dataHdr);
            out.write(pcmData);

            byte[] body = out.toByteArray();
            byte[] riff = ByteBuffer.allocate(12).order(ByteOrder.LITTLE_ENDIAN)
                    .put("RIFF".getBytes(StandardCharsets.US_ASCII))
                    .putInt(body.length + 4)
                    .put("WAVE".getBytes(StandardCharsets.US_ASCII))
                    .array();

            byte[] full = new byte[riff.length + body.length];
            System.arraycopy(riff, 0, full, 0, riff.length);
            System.arraycopy(body, 0, full, riff.length, body.length);
            return full;
        } catch (Exception e) {
            throw new RuntimeException(e);
        }
    }
}

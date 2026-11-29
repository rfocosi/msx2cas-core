package br.com.dod.vcas;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import br.com.dod.vcas.model.FileType;
import br.com.dod.vcas.model.MapperType;
import br.com.dod.vcas.model.SampleRate;
import br.com.dod.vcas.model.TapeSpeed;
import br.com.dod.vcas.tape.TapeBlock.KcsBlock;
import br.com.dod.vcas.tape.TapeBlock.PauseBlock;
import br.com.dod.vcas.tape.TapeImage;
import br.com.dod.vcas.wav.TapePcmInputStream;
import br.com.dod.vcas.wav.TapePcmInputStream.BlockSpan;

public class InMemoryConversionTest {

    @Rule
    public TemporaryFolder tempFolder = new TemporaryFolder();

    @Test
    public void testInMemoryWavParityAcrossAllFormats() throws Exception, br.com.dod.vcas.exception.FlowException {
        assertParity("TEST.BAS", new byte[] { (byte) 0xFF, 0x01, 0x02, 0x03, 0x04, 0x05 }, new VirtualCas());
        assertParity("HELLO.TXT", "10 PRINT \"MSX\"\r\n20 GOTO 10\r\n".getBytes(StandardCharsets.US_ASCII), new VirtualCas());

        byte[] binBytes = new byte[] { (byte) 0xFE, 0x00, (byte) 0x90, 0x05, (byte) 0x90, 0x00, (byte) 0x90, (byte) 0xC9, 0x00, 0x00, 0x00, 0x00, 0x00 };
        assertParity("GAME.BIN", binBytes, new VirtualCas());
        assertParity("GAMET.BIN", binBytes, new VirtualCas().turbo(true).sampleRate(SampleRate.sr48000));

        byte[] rom16k = createSyntheticRom(16384, 0);
        assertParity("ROM16.ROM", rom16k, new VirtualCas().resetRom(true));
        assertParity("ROM16T.ROM", rom16k, new VirtualCas().turbo(true).sampleRate(SampleRate.sr48000));

        byte[] rom49k = createSyntheticRom(49152, 0x4000);
        VirtualCas rom49Vcas = new VirtualCas();
        assertEquals(FileType.ROM, rom49Vcas.detectFileType(rom49k));
        assertParity("ROM49.ROM", rom49k, rom49Vcas);

        byte[] megaRom = createSyntheticRom(65536, 0);
        assertParity("MEGA.ROM", megaRom, new VirtualCas().megaRam(true).mapperType(MapperType.AUTO).turbo(true));

        byte[] casBytes = new VirtualCas().convertToCas("TEST.BAS", new byte[] { (byte) 0xFF, 0x10, 0x20, 0x30, 0x40 }).toBytes();
        assertParity("TEST.CAS", casBytes, new VirtualCas().tapeSpeed(TapeSpeed.BPS_1200));

        TapeImage tsxTape = new TapeImage("TSXTEST", List.of(
                KcsBlock.msx(new byte[] { 0x01, 0x02, 0x03 }, TapeSpeed.BPS_2400, false, 200),
                new PauseBlock(0),
                KcsBlock.msx(new byte[] { 0x04, 0x05 }, TapeSpeed.BPS_2400, false, 100)
        ));
        byte[] tsxBytes = new VirtualCas().convertToTsx(tsxTape).toBytes();
        assertParity("MULTI.TSX", tsxBytes, new VirtualCas());
    }

    @Test
    public void testBlockSpansCoverStreamAndAlignWithStopPositions() throws Exception, br.com.dod.vcas.exception.FlowException {
        TapeImage tsxTape = new TapeImage("SPANS", List.of(
                KcsBlock.msx(new byte[] { 0x11, 0x22 }, TapeSpeed.BPS_2400, false, 50),
                new PauseBlock(0),
                KcsBlock.msx(new byte[] { 0x33, 0x44 }, TapeSpeed.BPS_2400, false, 50)
        ));
        byte[] tsxBytes = new VirtualCas().convertToTsx(tsxTape).toBytes();
        try (TapePcmInputStream stream = new VirtualCas().openPcmStream("SPANS.TSX", tsxBytes)) {
            List<BlockSpan> spans = stream.getBlockSpans();
            List<Long> stops = stream.getStopPositions();

            assertFalse(spans.isEmpty());
            assertEquals(1, stops.size());
            assertEquals(0L, spans.get(0).startSample());
            assertEquals(stream.getTotalSamples(), spans.get(spans.size() - 1).endSample());

            long prevEnd = 0L;
            int stopSpanCount = 0;
            for (BlockSpan span : spans) {
                assertEquals(prevEnd, span.startSample());
                assertTrue(span.endSample() > span.startSample());
                prevEnd = span.endSample();
                if (span.stopMarker()) {
                    stopSpanCount++;
                    assertTrue(stops.contains(span.startSample()));
                }
            }
            assertEquals(1, stopSpanCount);
        }
    }

    private void assertParity(String fileName, byte[] data, VirtualCas vcas) throws Exception, br.com.dod.vcas.exception.FlowException {
        Path file = tempFolder.newFile(fileName).toPath();
        Files.write(file, data);
        byte[] expectedWav = vcas.convertToWav(file.toString()).toBytes();
        byte[] actualWav = vcas.convertToWav(fileName, data).toBytes();
        assertArrayEquals("WAV mismatch for " + fileName, expectedWav, actualWav);
    }

    private static byte[] createSyntheticRom(int size, int headerOffset) {
        byte[] rom = new byte[size];
        rom[headerOffset] = 'A';
        rom[headerOffset + 1] = 'B';
        rom[headerOffset + 2] = 0x10;
        rom[headerOffset + 3] = 0x40;
        rom[headerOffset + 16] = (byte) 0xC9;
        return rom;
    }
}

package br.com.dod.vcas;

import java.nio.charset.StandardCharsets;

import org.junit.Test;

import br.com.dod.vcas.cas.CasOutput;
import br.com.dod.vcas.model.SampleRate;
import br.com.dod.vcas.model.TapeSpeed;
import br.com.dod.vcas.tape.TapeBlock.KcsBlock;
import br.com.dod.vcas.tape.TapeImage;
import br.com.dod.vcas.tsx.TsxOutput;
import br.com.dod.vcas.tsx.TsxParser;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

public class WavConverterTest {

    @Test
    public void virtualCasConvertsWavToTsxAndCas() throws Throwable {
        byte[] sourceBas = "10 PRINT \"WAV ROUNDTRIP\"\n".getBytes(StandardCharsets.US_ASCII);
        VirtualCas encoder = new VirtualCas(TapeSpeed.BPS_2400, SampleRate.sr44100);
        TapeImage original = encoder.convertToTape("round.bas", sourceBas);
        byte[] wavBytes = encoder.convertToWav(original).toBytes();

        VirtualCas decoder = new VirtualCas();
        TsxOutput tsxOut = decoder.convertToTsx("round.wav", wavBytes);
        TapeImage parsedTsx = TsxParser.parse(tsxOut.toBytes(), "round.tsx");
        assertTrue(parsedTsx.getBlocks().stream().anyMatch(b -> b instanceof KcsBlock));

        CasOutput casOut = decoder.convertToCas("round.wav", wavBytes);
        assertEquals(1, casOut.getTracks().size());
        byte[] recovered = casOut.getTracks().get(0).getContentBytes();
        String recoveredText = new String(recovered, StandardCharsets.US_ASCII);
        assertTrue(recoveredText.startsWith("10 PRINT \"WAV ROUNDTRIP\""));
    }
}

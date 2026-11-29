package br.com.dod.vcas;

import org.junit.Test;

import br.com.dod.vcas.model.SampleRate;
import br.com.dod.vcas.model.TapeSpeed;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

public class RecordParamsTest {

    @Test
    public void defaultsToTsxAndTenSecondSilenceTimeout() {
        Params params = new Params(new String[] { "record" });
        RecordConfig cfg = params.getRecordConfig();

        assertNotNull(cfg);
        assertFalse(cfg.listDevices());
        assertNull(cfg.deviceSelector());
        assertEquals(OutputMode.TSX, cfg.outputMode());
        assertEquals("recording.tsx", cfg.outputName());
        assertNull(cfg.saveWavPath());
        assertEquals(SampleRate.sr44100, cfg.sampleRate());
        assertNull(cfg.speedHint());
        assertFalse(cfg.inverted());
        assertEquals(10, cfg.silenceTimeoutSeconds());
    }

    @Test
    public void parsesCasSaveWavDeviceAndCustomTimeout() {
        Params params = new Params(new String[] {
                "record",
                "-c", "game.cas",
                "--device", "Line In",
                "--save-wav",
                "--silence-timeout", "25",
                "-s", "48000",
                "-b", "1200",
                "-i"
        });
        RecordConfig cfg = params.getRecordConfig();

        assertNotNull(cfg);
        assertEquals(OutputMode.CAS, cfg.outputMode());
        assertEquals("game.cas", cfg.outputName());
        assertEquals("Line In", cfg.deviceSelector());
        assertEquals("game.wav", cfg.saveWavPath());
        assertEquals(25, cfg.silenceTimeoutSeconds());
        assertEquals(SampleRate.sr48000, cfg.sampleRate());
        assertEquals(TapeSpeed.BPS_1200, cfg.speedHint());
        assertTrue(cfg.inverted());
    }

    @Test
    public void parsesListDevicesAndSilenceTimeoutDisabled() {
        Params params = new Params(new String[] {
                "record",
                "--list-devices",
                "--silence-timeout-disabled",
                "--save-wav", "raw_capture.wav",
                "-t", "tape.tsx"
        });
        RecordConfig cfg = params.getRecordConfig();

        assertNotNull(cfg);
        assertTrue(cfg.listDevices());
        assertEquals(0, cfg.silenceTimeoutSeconds());
        assertEquals("raw_capture.wav", cfg.saveWavPath());
        assertEquals("tape.tsx", cfg.outputName());
    }

    @Test
    public void rejectsConflictingRecordOptions() {
        assertNull(new Params(new String[] { "record", "-t", "a.tsx", "-c", "b.cas" }).getRecordConfig());
        assertNull(new Params(new String[] { "record", "--silence-timeout", "5", "--silence-timeout-disabled" })
                .getRecordConfig());
        assertNull(new Params(new String[] { "record", "--silence-timeout", "0" }).getRecordConfig());
        assertNull(new Params(new String[] { "record", "--unknown-flag" }).getRecordConfig());
    }
}

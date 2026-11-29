package br.com.dod.vcas;

import java.io.ByteArrayOutputStream;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;

import org.junit.Test;

import br.com.dod.vcas.model.SampleRate;
import br.com.dod.vcas.model.TapeSpeed;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

public class RecordParamsTest {

    private static String captureStdout(Runnable action) {
        PrintStream originalOut = System.out;
        ByteArrayOutputStream captured = new ByteArrayOutputStream();
        try {
            System.setOut(new PrintStream(captured, true, StandardCharsets.UTF_8));
            action.run();
        } finally {
            System.setOut(originalOut);
        }
        return captured.toString(StandardCharsets.UTF_8);
    }

    @Test
    public void defaultsToTsxAndTenSecondSilenceTimeout() {
        Params params = new Params(new String[] { "record" });
        RecordConfig cfg = params.getRecordConfig();

        assertEquals(Subcommand.RECORD, params.subcommand());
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
    public void rejectsConflictingRecordOptionsAndPrintsRecordUsage() {
        assertNull(new Params(new String[] { "record", "-t", "a.tsx", "-c", "b.cas" }).getRecordConfig());
        assertNull(new Params(new String[] { "record", "--silence-timeout", "5", "--silence-timeout-disabled" })
                .getRecordConfig());
        assertNull(new Params(new String[] { "record", "--silence-timeout", "0" }).getRecordConfig());

        String errOutput = captureStdout(
                () -> assertNull(new Params(new String[] { "record", "--unknown-flag" }).getRecordConfig()));
        assertTrue(errOutput.contains("Usage: msx2cas record [options]"));
        assertTrue(errOutput.contains("--list-devices"));
        assertFalse(errOutput.contains("--megarom"));
    }

    @Test
    public void recordHelpPrintsOnlyRecordOptions() {
        for (String[] helpArgs : new String[][] {
                { "record", "-h" }, { "record", "--help" }, { "help", "record" }
        }) {
            String output = captureStdout(() -> {
                Params params = new Params(helpArgs);
                assertNull(params.getRecordConfig());
            });
            assertTrue(output.contains("Usage: msx2cas record [options]"));
            assertTrue(output.contains("--list-devices"));
            assertTrue(output.contains("--silence-timeout"));
            assertTrue(output.contains("Recording controls:"));
            assertFalse(output.contains("--megarom"));
            assertFalse(output.contains("--reset"));
            assertFalse(output.contains("--turbo"));
        }
    }
}

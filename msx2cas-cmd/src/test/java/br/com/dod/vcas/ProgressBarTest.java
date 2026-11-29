package br.com.dod.vcas;

import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

public class ProgressBarTest {

    @Test
    public void playbackProgressBarWidthIs78() {
        assertEquals(78, Main.PROGRESS_BAR_WIDTH);
    }

    @Test
    public void vuBarFits80ColumnTerminalAndClampsPeaks() {
        assertEquals(48, AudioRecorder.VU_BAR_WIDTH);

        int inner = AudioRecorder.VU_BAR_WIDTH - 2;
        int halfFilled = inner / 2;

        String empty = AudioRecorder.renderVuBar(0.0f);
        assertEquals(48, empty.length());
        assertEquals("[" + "-".repeat(inner) + "]", empty);

        String half = AudioRecorder.renderVuBar(0.5f);
        assertEquals(48, half.length());
        assertEquals("[" + "#".repeat(halfFilled) + "-".repeat(inner - halfFilled) + "]", half);

        String full = AudioRecorder.renderVuBar(1.0f);
        assertEquals(48, full.length());
        assertEquals("[" + "#".repeat(inner) + "]", full);

        assertEquals(empty, AudioRecorder.renderVuBar(-0.5f));
        assertEquals(full, AudioRecorder.renderVuBar(1.5f));

        String statusLine = String.format("[WAIT] %s | %02d:%02d | blocks: %d   ", full, 99, 59, 99);
        assertTrue(statusLine.length() <= 80);
    }
}

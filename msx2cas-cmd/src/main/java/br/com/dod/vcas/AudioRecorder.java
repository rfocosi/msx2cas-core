package br.com.dod.vcas;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

import javax.sound.sampled.AudioFormat;
import javax.sound.sampled.AudioSystem;
import javax.sound.sampled.DataLine;
import javax.sound.sampled.LineUnavailableException;
import javax.sound.sampled.Mixer;
import javax.sound.sampled.TargetDataLine;

import org.jnativehook.GlobalScreen;
import org.jnativehook.NativeHookException;
import org.jnativehook.keyboard.NativeKeyEvent;
import org.jnativehook.keyboard.NativeKeyListener;

import br.com.dod.vcas.audio.DemodulationResult;
import br.com.dod.vcas.audio.DemodulatorListener;
import br.com.dod.vcas.audio.Pcm16WavFileWriter;
import br.com.dod.vcas.audio.TapeDemodulator;
import br.com.dod.vcas.cas.CasEncoder;
import br.com.dod.vcas.exception.FlowException;
import br.com.dod.vcas.tape.TapeBlock;
import br.com.dod.vcas.tsx.TsxWriter;
import br.com.dod.vcas.util.FileCommons;

/**
 * Live audio capture and real-time MSX cassette demodulation for {@code msx2cas record}.
 */
final class AudioRecorder implements NativeKeyListener {

    static final int VU_BAR_WIDTH = 48;

    private static volatile boolean recordingActive;
    private static volatile boolean stopRequested;

    private AudioRecorder() {}

    static List<Mixer.Info> listInputDevices() {
        List<Mixer.Info> devices = new ArrayList<>();
        DataLine.Info info = new DataLine.Info(TargetDataLine.class, new AudioFormat(44100f, 16, 1, true, false));
        for (Mixer.Info mixerInfo : AudioSystem.getMixerInfo()) {
            Mixer mixer = AudioSystem.getMixer(mixerInfo);
            if (mixer.isLineSupported(info)) {
                devices.add(mixerInfo);
            }
        }
        return devices;
    }

    static void printInputDevices() {
        List<Mixer.Info> devices = listInputDevices();
        if (devices.isEmpty()) {
            System.out.println("No audio input devices found.");
            return;
        }
        System.out.println("Available audio input devices:");
        for (int i = 0; i < devices.size(); i++) {
            Mixer.Info info = devices.get(i);
            System.out.printf("  [%d] %s (%s)%n", i, info.getName(), info.getDescription());
        }
    }

    static void record(RecordConfig config) throws Exception, FlowException {
        int sampleRate = config.sampleRate().intValue();
        AudioFormat format = new AudioFormat(sampleRate, 16, 1, true, false);
        TargetDataLine line = openTargetDataLine(config.deviceSelector(), format);

        boolean allowDirectFallback = config.outputMode() == OutputMode.TSX;
        VirtualCas vcas = new VirtualCas(config.speedHint(), config.sampleRate())
                .invertWaveform(config.inverted());

        final int[] decodedCount = {0};
        final boolean[] sawSignalThisChunk = {false};
        final float[] lastPeak = {0.0f};

        DemodulatorListener listener = new DemodulatorListener() {
            @Override
            public void onSignalLevel(float peak, float rms, boolean signalActive) {
                lastPeak[0] = peak;
                if (signalActive) {
                    sawSignalThisChunk[0] = true;
                }
            }

            @Override
            public void onBlockDecoded(int blockIndex, TapeBlock block, String summary) {
                decodedCount[0]++;
                System.out.println();
                System.out.println("Decoded block #" + (blockIndex + 1) + ": " + summary);
            }

            @Override
            public void onWarning(String message) {
                System.out.println();
                System.out.println("Warning: " + message);
            }
        };

        TapeDemodulator demodulator = vcas.createDemodulator(sampleRate, allowDirectFallback, listener);

        recordingActive = false;
        stopRequested = false;

        boolean keyListener = true;
        AudioRecorder hookHandler = new AudioRecorder();
        try {
            if (!GlobalScreen.isNativeHookRegistered()) {
                GlobalScreen.registerNativeHook();
            }
            GlobalScreen.addNativeKeyListener(hookHandler);
        } catch (NativeHookException nhe) {
            System.out.println("Global hotkeys disabled (" + nhe.getMessage() + "). Press [ENTER] to stop and save.");
            keyListener = false;
        }

        System.out.println("Recording target: " + config.outputName() + " (" + config.outputMode() + ")");
        if (config.saveWavPath() != null) {
            System.out.println("Raw WAV backup: " + config.saveWavPath());
        }
        System.out.println("Sample Rate: " + sampleRate + " Hz | Speed: "
                + (config.speedHint() != null ? config.speedHint().bps() + " bps" : "auto"));
        System.out.println("Silence timeout: " + (config.silenceTimeoutSeconds() > 0
                ? config.silenceTimeoutSeconds() + "s after first signal"
                : "disabled"));
        System.out.println(keyListener
                ? "Waiting for tape signal... ([SPACE] Start/Pause | [ESC] or [ENTER] Stop & Save)"
                : "Waiting for tape signal... (Press [ENTER] to Stop & Save)");

        int chunkFrames = Math.max(256, sampleRate / 20); // ~50ms
        byte[] pcmBuffer = new byte[chunkFrames * 2];

        Pcm16WavFileWriter wavBackup = config.saveWavPath() != null
                ? new Pcm16WavFileWriter(new File(config.saveWavPath()), sampleRate)
                : null;

        long startWallMs = System.currentTimeMillis();
        long silenceMs = 0L;
        boolean hasSeenSignal = false;

        try {
            line.open(format, Math.max(4096, chunkFrames * 8));
            line.start();

            while (!stopRequested) {
                if (checkEnterPressed()) {
                    stopRequested = true;
                    break;
                }

                int bytesRead = line.read(pcmBuffer, 0, pcmBuffer.length);
                if (bytesRead <= 0) {
                    continue;
                }

                long chunkMs = Math.round((bytesRead / 2.0) * 1000.0 / sampleRate);
                sawSignalThisChunk[0] = false;

                if (recordingActive || !hasSeenSignal) {
                    // Feed demodulator when waiting for auto-start or actively recording
                    if (!recordingActive) {
                        float peak = computePcm16Peak(pcmBuffer, bytesRead);
                        lastPeak[0] = peak;
                        if (peak >= 0.04f) {
                            recordingActive = true;
                            hasSeenSignal = true;
                            silenceMs = 0L;
                            System.out.println();
                            System.out.println("Signal detected! Recording started.");
                        }
                    }

                    if (recordingActive) {
                        demodulator.feedPcm16Le(pcmBuffer, 0, bytesRead);
                        if (wavBackup != null) {
                            wavBackup.writePcm16Le(pcmBuffer, 0, bytesRead);
                        }

                        if (sawSignalThisChunk[0] || lastPeak[0] >= 0.04f) {
                            hasSeenSignal = true;
                            silenceMs = 0L;
                        } else if (hasSeenSignal) {
                            silenceMs += chunkMs;
                            if (config.silenceTimeoutSeconds() > 0
                                    && silenceMs >= config.silenceTimeoutSeconds() * 1000L) {
                                System.out.println();
                                System.out.println("Silence timeout reached (" + config.silenceTimeoutSeconds() + "s). Stopping...");
                                stopRequested = true;
                                break;
                            }
                        }
                    }
                }

                long elapsedSec = (System.currentTimeMillis() - startWallMs) / 1000L;
                String stateLabel = recordingActive ? "REC" : "WAIT";
                System.out.printf("\r[%s] %s | %02d:%02d | blocks: %d   ",
                        stateLabel,
                        renderVuBar(lastPeak[0]),
                        elapsedSec / 60,
                        elapsedSec % 60,
                        decodedCount[0]);
            }
        } finally {
            System.out.println();
            if (line.isOpen()) {
                line.stop();
                line.close();
            }
            if (wavBackup != null) {
                wavBackup.close();
            }
            if (keyListener) {
                GlobalScreen.removeNativeKeyListener(hookHandler);
            }
        }

        String casName = FileCommons.getCasName(config.outputName());
        DemodulationResult result = demodulator.finish(casName);
        if (result.tapeImage().getBlocks().isEmpty()) {
            System.out.println("No tape blocks were decoded. Nothing saved.");
            return;
        }

        byte[] outputBytes = config.outputMode() == OutputMode.CAS
                ? new CasEncoder(result.tapeImage()).toBytes()
                : new TsxWriter(result.tapeImage()).toBytes();

        File outFile = resolveNonOverwritingFile(config.outputName());
        File parent = outFile.getParentFile();
        if (parent != null && !parent.exists()) {
            parent.mkdirs();
        }
        try (FileOutputStream fos = new FileOutputStream(outFile)) {
            fos.write(outputBytes);
        }

        System.out.println("Saved " + config.outputMode() + ": " + outFile.getAbsolutePath());
        System.out.println("Summary: " + result.kcsBlockCount() + " KCS block(s), "
                + result.directRecordingBlockCount() + " Direct Recording block(s), "
                + result.warnings().size() + " warning(s).");
        if (config.saveWavPath() != null) {
            System.out.println("Saved WAV: " + new File(config.saveWavPath()).getAbsolutePath());
        }
    }

    private static TargetDataLine openTargetDataLine(String selector, AudioFormat format)
            throws LineUnavailableException {
        DataLine.Info info = new DataLine.Info(TargetDataLine.class, format);
        if (selector == null || selector.isBlank()) {
            return (TargetDataLine) AudioSystem.getLine(info);
        }

        List<Mixer.Info> devices = listInputDevices();
        if (selector.matches("\\d+")) {
            int idx = Integer.parseInt(selector);
            if (idx < 0 || idx >= devices.size()) {
                throw new IllegalArgumentException("Audio input device index out of range: " + idx);
            }
            return (TargetDataLine) AudioSystem.getMixer(devices.get(idx)).getLine(info);
        }

        String needle = selector.toLowerCase(Locale.ROOT);
        for (Mixer.Info mixerInfo : devices) {
            if (mixerInfo.getName().toLowerCase(Locale.ROOT).contains(needle)) {
                return (TargetDataLine) AudioSystem.getMixer(mixerInfo).getLine(info);
            }
        }
        throw new IllegalArgumentException("Audio input device not found: " + selector);
    }

    private static File resolveNonOverwritingFile(String path) {
        File out = new File(path);
        int count = 1;
        while (out.exists() && count < 1000) {
            out = new File(path.replaceAll("(.+)(\\..{1,4})$", "$1" + (count++) + "$2"));
        }
        return out;
    }

    private static float computePcm16Peak(byte[] buf, int len) {
        float peak = 0.0f;
        for (int i = 0; i + 1 < len; i += 2) {
            int lo = buf[i] & 0xFF;
            int hi = buf[i + 1];
            short s = (short) ((hi << 8) | lo);
            float abs = Math.abs(s / 32768.0f);
            if (abs > peak) {
                peak = abs;
            }
        }
        return peak;
    }

    static String renderVuBar(float peak) {
        int innerWidth = VU_BAR_WIDTH - 2;
        int filled = Math.min(innerWidth, Math.max(0, Math.round(peak * innerWidth)));
        StringBuilder sb = new StringBuilder(VU_BAR_WIDTH);
        sb.append('[');
        for (int i = 0; i < innerWidth; i++) {
            sb.append(i < filled ? '#' : '-');
        }
        sb.append(']');
        return sb.toString();
    }

    private static boolean checkEnterPressed() {
        try {
            while (System.in.available() > 0) {
                int ch = System.in.read();
                if (ch == '\n' || ch == '\r') {
                    return true;
                }
            }
        } catch (IOException ignored) {
            // Non-interactive stdin
        }
        return false;
    }

    @Override
    public void nativeKeyReleased(NativeKeyEvent e) {
        if (e.getKeyCode() == NativeKeyEvent.VC_ESCAPE) {
            stopRequested = true;
        } else if (e.getKeyCode() == NativeKeyEvent.VC_SPACE) {
            recordingActive = !recordingActive;
        }
    }

    @Override
    public void nativeKeyPressed(NativeKeyEvent e) {}

    @Override
    public void nativeKeyTyped(NativeKeyEvent e) {}
}

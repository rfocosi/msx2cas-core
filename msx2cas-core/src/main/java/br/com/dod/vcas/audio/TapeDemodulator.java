package br.com.dod.vcas.audio;

import java.io.ByteArrayOutputStream;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

import br.com.dod.vcas.model.TapeSpeed;
import br.com.dod.vcas.tape.TapeBlock;
import br.com.dod.vcas.tape.TapeBlock.DirectRecordingBlock;
import br.com.dod.vcas.tape.TapeBlock.KcsBlock;
import br.com.dod.vcas.tape.TapeBlock.PauseBlock;
import br.com.dod.vcas.tape.TapeImage;
import br.com.dod.vcas.util.FileCommons;

/**
 * Pure-Java streaming PCM tape demodulator converting MSX cassette audio into {@link TapeImage}.
 * <p>
 * Supports standard MSX Kansas City Standard ({@code #4B}) at 1200/2400/3000 bps with automatic
 * speed calibration, DC-offset removal, adaptive hysteresis zero-crossing detection, and optional
 * {@code #15} Direct Recording fallback for non-KCS or noisy blocks when targeting TSX.
 */
public final class TapeDemodulator {

    private static final float DC_FILTER_ALPHA = 0.995f;
    private static final int MIN_PILOT_PULSES = 60;
    private static final double PILOT_TOLERANCE = 0.18;
    private static final double THRESHOLD_RATIO = 1.48;

    private final DemodulatorOptions options;
    private final DemodulatorListener listener;
    private final int levelWindowSamples;
    private final int minSilenceSamples;

    private final List<TapeBlock> blocks = new ArrayList<>();
    private final List<String> warnings = new ArrayList<>();

    private int kcsBlockCount;
    private int directRecordingBlockCount;
    private int framingErrorCount;

    // DC filter state
    private float prevRawX;
    private float prevFilteredY;

    // Level metering state
    private float windowPeak;
    private double windowSumSq;
    private int windowCount;

    // Segmentation state
    private boolean inSegment;
    private float[] segmentBuf = new float[65536];
    private int segmentLen;
    private int quietSamplesInSegment;
    private long silenceSamplesSinceLastBlock;
    private boolean hasEmittedBlock;

    /**
     * Create a streaming demodulator with the given options and optional listener.
     *
     * @param options Demodulation options
     * @param listener Optional real-time callback listener (may be {@code null})
     */
    public TapeDemodulator(DemodulatorOptions options, DemodulatorListener listener) {
        if (options == null) {
            throw new IllegalArgumentException("options must not be null");
        }
        this.options = options;
        this.listener = listener != null ? listener : new DemodulatorListener() {};
        this.levelWindowSamples = Math.max(1, options.sampleRate() / 20);
        this.minSilenceSamples = Math.max(1, (int) Math.round(options.minSilenceMs() * options.sampleRate() / 1000.0));
    }

    /**
     * Feed normalized mono PCM samples in {@code [-1.0f, 1.0f]}.
     *
     * @param samples Source array
     * @param offset Start index
     * @param length Number of samples to process
     */
    public void feed(float[] samples, int offset, int length) {
        if (samples == null || length <= 0) {
            return;
        }
        float enterThresh = options.signalThreshold();
        float exitThresh = enterThresh * 0.5f;
        float signFlip = options.inverted() ? -1.0f : 1.0f;

        int end = Math.min(samples.length, offset + length);
        for (int i = offset; i < end; i++) {
            float raw = samples[i] * signFlip;
            float y = raw - prevRawX + DC_FILTER_ALPHA * prevFilteredY;
            prevRawX = raw;
            prevFilteredY = y;

            float absY = Math.abs(y);
            if (absY > windowPeak) {
                windowPeak = absY;
            }
            windowSumSq += (double) y * y;
            windowCount++;
            if (windowCount >= levelWindowSamples) {
                float rms = (float) Math.sqrt(windowSumSq / windowCount);
                listener.onSignalLevel(windowPeak, rms, inSegment);
                windowPeak = 0.0f;
                windowSumSq = 0.0;
                windowCount = 0;
            }

            if (!inSegment) {
                if (absY >= enterThresh) {
                    inSegment = true;
                    segmentLen = 0;
                    quietSamplesInSegment = 0;
                    appendSegmentSample(y);
                } else if (hasEmittedBlock) {
                    silenceSamplesSinceLastBlock++;
                }
            } else {
                appendSegmentSample(y);
                if (absY < exitThresh) {
                    quietSamplesInSegment++;
                    if (quietSamplesInSegment >= minSilenceSamples) {
                        int activeLen = Math.max(0, segmentLen - quietSamplesInSegment);
                        flushSegment(activeLen);
                        inSegment = false;
                        segmentLen = 0;
                        silenceSamplesSinceLastBlock = quietSamplesInSegment;
                        quietSamplesInSegment = 0;
                    }
                } else {
                    quietSamplesInSegment = 0;
                }
            }
        }
    }

    /**
     * Feed 16-bit signed little-endian mono PCM bytes.
     *
     * @param pcmBytes Source byte buffer
     * @param offset Start byte offset
     * @param length Number of bytes (must be even; trailing odd byte is ignored)
     */
    public void feedPcm16Le(byte[] pcmBytes, int offset, int length) {
        if (pcmBytes == null || length < 2) {
            return;
        }
        int sampleCount = Math.min(length, pcmBytes.length - offset) / 2;
        if (sampleCount <= 0) {
            return;
        }
        float[] floatBuf = new float[sampleCount];
        for (int i = 0; i < sampleCount; i++) {
            int idx = offset + i * 2;
            int lo = pcmBytes[idx] & 0xFF;
            int hi = pcmBytes[idx + 1];
            short val = (short) ((hi << 8) | lo);
            floatBuf[i] = val / 32768.0f;
        }
        feed(floatBuf, 0, sampleCount);
    }

    /**
     * Finalize any pending active segment and build the resulting {@link DemodulationResult}.
     *
     * @param casName Display/short name for the resulting {@link TapeImage}
     * @return Consolidated {@link DemodulationResult}
     */
    public DemodulationResult finish(String casName) {
        if (windowCount > 0) {
            float rms = (float) Math.sqrt(windowSumSq / windowCount);
            listener.onSignalLevel(windowPeak, rms, inSegment);
            windowPeak = 0.0f;
            windowSumSq = 0.0;
            windowCount = 0;
        }
        if (inSegment && segmentLen > 0) {
            int activeLen = Math.max(0, segmentLen - quietSamplesInSegment);
            flushSegment(activeLen);
            inSegment = false;
            segmentLen = 0;
            quietSamplesInSegment = 0;
        }

        String shortName = casName != null ? FileCommons.getCasName(casName) : "";
        return new DemodulationResult(
                new TapeImage(shortName, blocks),
                warnings,
                kcsBlockCount,
                directRecordingBlockCount,
                framingErrorCount);
    }

    private void appendSegmentSample(float sample) {
        if (segmentLen == segmentBuf.length) {
            segmentBuf = Arrays.copyOf(segmentBuf, segmentBuf.length * 2);
        }
        segmentBuf[segmentLen++] = sample;
    }

    private void flushSegment(int activeLen) {
        if (activeLen < 32) {
            return;
        }
        if (hasEmittedBlock && silenceSamplesSinceLastBlock > 0) {
            int pauseMs = (int) Math.round(silenceSamplesSinceLastBlock * 1000.0 / options.sampleRate());
            applyPauseToPreviousBlock(pauseMs);
        }
        decodeSegment(segmentBuf, activeLen);
        silenceSamplesSinceLastBlock = 0;
    }

    private void applyPauseToPreviousBlock(int pauseMs) {
        if (pauseMs <= 0 || blocks.isEmpty()) {
            return;
        }
        int lastIdx = blocks.size() - 1;
        TapeBlock last = blocks.get(lastIdx);
        int clamped = Math.min(65535, pauseMs);
        if (last instanceof KcsBlock kcs) {
            blocks.set(lastIdx, new KcsBlock(
                    clamped,
                    kcs.pilotPulseLen(),
                    kcs.pilotPulses(),
                    kcs.zeroPulseLen(),
                    kcs.onePulseLen(),
                    kcs.bitCfg(),
                    kcs.byteCfg(),
                    kcs.data()));
        } else if (last instanceof DirectRecordingBlock drb) {
            blocks.set(lastIdx, new DirectRecordingBlock(
                    drb.tStatesPerSample(),
                    clamped,
                    drb.usedBitsInLastByte(),
                    drb.samples()));
        } else {
            blocks.add(new PauseBlock(clamped));
        }
        int overflow = pauseMs - clamped;
        while (overflow > 0) {
            int chunk = Math.min(65535, overflow);
            blocks.add(new PauseBlock(chunk));
            overflow -= chunk;
        }
    }

    private void decodeSegment(float[] samples, int len) {
        double[] halfCycles = extractHalfCycles(samples, len);
        PilotMatch pilot = findPilot(halfCycles);

        if (pilot == null) {
            if (options.allowDirectRecordingFallback()) {
                emitDirectRecording(samples, len, "Non-KCS signal detected; stored as #15 Direct Recording");
            } else {
                addWarning("Skipped non-KCS audio segment (" + formatDurationMs(len) + " ms) in CAS mode");
            }
            return;
        }

        KcsDecodeOutput decoded = decodeKcsBytes(halfCycles, pilot);
        if (decoded.data.length == 0) {
            if (options.allowDirectRecordingFallback()) {
                emitDirectRecording(samples, len, "Pilot found but no KCS bytes decoded; stored as #15 Direct Recording");
            } else {
                addWarning("Pilot detected (" + pilot.speed.bps() + " bps) but no bytes could be decoded");
            }
            return;
        }

        if (decoded.framingErrors > 0) {
            framingErrorCount += decoded.framingErrors;
            if (options.allowDirectRecordingFallback()) {
                emitDirectRecording(
                        samples,
                        len,
                        "KCS framing error (" + decoded.framingErrors + ") at " + pilot.speed.bps()
                                + " bps; stored block as #15 Direct Recording");
                return;
            } else {
                addWarning("KCS framing error (" + decoded.framingErrors + ") at " + pilot.speed.bps()
                        + " bps; emitting best-effort bytes (" + decoded.data.length + " bytes)");
            }
        }

        int pilotPulses = Math.min(65535, Math.max(1, pilot.pilotPulses));
        KcsBlock kcsBlock = new KcsBlock(
                0,
                pilot.speed.pilotPulseTStates(),
                pilotPulses,
                pilot.speed.zeroPulseTStates(),
                pilot.speed.onePulseTStates(),
                KcsBlock.MSX_BIT_CFG,
                KcsBlock.MSX_BYTE_CFG,
                decoded.data);

        int idx = blocks.size();
        blocks.add(kcsBlock);
        kcsBlockCount++;
        hasEmittedBlock = true;
        listener.onBlockDecoded(
                idx,
                kcsBlock,
                "KCS #4B (" + pilot.speed.bps() + " bps, " + decoded.data.length + " bytes)");
    }

    private void emitDirectRecording(float[] samples, int len, String warningMsg) {
        DirectRecordingBlock drb = quantizeDirectRecording(samples, len);
        int idx = blocks.size();
        blocks.add(drb);
        directRecordingBlockCount++;
        hasEmittedBlock = true;
        addWarning(warningMsg);
        listener.onBlockDecoded(
                idx,
                drb,
                "Direct Recording #15 (" + drb.samples().length + " bytes)");
    }

    private DirectRecordingBlock quantizeDirectRecording(float[] samples, int len) {
        int srcRate = options.sampleRate();
        int maxRate = options.directRecordingMaxSampleRate();
        int step = Math.max(1, (int) Math.ceil((double) srcRate / maxRate));
        double effectiveRate = (double) srcRate / step;
        int tStatesPerSample = Math.max(1, (int) Math.round(TapeSpeed.TSTATES_PER_SECOND / effectiveRate));

        int bitCount = (len + step - 1) / step;
        int byteCount = (bitCount + 7) / 8;
        byte[] packed = new byte[byteCount];

        int bitIdx = 0;
        for (int i = 0; i < len; i += step) {
            if (samples[i] >= 0.0f) {
                packed[bitIdx >>> 3] |= (byte) (1 << (7 - (bitIdx & 7)));
            }
            bitIdx++;
        }
        int usedBitsInLastByte = bitCount % 8;
        if (usedBitsInLastByte == 0 && bitCount > 0) {
            usedBitsInLastByte = 8;
        }
        return new DirectRecordingBlock(tStatesPerSample, 0, usedBitsInLastByte, packed);
    }

    private double[] extractHalfCycles(float[] samples, int len) {
        double[] crossings = new double[Math.max(16, len / 2)];
        int count = 0;

        float localPeak = 0.0f;
        int sign = 0;
        double lastCrossing = -1.0;

        for (int i = 0; i < len; i++) {
            float y = samples[i];
            float absY = Math.abs(y);
            if (absY > localPeak) {
                localPeak = absY;
            } else {
                localPeak *= 0.9995f;
            }
            float hyst = Math.max(0.01f, 0.15f * localPeak);

            if (sign == 0) {
                if (y > hyst) {
                    sign = 1;
                } else if (y < -hyst) {
                    sign = -1;
                }
            } else if ((sign > 0 && y < -hyst) || (sign < 0 && y > hyst)) {
                double crossing = i;
                if (i > 0) {
                    float prev = samples[i - 1];
                    float denom = prev - y;
                    if (Math.abs(denom) > 1e-6f) {
                        double frac = prev / denom;
                        if (frac >= 0.0 && frac <= 1.0) {
                            crossing = (i - 1) + frac;
                        }
                    }
                }
                if (lastCrossing >= 0.0) {
                    if (count == crossings.length) {
                        crossings = Arrays.copyOf(crossings, crossings.length * 2);
                    }
                    crossings[count++] = crossing - lastCrossing;
                }
                lastCrossing = crossing;
                sign = -sign;
            }
        }
        return Arrays.copyOf(crossings, count);
    }

    private PilotMatch findPilot(double[] halfCycles) {
        if (halfCycles.length < MIN_PILOT_PULSES) {
            return null;
        }
        TapeSpeed[] candidates = options.speedHint() != null
                ? new TapeSpeed[] { options.speedHint() }
                : new TapeSpeed[] { TapeSpeed.BPS_1200, TapeSpeed.BPS_2400, TapeSpeed.BPS_3000 };

        double minAllowed = Double.MAX_VALUE;
        double maxAllowed = 0.0;
        for (TapeSpeed s : candidates) {
            double expected = expectedOneHalfCycle(s);
            minAllowed = Math.min(minAllowed, expected * (1.0 - PILOT_TOLERANCE));
            maxAllowed = Math.max(maxAllowed, expected * (1.0 + PILOT_TOLERANCE));
        }

        int runStart = -1;
        int runLen = 0;
        double runSum = 0.0;

        for (int i = 0; i < halfCycles.length; i++) {
            double hc = halfCycles[i];
            if (hc >= minAllowed && hc <= maxAllowed) {
                if (runStart < 0) {
                    runStart = i;
                    runLen = 1;
                    runSum = hc;
                } else {
                    double avg = runSum / runLen;
                    if (hc >= avg * 0.65 && hc <= avg * 1.45) {
                        runLen++;
                        runSum += hc;
                    } else {
                        if (runLen >= MIN_PILOT_PULSES) {
                            PilotMatch match = buildPilotMatch(halfCycles, runStart, i, candidates);
                            if (match != null) {
                                return match;
                            }
                        }
                        runStart = i;
                        runLen = 1;
                        runSum = hc;
                    }
                }
            } else {
                if (runLen >= MIN_PILOT_PULSES) {
                    PilotMatch match = buildPilotMatch(halfCycles, runStart, i, candidates);
                    if (match != null) {
                        return match;
                    }
                }
                runStart = -1;
                runLen = 0;
                runSum = 0.0;
            }
        }

        if (runLen >= MIN_PILOT_PULSES) {
            return buildPilotMatch(halfCycles, runStart, halfCycles.length, candidates);
        }
        return null;
    }

    private PilotMatch buildPilotMatch(double[] halfCycles, int start, int end, TapeSpeed[] candidates) {
        int count = end - start;
        double[] slice = Arrays.copyOfRange(halfCycles, start, end);
        Arrays.sort(slice);
        double median = slice[count / 2];

        TapeSpeed bestSpeed = null;
        double bestDiff = Double.MAX_VALUE;
        for (TapeSpeed s : candidates) {
            double expected = expectedOneHalfCycle(s);
            double relDiff = Math.abs(median - expected) / expected;
            if (relDiff <= PILOT_TOLERANCE && relDiff < bestDiff) {
                bestDiff = relDiff;
                bestSpeed = s;
            }
        }
        if (bestSpeed == null) {
            return null;
        }
        return new PilotMatch(bestSpeed, median, count, end);
    }

    private double expectedOneHalfCycle(TapeSpeed speed) {
        return speed.onePulseTStates() * (double) options.sampleRate() / TapeSpeed.TSTATES_PER_SECOND;
    }

    private KcsDecodeOutput decodeKcsBytes(double[] halfCycles, PilotMatch pilot) {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        double p1 = pilot.medianP1;
        double threshold = p1 * THRESHOLD_RATIO;
        int idx = pilot.dataStartIndex;
        int framingErrors = 0;

        while (idx < halfCycles.length) {
            // Skip idle/trailing short '1' pulses between bytes
            while (idx < halfCycles.length && halfCycles[idx] <= threshold) {
                idx++;
            }
            if (idx >= halfCycles.length) {
                break;
            }

            // Start bit (0 = 2 long half-cycles)
            if (idx + 1 >= halfCycles.length) {
                break;
            }
            if (halfCycles[idx + 1] <= threshold) {
                framingErrors++;
                idx++;
                continue;
            }
            idx += 2;

            // 8 data bits LSB-first
            int value = 0;
            boolean byteFailed = false;
            for (int bit = 0; bit < 8; bit++) {
                if (idx >= halfCycles.length) {
                    framingErrors++;
                    byteFailed = true;
                    break;
                }
                if (halfCycles[idx] > threshold) {
                    // Logical 0: 2 long half-cycles
                    if (idx + 1 >= halfCycles.length || halfCycles[idx + 1] <= threshold) {
                        framingErrors++;
                        byteFailed = true;
                        idx++;
                        break;
                    }
                    idx += 2;
                } else {
                    // Logical 1: 4 short half-cycles
                    if (idx + 3 >= halfCycles.length) {
                        framingErrors++;
                        byteFailed = true;
                        idx = halfCycles.length;
                        break;
                    }
                    double sumShort = 0.0;
                    boolean allShort = true;
                    for (int k = 0; k < 4; k++) {
                        double hc = halfCycles[idx + k];
                        if (hc > threshold) {
                            allShort = false;
                            idx += k;
                            break;
                        }
                        sumShort += hc;
                    }
                    if (!allShort) {
                        framingErrors++;
                        byteFailed = true;
                        break;
                    }
                    p1 = 0.98 * p1 + 0.02 * (sumShort / 4.0);
                    threshold = p1 * THRESHOLD_RATIO;
                    value |= (1 << bit);
                    idx += 4;
                }
            }

            if (byteFailed) {
                continue;
            }

            // 2 stop bits (1 = 8 short half-cycles). At end of segment, accept >= 4 trailing short pulses cleanly.
            int stopPulses = 0;
            boolean stopFailed = false;
            while (stopPulses < 8 && idx < halfCycles.length) {
                if (halfCycles[idx] > threshold) {
                    if (stopPulses < 4) {
                        framingErrors++;
                        stopFailed = true;
                    }
                    break;
                }
                idx++;
                stopPulses++;
            }

            if (!stopFailed) {
                out.write(value);
            }
        }

        return new KcsDecodeOutput(out.toByteArray(), framingErrors);
    }

    private void addWarning(String message) {
        warnings.add(message);
        listener.onWarning(message);
    }

    private String formatDurationMs(int samples) {
        return String.valueOf(Math.round(samples * 1000.0 / options.sampleRate()));
    }

    private record PilotMatch(TapeSpeed speed, double medianP1, int pilotPulses, int dataStartIndex) {}

    private record KcsDecodeOutput(byte[] data, int framingErrors) {}
}

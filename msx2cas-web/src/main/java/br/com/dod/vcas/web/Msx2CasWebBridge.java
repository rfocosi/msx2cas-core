package br.com.dod.vcas.web;

import java.util.List;
import java.util.Locale;

import org.teavm.jso.JSExport;
import org.teavm.jso.typedarrays.Uint8Array;

import br.com.dod.vcas.VirtualCas;
import br.com.dod.vcas.converter.impl.MegaRomPatcher;
import br.com.dod.vcas.exception.FlowException;
import br.com.dod.vcas.model.FileType;
import br.com.dod.vcas.model.MapperType;
import br.com.dod.vcas.model.SampleRate;
import br.com.dod.vcas.model.TapeProfile;
import br.com.dod.vcas.model.TapeSpeed;
import br.com.dod.vcas.tape.TapeImage;
import br.com.dod.vcas.util.FileCommons;
import br.com.dod.vcas.wav.TapePcmInputStream;
import br.com.dod.vcas.wav.TapePcmInputStream.BlockSpan;
import br.com.dod.vcas.wav.WavWriter;

/**
 * TeaVM JS bridge exposing {@link VirtualCas} and {@link TapePcmInputStream}
 * to the browser Web Worker without reflection or external JSON dependencies.
 */
public final class Msx2CasWebBridge {

    private static final int ROM_49K_MAX_SIZE = 50176;
    private static final int READ_BUFFER_SIZE = 32768;

    private static VirtualCas activeVirtualCas;
    private static TapeImage activeTapeImage;
    private static TapePcmInputStream activePcmStream;
    private static final byte[] READ_BUFFER = new byte[READ_BUFFER_SIZE];

    private Msx2CasWebBridge() {
    }

    public static void main(String[] args) {
        // TeaVM entry point
    }

    @JSExport
    public static String inspectFile(String fileName, Uint8Array data) {
        try {
            byte[] bytes = toJavaBytes(data);
            VirtualCas vcas = new VirtualCas();
            FileType fileType = vcas.detectFileType(bytes);
            String casName = FileCommons.getCasName(fileName != null ? fileName : "");

            boolean isRom = fileType == FileType.ROM;
            boolean isBin = fileType == FileType.BIN;
            boolean isTsx = fileType == FileType.TSX;
            boolean suggestMegaRam = isRom && bytes.length > ROM_49K_MAX_SIZE;

            String romCategory = "";
            String detectedMapper = "";
            if (isRom) {
                if (suggestMegaRam) {
                    romCategory = "MEGAROM";
                    detectedMapper = MegaRomPatcher.detectMapper(bytes).name().toLowerCase(Locale.ROOT);
                } else if (bytes.length > 32768) {
                    romCategory = "49K";
                } else if (bytes.length > 16384) {
                    romCategory = "32K";
                } else {
                    romCategory = "16K";
                }
            }

            StringBuilder sb = new StringBuilder(256);
            sb.append("{\"ok\":true");
            appendStr(sb, "fileType", fileType.name());
            appendNum(sb, "sizeBytes", bytes.length);
            appendStr(sb, "casName", casName);
            appendBool(sb, "suggestMegaRam", suggestMegaRam);
            appendStr(sb, "detectedMapper", detectedMapper);
            appendStr(sb, "romCategory", romCategory);
            appendBool(sb, "supportsTurbo", isRom || isBin);
            appendBool(sb, "supportsReset", isRom);
            appendBool(sb, "isTsx", isTsx);
            sb.append('}');
            return sb.toString();
        } catch (FlowException e) {
            return errorJson(e.getMessage(), e.getMessage());
        } catch (Throwable t) {
            return errorJson("unexpected_error", String.valueOf(t.getMessage()));
        }
    }

    @JSExport
    public static String loadTape(
            String fileName,
            Uint8Array data,
            String profileToken,
            int bps,
            int sampleRateHz,
            boolean turbo,
            boolean inverted,
            boolean resetRom,
            boolean megaRam,
            String mapperToken) {
        try {
            byte[] bytes = toJavaBytes(data);
            VirtualCas vcas = new VirtualCas();

            TapeProfile profile = TapeProfile.tryFromToken(profileToken);
            if (profile != null) {
                vcas.profile(profile);
            }

            if (bps < 0) {
                // Keep profile speed
            } else if (bps == 0) {
                vcas.tapeSpeed(null);
            } else {
                vcas.tapeSpeed(TapeSpeed.fromToken(Integer.toString(bps)));
            }

            if (sampleRateHz > 0) {
                vcas.sampleRate(SampleRate.fromHz(sampleRateHz));
            }

            MapperType mapper = (mapperToken != null && !mapperToken.isBlank())
                    ? MapperType.fromString(mapperToken)
                    : MapperType.AUTO;

            vcas.turbo(turbo)
                    .invertWaveform(inverted)
                    .resetRom(resetRom)
                    .megaRam(megaRam)
                    .mapperType(mapper);

            FileType fileType = vcas.detectFileType(bytes);
            TapeImage tapeImage = vcas.convertToTape(fileName, bytes);
            TapePcmInputStream pcmStream = vcas.openPcmStream(tapeImage);

            if (activePcmStream != null) {
                try {
                    activePcmStream.close();
                } catch (Exception ignored) {
                }
            }
            activeVirtualCas = vcas;
            activeTapeImage = tapeImage;
            activePcmStream = pcmStream;

            long totalSamples = pcmStream.getTotalSamples();
            int effectiveSr = pcmStream.getSampleRate().intValue();
            double durationSeconds = effectiveSr > 0 ? (double) totalSamples / effectiveSr : 0.0;

            StringBuilder sb = new StringBuilder(1024);
            sb.append("{\"ok\":true");
            appendStr(sb, "casName", pcmStream.casName());
            appendStr(sb, "fileType", fileType.name());
            appendNum(sb, "sampleRate", effectiveSr);
            appendNum(sb, "totalSamples", totalSamples);
            appendDouble(sb, "durationSeconds", durationSeconds);
            appendBool(sb, "inverted", pcmStream.isInverted());
            appendBool(sb, "casCompatible", tapeImage.isCasCompatible());

            sb.append(",\"stopPositions\":[");
            List<Long> stops = pcmStream.getStopPositions();
            for (int i = 0; i < stops.size(); i++) {
                if (i > 0) {
                    sb.append(',');
                }
                sb.append(stops.get(i));
            }
            sb.append(']');

            sb.append(",\"blockSpans\":[");
            List<BlockSpan> spans = pcmStream.getBlockSpans();
            for (int i = 0; i < spans.size(); i++) {
                BlockSpan span = spans.get(i);
                if (i > 0) {
                    sb.append(',');
                }
                sb.append('{');
                sb.append("\"index\":").append(span.blockIndex());
                appendNum(sb, "blockId", span.blockId());
                appendStr(sb, "typeName", span.typeName());
                appendStr(sb, "description", span.description());
                appendNum(sb, "startSample", span.startSample());
                appendNum(sb, "endSample", span.endSample());
                appendBool(sb, "stopMarker", span.stopMarker());
                sb.append('}');
            }
            sb.append("]}");
            return sb.toString();
        } catch (FlowException e) {
            return errorJson(e.getMessage(), e.getMessage());
        } catch (IllegalArgumentException e) {
            return errorJson("invalid_argument", e.getMessage());
        } catch (Throwable t) {
            return errorJson("unexpected_error", String.valueOf(t.getMessage()));
        }
    }

    @JSExport
    public static Uint8Array readPcmChunk(int maxSamples) {
        if (activePcmStream == null || maxSamples <= 0) {
            return Uint8Array.create(0);
        }
        int limit = Math.min(maxSamples, READ_BUFFER.length);
        int read = activePcmStream.read(READ_BUFFER, 0, limit);
        if (read <= 0) {
            return Uint8Array.create(0);
        }
        Uint8Array out = Uint8Array.create(read);
        for (int i = 0; i < read; i++) {
            out.set(i, (short) (READ_BUFFER[i] & 0xFF));
        }
        return out;
    }

    @JSExport
    public static void resetStream() {
        if (activePcmStream != null) {
            activePcmStream.reset();
        }
    }

    @JSExport
    public static double seekToSample(double targetSample) {
        if (activePcmStream == null) {
            return 0;
        }
        long clamped = Math.max(0L, Math.min(activePcmStream.getTotalSamples(), (long) targetSample));
        activePcmStream.reset();
        long remaining = clamped;
        while (remaining > 0) {
            int toRead = (int) Math.min(remaining, READ_BUFFER.length);
            int read = activePcmStream.read(READ_BUFFER, 0, toRead);
            if (read <= 0) {
                break;
            }
            remaining -= read;
        }
        return (double) activePcmStream.getPosition();
    }

    @JSExport
    public static Uint8Array exportWav(int overrideSampleRateHz) {
        if (activeTapeImage == null || activeVirtualCas == null) {
            return Uint8Array.create(0);
        }
        try {
            byte[] bytes;
            if (overrideSampleRateHz > 0) {
                SampleRate rate = SampleRate.fromHz(overrideSampleRateHz);
                boolean inverted = activePcmStream != null && activePcmStream.isInverted();
                bytes = new WavWriter(activeTapeImage, rate, inverted).toBytes();
            } else {
                bytes = activeVirtualCas.convertToWav(activeTapeImage).toBytes();
            }
            return toUint8Array(bytes);
        } catch (FlowException e) {
            return Uint8Array.create(0);
        }
    }

    @JSExport
    public static Uint8Array exportTsx() {
        if (activeTapeImage == null || activeVirtualCas == null) {
            return Uint8Array.create(0);
        }
        try {
            return toUint8Array(activeVirtualCas.convertToTsx(activeTapeImage).toBytes());
        } catch (FlowException e) {
            return Uint8Array.create(0);
        }
    }

    @JSExport
    public static Uint8Array exportCas() {
        if (activeTapeImage == null || activeVirtualCas == null) {
            return Uint8Array.create(0);
        }
        try {
            return toUint8Array(activeVirtualCas.convertToCas(activeTapeImage).toBytes());
        } catch (FlowException e) {
            return Uint8Array.create(0);
        }
    }

    private static byte[] toJavaBytes(Uint8Array data) {
        if (data == null) {
            return new byte[0];
        }
        int len = data.getLength();
        byte[] bytes = new byte[len];
        for (int i = 0; i < len; i++) {
            bytes[i] = (byte) data.get(i);
        }
        return bytes;
    }

    private static Uint8Array toUint8Array(byte[] bytes) {
        Uint8Array out = Uint8Array.create(bytes.length);
        for (int i = 0; i < bytes.length; i++) {
            out.set(i, (short) (bytes[i] & 0xFF));
        }
        return out;
    }

    private static String errorJson(String code, String message) {
        StringBuilder sb = new StringBuilder(128);
        sb.append("{\"ok\":false");
        appendStr(sb, "errorCode", code != null ? code : "error");
        appendStr(sb, "message", message != null ? message : "");
        sb.append('}');
        return sb.toString();
    }

    private static void appendStr(StringBuilder sb, String key, String value) {
        sb.append(",\"").append(key).append("\":\"");
        if (value != null) {
            for (int i = 0; i < value.length(); i++) {
                char c = value.charAt(i);
                switch (c) {
                    case '"' -> sb.append("\\\"");
                    case '\\' -> sb.append("\\\\");
                    case '\n' -> sb.append("\\n");
                    case '\r' -> sb.append("\\r");
                    case '\t' -> sb.append("\\t");
                    default -> {
                        if (c < 0x20) {
                            sb.append("\\u00");
                            if (c < 0x10) {
                                sb.append('0');
                            }
                            sb.append(Integer.toHexString(c));
                        } else {
                            sb.append(c);
                        }
                    }
                }
            }
        }
        sb.append('"');
    }

    private static void appendNum(StringBuilder sb, String key, long value) {
        sb.append(",\"").append(key).append("\":").append(value);
    }

    private static void appendDouble(StringBuilder sb, String key, double value) {
        sb.append(",\"").append(key).append("\":").append(value);
    }

    private static void appendBool(StringBuilder sb, String key, boolean value) {
        sb.append(",\"").append(key).append("\":").append(value);
    }
}

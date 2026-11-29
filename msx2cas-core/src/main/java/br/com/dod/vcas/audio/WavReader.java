package br.com.dod.vcas.audio;

import java.io.File;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.file.Files;

import br.com.dod.vcas.exception.FlowException;

/**
 * Pure-Java RIFF/WAVE PCM reader supporting 8-bit unsigned and 16-bit signed little-endian audio,
 * mono or multi-channel (downmixed to mono).
 */
public final class WavReader {

    private static final int PCM_FORMAT_TAG = 1;

    private WavReader() {}

    /**
     * Read and decode a WAV file from disk into mono normalized PCM.
     *
     * @param filePath Path to the WAV file
     * @return Decoded {@link PcmAudioData}
     * @throws FlowException If reading fails or the WAV format is invalid/unsupported
     */
    public static PcmAudioData read(String filePath) throws FlowException {
        if (filePath == null || filePath.isBlank()) {
            throw FlowException.error("wav_invalid_format");
        }
        return read(new File(filePath));
    }

    /**
     * Read and decode a WAV {@link File} into mono normalized PCM.
     *
     * @param file WAV file
     * @return Decoded {@link PcmAudioData}
     * @throws FlowException If reading fails or the WAV format is invalid/unsupported
     */
    public static PcmAudioData read(File file) throws FlowException {
        if (file == null || !file.isFile()) {
            throw FlowException.error("file_not_found");
        }
        try {
            return read(Files.readAllBytes(file.toPath()));
        } catch (IOException e) {
            throw FlowException.error("file_not_found");
        }
    }

    /**
     * Decode an in-memory RIFF/WAVE byte array into mono normalized PCM.
     *
     * @param wavBytes Raw WAV file bytes
     * @return Decoded {@link PcmAudioData}
     * @throws FlowException If the WAV header or chunks are invalid or unsupported
     */
    public static PcmAudioData read(byte[] wavBytes) throws FlowException {
        if (wavBytes == null || wavBytes.length < 44) {
            throw FlowException.error("wav_invalid_format");
        }
        if (!matchesAscii(wavBytes, 0, "RIFF") || !matchesAscii(wavBytes, 8, "WAVE")) {
            throw FlowException.error("wav_invalid_format");
        }

        ByteBuffer bb = ByteBuffer.wrap(wavBytes).order(ByteOrder.LITTLE_ENDIAN);
        int pos = 12;

        boolean hasFmt = false;
        int formatTag = 0;
        int channels = 0;
        int sampleRate = 0;
        int bitsPerSample = 0;

        int dataOffset = -1;
        int dataLength = 0;

        while (pos + 8 <= wavBytes.length) {
            String chunkId = ascii(wavBytes, pos, 4);
            long rawSize = Integer.toUnsignedLong(bb.getInt(pos + 4));
            pos += 8;

            int available = wavBytes.length - pos;
            if (rawSize < 0 || rawSize > available) {
                if ("data".equals(chunkId) && available > 0) {
                    // Tolerate truncated RIFF/data size metadata on partially written files
                    rawSize = available;
                } else {
                    throw FlowException.error("wav_invalid_format");
                }
            }
            int chunkSize = (int) rawSize;

            if ("fmt ".equals(chunkId)) {
                if (chunkSize < 16) {
                    throw FlowException.error("wav_invalid_format");
                }
                formatTag = Short.toUnsignedInt(bb.getShort(pos));
                channels = Short.toUnsignedInt(bb.getShort(pos + 2));
                sampleRate = bb.getInt(pos + 4);
                bitsPerSample = Short.toUnsignedInt(bb.getShort(pos + 14));
                hasFmt = true;
            } else if ("data".equals(chunkId)) {
                dataOffset = pos;
                dataLength = chunkSize;
                if (hasFmt) {
                    break;
                }
            }

            pos += chunkSize;
            if ((chunkSize & 1) != 0 && pos < wavBytes.length) {
                pos++; // RIFF chunks are word-aligned
            }
        }

        if (!hasFmt || dataOffset < 0) {
            throw FlowException.error("wav_invalid_format");
        }
        if (formatTag != PCM_FORMAT_TAG || channels <= 0 || sampleRate <= 0
                || (bitsPerSample != 8 && bitsPerSample != 16)) {
            throw FlowException.error("wav_unsupported_format");
        }

        int bytesPerSample = bitsPerSample / 8;
        int frameBytes = bytesPerSample * channels;
        int frameCount = dataLength / frameBytes;
        float[] mono = new float[frameCount];

        if (bitsPerSample == 8) {
            for (int f = 0; f < frameCount; f++) {
                int base = dataOffset + f * frameBytes;
                float sum = 0.0f;
                for (int c = 0; c < channels; c++) {
                    int unsigned = wavBytes[base + c] & 0xFF;
                    sum += (unsigned - 128) / 128.0f;
                }
                mono[f] = sum / channels;
            }
        } else {
            for (int f = 0; f < frameCount; f++) {
                int base = dataOffset + f * frameBytes;
                float sum = 0.0f;
                for (int c = 0; c < channels; c++) {
                    short sample = bb.getShort(base + c * 2);
                    sum += sample / 32768.0f;
                }
                mono[f] = sum / channels;
            }
        }

        return new PcmAudioData(sampleRate, mono);
    }

    private static boolean matchesAscii(byte[] data, int offset, String expected) {
        if (offset < 0 || data.length - offset < expected.length()) {
            return false;
        }
        for (int i = 0; i < expected.length(); i++) {
            if ((data[offset + i] & 0xFF) != expected.charAt(i)) {
                return false;
            }
        }
        return true;
    }

    private static String ascii(byte[] data, int offset, int len) {
        StringBuilder sb = new StringBuilder(len);
        for (int i = 0; i < len; i++) {
            sb.append((char) (data[offset + i] & 0xFF));
        }
        return sb.toString();
    }
}

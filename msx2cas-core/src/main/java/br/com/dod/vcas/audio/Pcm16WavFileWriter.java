package br.com.dod.vcas.audio;

import java.io.File;
import java.io.IOException;
import java.io.RandomAccessFile;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;

/**
 * Pure-Java streaming 16-bit signed little-endian mono WAV file writer.
 * Writes a placeholder RIFF/WAVE header on construction and patches chunk sizes on {@link #close()}.
 */
public final class Pcm16WavFileWriter implements AutoCloseable {

    private static final int HEADER_SIZE = 44;

    private final RandomAccessFile raf;
    private final int sampleRate;
    private long dataBytesWritten;
    private boolean closed;

    /**
     * Open a WAV file for streaming 16-bit mono PCM writes.
     *
     * @param outputFile Target WAV file
     * @param sampleRate Audio sample rate in Hz
     * @throws IOException If opening or writing the initial header fails
     */
    public Pcm16WavFileWriter(File outputFile, int sampleRate) throws IOException {
        if (outputFile == null) {
            throw new IllegalArgumentException("outputFile must not be null");
        }
        if (sampleRate <= 0) {
            throw new IllegalArgumentException("sampleRate must be positive");
        }
        File parent = outputFile.getParentFile();
        if (parent != null && !parent.exists()) {
            parent.mkdirs();
        }
        this.sampleRate = sampleRate;
        this.raf = new RandomAccessFile(outputFile, "rw");
        this.raf.setLength(0L);
        this.raf.write(buildHeader(sampleRate, 0L));
    }

    /**
     * Append raw 16-bit signed little-endian mono PCM bytes.
     *
     * @param pcmBytes Source buffer
     * @param offset Start offset in bytes
     * @param length Number of bytes to write
     * @throws IOException If writing fails
     */
    public void writePcm16Le(byte[] pcmBytes, int offset, int length) throws IOException {
        if (closed || length <= 0) {
            return;
        }
        raf.write(pcmBytes, offset, length);
        dataBytesWritten += length;
    }

    /**
     * Get the total number of PCM payload bytes written so far.
     *
     * @return Payload size in bytes
     */
    public long getDataBytesWritten() {
        return dataBytesWritten;
    }

    @Override
    public void close() throws IOException {
        if (closed) {
            return;
        }
        closed = true;
        try {
            raf.seek(0L);
            raf.write(buildHeader(sampleRate, dataBytesWritten));
        } finally {
            raf.close();
        }
    }

    private static byte[] buildHeader(int sampleRate, long dataSize) {
        short channels = 1;
        short bitsPerSample = 16;
        short blockAlign = (short) ((bitsPerSample * channels) / 8);
        int byteRate = sampleRate * blockAlign;
        int clampedDataSize = (int) Math.min(dataSize, 0x7FFF_FFC0L);

        return ByteBuffer.allocate(HEADER_SIZE)
                .order(ByteOrder.LITTLE_ENDIAN)
                .put("RIFF".getBytes(StandardCharsets.US_ASCII))
                .putInt(clampedDataSize + 36)
                .put("WAVE".getBytes(StandardCharsets.US_ASCII))
                .put("fmt ".getBytes(StandardCharsets.US_ASCII))
                .putInt(16)
                .putShort((short) 1) // PCM
                .putShort(channels)
                .putInt(sampleRate)
                .putInt(byteRate)
                .putShort(blockAlign)
                .putShort(bitsPerSample)
                .put("data".getBytes(StandardCharsets.US_ASCII))
                .putInt(clampedDataSize)
                .array();
    }
}

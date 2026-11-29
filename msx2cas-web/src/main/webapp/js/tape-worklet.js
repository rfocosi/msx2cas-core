const RING_CAPACITY = 96000;
const CHUNK_REQUEST_SIZE = 16384;

class TapeStreamProcessor extends AudioWorkletProcessor {
    constructor() {
        super();
        this.ring = new Float32Array(RING_CAPACITY);
        this.readIdx = 0;
        this.writeIdx = 0;
        this.buffered = 0;

        this.playing = false;
        this.eof = false;
        this.chunkRequested = false;

        this.samplesPlayed = 0;
        this.totalSamples = 0;
        this.stopPositions = [];
        this.nextStopIndex = 0;

        this.lastProgressSample = 0;
        this.progressInterval = Math.max(1024, Math.floor(sampleRate / 20));
        this.lowWatermark = Math.min(32768, Math.floor(sampleRate * 0.6));
        this.workerPort = null;

        this.port.onmessage = (event) => this.onMainMessage(event);
    }

    onMainMessage(event) {
        const msg = event.data;
        if (!msg) {
            return;
        }
        switch (msg.type) {
            case 'attach-worker-port': {
                if (this.workerPort) {
                    this.workerPort.onmessage = null;
                }
                this.workerPort = event.ports && event.ports[0] ? event.ports[0] : null;
                if (this.workerPort) {
                    this.workerPort.onmessage = (we) => this.onWorkerMessage(we.data);
                }
                break;
            }
            case 'configure': {
                this.totalSamples = msg.totalSamples || 0;
                this.stopPositions = Array.isArray(msg.stopPositions) ? msg.stopPositions : [];
                this.flushInternal(msg.startSample || 0, false);
                break;
            }
            case 'play': {
                this.playing = true;
                this.requestMoreIfNeeded();
                break;
            }
            case 'pause': {
                this.playing = false;
                this.postProgress(true);
                break;
            }
            case 'stop': {
                this.playing = false;
                this.flushInternal(0, false);
                this.postProgress(true);
                break;
            }
            case 'flush': {
                this.flushInternal(msg.startSample || 0, Boolean(msg.autoRequest));
                this.postProgress(true);
                break;
            }
        }
    }

    onWorkerMessage(msg) {
        if (!msg || msg.type !== 'chunk') {
            return;
        }
        this.chunkRequested = false;
        if (msg.eof || !msg.samples || msg.samples.length === 0) {
            this.eof = true;
            return;
        }
        const samples = msg.samples;
        const space = RING_CAPACITY - this.buffered;
        const toWrite = Math.min(samples.length, space);
        for (let i = 0; i < toWrite; i++) {
            this.ring[this.writeIdx] = samples[i];
            this.writeIdx = (this.writeIdx + 1) % RING_CAPACITY;
        }
        this.buffered += toWrite;
        if (this.playing) {
            this.requestMoreIfNeeded();
        }
    }

    flushInternal(startSample, autoRequest) {
        this.readIdx = 0;
        this.writeIdx = 0;
        this.buffered = 0;
        this.eof = false;
        this.chunkRequested = false;
        this.samplesPlayed = startSample;
        this.lastProgressSample = startSample;

        let idx = 0;
        while (idx < this.stopPositions.length && this.stopPositions[idx] <= startSample) {
            idx++;
        }
        this.nextStopIndex = idx;

        if (autoRequest && this.workerPort) {
            this.chunkRequested = true;
            this.workerPort.postMessage({
                type: 'reset-and-stream',
                targetSample: startSample,
                frames: 32768
            });
        }
    }

    requestMoreIfNeeded() {
        if (!this.workerPort || this.eof || this.chunkRequested) {
            return;
        }
        if (this.buffered < this.lowWatermark) {
            this.chunkRequested = true;
            this.workerPort.postMessage({
                type: 'need-chunk',
                frames: Math.min(CHUNK_REQUEST_SIZE, RING_CAPACITY - this.buffered)
            });
        }
    }

    postProgress(force = false) {
        if (force || (this.samplesPlayed - this.lastProgressSample >= this.progressInterval)) {
            this.lastProgressSample = this.samplesPlayed;
            this.port.postMessage({
                type: 'progress',
                sample: this.samplesPlayed,
                buffered: this.buffered
            });
        }
    }

    process(inputs, outputs) {
        const output = outputs[0];
        if (!output || output.length === 0) {
            return true;
        }
        const ch0 = output[0];

        if (!this.playing) {
            ch0.fill(0);
            return true;
        }

        let stoppedByMarker = false;
        let ended = false;

        for (let i = 0; i < ch0.length; i++) {
            if (this.nextStopIndex < this.stopPositions.length
                    && this.samplesPlayed >= this.stopPositions[this.nextStopIndex]) {
                const markerIndex = this.nextStopIndex;
                this.nextStopIndex++;
                this.playing = false;
                ch0.fill(0, i);
                this.port.postMessage({
                    type: 'stop-marker',
                    stopIndex: markerIndex,
                    sample: this.samplesPlayed
                });
                stoppedByMarker = true;
                break;
            }

            if (this.buffered > 0) {
                ch0[i] = this.ring[this.readIdx];
                this.readIdx = (this.readIdx + 1) % RING_CAPACITY;
                this.buffered--;
                this.samplesPlayed++;
            } else if (this.eof) {
                this.playing = false;
                ch0.fill(0, i);
                this.port.postMessage({
                    type: 'ended',
                    sample: this.samplesPlayed
                });
                ended = true;
                break;
            } else {
                ch0[i] = 0;
            }
        }

        if (!stoppedByMarker && !ended) {
            this.requestMoreIfNeeded();
            this.postProgress(false);
        }

        return true;
    }
}

registerProcessor('tape-stream-processor', TapeStreamProcessor);

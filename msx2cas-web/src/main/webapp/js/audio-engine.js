const CANDIDATE_RATES = [11025, 22050, 33075, 44100, 48000];

export async function probeSupportedSampleRates() {
    const AudioCtx = window.AudioContext || window.webkitAudioContext;
    if (!AudioCtx) {
        return { nativeRate: 44100, supportedRates: [44100] };
    }

    let nativeRate = 44100;
    try {
        const base = new AudioCtx();
        nativeRate = base.sampleRate || 44100;
        await base.close();
    } catch {
        return { nativeRate: 44100, supportedRates: [44100, 48000] };
    }

    const supported = [];
    for (const hz of CANDIDATE_RATES) {
        try {
            const ctx = new AudioCtx({ sampleRate: hz });
            const actual = ctx.sampleRate;
            await ctx.close();
            if (actual === hz) {
                supported.push(hz);
            }
        } catch {
            // Rate rejected by browser/OS
        }
    }

    if (supported.length === 0) {
        const fallback = CANDIDATE_RATES.includes(nativeRate) ? nativeRate : 44100;
        supported.push(fallback);
    }

    return { nativeRate, supportedRates: supported };
}

export class TapeAudioEngine {
    constructor(workerClient, callbacks = {}) {
        this.worker = workerClient;
        this.callbacks = callbacks;

        this.audioCtx = null;
        this.workletNode = null;
        this.gainNode = null;
        this.analyserNode = null;
        this.workletModuleLoadedRate = null;

        this.useWorklet = true;
        this.tapeMeta = null;
        this.volume = 1.0;
        this.state = 'idle'; // idle | ready | playing | paused | stop_marker | ended
        this.currentSample = 0;
        this.wakeLock = null;

        // Fallback AudioBufferSourceNode pump state
        this.fallbackTimer = null;
        this.fallbackNextTime = 0;
        this.fallbackScheduledSample = 0;
        this.fallbackNextStopIdx = 0;
        this.fallbackEof = false;
        this.fallbackSources = new Set();

        document.addEventListener('visibilitychange', () => {
            if (document.visibilityState === 'visible' && this.state === 'playing') {
                this.acquireWakeLock();
            }
        });
    }

    getAnalyser() {
        return this.analyserNode;
    }

    getState() {
        return this.state;
    }

    async prepare(tapeMeta) {
        await this.teardownAudioGraph();
        this.tapeMeta = tapeMeta;
        this.currentSample = 0;
        this.setState('ready');

        const AudioCtx = window.AudioContext || window.webkitAudioContext;
        if (!AudioCtx) {
            throw new Error('Web Audio API is not supported in this browser.');
        }

        const targetRate = tapeMeta.sampleRate;
        this.audioCtx = new AudioCtx({ sampleRate: targetRate, latencyHint: 'playback' });
        this.gainNode = this.audioCtx.createGain();
        this.gainNode.gain.value = this.volume;

        this.analyserNode = this.audioCtx.createAnalyser();
        this.analyserNode.fftSize = 1024;
        this.analyserNode.smoothingTimeConstant = 0;

        this.gainNode.connect(this.analyserNode);
        this.analyserNode.connect(this.audioCtx.destination);

        this.useWorklet = Boolean(this.audioCtx.audioWorklet);
        if (this.useWorklet) {
            await this.audioCtx.audioWorklet.addModule('./js/tape-worklet.js');
            this.workletNode = new AudioWorkletNode(this.audioCtx, 'tape-stream-processor', {
                numberOfInputs: 0,
                numberOfOutputs: 1,
                outputChannelCount: [1]
            });
            this.workletNode.connect(this.gainNode);

            const channel = new MessageChannel();
            await this.worker.attachAudioPort(channel.port1);
            this.workletNode.port.postMessage({ type: 'attach-worker-port' }, [channel.port2]);

            this.workletNode.port.onmessage = (event) => this.handleWorkletMessage(event.data);
            this.workletNode.port.postMessage({
                type: 'configure',
                totalSamples: tapeMeta.totalSamples,
                stopPositions: tapeMeta.stopPositions || [],
                startSample: 0
            });
            this.workletNode.port.postMessage({ type: 'flush', startSample: 0, autoRequest: true });
        } else {
            this.fallbackScheduledSample = 0;
            this.fallbackNextStopIdx = 0;
            this.fallbackEof = false;
        }
    }

    handleWorkletMessage(msg) {
        if (!msg) {
            return;
        }
        if (msg.type === 'progress') {
            this.currentSample = msg.sample;
            this.callbacks.onProgress?.(msg.sample);
        } else if (msg.type === 'stop-marker') {
            this.currentSample = msg.sample;
            this.setState('stop_marker');
            this.releaseWakeLock();
            this.callbacks.onProgress?.(msg.sample);
            this.callbacks.onStopMarker?.(msg.stopIndex, msg.sample);
        } else if (msg.type === 'ended') {
            this.currentSample = msg.sample;
            this.setState('ended');
            this.releaseWakeLock();
            this.callbacks.onProgress?.(msg.sample);
            this.callbacks.onEnded?.();
        }
    }

    async play() {
        if (!this.tapeMeta || !this.audioCtx) {
            return;
        }
        if (this.audioCtx.state === 'suspended') {
            await this.audioCtx.resume();
        }
        if (this.state === 'ended') {
            await this.seek(0);
        }

        this.setState('playing');
        await this.acquireWakeLock();

        if (this.useWorklet && this.workletNode) {
            this.workletNode.port.postMessage({ type: 'play' });
        } else {
            this.startFallbackPump();
        }
    }

    async pause() {
        if (this.state !== 'playing') {
            return;
        }
        this.setState('paused');
        await this.releaseWakeLock();

        if (this.useWorklet && this.workletNode) {
            this.workletNode.port.postMessage({ type: 'pause' });
        } else {
            this.stopFallbackPump();
        }
    }

    async stop() {
        if (!this.tapeMeta) {
            return;
        }
        await this.releaseWakeLock();
        this.currentSample = 0;
        this.setState('ready');

        if (this.useWorklet && this.workletNode) {
            this.workletNode.port.postMessage({ type: 'stop' });
            this.workletNode.port.postMessage({ type: 'flush', startSample: 0, autoRequest: true });
        } else {
            this.stopFallbackPump();
            await this.worker.seek(0);
            this.fallbackScheduledSample = 0;
            this.fallbackNextStopIdx = 0;
            this.fallbackEof = false;
        }
        this.callbacks.onProgress?.(0);
    }

    async restart() {
        await this.seek(0);
        await this.play();
    }

    async seek(targetSample) {
        if (!this.tapeMeta) {
            return;
        }
        const clamped = Math.max(0, Math.min(this.tapeMeta.totalSamples, Math.floor(targetSample)));
        const wasPlaying = this.state === 'playing';

        if (this.useWorklet && this.workletNode) {
            if (wasPlaying) {
                this.workletNode.port.postMessage({ type: 'pause' });
            }
            this.currentSample = clamped;
            this.workletNode.port.postMessage({ type: 'flush', startSample: clamped, autoRequest: true });
            if (wasPlaying) {
                this.setState('playing');
                this.workletNode.port.postMessage({ type: 'play' });
            } else {
                this.setState('paused');
            }
        } else {
            this.stopFallbackPump();
            await this.worker.seek(clamped);
            this.currentSample = clamped;
            this.fallbackScheduledSample = clamped;
            this.fallbackEof = false;
            const stops = this.tapeMeta.stopPositions || [];
            let idx = 0;
            while (idx < stops.length && stops[idx] <= clamped) {
                idx++;
            }
            this.fallbackNextStopIdx = idx;
            if (wasPlaying) {
                this.startFallbackPump();
            } else {
                this.setState('paused');
            }
        }
        this.callbacks.onProgress?.(clamped);
    }

    setVolume(value) {
        this.volume = Math.max(0, Math.min(1, value));
        if (this.gainNode) {
            this.gainNode.gain.value = this.volume;
        }
    }

    startFallbackPump() {
        this.stopFallbackPump();
        this.fallbackNextTime = this.audioCtx.currentTime + 0.05;
        const pump = async () => {
            if (this.state !== 'playing') {
                return;
            }
            while (this.fallbackNextTime < this.audioCtx.currentTime + 0.6 && !this.fallbackEof) {
                const stops = this.tapeMeta.stopPositions || [];
                let maxFrames = Math.floor(this.tapeMeta.sampleRate * 0.25);
                let hitStop = false;

                if (this.fallbackNextStopIdx < stops.length) {
                    const dist = stops[this.fallbackNextStopIdx] - this.fallbackScheduledSample;
                    if (dist <= 0) {
                        const markerIdx = this.fallbackNextStopIdx;
                        this.fallbackNextStopIdx++;
                        this.setState('stop_marker');
                        this.releaseWakeLock();
                        this.callbacks.onStopMarker?.(markerIdx, this.fallbackScheduledSample);
                        return;
                    }
                    if (dist < maxFrames) {
                        maxFrames = dist;
                        hitStop = true;
                    }
                }

                const { samples, eof } = await this.worker.readChunk(maxFrames);
                if (eof || !samples || samples.length === 0) {
                    this.fallbackEof = true;
                    break;
                }

                const buf = this.audioCtx.createBuffer(1, samples.length, this.tapeMeta.sampleRate);
                buf.copyToChannel(samples, 0);
                const src = this.audioCtx.createBufferSource();
                src.buffer = buf;
                src.connect(this.gainNode);
                const startAt = Math.max(this.audioCtx.currentTime, this.fallbackNextTime);
                src.start(startAt);
                this.fallbackSources.add(src);
                const scheduledEndSample = this.fallbackScheduledSample + samples.length;
                src.onended = () => {
                    this.fallbackSources.delete(src);
                    if (this.state === 'playing') {
                        this.currentSample = scheduledEndSample;
                        this.callbacks.onProgress?.(this.currentSample);
                        if (hitStop) {
                            const markerIdx = this.fallbackNextStopIdx;
                            this.fallbackNextStopIdx++;
                            this.setState('stop_marker');
                            this.releaseWakeLock();
                            this.callbacks.onStopMarker?.(markerIdx, this.currentSample);
                        } else if (this.fallbackEof && this.fallbackSources.size === 0) {
                            this.setState('ended');
                            this.releaseWakeLock();
                            this.callbacks.onEnded?.();
                        }
                    }
                };
                this.fallbackNextTime = startAt + samples.length / this.tapeMeta.sampleRate;
                this.fallbackScheduledSample = scheduledEndSample;
            }
            if (this.state === 'playing') {
                this.fallbackTimer = setTimeout(pump, 100);
            }
        };
        pump();
    }

    stopFallbackPump() {
        if (this.fallbackTimer) {
            clearTimeout(this.fallbackTimer);
            this.fallbackTimer = null;
        }
        for (const src of this.fallbackSources) {
            try {
                src.onended = null;
                src.stop();
            } catch {
                // ignore
            }
        }
        this.fallbackSources.clear();
    }

    async teardownAudioGraph() {
        await this.releaseWakeLock();
        this.stopFallbackPump();
        if (this.workletNode) {
            this.workletNode.port.onmessage = null;
            this.workletNode.disconnect();
            this.workletNode = null;
        }
        if (this.audioCtx) {
            try {
                await this.audioCtx.close();
            } catch {
                // ignore
            }
            this.audioCtx = null;
        }
        this.gainNode = null;
        this.analyserNode = null;
    }

    setState(next) {
        this.state = next;
        this.callbacks.onStateChange?.(next);
    }

    async acquireWakeLock() {
        if (!('wakeLock' in navigator) || this.wakeLock) {
            return;
        }
        try {
            this.wakeLock = await navigator.wakeLock.request('screen');
            this.wakeLock.addEventListener('release', () => {
                this.wakeLock = null;
                this.callbacks.onWakeLockChange?.(false);
            });
            this.callbacks.onWakeLockChange?.(true);
        } catch {
            this.callbacks.onWakeLockChange?.(false);
        }
    }

    async releaseWakeLock() {
        if (!this.wakeLock) {
            return;
        }
        try {
            await this.wakeLock.release();
        } catch {
            // ignore
        }
        this.wakeLock = null;
        this.callbacks.onWakeLockChange?.(false);
    }
}

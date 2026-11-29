import * as core from './msx2cas-core.js';

let initialized = false;
let initPromise = null;
let audioPort = null;

function ensureInit() {
    if (initialized) {
        return Promise.resolve();
    }
    if (!initPromise) {
        initPromise = new Promise((resolve) => {
            core.main([], () => {
                initialized = true;
                resolve();
            });
        });
    }
    return initPromise;
}

function pcmU8ToFloat32(u8) {
    const out = new Float32Array(u8.length);
    for (let i = 0; i < u8.length; i++) {
        const v = u8[i];
        out[i] = v === 0x80 ? 0.0 : (v === 0xFF ? 1.0 : (v - 128) / 128.0);
    }
    return out;
}

function sendChunkToAudioPort(frames) {
    if (!audioPort) {
        return;
    }
    const u8 = core.readPcmChunk(frames);
    if (!u8 || u8.length === 0) {
        audioPort.postMessage({ type: 'chunk', samples: new Float32Array(0), eof: true });
        return;
    }
    const f32 = pcmU8ToFloat32(u8);
    audioPort.postMessage({ type: 'chunk', samples: f32, eof: false }, [f32.buffer]);
}

function attachAudioPort(port) {
    if (audioPort) {
        audioPort.onmessage = null;
        try {
            audioPort.close();
        } catch {
            // ignore
        }
    }
    audioPort = port;
    audioPort.onmessage = (event) => {
        const msg = event.data;
        if (!msg) {
            return;
        }
        if (msg.type === 'need-chunk') {
            sendChunkToAudioPort(msg.frames || 16384);
        } else if (msg.type === 'reset-and-stream') {
            const target = msg.targetSample || 0;
            if (target > 0) {
                core.seekToSample(target);
            } else {
                core.resetStream();
            }
            sendChunkToAudioPort(msg.frames || 32768);
        }
    };
}

self.onmessage = async (event) => {
    const { id, type, payload } = event.data || {};
    try {
        await ensureInit();

        switch (type) {
            case 'init': {
                self.postMessage({ id, ok: true, result: { ready: true } });
                break;
            }
            case 'inspect': {
                const bytes = payload.bytes instanceof Uint8Array
                    ? payload.bytes
                    : new Uint8Array(payload.bytes);
                const json = core.inspectFile(payload.fileName || '', bytes);
                self.postMessage({ id, ok: true, result: JSON.parse(json) });
                break;
            }
            case 'load': {
                const bytes = payload.bytes instanceof Uint8Array
                    ? payload.bytes
                    : new Uint8Array(payload.bytes);
                const json = core.loadTape(
                    payload.fileName || '',
                    bytes,
                    payload.profile || '',
                    payload.bps ?? -1,
                    payload.sampleRate ?? 44100,
                    Boolean(payload.turbo),
                    Boolean(payload.inverted),
                    Boolean(payload.resetRom),
                    Boolean(payload.megaRam),
                    payload.mapper || 'auto'
                );
                self.postMessage({ id, ok: true, result: JSON.parse(json) });
                break;
            }
            case 'reset': {
                core.resetStream();
                self.postMessage({ id, ok: true, result: { position: 0 } });
                break;
            }
            case 'seek': {
                const pos = core.seekToSample(payload.sample || 0);
                self.postMessage({ id, ok: true, result: { position: pos } });
                break;
            }
            case 'read-chunk': {
                const u8 = core.readPcmChunk(payload.frames || 16384);
                if (!u8 || u8.length === 0) {
                    self.postMessage({ id, ok: true, result: { samples: new Float32Array(0), eof: true } });
                } else {
                    const f32 = pcmU8ToFloat32(u8);
                    self.postMessage(
                        { id, ok: true, result: { samples: f32, eof: false } },
                        [f32.buffer]
                    );
                }
                break;
            }
            case 'attach-audio-port': {
                if (event.ports && event.ports[0]) {
                    attachAudioPort(event.ports[0]);
                }
                self.postMessage({ id, ok: true, result: { attached: true } });
                break;
            }
            case 'export': {
                let u8;
                if (payload.format === 'wav') {
                    u8 = core.exportWav(payload.sampleRate || 0);
                } else if (payload.format === 'tsx') {
                    u8 = core.exportTsx();
                } else if (payload.format === 'cas') {
                    u8 = core.exportCas();
                } else {
                    throw new Error('Unsupported export format: ' + payload.format);
                }
                const copy = new Uint8Array(u8.length);
                copy.set(u8);
                self.postMessage(
                    { id, ok: true, result: { bytes: copy.buffer } },
                    [copy.buffer]
                );
                break;
            }
            default:
                self.postMessage({ id, ok: false, error: 'Unknown worker message type: ' + type });
        }
    } catch (err) {
        self.postMessage({
            id,
            ok: false,
            error: err && err.message ? err.message : String(err)
        });
    }
};

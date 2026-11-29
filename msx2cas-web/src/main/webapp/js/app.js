import { TapeAudioEngine, probeSupportedSampleRates } from './audio-engine.js';
import { MESSAGES, detectInitialLang, translateError } from './i18n.js';
import { getMsxCommandInfo } from './msx-commands.js';
import { Oscilloscope } from './oscilloscope.js';

if (!('switch' in HTMLInputElement.prototype)) {
    document.documentElement.classList.add('no-native-switch');
}

class WorkerClient {
    constructor() {
        this.worker = new Worker('./js/msx2cas-worker.js', { type: 'module' });
        this.nextId = 1;
        this.pending = new Map();
        this.worker.onmessage = (event) => {
            const { id, ok, result, error } = event.data || {};
            const entry = this.pending.get(id);
            if (!entry) {
                return;
            }
            this.pending.delete(id);
            if (ok) {
                entry.resolve(result);
            } else {
                entry.reject(new Error(error || 'Worker error'));
            }
        };
    }

    call(type, payload = {}, transfer = []) {
        const id = this.nextId++;
        return new Promise((resolve, reject) => {
            this.pending.set(id, { resolve, reject });
            this.worker.postMessage({ id, type, payload }, transfer);
        });
    }

    init() {
        return this.call('init');
    }

    inspect(fileName, bytes) {
        return this.call('inspect', { fileName, bytes });
    }

    load(params) {
        return this.call('load', params);
    }

    seek(sample) {
        return this.call('seek', { sample });
    }

    readChunk(frames) {
        return this.call('read-chunk', { frames });
    }

    attachAudioPort(port) {
        return this.call('attach-audio-port', {}, [port]);
    }

    exportFile(format, sampleRate = 0) {
        return this.call('export', { format, sampleRate });
    }
}

const el = {
    dropZone: document.getElementById('dropZone'),
    fileInput: document.getElementById('fileInput'),
    fileSummary: document.getElementById('fileSummary'),
    fileTypeBadge: document.getElementById('fileTypeBadge'),
    fileNameLabel: document.getElementById('fileNameLabel'),
    fileMetaDetails: document.getElementById('fileMetaDetails'),
    msxCommandCode: document.getElementById('msxCommandCode'),
    msxCommandNote: document.getElementById('msxCommandNote'),
    copyCmdBtn: document.getElementById('copyCmdBtn'),
    errorBanner: document.getElementById('errorBanner'),
    profileCards: Array.from(document.querySelectorAll('.profile-card')),
    tsxNativeNote: document.getElementById('tsxNativeNote'),
    megaRamAutoNote: document.getElementById('megaRamAutoNote'),
    speedSelect: document.getElementById('speedSelect'),
    sampleRateSelect: document.getElementById('sampleRateSelect'),
    wavRateSelect: document.getElementById('wavRateSelect'),
    mapperField: document.getElementById('mapperField'),
    mapperSelect: document.getElementById('mapperSelect'),
    turboSwitch: document.getElementById('turboSwitch'),
    invertSwitch: document.getElementById('invertSwitch'),
    resetSwitch: document.getElementById('resetSwitch'),
    megaRamSwitch: document.getElementById('megaRamSwitch'),
    statusLed: document.getElementById('statusLed'),
    statusText: document.getElementById('statusText'),
    oscCanvas: document.getElementById('oscilloscopeCanvas'),
    currentBlockLabel: document.getElementById('currentBlockLabel'),
    tapeStatsLabel: document.getElementById('tapeStatsLabel'),
    stopMarkerBanner: document.getElementById('stopMarkerBanner'),
    resumeMarkerBtn: document.getElementById('resumeMarkerBtn'),
    tapeProgress: document.getElementById('tapeProgress'),
    blockTimeline: document.getElementById('blockTimeline'),
    playPauseBtn: document.getElementById('playPauseBtn'),
    playPauseIcon: document.getElementById('playPauseIcon'),
    playPauseText: document.getElementById('playPauseText'),
    stopBtn: document.getElementById('stopBtn'),
    restartBtn: document.getElementById('restartBtn'),
    volumeSlider: document.getElementById('volumeSlider'),
    exportWavBtn: document.getElementById('exportWavBtn'),
    exportTsxBtn: document.getElementById('exportTsxBtn'),
    exportCasBtn: document.getElementById('exportCasBtn'),
    casCompatNote: document.getElementById('casCompatNote'),
    wakeLockBadge: document.getElementById('wakeLockBadge'),
    pwaBadge: document.getElementById('pwaBadge'),
    installPwaBtn: document.getElementById('installPwaBtn'),
    langToggle: document.getElementById('langToggle'),
    themeToggle: document.getElementById('themeToggle')
};

let deferredInstallPrompt = null;

const state = {
    lang: detectInitialLang(),
    fileName: null,
    fileBytes: null,
    inspectInfo: null,
    tapeMeta: null,
    profile: 'default',
    nativeRate: 44100,
    supportedRates: [44100, 48000]
};

const worker = new WorkerClient();
const oscilloscope = new Oscilloscope(el.oscCanvas);
const audio = new TapeAudioEngine(worker, {
    onProgress: (sample) => updateProgressUI(sample),
    onStateChange: (deckState) => updateDeckStateUI(deckState),
    onStopMarker: () => {
        oscilloscope.stop();
        el.stopMarkerBanner.classList.remove('is-hidden');
    },
    onEnded: () => {
        oscilloscope.stop();
    },
    onWakeLockChange: (active) => {
        el.wakeLockBadge.classList.toggle('is-hidden', !active);
    }
});

function t(key) {
    return (MESSAGES[state.lang] && MESSAGES[state.lang][key]) || MESSAGES.en[key] || key;
}

function applyTranslations() {
    document.documentElement.lang = state.lang === 'pt' ? 'pt-BR' : 'en';
    document.querySelectorAll('[data-i18n]').forEach((node) => {
        node.textContent = t(node.dataset.i18n);
    });
    document.querySelectorAll('[data-i18n-aria]').forEach((node) => {
        node.setAttribute('aria-label', t(node.dataset.i18nAria));
    });
    el.langToggle.textContent = t('langToggleLabel');
    if (!window.isSecureContext) {
        el.pwaBadge.textContent = t('pwaNeedsHttps');
    }
    renderSampleRateOptions(Number(el.sampleRateSelect.value) || undefined);
    if (state.inspectInfo) {
        updateCommandCard();
    }
    updateDeckStateUI(audio.getState());
}

function formatTime(seconds) {
    const s = Math.max(0, Math.floor(seconds));
    const m = Math.floor(s / 60);
    const r = s % 60;
    return `${String(m).padStart(2, '0')}:${String(r).padStart(2, '0')}`;
}

function formatSize(bytes) {
    if (bytes >= 1024 * 1024) {
        return `${(bytes / (1024 * 1024)).toFixed(2)} MB`;
    }
    if (bytes >= 1024) {
        return `${Math.round(bytes / 1024)} KB`;
    }
    return `${bytes} B`;
}

function renderSampleRateOptions(selectedHz) {
    const current = selectedHz || Number(el.sampleRateSelect.value) || state.supportedRates[0];
    el.sampleRateSelect.innerHTML = '';
    for (const hz of state.supportedRates) {
        const opt = document.createElement('option');
        opt.value = String(hz);
        opt.textContent = hz === state.nativeRate ? `${hz} Hz (${t('nativeBadge')})` : `${hz} Hz`;
        el.sampleRateSelect.appendChild(opt);
    }
    if (state.supportedRates.includes(current)) {
        el.sampleRateSelect.value = String(current);
    } else if (state.supportedRates.includes(state.nativeRate)) {
        el.sampleRateSelect.value = String(state.nativeRate);
    } else {
        el.sampleRateSelect.value = String(state.supportedRates[0]);
    }
}

function showError(msg) {
    el.errorBanner.textContent = msg;
    el.errorBanner.classList.remove('is-hidden');
}

function clearError() {
    el.errorBanner.textContent = '';
    el.errorBanner.classList.add('is-hidden');
}

function updateCommandCard() {
    if (!state.inspectInfo) {
        return;
    }
    const info = getMsxCommandInfo(state.inspectInfo, state.lang);
    el.msxCommandCode.textContent = info.command;
    el.msxCommandNote.textContent = info.note;
}

function applyProfileToControls(profileName) {
    state.profile = profileName;
    el.profileCards.forEach((btn) => {
        const active = btn.dataset.profile === profileName;
        btn.classList.toggle('is-active', active);
        btn.setAttribute('aria-pressed', String(active));
    });

    const isTsx = Boolean(state.inspectInfo?.isTsx);
    if (profileName === 'compatible') {
        el.speedSelect.value = isTsx ? '0' : '1200';
        el.turboSwitch.checked = false;
    } else if (profileName === 'fastest') {
        el.speedSelect.value = isTsx ? '0' : '2400';
        el.turboSwitch.checked = Boolean(state.inspectInfo?.supportsTurbo ?? true);
        if (state.supportedRates.includes(48000)) {
            el.sampleRateSelect.value = '48000';
        }
    } else {
        el.speedSelect.value = isTsx ? '0' : '2400';
        el.turboSwitch.checked = false;
    }
}

async function handleSelectedFile(file) {
    if (!file) {
        return;
    }
    clearError();
    try {
        const buffer = await file.arrayBuffer();
        const bytes = new Uint8Array(buffer);
        state.fileName = file.name;
        state.fileBytes = bytes;

        const info = await worker.inspect(file.name, bytes);
        if (!info.ok) {
            showError(translateError(state.lang, info.errorCode, info.message));
            return;
        }
        state.inspectInfo = info;

        el.fileSummary.classList.remove('is-hidden');
        el.fileTypeBadge.textContent = info.romCategory ? `${info.fileType} ${info.romCategory}` : info.fileType;
        el.fileNameLabel.textContent = file.name;
        el.fileMetaDetails.textContent = `${formatSize(info.sizeBytes)} • CAS: ${info.casName || '—'}`;
        updateCommandCard();

        el.tsxNativeNote.classList.toggle('is-hidden', !info.isTsx);
        el.megaRamAutoNote.classList.toggle('is-hidden', !info.suggestMegaRam);
        el.turboSwitch.disabled = !info.supportsTurbo;
        el.resetSwitch.disabled = !info.supportsReset;
        if (!info.supportsTurbo) {
            el.turboSwitch.checked = false;
        }
        if (!info.supportsReset) {
            el.resetSwitch.checked = false;
        }
        el.megaRamSwitch.checked = Boolean(info.suggestMegaRam);
        el.mapperField.classList.toggle('is-hidden', !info.suggestMegaRam && !el.megaRamSwitch.checked);
        if (info.detectedMapper) {
            el.mapperSelect.value = info.detectedMapper;
        }

        if (info.isTsx) {
            el.speedSelect.value = '0';
        } else if (el.speedSelect.value === '0') {
            el.speedSelect.value = state.profile === 'compatible' ? '1200' : '2400';
        }

        await convertAndPrepare();
    } catch (err) {
        showError(translateError(state.lang, 'generic', err.message));
    }
}

async function convertAndPrepare() {
    if (!state.fileBytes) {
        return;
    }
    clearError();
    await audio.stop();
    updateDeckStateUI('converting');

    try {
        const bps = Number(el.speedSelect.value);
        const sampleRate = Number(el.sampleRateSelect.value);
        const meta = await worker.load({
            fileName: state.fileName,
            bytes: state.fileBytes,
            profile: state.profile,
            bps,
            sampleRate,
            turbo: el.turboSwitch.checked,
            inverted: el.invertSwitch.checked,
            resetRom: el.resetSwitch.checked,
            megaRam: el.megaRamSwitch.checked,
            mapper: el.mapperSelect.value
        });

        if (!meta.ok) {
            updateDeckStateUI('idle');
            showError(translateError(state.lang, meta.errorCode, meta.message));
            return;
        }

        state.tapeMeta = meta;
        await audio.prepare(meta);
        oscilloscope.setAnalyser(audio.getAnalyser());

        renderTimeline(meta);
        updateProgressUI(0);
        el.playPauseBtn.disabled = false;
        el.stopBtn.disabled = false;
        el.restartBtn.disabled = false;
        el.exportWavBtn.disabled = false;
        el.exportTsxBtn.disabled = false;
        el.exportCasBtn.disabled = !meta.casCompatible;
        el.casCompatNote.classList.toggle('is-hidden', meta.casCompatible);
    } catch (err) {
        updateDeckStateUI('idle');
        showError(translateError(state.lang, 'generic', err.message));
    }
}

function renderTimeline(meta) {
    el.blockTimeline.innerHTML = '';
    const total = Math.max(1, meta.totalSamples);
    const spans = meta.blockSpans || [];

    for (const span of spans) {
        const seg = document.createElement('button');
        seg.type = 'button';
        seg.className = 'timeline-seg';
        if (span.stopMarker) {
            seg.classList.add('is-stop');
        } else if (span.typeName === 'TURBO') {
            seg.classList.add('is-turbo');
        }
        const pct = Math.max(1, ((span.endSample - span.startSample) / total) * 100);
        seg.style.flexGrow = String(pct);
        seg.title = `${span.description} (${formatTime(span.startSample / meta.sampleRate)})`;
        seg.setAttribute('aria-label', seg.title);
        seg.dataset.startSample = String(span.startSample);
        seg.addEventListener('click', () => audio.seek(span.startSample));
        el.blockTimeline.appendChild(seg);
    }
}

function updateProgressUI(sample) {
    const meta = state.tapeMeta;
    if (!meta) {
        el.tapeProgress.value = 0;
        el.tapeStatsLabel.textContent = '00:00 / 00:00 (0%)';
        el.currentBlockLabel.textContent = '—';
        return;
    }

    const total = Math.max(1, meta.totalSamples);
    const clamped = Math.max(0, Math.min(total, sample));
    const pct = Math.round((clamped / total) * 100);
    el.tapeProgress.value = pct;
    el.tapeStatsLabel.textContent = `${formatTime(clamped / meta.sampleRate)} / ${formatTime(meta.durationSeconds)} (${pct}%)`;

    const spans = meta.blockSpans || [];
    let currentIdx = -1;
    for (let i = 0; i < spans.length; i++) {
        if (clamped >= spans[i].startSample && clamped <= spans[i].endSample) {
            currentIdx = i;
            break;
        }
    }
    if (currentIdx >= 0) {
        const span = spans[currentIdx];
        el.currentBlockLabel.textContent = `${currentIdx + 1}/${spans.length} • ${span.description}`;
    } else if (spans.length > 0) {
        el.currentBlockLabel.textContent = `${spans.length} • ${t('blocksCount').replace('{n}', String(spans.length))}`;
    }

    const segs = el.blockTimeline.children;
    for (let i = 0; i < segs.length; i++) {
        segs[i].classList.toggle('is-current', i === currentIdx);
    }
}

function updateDeckStateUI(deckState) {
    el.statusLed.className = `led led-${deckState}`;
    const stateMap = {
        idle: 'stateIdle',
        converting: 'stateConverting',
        ready: 'stateReady',
        playing: 'statePlaying',
        paused: 'statePaused',
        stop_marker: 'stateStopMarker',
        ended: 'stateEnded'
    };
    el.statusText.textContent = t(stateMap[deckState] || 'stateIdle');

    if (deckState === 'playing') {
        el.playPauseIcon.textContent = '❚❚';
        el.playPauseText.textContent = t('pause');
        el.stopMarkerBanner.classList.add('is-hidden');
        oscilloscope.start();
    } else {
        el.playPauseIcon.textContent = '▶';
        el.playPauseText.textContent = deckState === 'stop_marker' ? t('resumeTape') : t('play');
        if (deckState !== 'stop_marker') {
            el.stopMarkerBanner.classList.add('is-hidden');
        }
        oscilloscope.stop();
    }
}

async function togglePlayPause() {
    const s = audio.getState();
    if (s === 'playing') {
        await audio.pause();
    } else if (s === 'ready' || s === 'paused' || s === 'stop_marker' || s === 'ended') {
        await audio.play();
    }
}

async function downloadExport(format) {
    if (!state.tapeMeta) {
        return;
    }
    const overrideRate = format === 'wav' ? Number(el.wavRateSelect.value) : 0;
    const result = await worker.exportFile(format, overrideRate);
    const blob = new Blob([result.bytes], {
        type: format === 'wav' ? 'audio/wav' : 'application/octet-stream'
    });
    const baseName = (state.fileName || 'tape').replace(/\.[^.]+$/, '');
    const url = URL.createObjectURL(blob);
    const a = document.createElement('a');
    a.href = url;
    a.download = `${baseName}.${format}`;
    document.body.appendChild(a);
    a.click();
    a.remove();
    setTimeout(() => URL.revokeObjectURL(url), 2000);
}

function toggleTheme() {
    const meta = document.querySelector('meta[name="color-scheme"]');
    const osDark = window.matchMedia('(prefers-color-scheme: dark)').matches;
    const current = meta.content === 'dark' ? 'dark'
        : meta.content === 'light' ? 'light'
            : (osDark ? 'dark' : 'light');
    const target = current === 'dark' ? 'light' : 'dark';
    const osPref = osDark ? 'dark' : 'light';

    try {
        if (target === osPref) {
            localStorage.removeItem('color-scheme');
            meta.content = 'light dark';
        } else {
            localStorage.setItem('color-scheme', target);
            meta.content = target;
        }
    } catch {
        meta.content = target === osPref ? 'light dark' : target;
    }
}

function setupEvents() {
    el.dropZone.addEventListener('click', () => el.fileInput.click());
    el.dropZone.addEventListener('keydown', (e) => {
        if (e.key === 'Enter' || e.key === ' ') {
            e.preventDefault();
            el.fileInput.click();
        }
    });
    el.dropZone.addEventListener('dragover', (e) => {
        e.preventDefault();
        el.dropZone.classList.add('is-dragover');
    });
    el.dropZone.addEventListener('dragleave', () => {
        el.dropZone.classList.remove('is-dragover');
    });
    el.dropZone.addEventListener('drop', (e) => {
        e.preventDefault();
        el.dropZone.classList.remove('is-dragover');
        if (e.dataTransfer?.files?.[0]) {
            handleSelectedFile(e.dataTransfer.files[0]);
        }
    });
    el.fileInput.addEventListener('change', () => {
        if (el.fileInput.files?.[0]) {
            handleSelectedFile(el.fileInput.files[0]);
        }
    });

    el.copyCmdBtn.addEventListener('click', async () => {
        try {
            await navigator.clipboard.writeText(el.msxCommandCode.textContent);
            const prev = el.copyCmdBtn.textContent;
            el.copyCmdBtn.textContent = t('copied');
            setTimeout(() => { el.copyCmdBtn.textContent = prev; }, 1400);
        } catch {
            // ignore clipboard errors
        }
    });

    el.profileCards.forEach((btn) => {
        btn.addEventListener('click', async () => {
            applyProfileToControls(btn.dataset.profile);
            await convertAndPrepare();
        });
    });

    [el.speedSelect, el.sampleRateSelect, el.mapperSelect,
        el.turboSwitch, el.invertSwitch, el.resetSwitch, el.megaRamSwitch].forEach((ctrl) => {
        ctrl.addEventListener('change', async () => {
            if (ctrl === el.megaRamSwitch) {
                el.mapperField.classList.toggle('is-hidden', !el.megaRamSwitch.checked);
            }
            await convertAndPrepare();
        });
    });

    el.playPauseBtn.addEventListener('click', togglePlayPause);
    el.resumeMarkerBtn.addEventListener('click', togglePlayPause);
    el.stopBtn.addEventListener('click', () => audio.stop());
    el.restartBtn.addEventListener('click', () => audio.restart());
    el.volumeSlider.addEventListener('input', () => {
        audio.setVolume(Number(el.volumeSlider.value) / 100);
    });

    el.exportWavBtn.addEventListener('click', () => downloadExport('wav'));
    el.exportTsxBtn.addEventListener('click', () => downloadExport('tsx'));
    el.exportCasBtn.addEventListener('click', () => downloadExport('cas'));

    el.langToggle.addEventListener('click', () => {
        state.lang = state.lang === 'pt' ? 'en' : 'pt';
        try {
            localStorage.setItem('msx2cas-lang', state.lang);
        } catch {
            // ignore
        }
        applyTranslations();
    });

    el.themeToggle.addEventListener('click', toggleTheme);
    window.addEventListener('storage', (e) => {
        if (e.key === 'color-scheme') {
            const meta = document.querySelector('meta[name="color-scheme"]');
            meta.content = (e.newValue === 'light' || e.newValue === 'dark') ? e.newValue : 'light dark';
        }
    });

    document.addEventListener('keydown', (e) => {
        const tag = document.activeElement?.tagName;
        if (tag === 'INPUT' || tag === 'SELECT' || tag === 'TEXTAREA' || tag === 'BUTTON') {
            return;
        }
        if (!state.tapeMeta) {
            return;
        }
        if (e.code === 'Space') {
            e.preventDefault();
            togglePlayPause();
        } else if (e.code === 'Escape') {
            e.preventDefault();
            audio.stop();
        } else if (e.code === 'Home') {
            e.preventDefault();
            audio.restart();
        }
    });
}

async function bootstrap() {
    setupEvents();
    const [{ nativeRate, supportedRates }] = await Promise.all([
        probeSupportedSampleRates(),
        worker.init()
    ]);
    state.nativeRate = nativeRate;
    state.supportedRates = supportedRates;
    applyTranslations();
    oscilloscope.drawIdle(false);

    if (!window.isSecureContext) {
        el.pwaBadge.textContent = t('pwaNeedsHttps');
    }

    window.addEventListener('beforeinstallprompt', (e) => {
        e.preventDefault();
        deferredInstallPrompt = e;
        el.installPwaBtn.classList.remove('is-hidden');
    });

    window.addEventListener('appinstalled', () => {
        deferredInstallPrompt = null;
        el.installPwaBtn.classList.add('is-hidden');
    });

    el.installPwaBtn.addEventListener('click', async () => {
        if (!deferredInstallPrompt) {
            return;
        }
        deferredInstallPrompt.prompt();
        await deferredInstallPrompt.userChoice;
        deferredInstallPrompt = null;
        el.installPwaBtn.classList.add('is-hidden');
    });

    if ('serviceWorker' in navigator) {
        navigator.serviceWorker.register('./sw.js').catch(() => {});
    }
}

bootstrap();

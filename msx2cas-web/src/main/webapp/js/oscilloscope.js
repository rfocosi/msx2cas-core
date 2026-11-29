export class Oscilloscope {
    constructor(canvas) {
        this.canvas = canvas;
        this.ctx = canvas.getContext('2d');
        this.analyser = null;
        this.dataArray = null;
        this.rafId = null;
        this.active = false;
        this.reducedMotion = window.matchMedia('(prefers-reduced-motion: reduce)');
    }

    setAnalyser(analyser) {
        this.analyser = analyser;
        this.dataArray = analyser ? new Uint8Array(analyser.fftSize) : null;
        if (!this.active) {
            this.drawIdle();
        }
    }

    start() {
        if (this.active) {
            return;
        }
        this.active = true;
        if (this.reducedMotion.matches) {
            this.drawIdle(true);
            return;
        }
        const loop = () => {
            if (!this.active) {
                return;
            }
            this.drawFrame();
            this.rafId = requestAnimationFrame(loop);
        };
        this.rafId = requestAnimationFrame(loop);
    }

    stop() {
        this.active = false;
        if (this.rafId !== null) {
            cancelAnimationFrame(this.rafId);
            this.rafId = null;
        }
        this.drawIdle(false);
    }

    resizeIfNeeded() {
        const dpr = window.devicePixelRatio || 1;
        const rect = this.canvas.getBoundingClientRect();
        const targetW = Math.max(1, Math.floor(rect.width * dpr));
        const targetH = Math.max(1, Math.floor(rect.height * dpr));
        if (this.canvas.width !== targetW || this.canvas.height !== targetH) {
            this.canvas.width = targetW;
            this.canvas.height = targetH;
        }
    }

    drawIdle(isStaticPlaying = false) {
        this.resizeIfNeeded();
        const { width: w, height: h } = this.canvas;
        const ctx = this.ctx;
        ctx.clearRect(0, 0, w, h);

        this.drawGrid(ctx, w, h);

        ctx.strokeStyle = isStaticPlaying ? '#22c55e' : 'rgba(56, 189, 248, 0.45)';
        ctx.lineWidth = Math.max(1.5, (window.devicePixelRatio || 1) * 1.5);
        ctx.beginPath();
        ctx.moveTo(0, h / 2);
        ctx.lineTo(w, h / 2);
        ctx.stroke();
    }

    drawFrame() {
        this.resizeIfNeeded();
        const { width: w, height: h } = this.canvas;
        const ctx = this.ctx;
        ctx.clearRect(0, 0, w, h);

        this.drawGrid(ctx, w, h);

        if (!this.analyser || !this.dataArray) {
            return;
        }
        this.analyser.getByteTimeDomainData(this.dataArray);

        ctx.strokeStyle = '#38bdf8';
        ctx.lineWidth = Math.max(1.5, (window.devicePixelRatio || 1) * 1.75);
        ctx.beginPath();

        const slice = w / this.dataArray.length;
        let x = 0;
        for (let i = 0; i < this.dataArray.length; i++) {
            const v = this.dataArray[i] / 128.0;
            const y = (v * h) / 2;
            if (i === 0) {
                ctx.moveTo(x, y);
            } else {
                ctx.lineTo(x, y);
            }
            x += slice;
        }
        ctx.stroke();
    }

    drawGrid(ctx, w, h) {
        ctx.strokeStyle = 'rgba(148, 163, 184, 0.14)';
        ctx.lineWidth = 1;
        ctx.beginPath();
        ctx.moveTo(0, h / 2);
        ctx.lineTo(w, h / 2);
        for (let i = 1; i < 4; i++) {
            const gx = (w / 4) * i;
            ctx.moveTo(gx, 0);
            ctx.lineTo(gx, h);
        }
        ctx.stroke();
    }
}

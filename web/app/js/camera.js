// Camera estimate: the back camera with exposure time and ISO fixed by the
// app (Image Capture constraints, Chrome on Android), the mean linear
// luminance of each frame computed in WebAssembly, and
// lux ~ C x luminance / (exposure time x ISO).
import { core } from "./core.js";

const VIDEO = { video: { facingMode: { ideal: "environment" }, width: { ideal: 640 }, height: { ideal: 480 } }, audio: false };
const UNITS_PER_S = 10000; // exposureTime is in 100-microsecond units

export async function openCamera() {
  if (!navigator.mediaDevices || !navigator.mediaDevices.getUserMedia) throw Object.assign(new Error("This browser has no camera access."), { code: "nocamera" });
  const stream = await navigator.mediaDevices.getUserMedia(VIDEO);
  const track = stream.getVideoTracks()[0];
  return { stream, track };
}

/** Reads what the camera allows: {ok, why, caps, label}. */
export function lockSupport(track) {
  const caps = typeof track.getCapabilities === "function" ? track.getCapabilities() : {};
  const modes = caps.exposureMode || [];
  const ok = modes.includes("manual") && caps.exposureTime && caps.iso && caps.exposureTime.max > 0 && caps.iso.max > 0;
  return {
    ok: !!ok, caps, label: track.label || "camera",
    why: ok ? "" : "This browser or camera does not let the app fix the exposure time and ISO, so a lux estimate is not possible.",
  };
}

export async function probeCamera() {
  let cam;
  try { cam = await openCamera(); }
  catch (e) {
    const why = e.name === "NotAllowedError" ? "Camera permission was not given." : e.name === "NotFoundError" ? "No camera found." : (e.message || "The camera could not be opened.");
    return { ok: false, why };
  }
  await new Promise(r => setTimeout(r, 300)); // capabilities appear once frames flow
  const s = lockSupport(cam.track);
  cam.stream.getTracks().forEach(t => t.stop());
  return s;
}

const clamp = (v, r) => Math.min(r.max, Math.max(r.min, v));

export class CameraMeter {
  constructor(video, { constant, onReading, onStatus, onError, periodMs = 250 }) {
    Object.assign(this, { video, constant, onReading, onStatus, onError, periodMs });
    this.canvas = document.createElement("canvas");
    this.canvas.width = 80; this.canvas.height = 60;
    this.ctx = this.canvas.getContext("2d", { willReadFrequently: true });
    this.settle = 0; this.timer = 0; this.last = null;
  }

  async start() {
    const cam = await openCamera();
    this.stream = cam.stream; this.track = cam.track;
    this.video.srcObject = this.stream;
    await this.video.play().catch(() => {});
    await new Promise(r => setTimeout(r, 300));
    const sup = lockSupport(this.track);
    this.caps = sup.caps;
    if (!sup.ok) { this.stop(); throw Object.assign(new Error(sup.why), { code: "nolock" }); }
    const c = this.caps;
    // Start near 1/60 s and ISO 100, inside what the camera allows.
    this.exposure = clamp(UNITS_PER_S / 60, c.exposureTime);
    this.iso = clamp(100, c.iso);
    // Longest exposure the app uses: 1/15 s keeps readings quick.
    this.maxExposure = Math.min(c.exposureTime.max, UNITS_PER_S / 15);
    await this.apply();
    this.timer = setInterval(() => this.sample(), this.periodMs);
  }

  async apply() {
    const adv = { exposureMode: "manual", exposureTime: this.exposure, iso: this.iso };
    const c = this.caps;
    if ((c.whiteBalanceMode || []).includes("manual") && c.colorTemperature) Object.assign(adv, { whiteBalanceMode: "manual", colorTemperature: clamp(5500, c.colorTemperature) });
    if (c.exposureCompensation) adv.exposureCompensation = clamp(0, c.exposureCompensation);
    try { await this.track.applyConstraints({ advanced: [adv] }); }
    catch (e) { this.fail("The camera refused the fixed exposure: " + (e.message || e.name)); return; }
    this.settle = 3; // frames still made with the old settings
  }

  sample() {
    const v = this.video;
    if (!this.track || v.readyState < 2) return;
    const s = this.track.getSettings();
    if (s.exposureMode && s.exposureMode !== "manual") { this.fail("The camera switched back to automatic exposure, so no estimate is possible."); return; }
    this.ctx.drawImage(v, 0, 0, 80, 60);
    const { y, clipped } = core.frameLuminance(this.ctx.getImageData(0, 0, 80, 60).data);
    const t = (s.exposureTime || this.exposure) / UNITS_PER_S, iso = s.iso || this.iso;
    const info = { y, clipped, exposureS: t, iso };
    this.last = info;
    if (this.settle > 0) { this.settle--; this.onStatus({ ...info, state: "adjusting" }); return; }
    const c = this.caps;
    if (y > 0.5 || clipped > 0.01) { // too bright: shorter exposure, then lower ISO
      if (this.iso > c.iso.min) { this.iso = clamp(this.iso / 2, c.iso); this.apply(); return; }
      if (this.exposure > c.exposureTime.min) { this.exposure = clamp(this.exposure / 2, c.exposureTime); this.apply(); return; }
      this.onStatus({ ...info, state: "too-bright" }); return;
    }
    if (y < 0.03) { // too dark: longer exposure, then higher ISO
      if (this.exposure < this.maxExposure) { this.exposure = Math.min(this.exposure * 2, this.maxExposure); this.apply(); return; }
      if (this.iso < c.iso.max) { this.iso = clamp(this.iso * 2, c.iso); this.apply(); return; }
      if (y < 0.002) { this.onStatus({ ...info, state: "too-dark" }); return; }
    }
    const lux = core.camLux(y, t, iso, this.constant);
    if (!Number.isFinite(lux)) return;
    this.onStatus({ ...info, state: "ok", lux });
    this.onReading(lux, info);
  }

  fail(msg) { this.stop(); this.onError(msg); }

  stop() {
    clearInterval(this.timer); this.timer = 0;
    if (this.stream) this.stream.getTracks().forEach(t => t.stop());
    this.stream = null; this.track = null;
    if (this.video) this.video.srcObject = null;
  }
}

export const formatExposure = (s) => s >= 1 ? `${s.toFixed(1)} s` : `1/${Math.round(1 / s)} s`;

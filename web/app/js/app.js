// Pocket Lux Meter web app: one self-contained page, no server, no account.
import { loadCore, core } from "./core.js";
import * as csv from "./csv.js";
import { SampleBuffer } from "./samples.js";
import { drawGraph, clock } from "./graph.js";
import { probeSensor, startSensor, browserName } from "./sensor.js";
import { probeCamera, CameraMeter, formatExposure } from "./camera.js";
import * as store from "./store.js";

export const APP_VERSION = "0.2.0";
const $ = (id) => document.getElementById(id);
const now = () => performance.now() / 1000;
const MIN_FACTOR = 0.01, MAX_FACTOR = 100;

const S = {
  settings: store.loadSettings(),
  sensor: { state: "checking", why: "" },
  camera: { checked: false, ok: null, why: "", caps: null, label: "" },
  measuring: false, stopFn: null, cam: null,
  graph: new SampleBuffer(2048), origin: null, lastGraphT: 0,
  rec: null, rowsSinceSave: 0, readingsSinceRow: 0, tick: 0, fileStart: 0,
  wakeLock: null, camInfo: null, message: "",
};

// ---------- formatting ----------
function fmtLux(v) {
  if (!Number.isFinite(v)) return "–";
  const a = Math.abs(v);
  return a < 10 ? v.toFixed(2) : a < 1000 ? v.toFixed(1) : v.toFixed(0);
}
const camConstant = () => S.settings.camConstant || core.camDefault();
const factor = () => (S.settings.source === "camera" ? 1 : S.settings.factor);
const sourceName = () => S.settings.source === "camera" ? "camera_estimate" : "light_sensor";

// ---------- tabs ----------
function showTab(name) {
  document.querySelectorAll(".page").forEach(p => p.classList.toggle("on", p.id === name));
  document.querySelectorAll(".tab").forEach(t => {
    const on = t.dataset.tab === name;
    t.classList.toggle("on", on);
    on ? t.setAttribute("aria-current", "page") : t.removeAttribute("aria-current");
  });
  if (name === "recordings") renderRecordings();
  if (name === "settings") renderDetails();
  if (name === "measure") render();
  history.replaceState(null, "", "#" + name);
}

// ---------- measuring (same rules as the Android app's LuxSession) ----------
async function start() {
  if (S.measuring) return;
  const src = S.settings.source;
  if (!src) { setMessage("Choose a source on the Source tab first."); showTab("source"); return; }
  setMessage("");
  const t = now();
  if (S.origin === null) S.origin = t;
  try {
    if (src === "sensor") {
      if (S.sensor.state !== "available") { setMessage(S.sensor.why || "The light sensor is not available."); return; }
      S.stopFn = startSensor((lux) => onReading(lux), (why) => stop(why));
    } else {
      S.cam = new CameraMeter($("video"), {
        constant: camConstant(),
        onReading: (lux) => onReading(lux),
        onStatus: (info) => { S.camInfo = info; renderCamStatus(); },
        onError: (why) => stop(why),
        onMode: (mode, reason) => {
          setMessage("The camera would not keep a fixed exposure (" + reason + "), so the estimate now uses the exposure the camera chooses itself. This is rougher.");
          if (S.rec) S.rec.meta.push(["camera_exposure", "automatic: " + reason + "; lux_raw uses the exposure time and ISO the camera reported"]);
          render();
        },
      });
      $("camview").hidden = false;
      await S.cam.start();
      S.camera = { ...S.camera, checked: true, ok: true, why: "", caps: S.cam.caps, label: S.cam.track ? S.cam.track.label : S.camera.label };
      S.stopFn = () => { if (S.cam) { S.camDiag = S.cam.diag.slice(); S.cam.stop(); } S.cam = null; };
    }
  } catch (e) {
    if (S.cam) { S.cam.stop(); S.cam = null; }
    $("camview").hidden = true;
    if (src === "camera") S.camera = { ...S.camera, checked: true, ok: false, why: e.code === "nolock" ? e.message : cameraError(e) };
    setMessage(src === "camera" ? S.camera.why : (e.message || String(e)));
    renderSource();
    return;
  }
  S.measuring = true;
  core.start(now());
  S.graph.markBreak();
  S.readingsSinceRow = 0;
  S.fileStart = now();
  if (S.settings.save) newRecording();
  S.tick = setInterval(onTick, S.settings.intervalMs);
  keepAwake(true);
  render(); renderSettingsLock();
}

function cameraError(e) {
  if (e.name === "NotAllowedError") return "Camera permission was not given.";
  if (e.name === "NotFoundError") return "No camera found.";
  return e.message || "The camera could not be opened.";
}

function onReading(lux) {
  if (!S.measuring) return;
  core.reading(now(), lux);
  S.readingsSinceRow++;
  render();
}

function onTick() {
  if (!S.measuring) return;
  const t = now();
  if (core.hasValue()) {
    const f = factor();
    S.graph.add(t - S.origin, core.last() * f);
    if (S.rec) {
      S.rec.rows.push(csv.row(Date.now(), t - S.fileStart, core.last(), f, core.valueHours(t) * f, S.readingsSinceRow, sourceName()));
      if (++S.rowsSinceSave * S.settings.intervalMs >= 30000) saveRec();
    }
    S.readingsSinceRow = 0;
  }
  render();
}

function stop(message) {
  if (!S.measuring) { if (message) setMessage(message); return; }
  S.measuring = false;
  clearInterval(S.tick);
  core.stop(now());
  if (S.stopFn) S.stopFn();
  S.stopFn = null;
  $("camview").hidden = true;
  if (S.rec) { saveRec(true); S.rec = null; }
  keepAwake(false);
  setMessage(typeof message === "string" ? message : "");
  render(); renderSettingsLock();
}

function reset() {
  core.reset(now());
  S.graph.clear();
  S.origin = S.measuring ? now() : null;
  if (S.measuring && core.hasValue()) S.graph.add(0, core.last() * factor());
  render();
}

function newRecording() {
  const wall = Date.now();
  const b = browserName();
  const meta = [
    ["app", "Pocket Lux Meter web app " + APP_VERSION],
    ["started", csv.isoLocal(wall)],
    ["browser", b.name],
    ["source", sourceName()],
  ];
  if (S.settings.source === "camera") {
    meta.push(["camera", S.camera.label || "back camera"]);
    meta.push(["camera_constant", String(camConstant())]);
    meta.push(["camera_calibrated", S.settings.camConstant ? "yes" : "no"]);
    meta.push(["note", "camera_estimate: lux_raw = C x mean linear luminance / (exposure time x ISO); an estimate, " + (S.settings.camConstant ? "calibrated once by the user" : "not calibrated")]);
  } else {
    meta.push(["browser_rounding", "Chrome reports the light sensor rounded to the nearest 50 lx and only when it changes by more than 25 lx"]);
    meta.push(["note", S.settings.factor === 1 ? "uncalibrated sensor output; not a certified measurement" : "lux_corrected = lux_raw x user calibration factor; accuracy depends on that calibration"]);
  }
  meta.push(["recording_interval_s", String(S.settings.intervalMs / 1000)]);
  meta.push(["calibration_factor", String(factor())]);
  meta.push(["method", "each row is the latest value at that moment; a value holds until the next reading. cumulative_lux_hours is the time integral of corrected lux since the last Reset"]);
  S.rec = { id: wall + "-" + Math.random().toString(36).slice(2, 7), started: wall, source: sourceName(), intervalMs: S.settings.intervalMs, meta, rows: [] };
  S.rowsSinceSave = 0;
}

async function saveRec(final) {
  const r = S.rec; if (!r) return;
  S.rowsSinceSave = 0;
  const t = now();
  r.summary = { seconds: Math.round(core.covered(t)), avg: core.average(t) * factor(), rows: r.rows.length };
  if (final && !r.rows.length) { await store.deleteRecording(r.id).catch(() => {}); return; }
  try { await store.saveRecording({ ...r, rows: r.rows.slice() }); }
  catch (e) { setMessage("Could not save the recording in this browser: " + (e.message || e.name)); }
}

async function keepAwake(on) {
  try {
    if (on && S.settings.wake && navigator.wakeLock) S.wakeLock = await navigator.wakeLock.request("screen");
    else if (!on && S.wakeLock) { await S.wakeLock.release(); S.wakeLock = null; }
  } catch { S.wakeLock = null; }
}

// ---------- rendering ----------
function setMessage(m) { S.message = m || ""; const el = $("msg"); el.textContent = S.message; el.hidden = !S.message; }

function render() {
  const t = now(), f = factor(), src = S.settings.source;
  const badge = src === "sensor" ? ["sensor", "LIGHT SENSOR"] : src === "camera" ? ["camera", "CAMERA ESTIMATE"] : ["none", "NO SOURCE"];
  for (const id of ["badge", "badge2"]) { const b = $(id); b.className = "badge " + badge[0]; b.textContent = badge[1]; }
  $("state").textContent = S.measuring ? (S.rec ? "MEASURING · RECORDING" : "MEASURING") : core.count() ? "STOPPED" : "READY";
  const has = core.hasValue();
  const luxEl = $("lux");
  luxEl.textContent = has ? fmtLux(core.last() * f) : "–";
  if (has && src === "camera") { const a = document.createElement("span"); a.className = "approx"; a.textContent = "≈"; a.title = "estimate"; luxEl.prepend(a); }
  let note;
  if (!src) note = "Choose a source to start";
  else if (src === "sensor") note = (S.settings.factor === 1 ? "UNCALIBRATED" : `CALIBRATED ×${S.settings.factor}`) + " · browser rounds to 50 lx steps";
  else {
    const ci = S.camInfo;
    note = "ESTIMATE · " + (S.settings.camConstant ? "CALIBRATED ONCE" : "NOT CALIBRATED")
      + (ci && S.measuring && ci.exposureS > 0 ? ` · ${ci.mode === "auto" ? "camera's own exposure" : "camera"} ${formatExposure(ci.exposureS)}, ISO ${Math.round(ci.iso)}` : "");
  }
  $("note").textContent = note;
  const n = core.count() > 0 || core.covered(t) > 0;
  const pre = src === "camera" ? "≈ " : "";
  $("min").textContent = n ? pre + fmtLux(core.min() * f) + " lx" : "–";
  $("max").textContent = n ? pre + fmtLux(core.max() * f) + " lx" : "–";
  const avg = core.average(t);
  $("avg").textContent = Number.isFinite(avg) ? pre + fmtLux(avg * f) + " lx" : "–";
  const vh = core.valueHours(t) * f;
  $("hours").textContent = n ? pre + (vh < 100 ? vh.toFixed(2) : vh.toFixed(1)) + " lx·h" : "–";
  $("time").textContent = clock(core.covered(t));
  $("count").textContent = String(core.count());
  $("start").disabled = S.measuring;
  $("stop").disabled = !S.measuring;
  const sensorOff = !["available", "checking"].includes(S.sensor.state);
  const camNo = !navigator.mediaDevices || (S.camera.checked && S.camera.ok === false);
  $("nosource").hidden = !(sensorOff && camNo);
  $("calhint").hidden = !(src === "camera" && !S.settings.camConstant);
  const end = S.origin === null ? 0 : (S.measuring ? t - S.origin : (S.graph.size() ? S.graph.time(S.graph.size() - 1) : 0));
  drawGraph($("graph"), S.graph, end);
}

function renderCamStatus() {
  const ci = S.camInfo; if (!ci) return;
  const st = { adjusting: "Adjusting exposure…", "too-bright": "Too bright for the camera: no estimate.", "too-dark": "Too dark for the camera: no estimate.", "no-settings": "The camera is not reporting its exposure: no estimate.", ok: "Estimate running." }[ci.state] || "";
  const r = ci.reported || {};
  $("camstat").textContent = `${st} ${ci.mode === "auto" ? "Camera's own exposure" : "Fixed exposure"} ${ci.exposureS > 0 ? formatExposure(ci.exposureS) : "?"}, ISO ${ci.iso > 0 ? Math.round(ci.iso) : "?"}, picture brightness ${(ci.y * 100).toFixed(1)} %`
    + (ci.clipped > 0 ? `, ${(ci.clipped * 100).toFixed(1)} % of pixels at full white` : "")
    + `. Camera reports: mode ${r.mode || "none"}, exposure ${r.exposureTime ?? "none"}, ISO ${r.iso ?? "none"}.`;
}

function renderSource() {
  const se = S.sensor, ss = $("sensor-state");
  const label = { checking: "checking…", available: "available", "flag-off": "turned off in this browser", unsupported: "not in this browser", insecure: "needs a secure page", denied: "blocked for this site", "no-hardware": "no sensor reachable", error: "did not answer" }[se.state] || se.state;
  ss.textContent = "· " + label;
  ss.className = "ostate " + (se.state === "available" ? "ok" : se.state === "checking" ? "" : "no");
  $("sensor-steps").hidden = se.state !== "flag-off";
  $("sensor-why").textContent = se.why || "";
  const rs = document.querySelector('input[value="sensor"]'), rc = document.querySelector('input[value="camera"]');
  rs.disabled = se.state !== "available" || S.measuring;
  const ca = S.camera, cs = $("camera-state");
  const camNoApi = !navigator.mediaDevices;
  cs.textContent = "· " + (camNoApi ? "no camera access in this browser" : !ca.checked ? "not checked yet" : ca.ok ? "exposure lock works" : "not possible here");
  cs.className = "ostate " + (ca.checked && ca.ok ? "ok" : (camNoApi || (ca.checked && !ca.ok)) ? "no" : "");
  $("camera-why").textContent = camNoApi ? "" : ca.why || "";
  rc.disabled = camNoApi || (ca.checked && ca.ok === false) || S.measuring;
  rs.checked = S.settings.source === "sensor";
  rc.checked = S.settings.source === "camera";
  $("camcheck").disabled = camNoApi || S.measuring;
  const usable = (S.settings.source === "sensor" && se.state === "available") || (S.settings.source === "camera" && !camNoApi && ca.ok !== false);
  const go = $("gomeasure");
  go.hidden = !usable;
  go.textContent = S.measuring ? "Measuring: show the reading" : "Start measuring";
  $("recheck").disabled = S.measuring;
  const b = browserName();
  $("browserinfo").textContent = `This browser: ${b.name}. Light sensor: ${label}. Camera: ${camNoApi ? "no access" : !ca.checked ? "not checked" : ca.ok ? `${ca.label}, exposure ${formatExposure(ca.caps.exposureTime.min / 10000)} to ${formatExposure(ca.caps.exposureTime.max / 10000)}, ISO ${ca.caps.iso.min} to ${ca.caps.iso.max}` : "cannot fix the exposure"}.`;
  render();
}

function renderSettingsLock() {
  for (const id of ["interval", "save", "wake", "factor", "applyf", "resetf"]) $(id).disabled = S.measuring;
  $("lockmsg").hidden = !S.measuring;
  renderSource();
}

function renderSettings() {
  $("interval").value = String(S.settings.intervalMs);
  $("save").value = S.settings.save ? "1" : "0";
  $("wake").value = S.settings.wake ? "1" : "0";
  $("factor").value = String(S.settings.factor);
  $("calstat").textContent = S.settings.camConstant
    ? `Status: calibrated (constant ${S.settings.camConstant.toFixed(0)}, default ${core.camDefault()})`
    : `Status: not calibrated (default constant ${core.camDefault()})`;
  $("ver").textContent = `Pocket Lux Meter web app ${APP_VERSION} · lux maths in WebAssembly (core ${(core.version() / 10000).toFixed(1)}) · works offline`;
}

function renderDetails() {
  const b = browserName(), c = S.camera;
  const items = [
    ["Browser", b.name], ["Secure page", window.isSecureContext ? "yes" : "no"],
    ["Light sensor", S.sensor.state + (S.sensor.why ? ": " + S.sensor.why : "")],
    ["Sensor rounding", "Chrome: nearest 50 lx, new value only after a change of more than 25 lx"],
    ["Camera", !navigator.mediaDevices ? "no access" : !c.checked ? "not checked" : c.ok ? c.label : "cannot fix exposure"],
  ];
  if (c.ok && c.caps) {
    items.push(["Exposure range", `${formatExposure(c.caps.exposureTime.min / 10000)} to ${formatExposure(c.caps.exposureTime.max / 10000)}`]);
    items.push(["ISO range", `${c.caps.iso.min} to ${c.caps.iso.max}`]);
  }
  const dg = (S.cam && S.cam.diag) || S.camDiag;
  if (dg && dg.length) items.push(["Camera log", dg.join(" | ")]);
  items.push(["Camera constant", String(camConstant())], ["Wake lock", navigator.wakeLock ? "available" : "not available"], ["App", APP_VERSION]);
  const dl = document.createElement("dl");
  for (const [k, v] of items) { const dt = document.createElement("dt"); dt.textContent = k; const dd = document.createElement("dd"); dd.textContent = v; dl.append(dt, dd); }
  $("details").replaceChildren(dl);
}

async function renderRecordings() {
  let list = [];
  try { list = await store.allRecordings(); } catch (e) { $("reclist").textContent = "Recordings are not available in this browser: " + (e.message || e.name); return; }
  const box = $("reclist");
  if (!list.length) { box.innerHTML = '<p class="small">No recordings yet.</p>'; return; }
  box.replaceChildren(...list.map(r => {
    const d = new Date(r.started);
    const div = document.createElement("div"); div.className = "rec";
    const info = document.createElement("div");
    const b = document.createElement("b");
    b.textContent = d.toLocaleString(undefined, { day: "numeric", month: "short", hour: "2-digit", minute: "2-digit" });
    const s = document.createElement("div"); s.className = "small";
    const sm = r.summary || {};
    s.textContent = `${r.source === "camera_estimate" ? "Camera estimate" : "Light sensor"} · ${clock(sm.seconds || 0)} · avg ${r.source === "camera_estimate" ? "≈ " : ""}${fmtLux(sm.avg)} lx · ${r.rows.length} rows`;
    info.append(b, s);
    const btns = document.createElement("div"); btns.className = "recbtns";
    const dl = document.createElement("button"); dl.className = "btn sm"; dl.textContent = "CSV"; dl.setAttribute("aria-label", "Download CSV of " + b.textContent);
    dl.onclick = () => download(r);
    const del = document.createElement("button"); del.className = "btn sm danger"; del.textContent = "Delete"; del.setAttribute("aria-label", "Delete " + b.textContent);
    del.onclick = async () => { if (confirm("Delete this recording? It cannot be brought back.")) { await store.deleteRecording(r.id); renderRecordings(); } };
    btns.append(dl, del);
    div.append(info, btns);
    return div;
  }));
}

function download(r) {
  const blob = new Blob([csv.file(r)], { type: "text/csv" });
  const a = document.createElement("a");
  a.href = URL.createObjectURL(blob);
  a.download = csv.fileName(r.started);
  document.body.append(a); a.click(); a.remove();
  setTimeout(() => URL.revokeObjectURL(a.href), 10000);
}

// ---------- events ----------
function bind() {
  document.querySelectorAll(".tab").forEach(t => t.addEventListener("click", () => showTab(t.dataset.tab)));
  $("start").onclick = start;
  $("gomeasure").onclick = () => { showTab("measure"); if (!S.measuring) start(); };
  $("stop").onclick = () => stop();
  $("reset").onclick = reset;
  document.querySelectorAll('input[name="src"]').forEach(r => r.addEventListener("change", () => {
    if (S.measuring) return;
    S.settings.source = r.value; store.saveSettings(S.settings);
    if (r.value === "camera" && !S.camera.checked) checkCamera();
    reset(); renderSource();
  }));
  $("recheck").onclick = checkSensor;
  $("camcheck").onclick = checkCamera;
  $("interval").onchange = (e) => { S.settings.intervalMs = Number(e.target.value); store.saveSettings(S.settings); };
  $("save").onchange = (e) => { S.settings.save = e.target.value === "1"; store.saveSettings(S.settings); };
  $("wake").onchange = (e) => { S.settings.wake = e.target.value === "1"; store.saveSettings(S.settings); };
  $("applyf").onclick = () => {
    const v = Number(String($("factor").value).replace(",", "."));
    if (!(v >= MIN_FACTOR && v <= MAX_FACTOR)) { setMessage(`The calibration factor must be a number from ${MIN_FACTOR} to ${MAX_FACTOR}.`); $("factor").value = String(S.settings.factor); return; }
    S.settings.factor = v; store.saveSettings(S.settings); setMessage(""); renderSettings(); render();
  };
  $("resetf").onclick = () => { S.settings.factor = 1.0; store.saveSettings(S.settings); renderSettings(); render(); };
  $("calib").onclick = () => {
    const ref = Number(String($("refl").value).replace(",", "."));
    if (!(S.measuring && S.settings.source === "camera" && core.hasValue())) { $("calstat").textContent = "Start a camera estimate on the Measure tab first, then calibrate."; return; }
    if (!(ref > 0)) { $("calstat").textContent = "Type the reference reading in lux, a number above 0."; return; }
    const c = core.camCalibrate(camConstant(), core.last(), ref);
    if (!Number.isFinite(c)) { $("calstat").textContent = "Calibration failed: no usable estimate yet."; return; }
    S.settings.camConstant = c; store.saveSettings(S.settings);
    if (S.cam) S.cam.constant = c;
    renderSettings();
    $("calstat").textContent += ". New readings use it; press Reset on the Measure tab for fresh statistics.";
  };
  $("calreset").onclick = () => { S.settings.camConstant = null; store.saveSettings(S.settings); if (S.cam) S.cam.constant = core.camDefault(); renderSettings(); render(); };
  $("dlall").onclick = async () => { const l = await store.allRecordings(); l.forEach((r, i) => setTimeout(() => download(r), i * 400)); };
  $("delall").onclick = async () => { if (confirm("Delete all recordings in this browser? They cannot be brought back.")) { await store.clearRecordings(); renderRecordings(); } };
  document.addEventListener("visibilitychange", () => {
    if (document.hidden && S.measuring) stop("Measuring stopped because the page was hidden or the screen was locked. The browser stops the sensor and camera then.");
  });
  addEventListener("resize", () => render());
  addEventListener("pagehide", () => { if (S.measuring) stop(); });
}

async function checkSensor() {
  S.sensor = { state: "checking", why: "" }; renderSource();
  S.sensor = await probeSensor();
  if (!S.settings.source && S.sensor.state === "available") { S.settings.source = "sensor"; store.saveSettings(S.settings); }
  if (S.settings.source === "sensor" && S.sensor.state !== "available") { S.settings.source = null; store.saveSettings(S.settings); }
  renderSource();
}

async function checkCamera() {
  $("camera-state").textContent = "· checking…";
  const r = await probeCamera();
  S.camera = { checked: true, ok: r.ok, why: r.why, caps: r.caps || null, label: r.label || "" };
  if (!r.ok && S.settings.source === "camera") { S.settings.source = null; store.saveSettings(S.settings); }
  if (r.ok && !S.settings.source) { S.settings.source = "camera"; store.saveSettings(S.settings); }
  renderSource();
}

async function main() {
  await loadCore();
  bind();
  renderSettings();
  const tab = location.hash.slice(1);
  showTab(["measure", "source", "recordings", "settings"].includes(tab) ? tab : "measure");
  if (!navigator.mediaDevices && S.settings.source === "camera") { S.settings.source = null; store.saveSettings(S.settings); }
  await checkSensor();
  if ("serviceWorker" in navigator && window.isSecureContext) navigator.serviceWorker.register("sw.js").catch(() => {});
  window.__plm = { S, core, start, stop, reset, version: APP_VERSION }; // for tests and curious users
  document.documentElement.dataset.ready = "1";
}
main().catch(e => { document.body.insertAdjacentHTML("afterbegin", '<div class="card alert" role="alert"></div>'); document.querySelector(".alert").textContent = "The app could not start: " + (e.message || e); });

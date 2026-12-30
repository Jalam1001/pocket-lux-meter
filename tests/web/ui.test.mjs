// Browser tests of the website and the web app (headless Chromium).
// BASE_URL=https://jalam1001.github.io/pocket-lux-meter/ runs them against the live site.
// Readings that need sensor or camera hardware use test-only stand-ins
// injected by this file (marked "stand-in"); the real APIs are also checked.
import { chromium } from "playwright";
import { mkdirSync, writeFileSync, readFileSync } from "node:fs";
import { serve } from "./serve.mjs";

const OUT = process.env.PLM_OUT || new URL("../../build/web-test/", import.meta.url).pathname;
mkdirSync(OUT + "shots", { recursive: true });
let base = process.env.BASE_URL, server = null;
if (!base) { const s = await serve(); server = s.srv; base = s.url; }
const exe = process.env.CHROMIUM || undefined;
const results = [];
let pass = 0, fail = 0;
function check(name, ok, detail = "") {
  ok ? pass++ : fail++;
  results.push({ name, ok: !!ok, detail: ok ? "" : String(detail) });
  console.log((ok ? "PASS " : "FAIL ") + name + (ok ? "" : "  " + detail));
}
async function launch(extra = []) {
  return chromium.launch({ executablePath: exe, args: ["--no-sandbox", ...extra] });
}
const PHONE = { viewport: { width: 412, height: 915 }, deviceScaleFactor: 2, isMobile: true, hasTouch: true };
const TABLET = { viewport: { width: 1280, height: 800 }, deviceScaleFactor: 1.5, isMobile: true, hasTouch: true };
const errorsOf = (page) => { const e = []; page.on("pageerror", x => e.push(x.message)); page.on("console", m => { if (m.type() === "error") e.push(m.text()); }); return e; };
const ready = (page) => page.waitForFunction(() => document.documentElement.dataset.ready === "1", null, { timeout: 15000 });
const text = (page, sel) => page.locator(sel).innerText();
const tab = (page, name) => page.click(`.tab[data-tab="${name}"]`);

// Contrast of every visible text element against its effective background.
async function contrast(page) {
  return page.evaluate(() => {
    const parse = (c) => { const m = c.match(/[\d.]+/g); return m ? m.map(Number) : [0, 0, 0, 0]; };
    const lum = ([r, g, b]) => { const f = (v) => { v /= 255; return v <= 0.03928 ? v / 12.92 : ((v + 0.055) / 1.055) ** 2.4; }; return 0.2126 * f(r) + 0.7152 * f(g) + 0.0722 * f(b); };
    const bgOf = (el) => { for (let e = el; e; e = e.parentElement) { const s = getComputedStyle(e); const c = parse(s.backgroundColor); if (c.length === 3 || c[3] > 0.5) return c; if (s.backgroundImage !== "none") return [0, 0, 0]; } return [0, 0, 0]; };
    const worst = [];
    for (const el of document.querySelectorAll("body *")) {
      if (!el.offsetParent && getComputedStyle(el).position !== "fixed") continue;
      const own = [...el.childNodes].some(n => n.nodeType === 3 && n.textContent.trim());
      if (!own) continue;
      const s = getComputedStyle(el);
      if (s.visibility === "hidden" || Number(s.opacity) < 0.6) continue;
      if (el.closest("button:disabled")) continue;
      const fg = parse(s.color), bg = bgOf(el);
      const a = lum(fg), b = lum(bg);
      const r = (Math.max(a, b) + 0.05) / (Math.min(a, b) + 0.05);
      worst.push({ r, t: el.textContent.trim().slice(0, 30) });
    }
    worst.sort((x, y) => x.r - y.r);
    return worst.slice(0, 3);
  });
}

// Test-only stand-in for AmbientLightSensor: emits the values the test pushes.
const SENSOR_STANDIN = () => {
  window.__standin = { sensors: [], push(v) { for (const s of this.sensors) s._emit(v); } };
  class AmbientLightSensor extends EventTarget {
    constructor() { super(); this.activated = false; this.illuminance = null; }
    start() { window.__standin.sensors.push(this); this.activated = true; setTimeout(() => this.dispatchEvent(new Event("activate")), 10); if (window.__standin.initial != null) setTimeout(() => this._emit(window.__standin.initial), 20); }
    stop() { const a = window.__standin.sensors; const i = a.indexOf(this); if (i >= 0) a.splice(i, 1); this.activated = false; }
    _emit(v) { this.illuminance = v; this.dispatchEvent(new Event("reading")); }
  }
  window.AmbientLightSensor = AmbientLightSensor;
  window.__standin.initial = 120;
};

// Test-only stand-in camera: a canvas stream with the exposure controls of a
// phone camera. window.__cam.behavior reproduces what phones do:
//   normal        holds the fixed exposure and reports it
//   lateReport    reports "continuous" for 1 s after each request, then manual
//   neverManual   accepts the request but stays automatic, reporting its own
//                 exposure (83 = 1/120 s) and ISO 200 (as on Javed's phone)
//   noValues      stays automatic and reports no exposure time or ISO
//   reject        refuses the request, stays automatic, reports its own values
const CAMERA_STANDIN = () => {
  const cv = document.createElement("canvas"); cv.width = 160; cv.height = 120;
  const g = cv.getContext("2d");
  const auto = { exposureMode: "continuous", exposureTime: 83, iso: 200 };
  window.__cam = { level: 118, applied: [], behavior: "normal", at: 0, settings: { ...auto } };
  const paint = () => { const l = window.__cam.level; g.fillStyle = `rgb(${l},${l},${l})`; g.fillRect(0, 0, 160, 120); };
  paint(); setInterval(paint, 50);
  navigator.mediaDevices.getUserMedia = async () => {
    const stream = cv.captureStream(20);
    const t = stream.getVideoTracks()[0];
    Object.defineProperty(t, "label", { value: "stand-in back camera" });
    t.getCapabilities = () => ({ exposureMode: ["continuous", "manual"], exposureTime: { min: 1, max: 10000, step: 1 }, iso: { min: 50, max: 3200, step: 1 }, whiteBalanceMode: ["continuous", "manual"], colorTemperature: { min: 2500, max: 7500, step: 1 } });
    t.getSettings = () => {
      const c = window.__cam;
      if (c.behavior === "noValues") return { exposureMode: "continuous" };
      if (c.behavior === "neverManual" || c.behavior === "reject") return { ...auto };
      if (c.behavior === "lateReport" && performance.now() - c.at < 1000) return { ...c.settings, exposureMode: "continuous" };
      return { ...c.settings };
    };
    t.applyConstraints = async (c) => {
      const a = c.advanced[0]; const cam = window.__cam;
      if (cam.behavior === "reject" && "exposureMode" in a) throw new DOMException("not supported", "OverconstrainedError");
      cam.applied.push(a); cam.at = performance.now();
      for (const k of ["exposureMode", "exposureTime", "iso"]) if (a[k] !== undefined) cam.settings[k] = a[k];
    };
    return stream;
  };
};

try {
  // ---------------- front page ----------------
  {
    const b = await launch();
    for (const [label, opt] of [["phone", PHONE], ["tablet", TABLET]]) {
      const ctx = await b.newContext(opt); const p = await ctx.newPage(); const errs = errorsOf(p);
      const r = await p.goto(base, { waitUntil: "networkidle" });
      check(`front page loads (${label})`, r.ok(), r.status());
      check(`front page title (${label})`, (await p.title()).startsWith("Pocket Lux Meter"));
      const app = await p.getAttribute("a.cta.a", "href"), apk = await p.getAttribute("a.cta.b", "href");
      check(`front page "Open the web app" goes to app/ (${label})`, app === "app/", app);
      check(`front page APK link is the latest release APK (${label})`, apk === "https://github.com/Jalam1001/pocket-lux-meter/releases/latest/download/PocketLuxMeter.apk", apk);
      const c = await text(p, "#check");
      check(`front page tells this Chrome the sensor needs the setting (${label})`, /once you turn it on/.test(c), c);
      const cw = await contrast(p);
      check(`front page text contrast at least 7:1 (${label})`, cw[0].r >= 7, JSON.stringify(cw));
      const overflow = await p.evaluate(() => document.documentElement.scrollWidth > innerWidth + 1);
      check(`front page has no sideways scrolling (${label})`, !overflow);
      check(`front page has no script errors (${label})`, errs.length === 0, errs.join(" | "));
      await p.screenshot({ path: `${OUT}shots/site-${label}.png`, fullPage: true });
      await ctx.close();
    }
    const ctx = await b.newContext(PHONE); const p = await ctx.newPage();
    await p.goto(base + "app/"); await ready(p);
    await p.goto(base); await p.click("a.cta.a"); await ready(p);
    check("front page button opens the web app", p.url().endsWith("/app/") || p.url().includes("/app/#"), p.url());
    await ctx.close(); await b.close();
  }
  {
    const b = await launch(["--enable-features=GenericSensorExtraClasses"]);
    const p = await (await b.newContext(PHONE)).newPage();
    await p.goto(base, { waitUntil: "networkidle" });
    check("front page sees the sensor when the setting is on", /has the light sensor turned on/.test(await text(p, "#check")));
    await b.close();
  }

  // ---------------- web app: no sensor, no camera lock ----------------
  {
    const b = await launch(["--use-fake-device-for-media-stream", "--use-fake-ui-for-media-stream"]);
    const ctx = await b.newContext(PHONE); const p = await ctx.newPage(); const errs = errorsOf(p);
    await p.goto(base + "app/"); await ready(p);
    check("app shows no number without a source", (await text(p, "#lux")) === "–");
    check("app asks for a source", /Choose a source/.test(await text(p, "#note")));
    await p.click("#start");
    await p.waitForSelector("#source.page.on");
    check("Start without a source opens the Source tab", true);
    await p.waitForFunction(() => !/checking/.test(document.getElementById("sensor-state").textContent));
    check("Source says the sensor is turned off in this browser", /turned off in this browser/.test(await text(p, "#sensor-state")), await text(p, "#sensor-state"));
    check("Source shows the three steps to turn it on", await p.isVisible("#sensor-steps") && /Generic Sensor Extra Classes/.test(await text(p, "#sensor-steps")));
    check("light sensor choice is disabled", await p.isDisabled('input[value="sensor"]'));
    check("no Start measuring button without a usable source", !(await p.isVisible("#gomeasure")));
    await p.click("#camcheck");
    await p.waitForFunction(() => /not possible|exposure lock/.test(document.getElementById("camera-state").textContent), null, { timeout: 10000 });
    check("a camera without exposure control is refused (Chromium fake camera)", /not possible here/.test(await text(p, "#camera-state")) && /does not let the app fix/.test(await text(p, "#camera-why")), await text(p, "#camera-why"));
    await p.screenshot({ path: `${OUT}shots/app-source-off-phone.png`, fullPage: true });
    await tab(p, "measure");
    check("Measure explains that no reading is possible and shows no number", await p.isVisible("#nosource") && (await text(p, "#lux")) === "–");
    await p.screenshot({ path: `${OUT}shots/app-nosource-phone.png`, fullPage: true });
    const cw = await contrast(p);
    check("app text contrast at least 7:1", cw[0].r >= 7, JSON.stringify(cw));
    check("app has no script errors", errs.length === 0, errs.join(" | "));
    await b.close();
  }

  // ---------------- real sensor API with the setting on, no sensor hardware ----------------
  {
    const b = await launch(["--enable-features=GenericSensorExtraClasses"]);
    const ctx = await b.newContext(PHONE);
    let p = await ctx.newPage();
    await p.goto(base + "app/"); await ready(p);
    await p.waitForFunction(() => !/checking/.test(document.getElementById("sensor-state").textContent), null, { timeout: 10000 });
    let st = await text(p, "#sensor-state");
    check("real sensor API, sensor permission not given (headless default): says blocked for this site", /blocked for this site/.test(st), st);
    await ctx.grantPermissions(["ambient-light-sensor"]).catch(() => {});
    await p.reload(); await ready(p);
    await p.waitForFunction(() => !/checking/.test(document.getElementById("sensor-state").textContent), null, { timeout: 10000 });
    st = await text(p, "#sensor-state");
    check("real sensor API, permission given, computer has no light sensor: says no sensor reachable", /no sensor reachable/.test(st), st);
    await b.close();
  }

  // ---------------- light sensor (stand-in values) ----------------
  {
    const b = await launch();
    const ctx = await b.newContext({ ...PHONE, acceptDownloads: true });
    await ctx.addInitScript(SENSOR_STANDIN);
    const p = await ctx.newPage(); const errs = errorsOf(p);
    await p.goto(base + "app/"); await ready(p);
    await p.waitForFunction(() => /available/.test(document.getElementById("sensor-state").textContent));
    check("with a sensor the app picks the light sensor", (await text(p, "#badge")) === "LIGHT SENSOR");
    await tab(p, "settings"); await p.selectOption("#interval", "250"); await tab(p, "measure");
    await p.click("#start");
    await p.waitForFunction(() => document.getElementById("lux").textContent === "120.0");
    check("live reading shows the sensor value", true);
    check("state shows measuring and recording", (await text(p, "#state")) === "MEASURING · RECORDING");
    for (const v of [300, 450, 50]) { await p.waitForTimeout(600); await p.evaluate((x) => window.__standin.push(x), v); }
    await p.waitForTimeout(600);
    check("minimum and maximum", (await text(p, "#min")) === "50.0 lx" && (await text(p, "#max")) === "450.0 lx", (await text(p, "#min")) + " " + (await text(p, "#max")));
    check("reading count", (await text(p, "#count")) === "4");
    const avg = parseFloat(await text(p, "#avg"));
    check("time-weighted average lies between min and max", avg > 50 && avg < 450, avg);
    const s = await p.evaluate(() => { const c = window.__plm.core, t = performance.now() / 1000; return { avg: c.average(t), h: c.valueHours(t), cov: c.covered(t) }; });
    check("lux-hours equal average x measured time", Math.abs(s.h - s.avg * s.cov / 3600) < 1e-9);
    check("graph is drawn", await p.evaluate(() => { const c = document.getElementById("graph"); const d = c.getContext("2d").getImageData(0, 0, c.width, c.height).data; for (let i = 0; i < d.length; i += 4) if (d[i] === 140 && d[i + 1] === 200 && d[i + 2] === 255) return true; return false; }));
    await p.screenshot({ path: `${OUT}shots/app-measure-sensor-phone.png`, fullPage: true });
    await tab(p, "settings");
    check("settings are locked while measuring", await p.isDisabled("#interval") && await p.isVisible("#lockmsg"));
    await tab(p, "measure");
    await p.click("#stop");
    check("Stop ends measuring", (await text(p, "#state")) === "STOPPED" && await p.isEnabled("#start"));
    // Calibration factor
    await tab(p, "settings"); await p.fill("#factor", "2"); await p.click("#applyf"); await tab(p, "measure");
    check("calibration factor doubles the displayed values", (await text(p, "#max")) === "900.0 lx", await text(p, "#max"));
    await tab(p, "settings"); await p.fill("#factor", "500"); await p.click("#applyf");
    check("factor outside 0.01 to 100 is refused", /from 0.01 to 100/.test(await text(p, "#msg")) && (await p.inputValue("#factor")) === "2");
    await p.fill("#factor", "2");
    await tab(p, "measure"); await p.click("#start"); await p.waitForTimeout(700);
    await p.evaluate(() => window.__standin.push(200)); await p.waitForTimeout(700); await p.click("#stop");
    // Recordings
    await tab(p, "recordings");
    await p.waitForSelector(".rec");
    const n = await p.locator(".rec").count();
    check("each Start makes a new recording", n === 2, n);
    const [dl] = await Promise.all([p.waitForEvent("download"), p.locator(".rec").nth(1).getByText("CSV").click()]);
    const file = readFileSync(await dl.path(), "utf8");
    writeFileSync(`${OUT}sample-light-sensor.csv`, file);
    check("CSV file name like the Android app", /^LuxMeter_\d{8}_\d{6}\.csv$/.test(dl.suggestedFilename()), dl.suggestedFilename());
    const lines = file.split("\n").filter(Boolean);
    const header = lines.find(l => !l.startsWith("#"));
    check("CSV header: the Android columns plus source", header === "timestamp_local,unix_time_ms,elapsed_s,lux_raw,calibration_factor,lux_corrected,cumulative_lux_hours,readings_in_interval,source", header);
    const rows = lines.slice(lines.indexOf(header) + 1).map(l => l.split(","));
    check("CSV rows hold the sensor values in order", rows.length >= 6 && rows.every(r => r.length === 9 && r[8] === "light_sensor") && ["120", "300", "450", "50"].every(v => rows.some(r => r[3] === v)), rows.length);
    check("CSV lux-hours never go down", rows.every((r, i) => i === 0 || Number(r[6]) >= Number(rows[i - 1][6])));
    check("CSV metadata names the source and the browser rounding", /# source: light_sensor/.test(file) && /# browser_rounding:/.test(file));
    await p.reload(); await ready(p); await tab(p, "recordings"); await p.waitForSelector(".rec");
    check("recordings survive a reload", (await p.locator(".rec").count()) === 2);
    p.once("dialog", d => d.accept());
    await p.locator(".rec").first().getByText("Delete").click();
    await p.waitForFunction(() => document.querySelectorAll(".rec").length === 1);
    check("a recording can be deleted", true);
    await p.screenshot({ path: `${OUT}shots/app-recordings-phone.png`, fullPage: true });
    // Leaving the page stops measuring
    await tab(p, "measure"); await p.click("#start"); await p.waitForTimeout(300);
    await p.evaluate(() => { Object.defineProperty(document, "hidden", { configurable: true, get: () => true }); document.dispatchEvent(new Event("visibilitychange")); });
    check("hiding the page stops measuring, like the Android app", (await text(p, "#state")) === "STOPPED" && /page was hidden/.test(await text(p, "#msg")));
    check("no script errors in the sensor run", errs.length === 0, errs.join(" | "));
    await b.close();
  }

  // ---------------- camera estimate (stand-in camera) ----------------
  {
    const b = await launch();
    const ctx = await b.newContext(PHONE);
    await ctx.addInitScript(CAMERA_STANDIN);
    const p = await ctx.newPage(); const errs = errorsOf(p);
    await p.goto(base + "app/"); await ready(p);
    await tab(p, "source"); await p.click("#camcheck");
    await p.waitForFunction(() => /exposure lock works/.test(document.getElementById("camera-state").textContent));
    check("a camera with exposure control is accepted", true);
    check("camera estimate becomes the source", (await text(p, "#badge2")) === "CAMERA ESTIMATE");
    check("Source shows a Start measuring button once a usable source is chosen", await p.isVisible("#gomeasure") && (await text(p, "#gomeasure")) === "Start measuring");
    await p.screenshot({ path: `${OUT}shots/app-source-camera-phone.png`, fullPage: true });
    await p.click("#gomeasure");
    await p.waitForFunction(() => document.getElementById("state").textContent.startsWith("MEASURING"), null, { timeout: 10000 }).catch(() => {});
    check("Start measuring opens the Measure tab and starts", await p.isVisible("#measure.page.on") && (await text(p, "#state")).startsWith("MEASURING"));
    await p.waitForFunction(() => !!document.querySelector("#lux .approx"), null, { timeout: 10000 });
    const a = await p.evaluate(() => window.__cam.applied[0]);
    check("the app fixes exposure time and ISO (manual mode)", a.exposureMode === "manual" && Math.abs(a.exposureTime - 10000 / 60) < 1e-6 && a.iso === 100, JSON.stringify(a));
    const want = 4500 * 0.18116 / ((10000 / 60) / 10000 * 100);
    const got = parseFloat((await text(p, "#lux")).replace("≈", "").trim());
    check(`estimate follows E = C x Y / (t x ISO): grey 118 at 1/60 s, ISO 100 gives about ${want.toFixed(0)} lx`, Math.abs(got - want) / want < 0.01, got);
    check("estimate is labelled not calibrated", /ESTIMATE · NOT CALIBRATED/.test(await text(p, "#note")));
    check("calibration hint is shown", await p.isVisible("#calhint"));
    await p.screenshot({ path: `${OUT}shots/app-measure-camera-phone.png`, fullPage: true });
    await tab(p, "settings"); await p.fill("#refl", "600"); await p.click("#calib");
    await tab(p, "measure"); await p.waitForTimeout(800);
    const cal = parseFloat((await text(p, "#lux")).replace("≈", "").trim());
    check("one calibration brings the estimate to the reference", Math.abs(cal - 600) < 6, cal);
    check("label changes to calibrated once", /CALIBRATED ONCE/.test(await text(p, "#note")));
    // Too bright: the app lowers ISO then exposure, then reports it.
    await p.evaluate(() => { window.__cam.level = 255; });
    await p.waitForFunction(() => /Too bright/.test(document.getElementById("camstat").textContent), null, { timeout: 20000 });
    const ap = await p.evaluate(() => window.__cam.applied.map(x => [x.exposureTime, x.iso]));
    const last = ap[ap.length - 1];
    check("in too much light the app steps down to the shortest exposure and lowest ISO, then shows no estimate", last[0] === 1 && last[1] === 50, JSON.stringify(last));
    // The camera leaves manual exposure: two more requests, then its own exposure.
    await p.evaluate(() => { window.__cam.level = 118; window.__cam.behavior = "neverManual"; });
    await p.waitForFunction(() => /would not keep a fixed exposure/.test(document.getElementById("msg").textContent), null, { timeout: 15000 });
    await p.waitForTimeout(800);
    check("if the camera leaves manual exposure, the app asks again, then uses the exposure the camera reports and says so",
      (await text(p, "#state")).startsWith("MEASURING") && /camera's own exposure 1\/120 s, ISO 200/.test(await text(p, "#note")), await text(p, "#note"));
    check("no script errors in the camera run", errs.length === 0, errs.join(" | "));
    await b.close();
  }

  // ---------------- cameras that behave like real phones ----------------
  for (const [beh, expect] of [["lateReport", "fixed"], ["neverManual", "auto"], ["reject", "auto"], ["noValues", "none"]]) {
    const b = await launch();
    const ctx = await b.newContext(PHONE);
    await ctx.addInitScript(CAMERA_STANDIN);
    await ctx.addInitScript((x) => { window.__behavior = x; }, beh);
    const p = await ctx.newPage(); const errs = errorsOf(p);
    await p.goto(base + "app/"); await ready(p);
    await p.evaluate(() => { window.__cam.behavior = window.__behavior; });
    await tab(p, "source"); await p.click("#camcheck");
    await p.waitForFunction(() => /exposure lock works/.test(document.getElementById("camera-state").textContent));
    await p.click("#gomeasure");
    if (expect === "none") {
      await p.waitForFunction(() => /does not report the exposure/.test(document.getElementById("msg").textContent), null, { timeout: 15000 }).catch(() => {});
      check(`phone camera "${beh}": no estimate and a plain reason`, (await text(p, "#lux")) === "–" && /does not report the exposure/.test(await text(p, "#msg")), await text(p, "#msg"));
    } else {
      await p.waitForFunction(() => !!document.querySelector("#lux .approx"), null, { timeout: 15000 }).catch(() => {});
      const got = parseFloat((await text(p, "#lux")).replace("≈", "").trim());
      const want = expect === "fixed" ? 4500 * 0.18116 / ((10000 / 60) / 10000 * 100) : 4500 * 0.18116 / (83 / 10000 * 200);
      const note = await text(p, "#note");
      check(`phone camera "${beh}": estimate about ${want.toFixed(0)} lx with ${expect === "fixed" ? "the fixed exposure" : "the camera's own exposure, labelled"}`,
        Math.abs(got - want) / want < 0.01 && (expect === "fixed" ? !/own exposure/.test(note) : /camera's own exposure/.test(note)), `${got} | ${note}`);
    }
    check(`phone camera "${beh}": no script errors`, errs.length === 0, errs.join(" | "));
    if (beh === "neverManual") await p.screenshot({ path: `${OUT}shots/app-measure-camera-own-exposure-phone.png`, fullPage: true });
    await b.close();
  }

  // ---------------- tablet layout, offline ----------------
  {
    const b = await launch();
    const ctx = await b.newContext(TABLET);
    await ctx.addInitScript(SENSOR_STANDIN);
    const p = await ctx.newPage();
    await p.goto(base + "app/"); await ready(p);
    const lay = await p.evaluate(() => ({ dir: getComputedStyle(document.querySelector(".tabs")).flexDirection, cols: getComputedStyle(document.querySelector(".cols")).display }));
    check("tablet landscape: side rail and two columns", lay.dir === "column" && lay.cols === "flex", JSON.stringify(lay));
    await p.click("#start"); await p.waitForTimeout(500);
    for (const v of [200, 650, 450]) { await p.evaluate((x) => window.__standin.push(x), v); await p.waitForTimeout(500); }
    await p.screenshot({ path: `${OUT}shots/app-measure-tablet.png` });
    await p.click("#stop");
    for (const t of ["source", "settings"]) { await tab(p, t); await p.screenshot({ path: `${OUT}shots/app-${t}-tablet.png`, fullPage: true }); }
    const ov = await p.evaluate(() => document.documentElement.scrollWidth > innerWidth + 1);
    check("tablet: no sideways scrolling", !ov);
    // Offline: the service worker keeps a copy.
    await p.waitForFunction(() => navigator.serviceWorker && navigator.serviceWorker.controller !== null || navigator.serviceWorker.ready.then(() => true), null, { timeout: 10000 });
    await p.reload(); await ready(p);
    await ctx.setOffline(true);
    await p.reload(); await ready(p);
    check("web app opens with no network after the first visit", (await text(p, "#measure h1")) === "Pocket Lux Meter");
    await ctx.setOffline(false);
    await b.close();
  }
  {
    const b = await launch();
    const p = await (await b.newContext(PHONE)).newPage();
    await p.addInitScript(SENSOR_STANDIN);
    await p.goto(base + "app/"); await ready(p);
    for (const t of ["settings"]) { await tab(p, t); await p.screenshot({ path: `${OUT}shots/app-${t}-phone.png`, fullPage: true }); }
    const m = await p.evaluate(async () => { const r = await fetch("manifest.webmanifest"); return r.json(); });
    check("installable: manifest with name, icons and standalone display", m.name === "Pocket Lux Meter" && m.display === "standalone" && m.icons.some(i => i.sizes === "512x512"));
    const v = await text(p, "#ver");
    check("version 0.2.0 shown in Settings", /0\.2\.0/.test(v), v);
    await b.close();
  }
} catch (e) {
  check("test run finished without a crash", false, e.stack || e);
}
if (server) server.close();
writeFileSync(OUT + "ui-results.json", JSON.stringify({ suite: "ui", base, pass, fail, results }, null, 1));
console.log(`ui: ${pass} passed, ${fail} failed (${base})`);
process.exit(fail ? 1 : 0);

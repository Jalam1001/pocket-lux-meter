// Checks the WebAssembly core and the JavaScript ports against vectors made
// by the Android app's own Java classes (tools/gen-vectors.sh).
import { readFileSync } from "node:fs";
import { loadCore, core } from "../../web/app/js/core.js";
import * as csv from "../../web/app/js/csv.js";
import { SampleBuffer } from "../../web/app/js/samples.js";

const root = new URL("../../", import.meta.url);
const vec = JSON.parse(readFileSync(new URL("tests/vectors/java-vectors.json", root)));
await loadCore(new URL("web/app/lux_core.wasm", root));

let pass = 0, fail = 0;
const results = [];
function check(name, ok, detail = "") {
  if (ok) pass++; else { fail++; console.log("FAIL " + name + " " + detail); }
  results.push({ name, ok });
}
const eq = (a, b) => (a === null && Number.isNaN(b)) || (a !== null && Math.abs(a - b) <= 1e-9 * (1 + Math.abs(a)));

// 1. Statistics: 40 random sessions, every step compared.
let steps = 0, bad = 0, firstBad = "";
vec.stats.forEach((sess, si) => {
  core.clear();
  sess.ops.forEach((s, i) => {
    const t = s.t / 1000;
    if (s.op === "start") { if (i === 0) core.clear(); core.start(t); }
    if (s.op === "reading") core.reading(t, s.v);
    if (s.op === "stop") core.stop(t);
    if (s.op === "reset") core.reset(t);
    const q = s.q / 1000;
    const ok = core.running() === s.running && core.hasValue() === s.hasValue && eq(s.min, core.min()) && eq(s.max, core.max())
      && core.count() === s.count && eq(s.covered, core.covered(q)) && eq(s.avg, core.average(q)) && eq(s.hours, core.valueHours(q));
    steps++;
    if (!ok) { bad++; if (!firstBad) firstBad = `session ${si} op ${s.op} t=${s.t}`; }
  });
});
check(`statistics match the Android app's ExposureStats on ${steps} steps in ${vec.stats.length} sessions`, bad === 0, firstBad);

// 2. CSV number formatting.
let nb = 0, nfirst = "";
for (const n of vec.numbers) {
  const a = csv.number(n.x), b = csv.fixed(n.x, 3), c = csv.fixed(n.x, 6);
  if (a !== n.number || b !== n.f3 || c !== n.f6) { nb++; if (!nfirst) nfirst = `${n.x}: ${a}/${n.number} ${b}/${n.f3} ${c}/${n.f6}`; }
}
check(`CSV numbers formatted like the Android app on ${vec.numbers.length} values`, nb === 0, nfirst);

// 3. Graph buffer.
const buf = new SampleBuffer(vec.buffer.capacity);
for (const o of vec.buffer.ops) o.op === "break" ? buf.markBreak() : buf.add(o.t, o.v);
const pts = []; for (let i = 0; i < buf.size(); i++) pts.push([buf.time(i), buf.value(i), buf.breakBefore(i)]);
check("graph buffer thins points like the Android app", buf.stride === vec.buffer.end.stride
  && JSON.stringify(pts) === JSON.stringify(vec.buffer.end.points.map(p => [p[0], p[1], p[2]])));

// 4. Camera maths.
const lin = [0, 10, 118, 200, 255].map(i => core.srgbLinear(i / 255));
const ref = [0, 10, 118, 200, 255].map(i => { const c = i / 255; return c <= 0.04045 ? c / 12.92 : ((c + 0.055) / 1.055) ** 2.4; });
check("sRGB decoding matches the standard formula", lin.every((v, i) => Math.abs(v - ref[i]) < 1e-12));
const grey = new Uint8Array(80 * 60 * 4); for (let i = 0; i < grey.length; i += 4) { grey[i] = grey[i + 1] = grey[i + 2] = 118; grey[i + 3] = 255; }
const g = core.frameLuminance(grey);
check("mean luminance of an sRGB 118 grey frame is 18 %", Math.abs(g.y - 0.1812) < 0.001 && g.clipped === 0, `${g.y}`);
const white = new Uint8Array(400).fill(255);
check("clipped share of a white frame is 100 %", core.frameLuminance(white).clipped === 1);
const y300 = 300 / 60 * 100 / 4500;
check("camera estimate E = C x Y / (t x ISO)", Math.abs(core.camLux(y300, 1 / 60, 100, core.camDefault()) - 300) < 1e-9);
check("camera estimate refuses zero exposure", Number.isNaN(core.camLux(0.1, 0, 100, 4500)));
check("calibration scales the constant", Math.abs(core.camCalibrate(4500, 300, 450) - 6750) < 1e-9);

// 5. CSV row and file name.
const r = csv.row(Date.UTC(2026, 11, 30, 19, 0, 0, 5), 1.5, 468.4, 1.2, 0.0123456789, 3, "light_sensor");
check("CSV row has 9 columns in the Android app's order", r.trim().split(",").length === 9 && r.includes(",468.4,1.2,562.08,0.012346,3,light_sensor"), r);
check("CSV header is the Android header plus source", csv.HEADER === "timestamp_local,unix_time_ms,elapsed_s,lux_raw,calibration_factor,lux_corrected,cumulative_lux_hours,readings_in_interval,source");
check("file name like the Android app", /^LuxMeter_\d{8}_\d{6}\.csv$/.test(csv.fileName(Date.now())));

console.log(`core: ${pass} passed, ${fail} failed`);
if (process.env.PLM_RESULTS) (await import("node:fs")).writeFileSync(process.env.PLM_RESULTS, JSON.stringify({ suite: "core", pass, fail, results }, null, 1));
process.exit(fail ? 1 : 0);

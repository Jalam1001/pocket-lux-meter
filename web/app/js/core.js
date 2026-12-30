// Loads the WebAssembly lux core (core/src/lib.rs) and wraps its exports.
// All statistics and the camera estimate are computed there.
let ex = null;

export async function loadCore(url = new URL("../lux_core.wasm", import.meta.url)) {
  if (ex) return ex;
  let mod;
  if (typeof window === "undefined" || !window.fetch) {
    const { readFile } = await import("node:fs/promises");
    mod = await WebAssembly.instantiate(await readFile(url));
  } else {
    const res = await fetch(url);
    if (!res.ok) throw new Error("lux_core.wasm: HTTP " + res.status);
    mod = await WebAssembly.instantiate(await res.arrayBuffer());
  }
  ex = mod.instance.exports;
  return ex;
}

export const core = {
  get raw() { return ex; },
  version: () => ex.plm_version(),
  start: (t) => ex.stats_start(t),
  reading: (t, v) => ex.stats_reading(t, v),
  stop: (t) => ex.stats_stop(t),
  reset: (t) => ex.stats_reset(t),
  clear: () => ex.stats_clear(),
  running: () => ex.stats_running() === 1,
  hasValue: () => ex.stats_has_value() === 1,
  last: () => ex.stats_last(),
  min: () => ex.stats_min(),
  max: () => ex.stats_max(),
  count: () => ex.stats_count(),
  covered: (t) => ex.stats_covered(t),
  average: (t) => ex.stats_average(t),
  valueHours: (t) => ex.stats_value_hours(t),
  /** Mean linear luminance and clipped share of an RGBA byte array. */
  frameLuminance(rgba) {
    const len = Math.min(rgba.length, ex.frame_buffer_len());
    new Uint8Array(ex.memory.buffer, ex.frame_buffer(), len).set(rgba.subarray(0, len));
    const y = ex.frame_mean_luminance(len);
    return { y, clipped: ex.frame_clipped() };
  },
  camLux: (y, t, iso, c) => ex.cam_lux(y, t, iso, c),
  camCalibrate: (c, est, ref) => ex.cam_calibrate(c, est, ref),
  camDefault: () => ex.cam_default_constant(),
  srgbLinear: (c) => ex.srgb_linear(c),
};

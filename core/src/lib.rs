//! Pocket Lux Meter core, compiled to WebAssembly for the web app.
//!
//! * `ExposureStats`: the same statistics as the Android app's
//!   `org.pocketlab.measure.ExposureStats` (minimum, maximum, time-weighted
//!   average, covered time and value-hours of an "on change" sensor whose
//!   value holds until the next reading). Times are seconds (f64).
//! * Camera estimate: mean linear luminance of an RGBA frame and the
//!   exposure-based lux estimate E = C * Y / (t * ISO).
//!
//! The C ABI below has no dependencies and no wasm-bindgen: the page calls the
//! exported functions directly. One global instance is enough for one meter.

#![cfg_attr(target_arch = "wasm32", no_std)]

#[cfg(target_arch = "wasm32")]
#[panic_handler]
fn panic(_: &core::panic::PanicInfo) -> ! {
    core::arch::wasm32::unreachable()
}

#[derive(Clone, Copy)]
pub struct ExposureStats {
    running: bool,
    has_value: bool,
    last_value: f64,
    last_t: f64,
    integral: f64, // sum of value x seconds
    covered: f64,  // seconds with a known value
    min: f64,
    max: f64,
    readings: u64,
}

impl ExposureStats {
    pub const fn new() -> Self {
        ExposureStats { running: false, has_value: false, last_value: 0.0, last_t: 0.0,
            integral: 0.0, covered: 0.0, min: f64::NAN, max: f64::NAN, readings: 0 }
    }
    pub fn start(&mut self, _t: f64) {
        self.running = true;
        self.has_value = false; // wait for a fresh reading after every Start
    }
    pub fn reading(&mut self, t: f64, v: f64) {
        if !self.running || !v.is_finite() { return; }
        if self.has_value { self.accumulate(t); }
        self.last_value = v;
        self.last_t = t;
        self.has_value = true;
        if self.min.is_nan() || v < self.min { self.min = v; }
        if self.max.is_nan() || v > self.max { self.max = v; }
        self.readings += 1;
    }
    pub fn stop(&mut self, t: f64) {
        if self.running && self.has_value { self.accumulate(t); }
        self.running = false;
        self.has_value = false;
    }
    /// Clears all statistics. If running, keeps running from now with the current value.
    pub fn reset(&mut self, t: f64) {
        self.integral = 0.0;
        self.covered = 0.0;
        self.readings = 0;
        if self.running && self.has_value {
            self.last_t = t;
            self.min = self.last_value;
            self.max = self.last_value;
        } else {
            self.min = f64::NAN;
            self.max = f64::NAN;
        }
    }
    fn accumulate(&mut self, t: f64) {
        let dt = t - self.last_t;
        if dt > 0.0 {
            self.integral += self.last_value * dt;
            self.covered += dt;
            self.last_t = t;
        }
    }
    fn pending(&self, t: f64) -> f64 {
        if !self.running || !self.has_value { return 0.0; }
        let dt = t - self.last_t;
        if dt > 0.0 { dt } else { 0.0 }
    }
    pub fn running(&self) -> bool { self.running }
    pub fn has_value(&self) -> bool { self.has_value }
    pub fn last(&self) -> f64 { self.last_value }
    pub fn min(&self) -> f64 { self.min }
    pub fn max(&self) -> f64 { self.max }
    pub fn count(&self) -> u64 { self.readings }
    pub fn covered_seconds(&self, t: f64) -> f64 { self.covered + self.pending(t) }
    pub fn average(&self, t: f64) -> f64 {
        let p = self.pending(t);
        let total = self.covered + p;
        if total <= 0.0 { return if self.has_value { self.last_value } else { f64::NAN }; }
        (self.integral + self.last_value * p) / total
    }
    pub fn value_hours(&self, t: f64) -> f64 {
        (self.integral + self.last_value * self.pending(t)) / 3600.0
    }
}

/// sRGB transfer function decoded to linear light, 0..1.
pub fn srgb_to_linear(c: f64) -> f64 {
    if c <= 0.04045 { c / 12.92 } else { pow((c + 0.055) / 1.055, 2.4) }
}

// no_std has no powf: exp(y * ln x) with small series implementations.
fn pow(x: f64, y: f64) -> f64 { if x <= 0.0 { 0.0 } else { exp(y * ln(x)) } }
fn ln(x: f64) -> f64 {
    // x = m * 2^e, m in [1,2); ln x = e ln2 + ln m, ln m via atanh series.
    let bits = x.to_bits();
    let e = ((bits >> 52) & 0x7ff) as i64 - 1023;
    let m = f64::from_bits((bits & 0x000f_ffff_ffff_ffff) | 0x3ff0_0000_0000_0000);
    let s = (m - 1.0) / (m + 1.0);
    let s2 = s * s;
    let mut term = s;
    let mut sum = 0.0;
    let mut k = 1.0;
    while k < 60.0 {
        sum += term / k;
        term *= s2;
        k += 2.0;
    }
    e as f64 * core::f64::consts::LN_2 + 2.0 * sum
}
fn exp(x: f64) -> f64 {
    // exp(x) = 2^n * exp(r), |r| <= ln2/2
    let n = round(x / core::f64::consts::LN_2);
    let r = x - n * core::f64::consts::LN_2;
    let mut term = 1.0;
    let mut sum = 1.0;
    let mut k = 1.0;
    while k < 30.0 {
        term *= r / k;
        sum += term;
        k += 1.0;
    }
    let ni = n as i64;
    if ni < -1022 { return 0.0; }
    if ni > 1023 { return f64::INFINITY; }
    sum * f64::from_bits(((ni + 1023) as u64) << 52)
}
fn round(x: f64) -> f64 {
    let t = x as i64 as f64; // truncation
    let d = x - t;
    if d >= 0.5 { t + 1.0 } else if d <= -0.5 { t - 1.0 } else { t }
}

/// Mean linear luminance (Rec. 709 weights on sRGB-decoded values) of an
/// RGBA frame, 0..1, and the share of pixels with any channel at 250 or more.
pub fn frame_luminance(rgba: &[u8]) -> (f64, f64) {
    let mut lut = [0.0f64; 256];
    for (i, v) in lut.iter_mut().enumerate() { *v = srgb_to_linear(i as f64 / 255.0); }
    let n = rgba.len() / 4;
    if n == 0 { return (f64::NAN, 0.0); }
    let mut sum = 0.0;
    let mut clipped = 0usize;
    for p in rgba.chunks_exact(4) {
        let (r, g, b) = (p[0], p[1], p[2]);
        sum += 0.2126 * lut[r as usize] + 0.7152 * lut[g as usize] + 0.0722 * lut[b as usize];
        if r >= 250 || g >= 250 || b >= 250 { clipped += 1; }
    }
    (sum / n as f64, clipped as f64 / n as f64)
}

/// Default camera constant: incident-light meter constant 250 for an f/1.8
/// phone lens (N^2 = 3.24) with the reading placed at 18 % grey:
/// 250 * 3.24 / 0.18 = 4500. Uncalibrated; a one-time calibration replaces it.
pub const DEFAULT_CAMERA_CONSTANT: f64 = 4500.0;

/// Lux estimate from mean linear luminance y (0..1), exposure time in
/// seconds and ISO: E = C * y / (t * ISO). NaN when inputs are unusable.
pub fn camera_lux(y: f64, exposure_s: f64, iso: f64, c: f64) -> f64 {
    if !(y >= 0.0) || !(exposure_s > 0.0) || !(iso > 0.0) || !(c > 0.0) { return f64::NAN; }
    c * y / (exposure_s * iso)
}

/// New camera constant so that the current estimate equals a reference reading.
pub fn calibrate_constant(c: f64, estimate: f64, reference: f64) -> f64 {
    if !(estimate > 0.0) || !(reference > 0.0) || !(c > 0.0) { return f64::NAN; }
    c * reference / estimate
}

// ---------------- C ABI for the web page ----------------

static mut STATS: ExposureStats = ExposureStats::new();
static mut BUF: [u8; 4 * 160 * 120] = [0; 4 * 160 * 120];
static mut CLIPPED: f64 = 0.0;

#[allow(static_mut_refs)]
fn s() -> &'static mut ExposureStats { unsafe { &mut STATS } }

#[no_mangle] pub extern "C" fn plm_version() -> u32 { 2_000 } // 0.2.0
#[no_mangle] pub extern "C" fn stats_start(t: f64) { s().start(t) }
#[no_mangle] pub extern "C" fn stats_reading(t: f64, v: f64) { s().reading(t, v) }
#[no_mangle] pub extern "C" fn stats_stop(t: f64) { s().stop(t) }
#[no_mangle] pub extern "C" fn stats_reset(t: f64) { s().reset(t) }
#[no_mangle] pub extern "C" fn stats_clear() { *s() = ExposureStats::new() }
#[no_mangle] pub extern "C" fn stats_running() -> u32 { s().running() as u32 }
#[no_mangle] pub extern "C" fn stats_has_value() -> u32 { s().has_value() as u32 }
#[no_mangle] pub extern "C" fn stats_last() -> f64 { s().last() }
#[no_mangle] pub extern "C" fn stats_min() -> f64 { s().min() }
#[no_mangle] pub extern "C" fn stats_max() -> f64 { s().max() }
#[no_mangle] pub extern "C" fn stats_count() -> f64 { s().count() as f64 }
#[no_mangle] pub extern "C" fn stats_covered(t: f64) -> f64 { s().covered_seconds(t) }
#[no_mangle] pub extern "C" fn stats_average(t: f64) -> f64 { s().average(t) }
#[no_mangle] pub extern "C" fn stats_value_hours(t: f64) -> f64 { s().value_hours(t) }

#[allow(static_mut_refs)]
#[no_mangle] pub extern "C" fn frame_buffer() -> *mut u8 { unsafe { BUF.as_mut_ptr() } }
#[no_mangle] pub extern "C" fn frame_buffer_len() -> u32 { (4 * 160 * 120) as u32 }
#[allow(static_mut_refs)]
#[no_mangle] pub extern "C" fn frame_mean_luminance(len: u32) -> f64 {
    let len = (len as usize).min(4 * 160 * 120);
    let (y, c) = unsafe { frame_luminance(&BUF[..len]) };
    unsafe { CLIPPED = c; }
    y
}
#[no_mangle] pub extern "C" fn frame_clipped() -> f64 { unsafe { CLIPPED } }
#[no_mangle] pub extern "C" fn cam_lux(y: f64, t: f64, iso: f64, c: f64) -> f64 { camera_lux(y, t, iso, c) }
#[no_mangle] pub extern "C" fn cam_calibrate(c: f64, est: f64, refv: f64) -> f64 { calibrate_constant(c, est, refv) }
#[no_mangle] pub extern "C" fn cam_default_constant() -> f64 { DEFAULT_CAMERA_CONSTANT }
#[no_mangle] pub extern "C" fn srgb_linear(c: f64) -> f64 { srgb_to_linear(c) }

#[cfg(test)]
mod tests {
    use super::*;
    fn close(a: f64, b: f64) -> bool { (a - b).abs() <= 1e-9 * (1.0 + b.abs()) }

    #[test] fn stats_basic() {
        let mut st = ExposureStats::new();
        st.start(0.0);
        assert!(st.average(1.0).is_nan());
        st.reading(1.0, 100.0);
        st.reading(3.0, 300.0);
        assert!(close(st.average(5.0), 200.0));
        assert!(close(st.value_hours(5.0), 800.0 / 3600.0));
        assert!(close(st.covered_seconds(5.0), 4.0));
        assert_eq!(st.min(), 100.0); assert_eq!(st.max(), 300.0); assert_eq!(st.count(), 2);
        st.stop(5.0);
        assert!(close(st.value_hours(99.0), 800.0 / 3600.0)); // nothing while stopped
    }
    #[test] fn stats_reset_while_running() {
        let mut st = ExposureStats::new();
        st.start(0.0); st.reading(0.0, 50.0); st.reading(10.0, 70.0);
        st.reset(12.0);
        assert_eq!(st.min(), 70.0); assert_eq!(st.count(), 0);
        assert!(close(st.covered_seconds(14.0), 2.0));
    }
    #[test] fn stats_restart_waits_for_fresh_reading() {
        let mut st = ExposureStats::new();
        st.start(0.0); st.reading(0.0, 10.0); st.stop(10.0);
        st.start(20.0);
        assert!(close(st.covered_seconds(30.0), 10.0));
        st.reading(25.0, 20.0);
        assert!(close(st.covered_seconds(30.0), 15.0));
        assert!(close(st.average(30.0), (100.0 + 100.0) / 15.0));
    }
    #[test] fn math_functions() {
        for i in 0..=255 {
            let c = i as f64 / 255.0;
            let want = if c <= 0.04045 { c / 12.92 } else { ((c + 0.055) / 1.055).powf(2.4) };
            assert!((srgb_to_linear(c) - want).abs() < 1e-12, "{i}");
        }
    }
    #[test] fn luminance_and_camera() {
        let grey = [118u8, 118, 118, 255].repeat(100); // sRGB 118 ~ 18 % linear
        let (y, c) = frame_luminance(&grey);
        assert!((y - 0.1812).abs() < 0.001, "{y}"); assert_eq!(c, 0.0);
        let white = [255u8, 255, 255, 255].repeat(4);
        assert_eq!(frame_luminance(&white).1, 1.0);
        // 300 lx at 1/60 s, ISO 100 -> y = 300 * (1/60) * 100 / 4500
        let y300 = 300.0 / 60.0 * 100.0 / 4500.0;
        assert!(close(camera_lux(y300, 1.0 / 60.0, 100.0, DEFAULT_CAMERA_CONSTANT), 300.0));
        assert!(camera_lux(0.1, 0.0, 100.0, 4500.0).is_nan());
        assert!(close(calibrate_constant(4500.0, 300.0, 450.0), 6750.0));
    }
}

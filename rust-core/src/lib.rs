//! Liquid Crystal core: hot, pure logic kept off the Kotlin UI thread.
//! Session ranking, artist-color extraction and time math. No Android APIs here.

/// Score a session for display priority. Higher wins.
/// playing=1000, buffering=500, paused=100, stopped/none=0; recency breaks ties.
pub fn session_score(state: i32, speed_milli: i32, last_update_age_ms: i64) -> i32 {
    let base = match state {
        3 => 1000, // PLAYING
        6 => 500,  // BUFFERING
        7 => 200,  // CONNECTING
        2 => 100,  // PAUSED
        1 => 50,   // STOPPED
        _ => 0,
    };
    let _ = speed_milli;
    let freshness = (3_600_000 - last_update_age_ms.min(3_600_000)).max(0) / 3_600_000 * 50;
    base + freshness as i32
}

/// 0..=1000 progress permille, clamped. -1 duration => 0.
pub fn progress_permille(position_ms: i64, duration_ms: i64) -> i32 {
    if duration_ms <= 0 {
        return 0;
    }
    ((position_ms.clamp(0, duration_ms) * 1000) / duration_ms) as i32
}

pub fn format_time(ms: i64) -> String {
    if ms < 0 {
        return "0:00".to_string();
    }
    let total = ms / 1000;
    let h = total / 3600;
    let m = (total % 3600) / 60;
    let s = total % 60;
    if h > 0 {
        format!("{h}:{m:02}:{s:02}")
    } else {
        format!("{m}:{s:02}")
    }
}

/// Average the most saturated bucket of 3x3x3 RGB cube over ARGB pixels.
/// Returns opaque ARGB. Empty input => cyan default.
pub fn dominant_color(pixels: &[i32]) -> i32 {
    if pixels.is_empty() {
        return 0xFF22D3EEu32 as i32;
    }
    let mut buckets = [[[0u64; 3]; 3]; 3];
    let mut sums = [[[0u64; 3]; 3]; 3];
    for &p in pixels {
        let r = ((p >> 16) & 0xFF) as usize;
        let g = ((p >> 8) & 0xFF) as usize;
        let b = (p & 0xFF) as usize;
        let (ri, gi, bi) = (r / 86, g / 86, b / 86); // 0..2 (255/86=2)
        buckets[ri][gi][bi] += 1;
        sums[ri][gi][bi] += (r + g + b) as u64;
    }
    let mut best = (0usize, 0usize, 0usize);
    let mut best_n = 0u64;
    for (i, plane) in buckets.iter().enumerate() {
        for (j, row) in plane.iter().enumerate() {
            for (k, &count) in row.iter().enumerate() {
                if count > best_n {
                    best_n = count;
                    best = (i, j, k);
                }
            }
        }
    }
    let n = best_n.max(1);
    let total = sums[best.0][best.1][best.2] / n;
    let avg = (total / 3) as i32;
    // Keep hue identity by reusing bucket centroid scaled toward the average.
    let r = ((best.0 as i32 * 86 + 43).min(255)).max(avg.saturating_sub(40));
    let g = ((best.1 as i32 * 86 + 43).min(255)).max(avg.saturating_sub(40));
    let b = ((best.2 as i32 * 86 + 43).min(255)).max(avg.saturating_sub(40));
    (0xFFu32 as i32) << 24 | (r & 0xFF) << 16 | (g & 0xFF) << 8 | (b & 0xFF)
}

/// Index of the best session; `pinned` (package index or -1) wins ties only.
pub fn pick_best(scores: &[i32], pinned: i32) -> i32 {
    if scores.is_empty() {
        return -1;
    }
    let mut best = 0usize;
    for i in 1..scores.len() {
        if scores[i] > scores[best] {
            best = i;
        }
    }
    if pinned >= 0 && (pinned as usize) < scores.len() && scores[pinned as usize] >= scores[best] {
        return pinned;
    }
    best as i32
}

// ---- JNI bridge (com.liquidcrystal.app.rust.RustBridge) ----
use jni::objects::{JClass, JIntArray};
use jni::sys::{jint, jstring};
use jni::JNIEnv;

fn to_string(env: &mut JNIEnv, s: &str) -> jstring {
    env.new_string(s)
        .map(|o| o.into_raw())
        .unwrap_or(std::ptr::null_mut())
}

#[no_mangle]
pub extern "system" fn Java_com_liquidcrystal_app_rust_RustBridge_nativeFormatTime(
    mut env: JNIEnv,
    _c: JClass,
    ms: i64,
) -> jstring {
    let s = format_time(ms);
    to_string(&mut env, &s)
}

#[no_mangle]
pub extern "system" fn Java_com_liquidcrystal_app_rust_RustBridge_nativeProgressPermille(
    _env: JNIEnv,
    _c: JClass,
    pos: i64,
    dur: i64,
) -> jint {
    progress_permille(pos, dur) as jint
}

#[no_mangle]
pub extern "system" fn Java_com_liquidcrystal_app_rust_RustBridge_nativeSessionScore(
    _env: JNIEnv,
    _c: JClass,
    state: jint,
    speed_milli: jint,
    age_ms: i64,
) -> jint {
    session_score(state, speed_milli, age_ms) as jint
}

#[no_mangle]
pub extern "system" fn Java_com_liquidcrystal_app_rust_RustBridge_nativePickBest(
    mut env: JNIEnv,
    _c: JClass,
    scores: JIntArray,
    pinned: jint,
) -> jint {
    // SAFETY: scores is a valid jint[] from the JVM; NoCopyBack only reads it.
    let guard = unsafe { env.get_array_elements(&scores, jni::objects::ReleaseMode::NoCopyBack) };
    match guard {
        Ok(g) => pick_best(&g, pinned) as jint,
        Err(_) => -1,
    }
}

#[no_mangle]
pub extern "system" fn Java_com_liquidcrystal_app_rust_RustBridge_nativeDominantColor(
    mut env: JNIEnv,
    _c: JClass,
    pixels: JIntArray,
) -> jint {
    // SAFETY: pixels is a valid jint[] from the JVM; NoCopyBack only reads it.
    let guard = unsafe { env.get_array_elements(&pixels, jni::objects::ReleaseMode::NoCopyBack) };
    match guard {
        Ok(g) => dominant_color(&g) as jint,
        Err(_) => 0xFF22D3EEu32 as i32,
    }
}

#[cfg(test)]
mod tests {
    use super::*;
    #[test]
    fn time_format() {
        assert_eq!(format_time(0), "0:00");
        assert_eq!(format_time(65_000), "1:05");
        assert_eq!(format_time(3_661_000), "1:01:01");
        assert_eq!(format_time(-5), "0:00");
    }
    #[test]
    fn permille_clamps() {
        assert_eq!(progress_permille(500, 1000), 500);
        assert_eq!(progress_permille(2000, 1000), 1000);
        assert_eq!(progress_permille(10, -1), 0);
    }
    #[test]
    fn playing_beats_paused() {
        let s = [session_score(2, 0, 0), session_score(3, 1, 0)];
        assert_eq!(pick_best(&s, -1), 1);
        assert_eq!(pick_best(&s, 0), 1); // pinned only wins ties
    }
    #[test]
    fn dominant_handles_empty_and_red() {
        assert_eq!(dominant_color(&[]), 0xFF22D3EEu32 as i32);
        let red = dominant_color(&[0xFFFF0000u32 as i32; 16]);
        assert!(red as u32 & 0xFF0000 > 0x800000);
    }
}

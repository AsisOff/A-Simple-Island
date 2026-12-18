# Technical report — A Simple Island 4.4 (final UI polish)

Date: 17 Dec 2026 · Device: vivo V2341 (V40 Lite 5G, V2339C), Android 16 / SDK 36, 1080×2400, 396 dpi · ADB serial `10AE850X470017F`
Verified build: Debug `com.aspil.debug` and Release `com.aspil` **4.4 / versionCode 8** installed with `adb install -r` (data preserved).
Style base: `docs/REPORT_4.3_PLAYER_SELECTOR.md`.

Scope: three reported UX defects (button reactivity, language switching, custom-background
readability), fixed at the root cause without restructuring, plus regression tests.

## 1. Root causes

### 1.1 Buttons did not reflect their result immediately

The app is a single Compose Activity plus a Compose overlay Service. Most controls already
read one source of truth (`Prefs.changeTick` → SharedPreferences, `SessionStore` → StateFlow),
so the general architecture was sound. The audit found four concrete broken pathways:

1. **Language capsule read a non-reactive value.** `LanguageCapsule` called
   `AppLanguage.current(context)` (a plain resources read) and `AppLanguage.set()` had no
   observable state. Nothing changed on screen until the Activity was recreated, so the
   button looked dead for the whole recreation window, and it could be tapped repeatedly.
2. **Preview sliders could strand an unsaved value.** Six sliders (crystal intensity,
   corner radius, island size, top margin, morph speed, damping) wrote a transient preview
   (`Prefs.preview`) on every frame but persisted only in `onValueChangeFinished`. If the
   screen was left or recreated mid-interaction, the UI kept showing a value that was never
   stored (displayed state ≠ stored state). The existing `SettingRowSlider` already solved
   this with a persist-on-dispose effect; the six raw sliders did not.
3. **Asynchronous actions had no requested / in-progress / confirmed model.**
   * “Apply image” ran an IO save with the button still enabled (double tap = two saves) and
     silently discarded a failure (`pending = null` with no message).
   * “Clear artwork cache” executed with no visible result at all.
   * Media transport commands were fire-and-forget: a repeated tap within the player’s
     callback latency could execute twice (two skips), and while buffering the play/pause
     button sent `play` (a no-op) instead of `pause`.
4. **A replaced image kept the old pixels on screen.** The saved copy always uses the same
   path (`files/custom_bg.jpg`) and the background decode was keyed only on that path, so
   applying a second image updated the palette, swatches and preferences but the background
   kept rendering the previous photo until the process restarted. This reproduced on device
   (five consecutive applies rendered identical screenshots).

### 1.2 Language switch returned to Home

The language is applied through the Android per-app locale (`LocaleManager.applicationLocales`
on API 33+, local preference + `recreate()` below). The system recreates the Activity, which
is the correct mechanism (no `finish()` + relaunch). But all screen state was held in plain
`remember`:

* `tab` (the whole navigation state: the app has no Navigation component; it is
  `when (tab) { Home / Library / Settings }`),
* the Library filter,
* the pending (not yet applied) image, which held a `Bitmap` (not saveable).

On recreation they reset to their defaults, so the app landed on tab 0 = Home. The scroll
states were already saveable (`rememberScrollState`), but the tab that hosts them was not.

### 1.3 Custom background text unreadable in dark mode

`AppBackgroundImage` drew the photo, an optional uniform black “darken” layer and nothing
else. Text is drawn directly over the photo in the content area (Scaffold transparent), so
contrast depended entirely on the photograph. A single global darkening was the only lever,
which either washes the whole image out or leaves bright regions unreadable. There was no
adaptive layer, no per-region treatment and no relationship between the scrim and the theme
text color.

## 2. Fixes

### 2.1 Reactivity (`MainActivity.kt`, `Prefs.kt`, `SessionModel.kt`, `MediaSessionListener.kt`)

* `LanguageCapsule`: optimistic *requested* selection (`requested ?: current`), all options
  disabled while a switch is in flight, and a 1.5 s revert if the system never recreates the
  Activity, so the highlight can never lie. It is not a fake confirmation: the requested
  state is replaced by the real locale as soon as the Activity is recreated.
* New `PreviewSlider` composable (used by the six sliders): same live preview, plus
  `DisposableEffect { onDispose { persist } }` so an abandoned drag is persisted instead of
  stranded (mirrors the existing `SettingRowSlider` contract).
* Image apply: `applying` guard disables Apply/Cancel and shows “…” while the IO save runs;
  success clears the pending card, failure shows a new localized error
  (`image_apply_failed`) instead of silently doing nothing.
* Clear artwork cache: the button immediately becomes “✓” and disabled, then reverts after
  2 s.
* `MediaTransport`: one shared `send()` path with a 250 ms duplicate-command window per
  session (`shouldSendCommand`, unit-tested) and a correct playing **or buffering** → pause
  decision. The UI still shows the confirmed session state; no completion is faked.
* `Prefs.customImageStamp` + `Appearance.imageStamp`: the background decode is keyed on the
  stamp, so a replaced image at the same path refreshes immediately (verified on device:
  mean pixel delta 55.6/255 between before/after).

### 2.2 Language state preservation (`MainActivity.kt`)

* `tab` and the Library filter use `rememberSaveable` (the standard Compose mechanism; the
  Activity's saved state is restored by the framework on locale recreation).
* The pending image is now a saveable URI string (`pendingUri`), re-decoded on restore; the
  decoded bitmap is derived state again. Cancel clears the URI.
* No `finish()`/relaunch, no back-stack reset, no navigation rebuild: the system recreates the
  Activity and the same tab/screen is restored. Language persistence is unchanged
  (LocaleManager persists; preferences on older APIs).
* Translation coverage was audited: `values/strings.xml` and `values-es/strings.xml` have
  full parity (123 keys each after adding one); external metadata (song titles, artists,
  app labels, file names) is intentionally not translated.

### 2.3 Adaptive background readability (`ImageTheme.kt`, `Appearance.kt`)

Pure, JVM-testable math added next to the image pipeline:

* `bandLuminance(pixels, w, h, bands, percentile)` — per horizontal band luminance at a
  percentile, so a bright spot is not averaged away.
* `effectiveImageLuma(image, opacity, darken, bg)` — what the user actually sees after the
  opacity slider and the manual darken layer.
* `requiredScrimAlpha(band, text, scrim, textAlpha = 0.9, target = 4.5)` — smallest scrim
  alpha that brings text to the WCAG target over that band, capped at 0.92.
* `contrastRatio(a, b)`.

`AppBackgroundImage` now decodes two band profiles (p80 for light text = dark theme, p20 for
dark text = light theme) and draws a 12-stop vertical gradient of the theme background with
exactly the alpha each band needs. The photo stays fully visible where it already carries the
text; only hostile regions are veiled. `onSurfaceVariant` is raised from 0.72 to 0.9 alpha
when an image is the background so secondary text matches the target used by the math.
The manual opacity/darken/blur/fit sliders keep working as before (the math accounts for
opacity and darken).

## 3. Files changed

| File | Change |
|---|---|
| `app/src/main/java/com/liquidcrystal/app/MainActivity.kt` | saveable tab/filter/pending URI, applying guard + error, cache feedback, `PreviewSlider`, optimistic language capsule |
| `app/src/main/java/com/liquidcrystal/app/data/Prefs.kt` | `customImageStamp` |
| `app/src/main/java/com/liquidcrystal/app/media/SessionModel.kt` | pure `shouldSendCommand` guard |
| `app/src/main/java/com/liquidcrystal/app/media/MediaSessionListener.kt` | `MediaTransport.send()` with duplicate window, buffering pause |
| `app/src/main/java/com/liquidcrystal/app/ui/Appearance.kt` | `imageStamp`, variant-text alpha with image background |
| `app/src/main/java/com/liquidcrystal/app/ui/ImageTheme.kt` | band/scrim math + adaptive gradient, stamp-keyed decode |
| `app/src/main/res/values/strings.xml`, `values-es/strings.xml` | `image_apply_failed` (parity kept) |
| `app/build.gradle.kts` | versionCode 8 / versionName 4.4 |
| `app/src/test/.../ui/ImageReadabilityTest.kt` | new: 6 tests |
| `app/src/test/.../media/MediaTransportGuardTest.kt` | new: 4 tests |

No Rust code was changed (the Kotlin↔Rust bridge was audited: synchronous calls with a tested
fallback, no stale state path).

## 4. Tests and results

### 4.1 Automated

* `./gradlew testDebugUnitTest assembleRelease` → BUILD SUCCESSFUL.
* JVM: **40 tests, 0 failures** (`RustBridgeFallbackTest` 3, `MediaTransportGuardTest` 4,
  `ImageReadabilityTest` 6, `SeekTest` 6, `OriginMotionTest` 7, `AppearanceTest` 5,
  `PlayerSelectionTest` 9).
* Rust: `cargo fmt --check` clean; `cargo test` 4 passed.

### 4.2 On device (vivo V2341)

| Check | Result |
|---|---|
| ES→EN from the Settings tab | stays on Settings (Language/Appearance/Background visible), tab bar translated; EN→ES same |
| Pending image across ES→EN→ES | Apply/Cancel still present after both switches (URI re-decoded) |
| Bright image, dark theme | text over the photo ≥ 4.83:1 (target 4.5) |
| Custom image, light theme | 9.02:1 (was 2.28:1 before the theme-aware percentile) |
| Applying a second image | background changes immediately (mean delta 55.6/255) |
| Clear artwork cache | “✓”, disabled, reverts after 2 s |
| Media playback (local library) | plays; island window 336×98; PLAYING→PAUSED→PLAYING from the app transport; pause grace hides the island (0×0 after 10 s) |
| Combined: song playing, ES↔EN from Settings | still on Settings, playback uninterrupted, no restart |
| Release update over 4.3 | `adb install -r` Success; versionCode 8; `firstInstallTime` preserved |

### 4.3 Limitations (explicit)

* The app has **no Navigation component or back stack** (single Activity + tab `when`), so
  “back stack preservation” means the tab/screen state is preserved and back behaves exactly
  as before (exits the Activity). Nothing was rebuilt into a navigation graph.
* Scroll-position preservation across the language switch itself could not be triggered on
  device because the language capsule sits at the top of the scrollable screen. The
  mechanism is the same saveable state verified with the tab and the pending image.
* Slider persist-on-dispose and the 250 ms transport window are unit-tested / code-reviewed;
  a mid-drag navigation and a sub-250 ms double tap cannot be injected reliably with adb.
* `uiautomator` reports Compose switch `checked` unreliably; switch effects were verified
  through the actual overlay window/service state instead.

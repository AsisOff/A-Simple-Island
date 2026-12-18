# Informe técnico — Correcciones de sincronización de estado en vivo (live-state sync)

Fecha: 16 dic 2026 · Dispositivo: vivo V2341 (Android 16 / SDK 36, 1080×2400)
Alcance: corrección de causas raíz sin cambio de versión de Release ni de identidad de firma.
Build probado en dispositivo: `com.aspil.debug` (Debug). La Release instalada `com.aspil` 4.2 no se tocó.

## 1. Causa raíz por problema

### 1.1 Permisos mostrados desactualizados (hay que forzar cierre para que se reflejen)
- La fila de permiso leía `Settings.canDrawOverlays` una sola vez al componerse; nada la re-leía al volver del ajuste de Android.
- `MainActivity.onResume()` no reconciliaba el servicio de la isla con el estado real del SO: si el usuario revocaba el overlay en Ajustes, la UI seguía mostrando «Concedido» y el servicio quedaba huérfano (o viceversa al conceder).
- Android no notifica cambios de permiso a apps en segundo plano: el único hook fiable es `onResume`/resume del ciclo de vida.

### 1.2 Ajustes visuales sin efecto hasta reiniciar
- No existía un mecanismo de «vista previa en vivo» para sliders: o bien se escribía a disco en cada frame, o el valor solo llegaba a la isla al persistirse y la isla no observaba el cambio hasta recrearse.
- La posición vertical de la isla (`topMarginDp`) se aplicaba en `onCreate`; durante el arrastre no había ningún observador que la moviera.
- Tipografía: las opciones «Aplicación» y «Sistema» resolvían ambas a `FontFamily.Default`, por lo que cambiar de opción no cambiaba nada visible.

### 1.3 Sliders que no seguían al dedo / parpadeo al soltar (snap-back)
- Escribir `SharedPreferences` en cada `onValueChange` durante el drag: escrituras a disco por frame, contención del hilo principal y lecturas asíncronas que devolvían el valor anterior tras soltar (salto atrás).
- Añadir `refresh()` por frame recreaba estado y acentuaba el parpadeo.

### 1.4 Barra de progreso que «salta al final» al buscar
- El valor del slider se derivaba de un permille calculado en Rust para visualización, no de la fracción real `position/duration`; al soltar, la primera lectura tras el seek redondeaba/extrapolaba al extremo.
- La isla y la app usaban relojes de posición distintos (ticker local vs. lectura puntual de `elapsedRealtime()`), así que el thumb visible y la posición real divergían.
- Riesgo adicional: confundir posición actual con posición buffered (la buffered va por delante; usarla hace que la barra parezca casi al final).

### 1.5 Bug encontrado en pruebas: la isla se auto-colapsaba a mitad de un arrastre del seek
- El temporizador de auto-colapso solo se reiniciaba con taps; los arrastres del `Slider` no lo tocaban.

## 2. Archivos/componentes cambiados

| Archivo | Cambio |
|---|---|
| `app/src/main/java/com/liquidcrystal/app/data/Prefs.kt` | Mapa en memoria `liveValues` (`mutableStateMapOf`); `preview(key, value)` sin disco y `persistLive(key)` al soltar. Todos los getters implicados (cristal, reflexión, brillo de borde, radio de esquina, escala de isla, margen superior, transparencia, fondo personalizado, tiempos de gracia, velocidad/amortiguación de movimiento) leen primero la preview. Fuente única de verdad del proceso; sin migración a DataStore. |
| `app/src/main/java/com/liquidcrystal/app/ui/SeekBar.kt` (nuevo) | SeekBar compartida app+isla. Valor siempre fracción 0..1 (`position/duration`). `seekDisplayFraction(scrub, pending, pendingStamp, live, stamp)`: el dedo manda durante el drag; tras soltar se mantiene la fracción pedida hasta que llega un snapshot nuevo o la posición real la alcanza (tolerancia 0,01). Reloj compartido `rememberNowMs(playing, 200 ms)`. Callback `onUserInteraction`. |
| `app/src/main/java/com/liquidcrystal/app/island/IslandContent.kt` | Usa `SeekBar` y `rememberNowMs`; `lastInteractionNs` reinicia el auto-colapso también al arrastrar (no solo al tocar). |
| `app/src/main/java/com/liquidcrystal/app/island/IslandService.kt` | Flag `isRunning`; reposición del margen superior vía `snapshotFlow { prefs.topMarginDp }` (throttle 120 ms), por lo que el arrastre mueve la isla en vivo sin escrituras a disco. |
| `app/src/main/java/com/liquidcrystal/app/MainActivity.kt` | `onResume()` reconcilia servicio ↔ permiso real del SO + `prefs.islandEnabled`; `LifecycleResumeEffect` re-lee permisos al volver (incrementa `permissionTick`); `SettingRowSlider` unificado: preview durante el drag, persistencia en `onValueChangeFinished` y al salir de pantalla (`DisposableEffect`); `PlayerControls` usa la `SeekBar` compartida. Eliminado `SettingRowSliderLive`. |
| `app/src/main/java/com/liquidcrystal/app/ui/Appearance.kt` | `AppFontFamily` con Gabarito (OFL) para la tipografía «Aplicación»; «Sistema» mantiene `FontFamily.Default` (hereda la fuente del OEM). |
| `app/src/main/res/font/` + `app/src/main/assets/licenses/GABARITO_OFL.txt` | Gabarito Regular/Medium/SemiBold/Bold (~400 KB en total) con su licencia. |
| `app/src/test/java/com/liquidcrystal/app/ui/SeekTest.kt` (nuevo) | 6 tests de regresión de la fracción de seek (drag manda, pending se mantiene hasta confirmación, clamping, cerca del final 0,98). |

Rust (`rust-core/`): **sin cambios** en esta corrección. El permille de `RustBridge.progressPermille` queda solo para visualización secundaria; ya no alimenta el valor del slider.

## 3. Solución (resumen)

1. **Preview sin disco + persistencia al soltar:** durante un arrastre, el valor vive solo en `liveValues` (estado Compose, cero I/O). Al soltar se persiste una vez. El valor mostrado y el persistido son el mismo objeto lógico → imposible el snap-back por lectura asíncrona antigua.
2. **Permisos reconciliados al volver:** cada resume re-lee el SO y arranca/para la isla según `canDrawOverlays && islandEnabled`.
3. **Seek con fracción única y estado pending:** una sola función pura decide qué fracción dibujar; el dedo > petición pendiente > posición en vivo extrapolada (`positionAt()`), nunca la buffered.
4. **Tipografía real:** «Aplicación» usa una familia empaquetada (Gabarito); «Sistema» delega en el OEM.
5. **Auto-colapso reiniciado por cualquier interacción**, incluidos los drags.

## 4. Tests ejecutados y resultados

### 4.1 En dispositivo (`com.aspil.debug`, vivo V2341)

| Prueba | Resultado |
|---|---|
| Revocar overlay en Ajustes con la app en segundo plano y volver | Fila pasa a «No concedido»/«Permitir» e `IslandService` detenido (0 servicios). ✅ |
| Reconceder overlay y volver (sin HOME apresurado) | Fila vuelve a «Concedido», `IslandService` activo (1), appop `SYSTEM_ALERT_WINDOW: allow`. ✅ |
| AMOLED/«Negro puro» on→off→on | Aplicación instantánea en ambos sentidos: `bg_mode` pure_black/dark en disco y píxeles de fondo `(0,0,0)` vs `(10,10,12)`. ✅ |
| Tipografía Aplicación↔Sistema | Cambio instantáneo; la opción Aplicación renderiza en Gabarito (verificado por diff de píxeles sobre el título «Fuente de color»). ✅ |
| Slider «Intensidad del cristal» (arrastre lento ~5 s) | Durante el drag: etiqueta en vivo «62 %», thumb siguiendo al dedo, **sin clave `crystal` en disco** (cero escrituras por frame). Al soltar: «75 %» y disco `crystal=0.7593367` (etiqueta y persistencia coinciden, sin snap-back). Restaurado a 0,5568. ✅ |
| Seek al centro (tap en pista, pista 12:36) | Posición real 385 164 ms (~51 %) y thumb en el centro (x≈540), no al final. ✅ |
| Seek arrastrando cerca del final (soltar en x≈820) | Thumb tras soltar en x≈796 (no fijado en el extremo x≈864); posición real 693 014 ms / 756 000 ms = 91,7 %, avanzando. ✅ |
| Seek arrastrando cerca del inicio (soltar en x≈235) | Thumb en x≈260–268; posición 67 898 → 70 819 ms avanzando; fracción visual ≈ fracción real (9 %). ✅ |
| Pausa / reanudar (teclas multimedia) | En pausa la posición queda congelada exactamente (75 133 ms en dos lecturas separadas por 2 s); al reanudar avanza desde ahí (75 140 → 78 153 ms). ✅ |
| Cambio de pista (ítem 0 → 1, 12:36 → 36:04) | Sesión: `active item id` 0→1, metadatos a la nueva pista, posición reiniciada a 0. Isla debug: título nuevo, «0:04 / 36:04», thumb junto al inicio (no heredó la posición anterior). ✅ |
| Estabilidad: 2 bucles AMOLED + tipografía sin reiniciar | Cada toggle persiste el valor esperado (`pure_black`/`dark`, `system`/`app`) al instante; servicio de isla vivo al final; sin desincronización. ✅ |

### 4.2 JVM y Rust (en host, tras la corrección)

- `./gradlew :app:testDebugUnitTest :app:assembleDebug` → exit 0. Tests: **21/21 en verde** (OriginMotion 7, RustBridgeFallback 3, Appearance 5, SeekTest 6, 0 fallos/omisiones).
- `cargo fmt --check` → limpio. `cargo clippy --all-targets --all-features` → 0 warnings. `cargo test` → 4/4 en verde.

## 5. No reproducido / no verificado en esta sesión

- **Arrastre largo (>5,5 s) del seek en la isla sin auto-colapso:** el código reinicia el temporizador vía `onUserInteraction`, y los drags cortos funcionan; pero la regresión concreta «drag de >5,5 s no colapsa» no se aisló en dispositivo (los drags de prueba duraron <1 s). Riesgo bajo: el mecanismo es el mismo tick que sí funciona con taps.
- **Propagación visual del cristal a la isla por píxeles:** se verificó etiqueta en vivo + persistencia y que la isla lee el getter con preview; no se midió un diff de píxeles del gradiente de la isla antes/después del cambio de intensidad.
- **Thumb congelado en pausa dentro de la isla debug:** en ese momento la tarjeta expandida visible era la de la Release (hay dos islas instaladas a la vez en el dispositivo de pruebas y se solapan); la congelación se verificó a nivel de sesión (`PlaybackState`) y por la lógica `positionAt()` + tests, no con captura de la isla debug en pausa.
- **Calibración del seek por gestos sintéticos ADB:** la correspondencia x↔fracción tiene una tolerancia de ~±2 % por la propia inyección de eventos; suficiente para descartar el salto al 100 %, no para una calibración al píxel.
- El tap puntual sobre el `Slider` de la isla a veces lo consume el detector de taps del padre (comportamiento ya conocido; el gesto real de usuario es arrastrar, y es el que se probó).

## 6. Limitaciones de Android relevantes

- Sin notificación de cambio de permiso en segundo plano → la reconciliación en `onResume` es el mecanismo correcto y suficiente (la UI y el servicio convergen al volver; no al instante mientras la app está tapada por Ajustes, lo cual es inherente a la plataforma).
- La ventana overlay no aparece en `uiautomator dump`; la verificación de contenido se hizo por capturas y por `dumpsys`.
- La posición de reproducción entre eventos se extrapola desde el último `PlaybackState` (`positionAt()` con `elapsedRealtime`); es la única fuente disponible y es la que usan ambos relojes ahora unificados.
- Solo se puede leer `shared_prefs` de la build debug vía `run-as`; la Release (no debuggable) no se inspeccionó ni se modificó.

## 7. Confirmación Kotlin/Rust

- Toda la sincronización de estado en vivo vive en Kotlin (`Prefs` + Compose + servicios); Rust no cambió y su API/ABI permanece intacta, por lo que no hay desincronización Kotlin↔Rust.
- La única salida de Rust que tocaba la barra (`progressPermille`) ya no determina el valor del slider; la fracción la calcula Kotlin desde `TrackSnapshot.positionAt()/duration`.
- `cargo fmt --check`, `cargo clippy` (0 warnings) y `cargo test` (4/4) en verde tras la corrección.
- Sin nueva versión Release ni cambio de firma: el APK Release instalado (4.2) y su keystore permanente quedan intactos; solo se recompiló la build debug para las pruebas.

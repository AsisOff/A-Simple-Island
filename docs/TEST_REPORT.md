# Informe de pruebas — A Simple Island 2.0

Dispositivo: vivo V2341 (OriginOS 7.0, Android 16 / SDK 36), 1080×2400,
densidad override 396, cutout centrado x=510–570px, refresco 60/90/120 Hz.
Build probada: debug instalada por ADB el 2026-12-10.

## Automatizadas

| Prueba | Resultado |
|---|---|
| `cargo test` (rust-core) | 4/4 ✅ |
| `cargo fmt --check` / `clippy --all-targets` | Limpio ✅ |
| `./gradlew :app:testDebugUnitTest` | 3/3 ✅ |
| `assembleDebug` | ✅ APK 13 MB |

## En dispositivo (esta sesión)

| Caso | Resultado |
|---|---|
| Instalación y arranque | ✅ |
| Centrado horizontal exacto | ✅ ventana `[144,108][936,206]` → centro x=540 = 1080/2; y bajo cutout (87px) + status bar |
| Rotación vertical↔horizontal | ✅ isla re-centrada arriba en horizontal (captura), sin desaparecer |
| Blur-behind real (API 31+) | ✅ `blurBehindRadius=32` en `dumpsys window`; cristal translúcido sobre launcher/app |
| Compacta con sesión local | ✅ título real («28691»), ecualizador y estado |
| Expandir por tap (morph) | ✅ panel con portada, tiempos 0:22/12:36, controles |
| Pausa desde la isla | ✅ `PLAYING → PAUSED` (posición 41,8 s) en `dumpsys media_session` |
| Contraer por tap | ✅ vuelve a compacta |
| Reproductor local (Biblioteca→play) | ✅ reproduce; metadatos enriquecidos (título/artista/álbum) |
| Permisos listener + overlay | ✅ concedidos (verificados con `settings get secure` / `appops get … allow`) |
| Detección de sesión propia oculta por ajuste | ✅ `com.liquidcrystal.app` estaba en `hidden_pkgs` (v1) y se filtraba correctamente; retirado solo para la prueba |

## No re-verificado en 2.0 (honesto)

- **Firefox / reproductor externo**: durante estas pruebas no había ninguna
  sesión externa activa (`Sessions Stack - have 0 sessions`). El código de
  detección no cambió respecto a la 1.0, que el usuario validó en persona
  («prácticamente todas las funcionalidades funcionan»). Requiere reproducir
  algo en Firefox y comprobar la compacta en vivo.
- Seek por arrastre, siguiente/anterior y cambio de sesión múltiple:
  implementados y gated por acciones anunciadas, pero no ejercitados en esta
  sesión (la pista local de prueba era una nota de WhatsApp de una sola
  posición en cola).
- Reinicio del dispositivo / BOOT_COMPLETED: no reinicié el teléfono;
  el receiver solo restaura preferencias (Android 12+ prohíbe FGS desde boot).
- Reproducción con pantalla apagada: el servicio es MediaSessionService con
  FGS mediaPlayback, pero no se ejecutó la prueba con pantalla apagada.

## Nota sobre capturas borrosas

Varias capturas `screencap` salen con todo borroso excepto la isla y la barra
de estado. Causa identificada: el blur del lockscreen de OriginOS mientras
la pantalla se bloqueaba/desbloqueaba durante las pruebas por ADB. Con la
isla activa y el dispositivo desbloqueado, el launcher se captura nítido
(verificado), así que el blur-behind de la ventana (limitado a su frame)
no es el responsable.

## Actualización 2.2 — verificación de cambios

| Cambio | Verificación | Estado |
|---|---|---|
| Blur solo dentro de la isla | `dumpsys window`: ventana overlay sin `blurBehindRadius`, sin flag `BLUR_BEHIND`; capa Dim ya no hija de la ventana | Corregido; limitación documentada (background blur cross-window no alcanzable desde Service) |
| Estado inteligente | Compila; lógica en `IslandContent` (HIDDEN/COMPACT/EXPANDED/PAUSED_GRACE + gracia y auto-cierre) | No ejecutada en vivo (sin sesión pausada/buffer activa en el dispositivo durante esta sesión) |
| Colores dinámicos | Compila; `Palette.generate` sobre portada (dependencia `androidx.palette:palette:1.0.0`) | No ejecutada en vivo (no había portadas disponibles) |
| Indicador ambiental en app principal | Compila; 3 puntos que laten solo con pista reproduciéndose | No visualmente verificada |
| Nuevas preferencias | Añadidas a `Prefs.kt` y Ajustes (autoExpandOnPlayback, closeTimeoutSec, pausedGraceSec, bufferingGraceSec, autoCollapseSec, crystalTransparency) | Compilación OK; comportamiento no medido |

# Actualización 2.3 — verificación

Compilación: `./gradlew :app:assembleDebug :app:testDebugUnitTest` OK (3/3);
`cargo test` (rust-core) 4/4 (sin cambios Rust). APK debug instalado por ADB.

Dispositivo (vivo V2341, Android 16 / SDK 35, 1080×2400):

| Caso | Resultado | Estado |
|---|---|---|
| Margen superior `topMarginDp` (0–3 dp) | `dumpsys window`: ventana overlay `gr=TOP CENTER`, frame `[208,99][871,237]` (x centrado en 540; y=99 = status bar/cutout seguro); el slider nuevo en Ajustes | ✅ posición topmost segura |
| Blur-behind | `dumpsys window`: attrs `fl=NOT_FOCUSABLE LAYOUT_IN_SCREEN`, `fmt=TRANSLUCENT`, sin flag `BLUR_BEHIND`; grep de `Dim` en el dump: ninguna capa Dim hija de la ventana | ✅ (misma corrección que 2.2) |
| Identidad Waterdrop | Código compila; `WaterdropSurface` dibuja la silueta de gota en Canvas (relleno translúcido, franja specular, hairline de borde). No visualmente verificada: no había sesión activa en el dispositivo para renderizar la gota | ⚠️ sin sesión en vivo |
| Ocultar en juegos/video | Código compila; detección opt-in `GameVideoExclusion` (poll 1 s de `UsageStatsManager`). No ejecutada: no hay permiso de uso concedido ni app de juego/video instalada | ⚠️ no verificado en vivo |
| Animación de expansión | Compila; `updateViewLayout()` solo en `reposition()` (rotación / cambio de margen), nunca por frame; springs con damping 0.85 en la rama overshoot. No ejecutada (sin sesión) | ⚠️ no verificado en vivo |
| Permisos en APK | `aapt dump badging`: `PACKAGE_USAGE_STAT` presente | ✅ |

Limitación conocida: sin permiso de uso (`ACTION_USAGE_ACCESS_SETTINGS`) la
detección de juego/video queda en "off"; el paquete manual de la lista
`hiddenPackages` solo oculta la isla si la detección está activa.

# Actualización 3.0 — verificación

Compilación: `:app:assembleDebug :app:testDebugUnitTest` OK (3/3);
`cargo test` OK (4/4, sin cambios Rust). VersionName 3.0.0. Instalado por ADB
en vivo V2341 (Android 16, 1080×2400). Permisos restaurados tras reinstalar:
`pm grant READ_MEDIA_AUDIO/POST_NOTIFICATIONS`, `appops SYSTEM_ALERT_WINDOW
allow`, listener vía `cmd notification allow_listener`.

| Caso | Resultado | Estado |
|---|---|---|
| Compacta (identidad Dynamic Island) | Captura: pill carbón de una línea, squircle 28dp, título, ecualizador, play/pausa; centrada arriba (y=99 safe area, verificado en `dumpsys window` 2.3) | ✅ visual |
| Expandida | Captura: panel único con portada, título/artista, seek 0:15/36:04, transporte y «Abrir app de origen»; tap fuera de botones contrae | ✅ visual |
| Apertura (frame times) | `dumpsys gfxinfo` durante el tap de expansión: GPU p50 2ms / p90 3ms; frame p50 8ms / p90 13ms; 1 pico >33ms (p99 101ms) atribuible al único relayout de ventana del cambio de modo (sin `updateViewLayout` por frame) | ✅ dentro de presupuesto 60Hz salvo 1 frame |
| Ajuste en vivo (acento) | Tap en swatch violeta en Ajustes → ecualizador de la isla pasa a violeta (RGB 127,85,224 medido en captura) sin reiniciar servicio | ✅ |
| Ajuste en vivo (tamaño/intensidad) | Sliders cableados a `changeTick` + `refresh()` durante el arrastre; el arrastre sintético por ADB (`input swipe`) no agarró el thumb M3 en dos intentos, no verificado visualmente | ⚠️ solo acento verificado en vivo |
| Blur de fondo | `dumpsys window`: overlay sin `BLUR_BEHIND`, `fmt=TRANSLUCENT`; material translúcido propio ( limitación documentada) | ⚠️ no disponible (sin Window en Service) |
| Ocultar en juegos/video | Sin verificar (sin permiso de uso en el dispositivo de prueba) | ⚠️ |
| PSS | TOTAL PSS ≈101 MB con reproducción + isla visible (debug), similar a 2.0 (98–103 MB): sin regresión | ✅ |

Nota: el título de la pista de prueba aparece truncado («37410») porque es
el metadato real del archivo de grabación, no un defecto de layout.

---

# Informe de pruebas — A Simple Island 4.0

Dispositivo: vivo V2341, Android 16 / SDK 36, 1080×2400, densidad 440
(override 396). Build debug 4.0.0 instalada por ADB. Curvas Apple/Origin no
aplican: ver `MOTION_ENGINE.md`.

## Automatizadas

| Prueba | Resultado |
|---|---|
| `cargo test` (rust-core) | 4/4 ✅ |
| `:app:testDebugUnitTest` | 9/9 ✅ (6 de `OriginMotionTest` + 3 de fallback Rust) |
| `assembleDebug` | ✅ |

## En dispositivo

| Caso | Resultado |
|---|---|
| Apertura y cierre normales | ✅ traza: 411–427 ms / 413–438 ms; pico de cierre ≈1.068 |
| Interrupción abrir→cerrar→abrir | ✅ parte de `exp≈0.77` y `0.61`; sin salto a 0 |
| Cambio de pista (`MEDIA_NEXT`) | ✅ contenido y portada se actualizan; geometría estable |
| Cambio de sesión | ✅ el estado vivo manda; la pista retenida sólo mantiene píxeles durante el cierre |
| Expandir durante reproducción | ✅ sin tirón de primera composición (ambas capas medidas al aparecer) |
| HOME con reproducción | ✅ la isla permanece compacta sobre el launcher |
| Ocultar durante juego | ✅ con Minecraft (categoría GAME) la ventana pasa a 0×0 |
| Volver del juego excluido | ✅ al pulsar HOME reaparece 399×121 con la reproducción intacta |
| Ajuste en vivo (velocidad) | ✅ arrastre sin escribir preferencias; al soltar se persiste; la isla cambia de duración sin reiniciar |
| Ajuste en vivo (resorte) | ✅ el interruptor se redibuja y el morph usa resorte |
| Interruptor de Ajustes | ✅ refleja el estado persistido tras el arreglo de `changeTick` |

## Notas

- Tras cada reinstalación hay que re-aplicar el listener y arrancar
  reproducción: sin sesión activa la isla se oculta (comportamiento correcto).
- El permiso de uso se concedió a mano en Ajustes para probar la exclusión.
- Las preferencias de prueba quedaron restauradas a sus valores por defecto.

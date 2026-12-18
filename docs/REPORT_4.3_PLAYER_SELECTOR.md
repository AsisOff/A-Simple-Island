# Informe técnico — A Simple Island 4.3 (selector de reproductor y corrección del duplicado)

Fecha: 16 dic 2026 · Dispositivo: vivo V2341 (V40 Lite 5G, V2339C), Android 16 / SDK 36, 1080×2400, 396 dpi · Serie ADB: `10AE850X470017F`
Build verificado en dispositivo: Debug `com.aspil.debug` (4.3) y Release `com.aspil` **4.3 / versionCode 7** instalada con `adb install -r` (datos preservados).
Documento de estilo/base: `docs/REPORT_LIVE_STATE_SYNC_FIXES.md`.

## 1. Causa raíz del duplicado

### 1.1 Duplicado interno de ASI (verificado empíricamente)
- En el dispositivo había **dos paquetes ASI distintos**, ambos con su propio `IslandService` y su propia ventana `TYPE_APPLICATION_OVERLAY` (`type=2038`):
  - `com.aspil` (Release 4.2) con `Window{com.aspil ... type=2038}`.
  - `com.aspil.debug` (Debug 4.3) con `Window{com.aspil.debug ... type=2038}`.
- `dumpsys window windows` mostró ambas ventanas simultáneas: la cápsula compacta de Release y la tarjeta expandida de Debug se solapaban en la misma zona superior central. No era un único proceso creando dos ventanas.
- Al desactivar «Isla flotante» en Release 4.2 desde su UI, la ventana `type=2038` de `com.aspil` desapareció y el `IslandService` de Release se detuvo; quedó solo la ventana de Debug. Esto confirma la causa raíz.
- `adb shell am force-stop com.aspil` no es efectivo de forma estable en este vivo: el proceso reaparece (servicio `NotificationListenerService`/reinicio del fabricante) con nuevo pid; para aislar islas se usaron los toggles de UI.

### 1.2 Origen de la segunda cápsula: OriginOS nativa (limitación de plataforma)
- Con **ambas islas ASI desactivadas** y Música (`com.android.bbkmusic`) reproduciendo, la pantalla de inicio del vivo mostró una cápsula **nativa de OriginOS** en la parte superior central (píldora negra con carátula y barras animadas). Evidencia: `/tmp/opencode/asi/home_musica_no_island_top320.png`.
- Esa cápsula OEM no es una ventana `type=2038` de ASI ni aparece como ventana de app en `dumpsys window windows` (el único `type=2038` de sistema observado fue `com.android.systemui ... ShellDropTarget`). Forma parte de la UI de SystemUI/OriginOS.
- Con el contenido local propio de ASI reproduciendo y la isla ASI desactivada, en la captura probada no apareció cápsula OEM (`/tmp/opencode/asi/home_no_island_playing_top.png`), por lo que el comportamiento OEM depende de la app/sesión.
- **Limitación**: una app de terceros no puede ocultar la cápsula nativa de OriginOS usando APIs públicas (no se usan APIs privadas, root ni hacks para ocultar UI del OEM). Si el usuario ve varias píldoras con música de Música, una es la del sistema OriginOS; ASI no puede suprimirla. ASI mantiene su propia isla y su autoridad única; no se promete eliminar la UI del OEM.

### 1.3 Corrección dentro de ASI
- `IslandService` sigue siendo la **única autoridad** que llama a `WindowManager.addView` (una sola ventana por proceso). `onCreate` añade la vista una vez; `startService()` repetido solo entrega `onStartCommand`.
- Se eliminó el retorno temprano por el flag estático `isRunning` en `IslandService.start()` (podía impedir rearrancar el servicio si el proceso sobrevivía con el flag obsoleto tras la muerte del servicio, algo relevante en el reinicio automático del vivo). `start()` ahora comprueba solo permiso de overlay y llama a `startService` de forma idempotente.
- `MainActivity.onResume()` sigue reconciliando permiso/ajuste real con el servicio; `IslandService` limpia la ventana y el lifecycle en `onDestroy`.
- Verificado en Debug y Release 4.3: apagar/encender «Isla flotante» deja **0 → 1** ventana `type=2038` y un único `IslandService`; no reaparecen ventanas duplicadas.

## 2. Arquitectura del selector de reproductor

- **Un solo dueño de descubrimiento**: `MediaSessionListener` (servicio existente) sigue siendo el único que usa `MediaSessionManager.getActiveSessions()` + `OnActiveSessionsChangedListener` y registra `MediaController.Callback` por sesión. Sigue siendo dirigido por eventos, sin sondeo agresivo; los callbacks/listeners se dan de baja en `onDestroy`.
- **Estado centralizado**: `IslandUiState.current` es la única sesión seleccionada; la isla, sus controles y la pantalla principal consumen ese estado. `SessionStore` es el flujo de estado del proceso.
- **Modelo `PlayerApp`**: lista de apps de reproductor con icono, nombre, paquete y `hasSession`. Se construye en `MediaSessionListener` combinando:
  - sesiones activas descubiertas vía `MediaSessionManager` (siempre visibles si son de otra app y su estado no es `NONE/STOPPED/ERROR`);
  - apps instaladas de medios descubiertas con `<queries>` selectivas en `AndroidManifest.xml`: `MediaBrowserService` (`android.media.browse.MediaBrowserService`) y `ACTION_VIEW` `audio/*`. Sin `QUERY_ALL_PACKAGES`.
  - Descubrimiento de apps instaladas fuera del hilo principal, con etiquetas e iconos cacheados.
- **Sesión propia**: `LocalPlaybackService` (`com.aspil`/`com.aspil.debug`) solo se muestra/considera reproductor si su estado es `PLAYING/PAUSED/BUFFERING/CONNECTING`; su sesión idle (`NONE`) se excluye del selector y de la lista de sesiones propias inactivas.
- **Selección manual persistente**: se reutiliza `pinned_pkg` (`Prefs.pinnedPackage`). `selectPlayer(context, prefs, packageName, hasSession)`:
  - `Automático` (null) borra el pin y refresca el listener;
  - con sesión viva fija el pin y reconecta al instante (`refreshNow()`);
  - sin sesión viva fija el pin, obtiene el intent de lanzador con `getLaunchIntentForPackage` y lanza la Activity; el listener conectará automáticamente cuando aparezca una sesión real. Si no hay intent de lanzamiento, solo persiste el pin; nunca se inventan sesiones ni metadatos.
- **Pin estricto**: con pin manual solo compiten sesiones de ese paquete (`pickSession`); si desaparece su sesión, `current` queda vacío (no cae a otra app). La selección se conserva y la pantalla principal muestra «Seleccionado: <app> · sin sesión activa» + aviso de reconexión; la isla se oculta.
- **Permisos**: si falta acceso a notificaciones, la UI existente lo explica en la tarjeta «Acceso a notificaciones» (necesario para descubrir sesiones ajenas vía `NotificationListenerService`); no se piden notificaciones de otras apps ni permisos invasivos nuevos.
- **Apps detectadas en el dispositivo**:
  - Por `MediaBrowserService`: Música (`com.android.bbkmusic/.service.MusicService`), Cx Explorador de Archivos (`com.cxinventor.file.explorer/.../MusicService`), Metrolist (`com.metrolist.music/.../MusicService`); Bluetooth (`com.android.bluetooth`) se filtró por no tener lanzador.
  - Por `ACTION_VIEW audio/*`: Grabadora (`com.vivo.soundrecorder`), App Manager (`io.github.muntashirakon.AppManager`).
  - Lista mostrada en selector/home: A Simple Island (solo con sesión propia activa), App Manager, Cx Explorador de Archivos, Grabadora, Metrolist, Música.
- **Apps ejercitadas**:
  - **A Simple Island** (propia): activa e inactiva; sesión idle excluida; reproduciendo local aparece como «Sesión activa» y como reproductor seleccionable.
  - **Música** (`com.android.bbkmusic`): inactiva lanzada desde el selector (`WidgetToTrackActivity`), reconectó al aparecer su sesión real (primero `PAUSED` sin metadatos, luego con pista local real `アクマバライ - Exorcist - COVER ESP by Xili`, duración 12:36); controles pausa/reanudar y seek funcionaron.
  - **Grabadora** (`com.vivo.soundrecorder`): seleccionada inactiva, lanzó `ReclistActivity`, pin persistió y la isla permaneció oculta (`w=0 h=0`) sin sesión falsa. No publica sesión de medios al abrirse: la conexión automática solo puede ocurrir cuando el usuario inicia una grabación que publique sesión (comportamiento de la app, no de ASI).
  - App Manager, Cx Explorador de Archivos y Metrolist: detectadas y mostradas como inactivas; no se ejercitó su lanzamiento/reproducción individual en esta pasada (se reportan como detectadas, no como verificadas en conexión).

## 3. Gestos y alternativa accesible

- Implementado en `IslandContent.kt` un detector vertical solo para la cápsula compacta con umbral en dp (24 dp, escalado por densidad). Un swipe horizontal no abre el selector; un swipe vertical corto tampoco; uno vertical suficientemente largo hacia abajo abre el selector compacto.
- Evidencia en Debug (ventana de isla):
  - horizontal `(300,150)→(780,150)` sobre compacta `328×99`: se mantuvo `328×99`;
  - vertical corto ~35 px: se mantuvo `328×99`;
  - vertical ~190 px: abrió selector `891×1130`.
- En tarjeta expandida el seek horizontal no interfiere con el gesto del selector: arrastre `(350,336)→(700,336)` en tarjeta propia `891×548` cambió `position` de `27 586` a `528 128` ms (y arrastre inverso a `147 712` ms) manteniendo la ventana en `891×548` (nunca abrió selector).
- Alternativas accesibles no gestuales:
  - botón **«Elegir reproductor»** en la tarjeta expandida abre el selector (verificado: `891×709/548 → 891×1158/1130`);
  - **pulsación larga** sobre la cápsula compacta abre el selector (verificado: `328×99 → 891×1130`);
  - botón **«X»** del selector lo cierra y vuelve a la tarjeta expandida (`891×1130 → 891×548`);
  - tocar la cápsula alterna expandir/colapsar; el auto-cierre de la tarjeta también cierra el selector;
  - la pantalla principal (pestaña Isla) ofrece la lista «Elegir reproductor» con Automático y todas las apps, además del botón «Automático» cuando hay pin.

## 4. Pruebas ejecutadas y resultados

### 4.1 Pruebas JVM (`./gradlew testDebugUnitTest`)
30 pruebas, 0 fallos, 0 errores, 0 omitidas:
- `RustBridgeFallbackTest`: 3
- `OriginMotionTest`: 7
- `AppearanceTest`: 5
- `SeekTest`: 6
- `PlayerSelectionTest` (nuevas de 4.3: `pickSession` con pin estricto/automático y filtro de sesiones propias/activas/inactivas): 9

### 4.2 Dispositivo real — duplicado y servicio
- Estado inicial con dos ASI activas: dos ventanas `type=2038` (`com.aspil` y `com.aspil.debug`) solapadas.
- Tras desactivar la isla de Release 4.2 desde su ajuste: desapareció su ventana `2038`; solo quedó la de Debug.
- En Debug 4.3, toggle «Isla flotante» 2 ciclos: `1 → 0 → 1` ventanas en cada ciclo; un único `IslandService`.
- `am force-stop com.aspil.debug`: la ventana desapareció; al relanzar la Activity se creó un único `IslandService` y una única ventana `type=2038` (`Window #11 com.aspil.debug`), más `ShellDropTarget` de SystemUI (no es isla ASI).
- Release 4.3 tras instalar: toggle «Isla flotante» apagado/encendido: `0` ventanas y `0` servicios → `1` ventana y `1` `IslandService`.
- Cápsula OEM: con ambas islas ASI desactivadas e Música reproduciendo se observó la cápsula nativa negra de OriginOS con carátula/barras (ver §1.2).

### 4.3 Dispositivo real — selector
- Selector abierto por swipe vertical, por pulsación larga y por botón «Elegir reproductor»; contenido verificado: Automático, A Simple Island (Sesión activa), App Manager, Cx Explorador de Archivos, Grabadora, Metrolist, Música. Captura: `/tmp/opencode/asi/selector_own_active_crop.png` y `/tmp/opencode/asi/selector_longpress_own_crop.png`.
- Con la pista propia de Debug sonando (estado `PLAYING`, track `28691`), elegir Música fijó `pinned_pkg=com.android.bbkmusic`, lanzó Música y la isla mostró la sesión real de Música (aunque la sesión propia seguía `PLAYING`): el pin manual prevalece sobre la elección automática.
- En Música se reprodujo pista local real y la isla mostró título/artista reales (`アクマバライ - Exorcist - COVER ESP by Xili`); pausa/reanudar desde la isla cambió `PLAYING ↔ PAUSED` en `dumpsys media_session` (2 ciclos).
- `am force-stop com.android.bbkmusic`: la sesión desapareció, el pin `com.android.bbkmusic` se conservó, la isla quedó oculta (`Requested w=0 h=0`) y en la pestaña Isla se leyó «Seleccionado: Música · sin sesión activa» + aviso de reconexión. Pulsar «Automático» limpió `pinned_pkg=""` y la isla volvió a `328×99` con la sesión propia automática.
- Conmutaciones repetidas Debug: 4 ciclos propios/Música vía selector (`891×1158`): pin y tamaño correctos en cada ciclo (propia `891×644`, Música `891×709`); luego Automático (`pinned_pkg=""`, tarjeta Música `891×709`).
- Grabadora inactiva desde selector: pin `com.vivo.soundrecorder`, `topResumedActivity=com.vivo.soundrecorder/com.android.activity.ReclistActivity`, isla `w=0 h=0`; sin sesión inventada. No reconecta hasta que Grabadora publique sesión (grabando).
- Pantalla principal: lista de reproductores con etiquetas activas/inactivas, iconos, check de selección y fila «Reproductor: <app> / Automático».

### 4.4 Dispositivo real — gestos
- Ver §3: swipe horizontal y vertical corto no abren selector en compacta; vertical largo sí; seek horizontal en expandida cambia posición sin abrir selector; pulsación larga y botón abren selector; X cierra selector a expandida; toque colapsa a compacta.
- En tarjeta expandida Música: pausa/reanudar con toque en control cambió `PLAYING ↔ PAUSED` y mantuvo tamaño `891×709`.

### 4.5 Dispositivo real — estabilidad y segundo plano
- Reproducción continua ~60 s con Música + sesión propia activas: 5 muestreos cada 12 s con exactamente 1 ventana `type=2038` de ASI y ambos estados `PLAYING`; sin `FATAL EXCEPTION` ni ANR en logcat. Memoria PSS de Debug `120 463 KB` antes → `129 298 KB` después (variación de heap Dalvik/GC; sin evidencia de fuga sostenida en la ventana observada). Nota: al pausar, la gracia de pausa de 10 s oculta la cápsula (`Requested w=0 h=0`) manteniendo la misma ventana y servicio únicos.
- Ida y vuelta a segundo plano 3 ciclos (Home → MainActivity → Home): 1 ventana en todos; al final la isla volvió a compacta `526×99`/`328×99` correctamente.
- Pausa/reanudar 2 ciclos consecutivos con Música fijada: `PLAYING ↔ PAUSED` correcto y 1 sola ventana.
- Release 4.3 smoke test tras instalar: isla activada, pista propia `28691` reproducida, `dumpsys media_session` `PLAYING`; ventana única `com.aspil type=2038` compacta `340×99`; captura `/tmp/opencode/asi/release_43_compact2_top.png`; selector `891×1130` con Automático/ASI/5 apps y captura `/tmp/opencode/asi/release_43_selector_crop.png`; X devolvió expandida `891×548`; pausa/reanudar `PLAYING→PAUSED→PLAYING` en control de tarjeta; toggle isla `0→1`; estado final: Release en home con sesión en pausa, 1 ventana `com.aspil type=2038` (visible `340×99` durante la gracia de pausa y luego oculta `w=0 h=0` por la gracia de pausa de 10 s), y 0 `IslandService` en Debug.

## 5. Release 4.3: build, firma, archivo e instalación

### 5.1 Build y firma
- Comando: `./gradlew testDebugUnitTest assembleRelease` → `BUILD SUCCESSFUL` (1 m 28 s), con `lintVitalRelease`, R8 y firma.
- APK Release: `releases/A-Simple-Island-Release-4.3.apk`, 2 826 749 bytes.
- SHA-256 del APK: `aefd5db7b7a314c73fd672ec00ae234de5a0fc3d51e7042860fdb0b4600f89ab`.
- Paquete: `com.aspil`, `versionCode=7`, `versionName=4.3`, minSdk 26 / targetSdk 35, compileSdk 35.
- Firma (`apksigner verify --verbose --print-certs`): verifica; v1 `false` (intencional, minSdk 26), v2 `true`, v3 `true`, v3.1 `false`, v4 `false`; 1 firmante.
- Certificado: `CN=A Simple Island Release, OU=Android, O=A Simple Island`, RSA 4096, SHA-256 `FB:22:AD:65:C1:60:0B:68:73:EF:3F:4C:D1:D6:C4:22:E1:8B:DE:02:ED:79:54:2C:78:20:B6:B8:1E:5C:34:12` (idéntico al certificado permanente de 4.2; digest `fb22ad65c1600b6873ef3f4cd1d6c422e18bde02ed79542c7820b6b81e5c3412`).

### 5.2 Archivo de versiones anteriores (sin sobrescribir ni borrar)
- Release 4.2 archivada en `archive/previous/A-Simple-Island-Release-4.2.apk` (2 599 887 bytes, SHA-256 `0f3f6594afeb53f9788f975a9fdea218dc869ca9cba7da6ff2435c3bda236411`).
- Debug 4.2 archivado en `archive/previous/A-Simple-Island-Debug-4.2.apk` (12 686 832 bytes, SHA-256 `5ec9a59ca283be108d49f9b07b0da422178ffa7d236ecf946c60a9a63ab558be`).
- Documentación y checksums 4.2 archivados en `archive/previous/documentation-4.2/` y `archive/previous/checksums/SHA256SUMS-4.2.txt`.

### 5.3 Instalación en el vivo V2341
- Dispositivo verificado con `adb devices -l`: `10AE850X470017F device usb:1-2 product:V2339C model:V2341 device:V2339`.
- Instalación: `adb install -r /home/hexamirhsa/A-Simple-Island-Deliverables/releases/A-Simple-Island-Release-4.3.apk` → `Performing Streamed Install` / `Success`.
- Verificación post-instalación: `dumpsys package com.aspil` muestra `versionCode=7`, `versionName=4.3`, `lastUpdateTime=2026-12-16 19:22:00`, `firstInstallTime=2026-12-16 17:24:37` (datos y prefs preservados); firma instalada `PackageSignatures{... version:3, signatures:[34538497]}` compatible con la firma v3 del APK; sin desinstalación, sin `pm clear`, sin cambio de ID.
- Smoke test Release: detallado en §4.5. El ajuste «Isla flotante» de Release, que había quedado desactivado durante las pruebas de aislamiento, se restauró a activado desde la UI y el servicio/ventana quedó operativo.

## 6. Archivos modificados en el proyecto
- `app/src/main/java/com/liquidcrystal/app/media/SessionModel.kt`: `PlayerApp`, `players` en `IslandUiState`, `pickSession` con pin estricto, `isDisplayableSession` (sesión propia activa vs idle; externas no detenidas/error).
- `app/src/main/java/com/liquidcrystal/app/media/PlayerSelection.kt` (nuevo): selección manual/pin, refresh del listener, lanzamiento de app inactiva.
- `app/src/main/java/com/liquidcrystal/app/media/MediaSessionListener.kt`: descubrimiento de apps instaladas con queries selectivas fuera del hilo principal, filtrado de sesiones propias idle/inactivas, construcción/publicación de `players`, refresco por cambio de pin; sigue dirigido por eventos y limpia listeners.
- `app/src/main/java/com/liquidcrystal/app/island/IslandContent.kt`: detector vertical compacto con umbral en dp, exclusión de gestos horizontales, pulsación larga, botón «Elegir reproductor», panel selector compacto con Automático/estado activo/selección, cierre al colapsar o auto-cierre.
- `app/src/main/java/com/liquidcrystal/app/island/IslandService.kt`: autoridad única de ventana; `start()` sin early-return por flag estático; comentarios de instancia única; `onCreate` añade vista una vez y `onDestroy` limpia.
- `app/src/main/java/com/liquidcrystal/app/MainActivity.kt`: estado seleccionado-sin-sesión, lista de reproductores con etiquetas activo/inactivo e iconos, fila de reproductor actual + Automático, alternativas existentes preservadas.
- `app/src/main/AndroidManifest.xml`: `<queries>` selectivas para `MediaBrowserService` y `ACTION_VIEW` `audio/*`; sin `QUERY_ALL_PACKAGES`.
- `app/src/main/res/values/strings.xml` y `values-es/strings.xml`: cadenas bilingües del selector/estado sin sesión; paridad 122/122 claves.
- `app/src/test/java/com/liquidcrystal/app/media/PlayerSelectionTest.kt` (nuevo): 9 pruebas JVM.
- `app/build.gradle.kts`: `versionCode = 7`, `versionName = "4.3"` (misma firma/keystore).

## 7. Regresiones y limitaciones conocidas
- Suite JVM completa: 30/30 (antes 15/15 en 4.2; se conservan las 15 previas y se añaden 9 de selección + las 6 de SeekTest ya presentes en el código). No se observó regresión en personalización 4.1 ni en la sincronización de estado en vivo dentro de los flujos ejercitados (tema/idioma, estado de sesión/controles, seek, pantalla principal y alternativas).
- No se repitieron en esta pasada todos los ensayos de dispositivo de 4.1/4.2 (p. ej. batería de idioma completa, rotación/landscape); el informe 4.2 quedó archivado.
- **Limitación OriginOS**: la cápsula nativa de reproducción del sistema no se puede ocultar desde ASI con APIs públicas; si aparece junto a la isla ASI es UI del OEM, no una segunda instancia de ASI. No se usan APIs privadas/root para ocultarla.
- **Permisos**: si el usuario deniega «Acceso a notificaciones», ASI no descubre sesiones de otras apps; la UI lo indica. El selector no fabrica sesiones para apps inactivas (p. ej. Grabadora no tendrá sesión hasta grabar).
- **Force-stop en vivo**: `am force-stop` puede reiniciar el proceso por política del fabricante; la UI/toggles y la reconciliación de `onResume` siguen siendo el mecanismo de control fiable.

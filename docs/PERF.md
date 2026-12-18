# Informe de consumo — A Simple Island 2.0

Medido en vivo V2341 (Android 16), build **debug** (las cifras release+R8
serán menores; no se firmó una release para no inventar números).

## Medidas reales

| Métrica | Valor | Condición |
|---|---|---|
| APK | 13 MB | debug, arm64-v8a + x86_64 |
| PSS total | 98–103 MB | debug, reproductor local sonando con isla visible |
| PSS (swap) | ~0,3 MB | idem |
| RSS | ~226 MB | idem |
| Actualización de posición | 5 Hz solo mientras suena y la isla está expandida/visible | extrapolación local, sin polling de sesiones |
| Detección de sesiones | por eventos (`OnActiveSessionsChangedListener` + callbacks) | 0 bucles de polling |

## Decisiones de optimización presentes

- Sin polling: todo el descubrimiento de sesiones es por callbacks.
- Portadas redimensionadas a 256px y caché LRU 8 MB (sesiones) / 6 MB (biblioteca).
- Blur-behind del sistema solo tras la ventana de la isla (frame pill),
  nunca a pantalla completa; si la ROM no lo soporta, superficie translúcida.
- Animaciones spring de Compose sincronizadas con vsync (60/90/120 Hz del
  dispositivo); en reposo no hay loops de render (el ticker de posición solo
  corre con reproducción activa).
- Núcleo Rust `opt-level=s`, LTO, una sola codegen unit; sin dependencias
  Kotlin más allá de AndroidX/Compose/Media3.

## Pendiente de medir (no afirmado)

- PSS en reposo sin reproducción y consumo CPU/GPU/batería en reposo:
  no medidos en esta sesión (app en segundo plano con listener activo).
- Tamaño y PSS de la build release minificada.

## Actualización 2.2 — impacto de memoria

- Se añadió la dependencia `androidx.palette:palette:1.0.0` (AAR pequeño, ~100 KB
  en el APK) y se usa `Palette.generate` solo cuando `adaptToArtwork` está
  activo y hay portada; se ejecuta sobre la imagen de 24×24 ya redimensionada
  (la portada completa no se reescala para el análisis; `Palette.generate`
  reduce internamente).
- El indicador ambiental de la app principal usa `InfiniteTransition` con 3
  animaciones infinitas solo cuando hay pista reproduciéndose; en reposo es
  estático (cero animaciones).
- El estado inteligente reemplaza la píldora «sin sesión»; con la isla oculta el
  Compose del overlay deja de compilar/escribir esa superficie, lo que reduce
  ligeramente el PSS en reposo.
- Medición v2.2 en reposo (isla oculta, app en primer plano): TOTAL PSS ≈ 84 MB
  (vs 98–103 MB en v2.1 con la píldora visible). Dentro del presupuesto de
  ±10–15 MB porque el ahorro es por no renderizar la píldora, no por efectos.
  No se midieron PSS/CPU/GPU con la isla visible ni en estado expandido.

## Actualización 2.3 — impacto de memoria

- Sin dependencias nuevas (el permiso `PACKAGE_USAGE_STAT` es un permiso, no una
  librería). El overlay ya no pinta degradados de borde por frame
  (`GlassEdgeOverlay` eliminado); ahora un único `Canvas` por superficie dibuja
  la gota (un path y 3–4 trazados, sin allocaciones en el layout pass).
- `GameVideoExclusion` hace un `queryUsageStats` de ~1 min cada 1 s solo cuando
  la preferencia está activada (opt-in); sin ella, cero trabajo.
- PSS/CPU/GPU no re-medidos en esta sesión (isla sin sesión en vivo).

## Actualización 3.0 — rendimiento de apertura

Medido en vivo V2341 con `dumpsys gfxinfo com.liquidcrystal.app reset` +
tap de expansión (60 Hz en la captura):

| Métrica | Valor |
|---|---|
| Frame p50 / p90 | 8 ms / 13 ms |
| GPU p50 / p90 | 2 ms / 3 ms |
| Frames janky | 9/183 (4,9 %); 1 frame >33 ms (p99 = 101 ms) |
| PSS (debug, sonando + isla visible) | ≈101 MB (RSS ≈216 MB) |

El pico único coincide con el relayout de la ventana al cambiar de modo
(`WRAP_CONTENT`): no hay `updateViewLayout()` por frame durante la
animación (scale/fade son RenderLayer). Se eliminó el `Canvas` de gota
por frame de la 2.3; el nuevo borde de cápsula es un único `drawRoundRect`
estático. `Palette.generate` salió del hilo de composición
(`Dispatchers.Default`). Sin bucles nuevos: `GameVideoExclusion` sigue
opt-in cada 1 s solo si está activada.

---

# Informe de consumo — A Simple Island 4.0

Medido en vivo V2341 (Android 16), build **debug**. Detalle completo en
`PERFORMANCE_4.0.md`.

| Métrica | Valor | Condición |
|---|---|---|
| Frame p50 / p90 | 10 / 13 ms | reposo, ecualizador dibujando |
| Frames janky | 6/447 (1.34%) | reposo |
| Frames janky | 22/354 (6.21%); p90 24 ms | seis transiciones abrir/cerrar |
| CPU | ≈139% de un núcleo | reproduciendo (ecualizador 120 Hz) |
| CPU | 6% de un núcleo | en pausa |
| PSS (debug) | 122 MB | reproduciendo + isla visible |
| Ventana | 340×99 / 792×548 px | compacta / expandida, `WRAP_CONTENT`, escala 100% |
| Relayouts de ventana | 1 por cambio de modo | nunca por frame |

El arreglo del ecualizador (leer la animación en fase de dibujo y no animar en
pausa) bajó el reposo en pausa de ≈77% a 6% de un núcleo. El consumo
reproduciendo lo domina el propio visualizador; se detiene al pausar o con
«Sin animación». El PSS sube frente a 3.0 (≈101 MB) porque ambas capas de
contenido permanecen compuestas para expandir sin tirón.

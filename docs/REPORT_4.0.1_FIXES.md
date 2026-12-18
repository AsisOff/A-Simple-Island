# Informe 4.0.1 — Corrección de 4 defectos

Fecha: 2026-12-16. Dispositivo: vivo V2341 (Android 16, 1080x2400, densidad 396 dpi
forzada, factor 2.475). APK: `app/build/outputs/apk/debug/app-debug.apk`.

## Defectos, causa raíz y corrección

### 1. No se podía expandir la isla con la reproducción en pausa

* Síntoma: con la reproducción en pausa, tocar el centro de la píldora reanudaba la
  música en vez de abrir el panel.
* Causa raíz: `OriginMorphLayout` posicionaba siempre las dos capas (compacta y
  expandida) con `placeWithLayer`. Una capa con `alpha = 0` no se dibuja, pero sí
  recibe toques. La capa expandida oculta (escala ~0.12 al estar colapsada) queda
  encima del centro de la píldora y su botón play/pause interceptaba el toque.
  Evidencia: tocar el borde izquierdo (x=400) expandía; tocar el centro (x=540)
  reanudaba la reproducción.
* Corrección: no posicionar la capa inactiva cuando su alfa efectivo es
  `<= 0.001` (una capa no posicionada ni dibuja ni recibe toques). El contenido se
  sigue midiendo para no componer el subárbol a mitad del morph.
* Verificación: estado PAUSED → toque central → `Requested w=951 h=653` y el
  estado sigue PAUSED.

### 2. Panel expandido recortado y escalado

* Síntoma: al expandir, el lado derecho del panel (fila de búsqueda, duración)
  aparecía recortado y el contenido ~17 % más pequeño.
* Causa raíz: `ViewRootImpl` mide las ventanas `WRAP_CONTENT` primero a
  `config_prefDialogWidth` (320 dp = 792 px con esta densidad) y solo reintenta
  con el ancho real si la vista raíz reporta `MEASURED_STATE_TOO_SMALL`
  (`AndroidComposeView` nunca lo hace). La ventana quedaba anclada en 792 px
  aunque el contenido pidiera 951 px; `fit = 792/951 = 0.83` escalaba el panel.
  Evidencia: `Requested w=792 h=653`, `Frames [144,99][936,752]`, mientras el
  layout registraba `ew=951`.
* Corrección: `IslandHostView` (FrameLayout raíz de la ventana) sobreescribe
  `onMeasure` y mide con `AT_MOST(ancho de pantalla)` cuando el modo es AT_MOST.
  El contenido se ajusta solo, así que medir contra la pantalla es seguro.
* Verificación: `Requested w=951 h=653`, `Frames [64,99][1015,752]`, panel
  completo con duración `12:36` visible. En horizontal: `[724,99][1675,752]`
  sobre 2400x1031, también completo.

### 3. El slider de intensidad del cristal no tenía efecto perceptible

* Causa raíz: `mixGlassColor` interpolaba linealmente entre colores casi iguales
  (rango 29-31/255) y los alfas del brillo superior y del lavado también eran
  lineales con la intensidad: entre 5 % y 10 % el cambio era de 1-2 niveles.
* Corrección: curva perceptual `crystalCurve(t) = sqrt(t)` aplicada a los
  colores del gradiente y a los alfas de brillo/lavado, y rango del gradiente
  ampliado (`#45454F` arriba, `#121216` medio, `#020203` abajo). 0 % sigue siendo
  un plano uniforme.
* Medición (luma media de la banda superior del panel expandido):

  | Intensidad | Antes | Después |
  |---|---|---|
  | 0 % | (no capturado, valor previo 49 %) | 25.8 |
  | 5 % | 34.4 | 48.4 |
  | 10 % | 37.4 | 57.7 |
  | 25 % | 52.6 | 75.6 |
  | 50 % | 74.0 | 93.3 |
  | 75 % | 95.0 | 107.3 |
  | 100 % | 115.0 | 119.2 |

  Antes 5 % distaba ~9 niveles del plano y 10 % solo ~3 más; ahora 5 % dista ~23
  niveles del plano y 10 % otros ~9. Test JVM actualizado en
  `OriginMotionTest.gradientIntensityIsPerceptualAndZeroDisablesIt`.
* Montaje: `docs/screenshots/gradient_0_100.png`.

### 4. Suavidad de la animación

* Medición con Perfetto (hilo principal, ventana de 600 ms del morph, suma de
  `Choreographer#doFrame`):
  * Antes: expandir 379 ms en 36 frames (10.5 ms/frame), colapsar 424 ms en 35
    frames (12.1 ms/frame), `relayoutWindow` 25 llamadas / 63 ms.
  * Después: expandir 424 ms en 36 frames (11.8 ms/frame), colapsar 410 ms en 37
    frames (11.1 ms/frame), `relayoutWindow` 22 llamadas / 147 ms.
* En ambas versiones se mantiene la cadencia de 60 fps (12 frames por cada
  200 ms); no hay frames perdidos de forma sistemática y el coste por frame queda
  por debajo del presupuesto de 16.7 ms. El "escalón" que se percibía era la
  discrepancia ventana/contenido del defecto 2 (contenido escalado mientras la
  ventana no crecía), ya corregida.
* El `relayoutWindow` por frame (~4-6 ms/frame) es ahora el mayor coste restante
  del morph (ver limitaciones).

## Comparación con la versión anterior (4.0.1 original)

| Aspecto | Antes | Después |
|---|---|---|
| Ventana expandida | 792x653 recortada | 951x653 completa |
| Toque central en pausa | reanudaba | expande |
| Intensidad 5 % vs 10 % | indistinguibles | separadas ~9 niveles |
| Cadencia del morph | 60 fps | 60 fps |

## Limitaciones conocidas

* La ventana se sigue redimensionando cada frame durante el morph
  (`relayoutWindow` ~4-6 ms/frame en el hilo principal). Optimización futura:
  fijar la ventana al tamaño expandido durante la transición y animar solo el
  contenido dentro. No se hizo para no tocar la arquitectura de ventana ni la
  región táctil.
* Sin desenfoque real de fondo (limitación ya documentada de overlays de servicio).
* No probado en dispositivo: títulos muy largos en la píldora compacta (la
  ventana ya no está limitada a 792 px, por lo que ahora puede crecer) ni un
  track sin carátula. El auto-colapso configurado (9.7 s) se mantiene.

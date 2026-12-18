# Rendimiento 4.0

Medido en vivo V2341 (V2339C), Android 16 / SDK 36, 1080×2400, densidad 440
(override 396), build **debug** instalada por ADB. Sin root: las cifras de
release con R8 serían menores y no se inventan.

## Método

- `dumpsys window windows` para la ventana y sus frames.
- `dumpsys gfxinfo com.liquidcrystal.app` (reset → escenario → lectura).
- `/proc/<pid>/stat` para CPU en reposo (ticks durante 10 s).
- `dumpsys meminfo` para PSS/RSS.
- Traza temporal interna durante el desarrollo para duraciones y picos del
  motor (retirada del código final).

## Ventana

- `TYPE_APPLICATION_OVERLAY`, `WRAP_CONTENT` × `WRAP_CONTENT`.
- Con «Tamaño de la isla» al 100%: compacta 340×99 px, expandida 792×548 px
  (el tamaño escala con ese ajuste; al 122% la compacta midió 399×121 px).
  Oculta: 0×0 (sin región táctil invisible; `touchableRegion` coincide con el
  frame visible).
- **Un único relayout de ventana por cambio de modo** (`mLayoutSeq` avanza una
  vez por transición, nunca por frame).

## Frame times

`gfxinfo` en reposo (5 s, ecualizador en el hilo de dibujo):

| Métrica | Valor |
|---|---|
| Frames | 447 |
| Janky | 6 (1.34%) |
| p50 / p90 / p95 / p99 | 10 / 13 / 19 / 26 ms |
| Vsinc perdidos | 0 |

Seis transiciones abrir/cerrar:

| Métrica | Valor |
|---|---|
| Frames | 354 |
| Janky | 22 (6.21%) |
| p50 / p90 / p95 / p99 | 10 / 24 / 27 / 32 ms |
| Vsinc perdidos | 4 |
| Hilo de UI lento | 21 |

Antes del arreglo del ecualizador (barras recomponiendo cada frame):
janky 5.18% en reposo y **150% de CPU de un núcleo** reproduciendo.

## CPU

| Condición | CPU |
|---|---|
| Reproduciendo, isla visible (ecualizador animado a 120 Hz) | ≈139% de un núcleo |
| En pausa, isla visible | 6% de un núcleo |
| En pausa, antes del arreglo | ≈77% de un núcleo |

El ecualizador es el coste dominante mientras suena música: se lee en fase de
dibujo (sin recomposición) y la transición infinita sólo existe mientras
reproduce. Con «Sin animación» no se anima. Es una decisión de producto (es un
visualizador); si molesta, desactivar animaciones lo elimina.

## Memoria

| Métrica | Valor |
|---|---|
| PSS total | 122 MB (debug, reproduciendo + isla) |
| RSS | 246 MB |
| Java heap | ≈18.7 MB |
| Native heap | ≈22.6 MB |

Coste del diseño: ambas capas (compacta y expandida) permanecen compuestas
para que la expansión no tenga tirón de composición; por eso el PSS sube
frente a 3.0 (ver comparación).

## Comparación con 3.0

| Métrica | 3.0 | 4.0 |
|---|---|---|
| Frame p50 / p90 | 8 / 13 ms | 10 / 13 ms (reposo) |
| GPU p50 / p90 | 2 / 3 ms | no comparado (sin cambio de pipeline) |
| Janky | 9/183 (4.9%) | 6/447 (1.34%) en reposo; 22/354 (6.21%) en transiciones |
| PSS (debug) | ≈101 MB | 122 MB |
| Propiedad del morph | varios animatables | un controlador |

Las cifras de 3.0 se midieron en otro escenario (incluido el único relayout de
modo), así que la comparación de percentiles no es estrictamente equivalente.
El cambio de p50 (8→10 ms) acompaña a dos capas compuestas simultáneamente y
al ecualizador animado; el presupuesto de 60 Hz (16.6 ms) se mantiene en p90.

## Limitaciones de medición

- `screenrecord` de este dispositivo entrega frames dispersos: no sirve para
  medir la secuencia visual del morph.
- vivo recorta el logcat en segundo plano; las trazas se capturaron en archivo
  temporal cuando hizo falta.
- Sin root no hay FrameTimeline de SystemUI ni acceso a la Origin Island
  nativa para comparar en vivo.

# Motor de movimiento 4.0 — Origin Motion Engine

Reingeniería del morph de la isla a partir del dossier de investigación
`research/origin-island/` (OriginOS 7.0, V2341). El mapeo investigación →
implementación está en `ORIGIN_RESEARCH_MAPPING.md`; este documento describe
el motor tal como quedó implementado y la evidencia medida.

## Modelo

- **Un único `OriginMotionController`** por superposición
  (`island/motion/OriginMotion.kt`). Cinco canales:
  `alpha` (opacidad de superficie), `appear` (presencia/escala de la cápsula),
  `expansion` (geometría compacta↔panel), `reveal` (contenido expandido),
  `pulse` (inflado extra de apertura fresca).
- **Un único bucle** `withFrameNanos` avanza todos los canales; ningún otro
  timer, `Animatable` ni `AnimatedContent` escribe esas propiedades.
- Cada transición se configura al arrancar (`MotionConfig`): velocidad,
  amortiguación, `motionScale` (0 = sin animación) y modo resorte.
- `motionScale <= 0` salta directamente al estado final; no hay animación
  residual.

## Curvas

Constantes exactas de `CapsuleAnimationUtils` (jadx), portadas a
`CubicBezierEasing`:

| Canal | Apertura | Cierre |
|---|---|---|
| Cápsula (escala) | `CapsuleScaleA (0.39, 0, 0.7, 0.56)` | `CapsuleScaleD (0.33, -0.39, 0.57, 1.0)` |
| Cápsula (alfa) | lineal | `CapsuleAlphaD (0.25, 0.03, 0.25, 1.0)` |
| Tamaño de contenido | `ContentSizeA (0.21, 0, 0.3, 1.0)` | `ContentSizeD (0.28, 0.68, 0.2, 1.0)` |
| Escala de contenido | `ContentScaleA (0.27, 0, 0.25, 1.0)` | `ContentScaleD (0.44, 0.28, 0.73, 1.2)` |
| Alfa de contenido | `ContentAlphaA (0.25, 1, 0.25, 1.0)` | `ContentAlphaD (0.33, -0.39, 0.57, 1.0)` |
| Traslación X | `TransXA (0.45, 0, 0.25, 1.0)` | `TransXD (0.28, 0.68, 0.2, 1.0)` |

El cierre **no** es la apertura invertida: usa curvas propias, con
anticipación (`y1 = -0.39`) en la cápsula y el contenido.

## Línea de tiempo

Base de referencia **400 ms** (`baseMs = 400 / velocidad`, ajustada por
`motionScale`).

| Tramo | Apertura | Cierre |
|---|---|---|
| Superficie (`appear`) | 50 ms | 300 ms |
| Geometría (`expansion`) | 400 ms | retardo 17 ms + 383 ms |
| Contenido (`reveal`) | 400 ms | 400 ms |
| Alfa | 400 ms | 400 ms |

El retardo de 17 ms del cierre corresponde al tramo inicial plano de
`CapsuleScaleD` (f < 0.0425). El cierre "respira" antes de colapsar: el pico
medido de geometría y revelado es **1.068** (≈ +6.8%), coherente con la
anticipación de la curva.

### Pulso de aparición

Sólo en una aparición fresca (HIDDEN→visible con `pulse < 0.05`): amplitud
0.5, ataque 50 ms, extinción a 260 ms. Reproduce el inflado rápido inicial
(~1.5×) de la cápsula nativa. Una interrupción o un cierre no relanza el
pulso: sólo deja terminar el que ya estuviera en vuelo.

## Interrupción sin saltos

Cada `animateTo` captura los valores actuales de los cinco canales como
punto de partida (y las velocidades en el modo resorte) y redirige desde
ahí. Nunca se reinicia desde 0 ni se duplican estados (un solo controlador
activo).

Evidencia de traza (medición temporal, retirada del código final):

```
fromExp=769 fromReveal=780 ... -> abrir   (interrumpido a mitad de cierre)
fromExp=614 fromReveal=571 ... -> abrir
fromExp=7   fromReveal=7   ... -> abrir   (interrumpido en el primer tramo)
```

## Morph continuo y dibujo

`island/motion/OriginMorphLayout.kt`:

- `SubcomposeLayout` mide la capa compacta a tamaño natural y la expandida
  al ancho fijo del panel. Ambas capas se miden en el mismo frame en que la
  isla se hace visible (evita el tirón de la primera expansión).
- El tamaño de la superficie interpola entre ambos: un único objeto visual,
  sin desaparecer y reaparecer.
- La capa compacta queda anclada en y=0 y se desvanece en el primer 12% de
  `expansion`; la expandida se escala uniformemente y se ajusta al ancho vivo
  (`fit`) para que el texto nunca se recorte a mitad del morph.
- El cristal se dibuja en una sola pasada `drawWithContent` con `Paint`,
  `Path`, `Matrix` y shaders unitarios reutilizados: sin asignaciones por
  frame en el dibujo.

## Ajustes en vivo

`Prefs` es un singleton de proceso (`Prefs.get(context)`), con `changeTick`
como fuente única de invalidación. La isla (servicio) y la pantalla de ajustes
(activity) comparten la misma instancia: un cambio llega a ambos sin
reiniciar nada.

- **Velocidad del morph** 0.5–1.5×: el arrastre escribe
  `liveMotionSpeed` (estado transitorio, sin `SharedPreferences`), la isla lo
  lee en la siguiente transición y al soltar se persiste una sola vez.
- **Motor de resorte**: alternativa experimental; la amortiguación sólo se
  muestra con el resorte activo.
- Valores restaurados a los predeterminados tras las pruebas
  (velocidad 100%, resorte desactivado).

## Comparación

| | Origin nativo (OriginOS 7.0) | A Simple Island 3.0 | A Simple Island 4.0 |
|---|---|---|---|
| Apertura | ~400 ms, curvas propias | springs por modo + `AnimatedContent` | 400 ms, curvas Origin |
| Cierre | trayectoria independiente con anticipación | inversión aproximada | `CapsuleScaleD` + retardo 17 ms |
| Interrupción | continúa desde el estado actual | reinicio por animatable | captura de canales, sin salto |
| Objeto visual | cápsula que muta | cápsula y panel que se cruzan | una sola superficie que muta |
| Propiedad del movimiento | SystemUI | varios animatables | un controlador, un bucle |

## Medición

| Métrica | Valor |
|---|---|
| Apertura (pared) | 411–427 ms, pico `expansion`/`reveal` = 1.0 |
| Cierre (pared) | 413–438 ms, pico ≈ 1.068 |
| Escala de contenido en cierre | pico ≈ 1.22 (antes 1.32; multiplicador 4→2.5) |
| Frames del bucle por transición | 29–35 (pantalla de 120 Hz) |
| Coste por frame | p50 10 ms / p90 13 ms en reposo; ver `PERFORMANCE_4.0.md` |

La duración nominal es 400 ms; la traza de pared supera ese valor porque el
bucle arranca en el frame siguiente y termina en el primer frame posterior al
total.

## Pruebas

`OriginMotionTest` (JVM, 6 casos): extremos exactos, apertura rápida inicial,
anticipación del cierre, límite del sobreimpulso, envolvente del pulso y
efecto de velocidad/animaciones reducidas. `:app:testDebugUnitTest` pasa
9/9 (6 de movimiento + 3 de fallback Rust).

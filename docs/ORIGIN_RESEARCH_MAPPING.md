# ORIGIN RESEARCH → LIQUID CRYSTAL 4.0 MAPPING

Fecha: 2026-12-14. Fuente: expediente `research/origin-island/`
(14 documentos + traza Perfetto + artefactos). Este documento traza cada
hallazgo del dossier a un componente concreto de A Simple Island 4.0 y
separa lo **adoptado** de lo **descartado por imposibilidad**.

Niveles de evidencia (heredados del dossier): **A** código/dump vivo,
**B** inferido de código/constantes, **E** no reproducido en vivo.

---

## 1. Arquitectura nativa vs. nuestra arquitectura

| Hallazgo Origin | Nivel | A Simple Island 4.0 |
|---|---|---|
| La isla nativa es una notificación `notification.superx.*` validada por allowlist del servidor (`VivoSuperXNotificationManager`). | A | **No adoptado.** Seguimos con `MediaSession` + `TYPE_APPLICATION_OVERLAY`; no publicamos SuperX, no usamos Binder 206–209, no suplantamos paquetes. |
| El render ocurre dentro de la ventana StatusBar de SystemUI, no en una ventana overlay propia. | A | **No replicable** sin firma de sistema. Nuestro overlay sigue siendo la vía honesta. Se compensa con geometría interna continua y sin tocar la ventana por frame. |
| `ViewRootSync.synchronizeNextDraw(fake, real)` garantiza que el primer frame ya tiene geometría final (sin flash). | A | **Adoptado conceptualmente.** El layout se calcula antes de dibujar (medida/layout de Compose en el mismo frame) y el estado visual se deriva de un único progreso; no hay estado intermedio "vacío" entre cápsula y panel. |
| Ciclo de vida por binder-death del emisor. | A | No aplica: nuestro ciclo lo gobierna `MediaSessionListener`/`SessionStore` y la máquina HIDDEN/COMPACT/EXPANDED/PAUSED_GRACE existente. |
| La cápsula convive con el cutout en la status bar. | B | Mantenemos `computeTopPx()` (status bar + cutout + `topMarginDp`) sin cambios. |
| No hay blur cross-window confirmado; la cápsula vive en la ventana de SystemUI. | E | Se mantiene la limitación documentada: `LiquidGlassSurface` es translúcido + reflejos + borde; sin `FLAG_BLUR_BEHIND`. |

## 2. Sistema de animación (núcleo de 4.0)

| Hallazgo | Nivel | Implementación 4.0 |
|---|---|---|
| Un único parámetro de progreso `f` deriva todas las propiedades; sin springs en la ruta nativa. | A/B | `OriginMotionController` (un solo state holder y un solo bucle `withFrameNanos`) gobierna alpha, tamaño de aparición, expansión, revelado de contenido y pulso. Ningún `AnimatedContent`/timer compite. |
| `CapsuleAnimationUtils` define Bézier exactas con `PathInterpolator`. | A | Portadas 1:1 como `CubicBezierEasing` (`OriginCurves`), mismos puntos de control. Se portan todas, aunque el motor use el subconjunto documentado abajo. |
| Apertura: superficie a 1.5× en los primeros ~50 ms de 400. | B | Canal `pulse` (amplitud +0.5) aplicado al tamaño de la cápsula; ataque 50 ms, decaimiento hasta 260 ms. |
| Contenido 0.3→1.0 al aparecer. | A/B | `compactScale = 0.3 + 0.7·alpha` y `expandedScale = 0.3 + 0.7·reveal`; comienza en 0.3 y termina en 1.0. |
| Apertura con `CONTENT_SIZE_A` / `CONTENT_SCALE_A` (arranque rápido, sin overshoot). | A | `expansion` usa `ContentSizeA`; `reveal` usa `ContentScaleA`. |
| Cierre con **otra** trayectoria (`CAPSULE_SCALE_D` con anticipación y1=-0.39; `CONTENT_SCALE_D` con constante y2=1.2). | A | `expansion` en cierre usa `CapsuleScaleD` (puede superar 1 al inicio: la superficie se hincha antes de colapsar). `reveal` usa `ContentScaleD`; su anticipación se amplifica ×4 al mapear a escala para alcanzar el overshoot visible ~1.2 solicitado. |
| Retardo de 17 ms al desaparecer (`f < 0.0425` devuelve 1.0). | A | El plan de geometría en cierre arranca con `delay = 17 ms / speed`; alpha y contenido arrancan antes (retirada coordinada). |
| Escala de cápsula al cerrar 1.65→1.0. | A | En nuestra escala relativa el cierre parte de 1.0 y la anticipación de `CapsuleScaleD` produce el pico >1 antes de 1.0; no copiamos 1.65 literal porque nuestra cápsula ya está a tamaño final (documentado como adaptación). |
| Duración total ≈400 ms (400/383/17). | B | `BASE_DURATION_MS = 400`; cierre geométrico = 383 ms tras 17 ms de espera. `motionSpeed` multiplica la velocidad (0.5×–1.5×). |
| Alpha de cápsula: lineal al aparecer; `CAPSULE_ALPHA_D` al desaparecer. | A | Canal `alpha`: lineal en apertura, `CapsuleAlphaD` en cierre. |
| Traslación horizontal `TRANS_X_A/D` del contenido. | A | Nuestro contenido está centrado y el panel crece desde el centro; no hay traslación lateral nativa equivalente. Se portan las curvas como referencia, no se aplican (sin movimiento lateral decorativo). |
| Sin animaciones de cambio de pista/portada localizadas. | E | Mantenemos el crossfade corto de portada y título ya existente; no se inventan curvas nativas. |
| Primer frame sin flash. | A/B | El layout nace con el tamaño derivado del progreso y el contenido de ambas capas se mide en el mismo frame (`SubcomposeLayout`); el estado visual no se reinicia al interrumpir. |

### Mapa de curvas portadas

| Constante nativa | Curva | Uso en 4.0 |
|---|---|---|
| `CAPSULE_ALPHA_A` | lineal | alpha en apertura |
| `CAPSULE_ALPHA_D` | (0.25, 0.03, 0.25, 1.0) | alpha en cierre |
| `CAPSULE_SCALE_A` | (0.39, 0.0, 0.7, 0.56) | ataque del pulso de superficie |
| `CAPSULE_SCALE_D` | (0.33, −0.39, 0.57, 1.0) | geometría en cierre (anticipación) |
| `CONTENT_SIZE_A` | (0.21, 0.0, 0.3, 1.0) | geometría en apertura |
| `CONTENT_SIZE_D` | (0.28, 0.68, 0.2, 1.0) | referencia/portada; el cierre geométrico prioriza la anticipación de `CAPSULE_SCALE_D` |
| `CONTENT_ALPHA_A` | (0.25, 1.0, 0.25, 1.0) | referencia; el alpha de contenido entra alto (`reveal·2` acotado) |
| `CONTENT_ALPHA_D` | (0.33, −0.39, 0.57, 1.0) | referencia de retirada |
| `CONTENT_SCALE_A` | (0.27, 0.0, 0.25, 1.0) | escala del contenido expandido al abrir |
| `CONTENT_SCALE_D` | (0.44, 0.28, 0.73, 1.2) | escala/retirada del contenido al cerrar |
| `TRANS_X_A/D` | — | portadas, no aplicadas (contenido centrado) |

## 3. Morph cápsula ↔ panel

| Requisito 4.0 | Implementación |
|---|---|
| Un solo objeto continuo, sin desaparecer/reemplazar | `OriginMorphLayout` dibuja **una** superficie de vidrio con ancho, alto y radio interpolados. Las capas compacta/expandida son contenidos del mismo objeto, no dos ventanas ni `AnimatedContent`. |
| Geometría sin medida/layout innecesarios | `SubcomposeLayout` mide cada capa una vez por cambio de contenido; durante el morph solo se interpolan tamaños y se reutilizan los `Placeable`. El contenido usa `placeWithLayer` (sin remodificar hijos). |
| Contenido adaptado, no distorsionado | Capas con escala uniforme (`scaleX = scaleY`), `TransformOrigin` superior-centro; el texto/controles nunca se estiran. |
| Ventana acotada / región táctil correcta | La ventana sigue siendo `WRAP_CONTENT` y su tamaño es exactamente el del objeto visible. No se usa ventana a pantalla completa ni zona táctil invisible. |
| Sin `WindowManager.updateViewLayout` por frame | No se llama a `updateViewLayout` durante el morph; el tamaño lo sigue el layout de la ventana. Se mide y documenta el coste real (ver `PERFORMANCE_4.0.md`). |
| Posición | Fija por gravedad (`TOP|CENTER_HORIZONTAL`) y `computeTopPx()`; el crecimiento es hacia abajo, sin animar x/y de ventana. |

## 4. Interrupciones

| Hallazgo/requisito | Implementación |
|---|---|
| Capturar el estado visual actual y redirigir sin saltos | Cada transición captura los cinco canales (`alpha`, `appearSize`, `expansion`, `reveal`, `pulse`) en su valor actual y construye el nuevo plan desde ahí. `LaunchedEffect(pose)` cancela el plan anterior y arranca el nuevo con esos valores. |
| Sin estados duplicados ni controladores rivales | Un único `OriginMotionController` por isla; un único bucle de frames. |
| Velocidad cuando sea posible | El motor de resorte experimental (opt-in) captura también la velocidad por canal; el motor principal por curvas garantiza continuidad de posición (la velocidad se reinicia con la nueva curva, documentado como límite). |
| Abrir durante cierre / cerrar durante apertura | El nuevo plan usa la dirección opuesta y parte del valor actual; no hay `snap` ni parpadeo. El pulso de aparición solo se relanza si la isla estaba prácticamente oculta. |

## 5. Render y rendimiento

| Hallazgo | Implementación |
|---|---|
| La isla nativa se pinta en la status bar con coste marginal bajo. | Nuestro coste dominante es el overlay + Compose. Se mantiene una sola superficie y se evitan capas adicionales. |
| Sin `updateViewLayout` por frame (la escala nativa es transform de RenderNode). | En 4.0 el morph usa layout real (la ventana debe seguir el tamaño visible). Se documenta la diferencia y se mide `WindowManager`/relayout. No se añaden llamadas explícitas. |
| Sin asignaciones en `onDraw`. | `GlassPainter` reutiliza `Paint`, `Path`, `Matrix` y shaders; el vidrio se dibuja con canvas nativo en `drawWithContent`. |
| Sincronía con el draw cycle. | El motor avanza con `withFrameNanos` (Choreographer); las capas se colocan en la fase de layout y el vidrio se dibuja en la fase de draw del mismo frame. |
| Reutilizar Path/Paint/shaders. | Shaders de cuerpo/sheen/rim creados una vez por estilo; matrices actualizadas in situ. El gradiente de acento se reconstruye solo cuando cambia el color (pista nueva), no por frame. |
| Sin decodificación/palette/almacenamiento durante la animación. | La paleta se sigue calculando en `Dispatchers.Default` y solo ante cambio de portada; el morph no toca bitmap, disco ni SharedPreferences. |

## 6. Settings en vivo

| Requisito | Implementación |
|---|---|
| Una fuente de verdad | `Prefs` pasa a instancia única por proceso (`Prefs.get`), con el mismo `changeTick` para Activity y Service. |
| Propagación inmediata sin reiniciar | La isla lee los estados de `Prefs`; los sliders de motion actualizan un valor *live* en memoria y solo persisten al soltar. |
| No persistir cada frame del slider | `liveMotionSpeed` / `liveMotionDamping` (Float.NaN = usar el valor persistido) se actualizan en `onValueChange`; `onValueChangeFinished` escribe SharedPreferences y limpia el override. |
| Sin controles decorativos | El slider de velocidad y el de amortiguación (solo motor de resorte experimental) tienen efecto real; el resto de ajustes se mantiene. |
| DataStore/StateFlow | Evaluado y descartado para este caso: SharedPreferences + estado Compose en memoria da propagación síncrona sin I/O por frame ni nuevas dependencias. Se documenta el compromiso. |

## 7. Lo que NO se adopta

- Publicar notificaciones `notification.superx.*` o intentar entrar en la
  allowlist: requiere system/SystemUI (evidencia A).
- `setSuperXInfosSceneList` / Binder 206–209: inaccesible a apps normales.
- Render dentro de la ventana StatusBar: imposible sin privilegios.
- `ViewRootSync.synchronizeNextDraw`: clase interna de SystemUI; se emula
  garantizando que layout+draw ocurren en el mismo frame de Compose.
- Blur cross-window real: no disponible desde un overlay de Service; no se
  reintroduce `FLAG_BLUR_BEHIND` (eliminado en 2.2 por transparencia falsa).
- Escala literal 1.65→1.0 del cierre: adaptada a nuestra geometría (la
  cápsula ya está a tamaño final); se conserva la anticipación de la curva.
- `TRANS_X_*`: sin desplazamiento lateral en un panel centrado.

## 8. Referencias

- `research/origin-island/ANIMATION_ANALYSIS.md`
- `research/origin-island/FINAL_RESEARCH_REPORT.md` (§14 respuestas, §15 propuesta)
- `research/origin-island/GRAPHICS_AND_SURFACES.md`
- `research/origin-island/SUPERX_PROTOCOL.md`
- `research/origin-island/EVENT_MATRIX.md`
- `research/origin-island/PERFETTO_REPORT.md`
- `research/origin-island/.../CapsuleAnimationUtils.java` (jadx)
- Implementación: `island/motion/OriginMotion.kt`,
  `island/motion/OriginMorphLayout.kt`, `island/IslandContent.kt`.

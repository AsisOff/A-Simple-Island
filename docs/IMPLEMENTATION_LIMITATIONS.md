# Limitaciones de la implementación 4.0

Lo que 4.0 no hace, y por qué. Nada de esta lista se resolvió con mecanismos
privados o simulaciones que engañen al sistema.

## Investigación y alcance

- La Origin Island nativa vive en SystemUI como SuperX con allowlist de
  servidor. **No se portó ese camino privilegiado**: 4.0 se basa en las
  curvas, tiempos y geometría re-extraídos del dossier, implementados como
  overlay propio.
- No se usan Binder 206–209, suplantación de paquete, allowlist de vivo ni
  ventana de SystemUI.

## Blur de fondo

- No hay blur cross-window real desde un overlay creado por un `Service`:
  `Window#setBackgroundBlurRadius()` exige una instancia `Window`. El cristal
  es una superficie translúcida con reflejos, borde luminoso y lavado de color
  dentro de la cápsula.
- No se reintrodujo `FLAG_BLUR_BEHIND`: en 2.2 se comprobó que difumina toda
  la pantalla detrás de la ventana.

## Fidelidad de las curvas

- Las curvas son una fotografía de `CapsuleAnimationUtils` en OriginOS 7.0
  (V2341). Si vivo cambia esos valores en otra versión, 4.0 seguirá usando
  los documentados aquí.
- La traslación X nativa está portada pero la isla propia está centrada: no
  se aplica como desplazamiento lateral.

## Resorte

- El motor de resorte es una **alternativa experimental** para comparar, no
  el camino por defecto. No reproduce la anticipación de las curvas Origin.

## Detección de juegos/video (opt-in)

- Requiere conceder «Datos de uso de apps» manualmente en Ajustes.
- La categoría GAME/VIDEO sólo se puede resolver para paquetes visibles bajo
  las reglas de Android 11+: 4.0 declara `<queries>` para apps con actividad
  de lanzador. Apps sin lanzador pueden seguir ocultándose con la lista manual
  de paquetes.
- La lista manual sólo se evalúa mientras la detección está activa (es el
  polling el que conoce el paquete en primer plano).

## Coste del morph continuo

- Ambas capas de contenido permanecen compuestas (la expandida se conserva
  mientras la isla es compacta) para que expandir no tenga tirón de
  composición. Es el motivo del mayor uso de memoria frente a 3.0.
- La ventana sigue siendo `WRAP_CONTENT`: cada cambio de modo provoca **un**
  relayout (no se redimensiona por frame).

## Ecualizador

- Mientras reproduce, el ecualizador anima a la frecuencia de pantalla y es el
  consumo dominante de CPU (≈139% de un núcleo medido). Se detiene al pausar y
  con «Sin animación».

## Medición

- `screenrecord` del dispositivo produce frames dispersos; no sirve para
  timing visual del morph.
- vivo recorta logs de apps en segundo plano.
- Sin root no se puede observar la Origin Island nativa en vivo ni el
  FrameTimeline de SystemUI.
- Todas las cifras son de build debug (sin R8).

## Entrega

- La versión 3.0 no se sobrescribió: hay copia recuperable en
  `/home/hexamirhsa/Proyects-backup-LiquidCrystal-3.0`.
- Las preferencias modificadas durante las pruebas (velocidad, resorte,
  escala de la isla, detección juegos/video) se restauraron a sus valores por
  defecto.

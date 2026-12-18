# Informe 4.1 — Apariencia personalizable

Fecha: 2026-12-16. Dispositivo: vivo V2341 (Android 16, 1080x2400, densidad
396 dpi forzada, factor 2.475). APK: `app/build/outputs/apk/debug/app-debug.apk`.

## Alcance

Modo Negro puro (OLED/AMOLED), colores dinámicos del sistema (Monet), colores
derivados del fondo de pantalla, tema a partir de una imagen propia, tipografía
del sistema, fondo de imagen opcional y propagación en tiempo real del tema a
la app y a la isla flotante. Sin nuevas dependencias de terceros, sin permisos
nuevos, sin red ni procesamiento en la nube.

## Implementación

### Un solo modelo de apariencia

- `ui/Appearance.kt`: `Appearance` (acento efectivo, `ColorScheme`,
  tipografía, paleta del fondo, ruta de imagen y parámetros del fondo) se
  resuelve una sola vez desde `Prefs` con `rememberAppearance(prefs)`.
- `MainActivity` y `IslandService` consumen el mismo `Appearance`; la isla
  recibe además `fallbackAccent` para no quedarse sin acento si una fuente no
  está disponible. Cualquier cambio en `Prefs` (singleton de proceso con
  `changeTick`) recompone ambos en tiempo real, sin reiniciar.
- `crystalScheme(seeds, fallbackAccent, dark, pureBlack)` construye un esquema
  coherente: superficies neutras teñidas por la semilla, acento legible
  (`readableAccent`, aclara sobre fondo oscuro y oscurece sobre claro) y color
  de primer plano elegido por contraste WCAG (`onColor`). En Negro puro el
  fondo es `#000000` exacto.

### Fuentes de color (`ColorSource`)

| Fuente | Origen | Sin datos |
|---|---|---|
| `Aplicación` | acento manual de Ajustes | — |
| `Sistema` | `android.R.color.system_accent1/2/3_500` (Monet, API 31+) | acento manual |
| `Fondo de pantalla` | `WallpaperManager.getWallpaperColors(FLAG_SYSTEM)` (API 27+), fuera del hilo principal | acento manual |
| `Imagen propia` | paleta AndroidX Palette de la imagen elegida | acento manual |

- La disponibilidad se comprueba antes (`systemColorsAvailable` consulta el
  recurso `system_accent1_500`), y las opciones no disponibles aparecen
  deshabilitadas con su explicación.
- La paleta del fondo se cachea en memoria (solo enteros, nunca el bitmap) y se
  invalida al recibir `ACTION_WALLPAPER_CHANGED` (`wallpaperTick` en `Prefs`).

### Imagen propia (`ui/ImageTheme.kt`)

- Selección con el selector de fotos del sistema
  (`ActivityResultContracts.PickVisualMedia`), con respaldo a
  `ACTION_OPEN_DOCUMENT`; sin `MANAGE_EXTERNAL_STORAGE`.
- `decodeSampled`: primero lee límites (`inJustDecodeBounds`), calcula
  `inSampleSize` y decodifica en `RGB_565`; después escala una vez más para que
  el bitmap retenido nunca supere el ancho objetivo. Nada se guarda a
  resolución original.
- `extractSeeds`: swatches vibrant/muted/dominant de Palette → tres enteros
  (primario, secundario, terciario) que se persisten en prefs.
- `saveImageCopy`: copia JPEG (calidad 88) acotada en `filesDir/custom_bg.jpg`;
  la imagen original nunca se copia. `deleteImageCopy` limpia el archivo al
  quitar la imagen.
- Vista previa con `Aplicar` / `Cancelar`: la selección se procesa en memoria y
  solo `Aplicar` escribe prefs, paleta y archivo; `Cancelar` no persiste nada.
- Fondo de la app opcional (`custom_image_bg`) con sliders de opacidad,
  oscurecido, desenfoque (API 31+) y ajuste/crop. Los sliders mantienen el valor
  en memoria mientras se arrastran y persisten al soltar (`onValueChangeFinished`),
  nunca por frame. El fondo se decodifica a 720 px de ancho máximo en
  `RGB_565` (~2,3 MB a pantalla completa).
- La isla flotante no usa el fondo de imagen: conserva su forma, contraste y
  jerarquía propios.

### Tipografía (`TypographySource`)

- `Aplicación`: tipografía Material 3 por defecto del proyecto.
- `Sistema`: fija `FontFamily.Default` en todos los estilos, de modo que se
  hereda la fuente del sistema y se respetan la escala de fuente (`sp`) y la
  personalización del fabricante donde el sistema la expone a las apps.

## Verificación en dispositivo

Todo comprobado con la app instalada en el vivo V2341 (capturas vía
`screencap`, estado vía `uiautomator dump` y `shared_prefs`).

| Caso | Evidencia |
|---|---|
| Negro puro | chip seleccionado → `bg_mode=pure_black`; fondo de la app en negro real |
| Sistema (Monet) | chip seleccionado → `color_source=system`; acento de la app y de la isla cambian al color dinámico del dispositivo |
| Fondo de pantalla | chip seleccionado → `color_source=wallpaper`; paleta del fondo aplicada sin bloquear la UI |
| Imagen propia | selector de fotos → vista previa → `Aplicar` escribe `img_palette`, `custom_image` y `color_source=image`; acento toma el color dominante (amarillo con la imagen de prueba) |
| Cancelar | descarta la vista previa sin escribir prefs |
| Fondo de imagen | `custom_image_bg=true`; imagen visible detrás de la app con opacidad/desenfoque/crop |
| Quitar imagen | borra el archivo y la paleta, vuelve a `color_source=app` |
| Isla en tiempo real | reproduciendo una pista: `color_source=system` cambia el acento de la isla compacta y expandida sin reiniciar (`Requested w=340 h=99` compacta, `Requested w=892 h=548` expandida) |

La biblioteca vacía vista durante la prueba fue un estado de UI obsoleto tras
una reinstalación: tras reiniciar el proceso, MediaStore lista las pistas
(permiso `READ_MEDIA_AUDIO` concedido). No es una regresión de 4.1.

## Memoria (PSS)

Medición con `dumpsys meminfo`, Ajustes abierto, muestras estables después del
arranque (el ruido entre muestras es de ~5 MB):

| Versión / modo | PSS |
|---|---|
| 4.0.1 (APK original) | 96,7 – 101,8 MB |
| 4.1 por defecto | 99,2 – 104,7 MB |
| 4.1 Negro puro / Sistema / Imagen / Imagen de fondo | 99,5 – 103,3 MB |

Las diferencias están dentro del ruido; el único coste estructural nuevo es el
bitmap de fondo, acotado a ~2,3 MB. Las paletas se guardan como enteros, no
como bitmaps.

## Pruebas JVM

`app/src/test/java/com/liquidcrystal/app/ui/AppearanceTest.kt`:

- Negro puro conserva el fondo `#000000` exacto.
- Sin semillas se usa el acento manual.
- Un acento oscuro se aclara sobre fondo oscuro.
- `onPrimary` mantiene contraste >= 4:1 con el primario (blanco, negro, cian,
  magenta).
- Las superficies se tiñen de la semilla sin perder legibilidad del texto.

`./gradlew :app:testDebugUnitTest` (suite completa, incluidos los tests de
`OriginMotion`) pasa en la verificación final.

## Dependencias y permisos

- Sin dependencias nuevas de terceros. Se usa `androidx.palette` (ya presente
  para el color de portada) y APIs del sistema (`WallpaperManager`,
  `Photo Picker`).
- Sin permisos nuevos: el selector de fotos y el fondo de pantalla no requieren
  permiso; no se pide acceso total al almacenamiento.

## Limitaciones

- `Sistema` (Monet) requiere API 31+ y que el dispositivo exponga los recursos
  `system_accent*`; si no, se cae al acento manual.
- `Fondo de pantalla` requiere API 27+; los fondos animados o algunos OEM
  pueden devolver `null` (se cae al acento manual).
- El desenfoque del fondo de imagen requiere API 31+; en versiones anteriores
  el slider de desenfoque no tiene efecto.
- `Tipografía → Sistema` solo hereda lo que la plataforma expone a las apps;
  en algunos fabricantes la fuente propia no es accesible.
- El selector de fotos puede no existir en algunos dispositivos; se usa el
  selector de documentos como respaldo.
- El marcado de la isla no usa la imagen de fondo: mantiene su propio material.
